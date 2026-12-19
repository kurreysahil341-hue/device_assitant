package com.example.voiceassistant.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.telephony.TelephonyManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.voiceassistant.MainActivity
import com.example.voiceassistant.data.speech.TextToSpeechManager
import com.example.voiceassistant.data.speech.WakeWordCoordinator
import com.example.voiceassistant.domain.intent.CommandProcessor
import com.example.voiceassistant.domain.intent.WakeWordDetector
import com.example.voiceassistant.domain.model.AssistantLanguage
import com.example.voiceassistant.domain.model.CommandExecutionResult
import com.example.voiceassistant.domain.model.ContactMatch
import com.example.voiceassistant.domain.model.PendingCallRequest
import com.example.voiceassistant.domain.repository.HistoryRepository
import com.example.voiceassistant.domain.repository.NetworkRepository
import com.example.voiceassistant.domain.repository.OfflineCommandRepository
import com.example.voiceassistant.domain.repository.SettingsRepository
import com.example.voiceassistant.domain.usecase.ExecuteCommandUseCase
import com.example.voiceassistant.utils.BilingualTextProvider.pick
import com.example.voiceassistant.utils.InputSanitizer
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class WakeWordService : Service() {

    @Inject
    lateinit var wakeWordCoordinator: WakeWordCoordinator

    @Inject
    lateinit var settingsRepository: SettingsRepository

    @Inject
    lateinit var networkRepository: NetworkRepository

    @Inject
    lateinit var executeCommandUseCase: ExecuteCommandUseCase

    @Inject
    lateinit var textToSpeechManager: TextToSpeechManager

    @Inject
    lateinit var historyRepository: HistoryRepository

    @Inject
    lateinit var offlineCommandRepository: OfflineCommandRepository

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mainHandler = Handler(Looper.getMainLooper())

    private var speechRecognizer: SpeechRecognizer? = null
    private var isListening = false
    private var isDestroyed = false
    private var isCommandListenMode = false
    private var commandRetryCount = 0
    private var bgPendingCall: PendingCallRequest? = null
    private var bgContactSelection: List<ContactMatch>? = null
    private var bgIncomingCallPending = false
    private var currentLanguage: AssistantLanguage = AssistantLanguage.ENGLISH
    private var isWakeEnabled: Boolean = true
    private var isForegroundSpeechActive: Boolean = false
    private var isInPhoneCall: Boolean = false
    private var pendingPartialTrailing: String = ""
    private var sawPartialWake: Boolean = false

    private val phoneStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != TelephonyManager.ACTION_PHONE_STATE_CHANGED) return
            val state = intent.getStringExtra(TelephonyManager.EXTRA_STATE) ?: return
            when (state) {
                TelephonyManager.EXTRA_STATE_RINGING -> handleIncomingCallRinging()
                TelephonyManager.EXTRA_STATE_OFFHOOK -> handlePhoneCallActive()
                TelephonyManager.EXTRA_STATE_IDLE -> handlePhoneCallEnded()
            }
        }
    }

    private val restartRunnable = Runnable {
        startWakeListeningIfEligible()
    }

    private val partialWakeRunnable = Runnable {
        if (!isDestroyed && !isCommandListenMode && isWakeEnabled && !isForegroundSpeechActive && !isInPhoneCall) {
            val captured = pendingPartialTrailing
            pendingPartialTrailing = ""
            sawPartialWake = false
            handleWakeWordTriggered(captured)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel()
        registerPhoneStateReceiver()
        observeState()
    }

    private fun registerPhoneStateReceiver() {
        try {
            ContextCompat.registerReceiver(
                this,
                phoneStateReceiver,
                IntentFilter(TelephonyManager.ACTION_PHONE_STATE_CHANGED),
                ContextCompat.RECEIVER_EXPORTED
            )
        } catch (_: Exception) {
        }
    }

    private fun handleIncomingCallRinging() {
        if (isDestroyed) return
        val alreadyRinging = wakeWordCoordinator.isIncomingCallRinging.value
        if (alreadyRinging) return

        isInPhoneCall = false
        wakeWordCoordinator.setInPhoneCall(false)
        wakeWordCoordinator.setIncomingCallRinging(true)
        wakeWordCoordinator.setNainaSleeping(false)
        wakeWordCoordinator.playActivationChime()

        if (wakeWordCoordinator.isAppInForeground.value) {
            pauseRecognizer()
            return
        }

        if (!isWakeEnabled || !hasRecordAudioPermission()) return

        pauseRecognizer()
        bgPendingCall = null
        bgIncomingCallPending = true
        val settings = settingsRepository.settings.value
        val language = settings.preferredLanguage
        val prompt = pick(language, "Incoming call. Pick up?", "कॉल आ रही है। उठाऊँ?")
        val spoke = settings.autoSpeakResponses && textToSpeechManager.speak(prompt, language)
        serviceScope.launch {
            waitForTtsThenContinueInBackground(spoke)
        }
    }

    private fun handlePhoneCallActive() {
        isInPhoneCall = true
        bgIncomingCallPending = false
        isCommandListenMode = false
        bgPendingCall = null
        wakeWordCoordinator.setIncomingCallRinging(false)
        wakeWordCoordinator.setInPhoneCall(true)
        pauseRecognizer()
    }

    private fun handlePhoneCallEnded() {
        val wasInCallOrRinging = isInPhoneCall ||
            bgIncomingCallPending ||
            wakeWordCoordinator.isIncomingCallRinging.value
        isInPhoneCall = false
        bgIncomingCallPending = false
        isCommandListenMode = false
        bgPendingCall = null
        wakeWordCoordinator.setIncomingCallRinging(false)
        wakeWordCoordinator.setInPhoneCall(false)
        if (wasInCallOrRinging && !isDestroyed && isWakeEnabled && !isForegroundSpeechActive) {
            scheduleListen(delayMs = 500L)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            wakeWordCoordinator.endActiveSession()
            serviceScope.launch {
                settingsRepository.setWakeWordEnabled(false)
                stopGracefully()
            }
            return START_NOT_STICKY
        }

        if (!hasRecordAudioPermission()) {
            stopGracefully()
            return START_NOT_STICKY
        }

        val notification = buildNotification(settingsRepository.settings.value.preferredLanguage)
        val foregroundType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        } else {
            0
        }

        try {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, foregroundType)
        } catch (_: SecurityException) {
            stopGracefully()
            return START_NOT_STICKY
        }

        wakeWordCoordinator.setServiceRunning(true)
        scheduleListen(delayMs = 250L)
        return START_STICKY
    }

    private fun observeState() {
        serviceScope.launch {
            combine(
                settingsRepository.settings,
                wakeWordCoordinator.isForegroundSpeechActive,
                wakeWordCoordinator.isForegroundBusy,
                wakeWordCoordinator.isNainaSleeping
            ) { settings, foregroundSpeech, foregroundBusy, sleeping ->
                StateSnapshot(
                    settings = settings,
                    foregroundBlocked = foregroundSpeech || foregroundBusy,
                    sleeping = sleeping
                )
            }.collect { snap ->
                val languageChanged = currentLanguage != snap.settings.preferredLanguage
                val wasForegroundBlocked = isForegroundSpeechActive
                currentLanguage = snap.settings.preferredLanguage
                isWakeEnabled = snap.settings.wakeWordEnabled
                isForegroundSpeechActive = snap.foregroundBlocked

                if (!snap.settings.wakeWordEnabled) {
                    stopGracefully()
                    return@collect
                }

                if ((languageChanged || snap.sleeping) && wakeWordCoordinator.isServiceRunning.value) {
                    updateNotification(snap.settings.preferredLanguage)
                }

                if (snap.foregroundBlocked) {
                    isCommandListenMode = false
                    commandRetryCount = 0
                    bgPendingCall = null
                    pauseRecognizer()
                } else if (wasForegroundBlocked || (!isListening && !isInPhoneCall)) {
                    scheduleListen(delayMs = if (wasForegroundBlocked) 220L else 120L)
                }
            }
        }
    }

    private data class StateSnapshot(
        val settings: com.example.voiceassistant.domain.model.AssistantSettings,
        val foregroundBlocked: Boolean,
        val sleeping: Boolean
    )

    private fun scheduleListen(delayMs: Long) {
        mainHandler.removeCallbacks(restartRunnable)
        if (!isDestroyed && isWakeEnabled && !isForegroundSpeechActive && !isInPhoneCall) {
            mainHandler.postDelayed(restartRunnable, delayMs)
        }
    }

    private fun pauseRecognizer() {
        mainHandler.removeCallbacks(restartRunnable)
        mainHandler.removeCallbacks(partialWakeRunnable)
        pendingPartialTrailing = ""
        sawPartialWake = false
        mainHandler.post {
            isListening = false
            try {
                speechRecognizer?.destroy()
            } catch (_: Exception) {
            } finally {
                speechRecognizer = null
            }
        }
    }

    private fun startWakeListeningIfEligible() {
        if (isDestroyed || !isWakeEnabled || isForegroundSpeechActive || isInPhoneCall || isListening) return
        if (!hasRecordAudioPermission()) {
            stopGracefully()
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            return
        }

        sawPartialWake = false
        pendingPartialTrailing = ""

        try {
            // Destroy previous recognizer cleanly before creating a new one to avoid ERROR_RECOGNIZER_BUSY
            if (speechRecognizer != null) {
                try {
                    speechRecognizer?.destroy()
                } catch (_: Exception) {
                }
                speechRecognizer = null
            }

            speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this).apply {
                setRecognitionListener(createListener())
            }

            val language = currentLanguage
            val preferOffline = networkRepository.networkState.value.isOffline
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(
                    RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                    RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                )
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, language.speechLocaleTag)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, language.speechLocaleTag)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, preferOffline)
                if (!isCommandListenMode) {
                    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 950L)
                }
            }

            isListening = true
            speechRecognizer?.startListening(intent)
        } catch (_: Exception) {
            isListening = false
            isCommandListenMode = false
            commandRetryCount = 0
            sawPartialWake = false
            pendingPartialTrailing = ""
            try {
                speechRecognizer?.destroy()
            } catch (_: Exception) {
            } finally {
                speechRecognizer = null
            }
            scheduleListen(delayMs = 800L)
        }
    }

    private fun createListener() = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) = Unit
        override fun onBeginningOfSpeech() = Unit
        override fun onRmsChanged(rmsdB: Float) = Unit
        override fun onBufferReceived(buffer: ByteArray?) = Unit

        override fun onEndOfSpeech() {
            isListening = false
        }

        override fun onError(error: Int) {
            mainHandler.removeCallbacks(partialWakeRunnable)
            val bufferedPartialWake = sawPartialWake
            val bufferedTrailing = pendingPartialTrailing
            pendingPartialTrailing = ""
            sawPartialWake = false
            isListening = false

            if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                stopGracefully()
                return
            }

            // If we already heard the wake word in partial results before a timeout/no-match drop, activate immediately
            if (!isCommandListenMode &&
                bufferedPartialWake &&
                (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT)
            ) {
                handleWakeWordTriggered(bufferedTrailing)
                return
            }

            if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY ||
                error == SpeechRecognizer.ERROR_AUDIO ||
                error == SpeechRecognizer.ERROR_CLIENT
            ) {
                try {
                    speechRecognizer?.destroy()
                } catch (_: Exception) {
                } finally {
                    speechRecognizer = null
                }
            }
            if (isCommandListenMode &&
                (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT)
            ) {
                if (wakeWordCoordinator.isSessionActive() && !wakeWordCoordinator.isNainaSleeping.value) {
                    scheduleListen(delayMs = 260L)
                    return
                }
                if (commandRetryCount < 1) {
                    commandRetryCount++
                    scheduleListen(delayMs = 260L)
                    return
                }
                commandRetryCount = 0
                isCommandListenMode = false
                bgPendingCall = null
                bgIncomingCallPending = false
            }
            val retryDelay = when (error) {
                SpeechRecognizer.ERROR_NO_MATCH,
                SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> 280L
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY,
                SpeechRecognizer.ERROR_AUDIO -> 750L
                else -> 500L
            }
            scheduleListen(delayMs = retryDelay)
        }

        override fun onResults(results: Bundle?) {
            mainHandler.removeCallbacks(partialWakeRunnable)
            pendingPartialTrailing = ""
            sawPartialWake = false
            isListening = false
            val candidates = results
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.mapNotNull { it?.trim()?.takeIf(String::isNotEmpty) }
                .orEmpty()

            if (isCommandListenMode) {
                val chosen = pickBestCommandCandidate(candidates)
                if (chosen.isBlank()) {
                    isCommandListenMode = false
                    commandRetryCount = 0
                    bgPendingCall = null
                    bgIncomingCallPending = false
                    scheduleListen(delayMs = 350L)
                } else {
                    commandRetryCount = 0
                    executeBackgroundCommand(chosen)
                }
                return
            }

            val wakeMatch = candidates
                .asSequence()
                .map { WakeWordDetector.detect(it) }
                .firstOrNull { it.matched }

            if (wakeMatch != null) {
                handleWakeWordTriggered(wakeMatch.trailingCommand)
            } else {
                scheduleListen(delayMs = 180L)
            }
        }

        override fun onPartialResults(partialResults: Bundle?) {
            if (isCommandListenMode) return
            val candidates = partialResults
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.mapNotNull { it?.trim()?.takeIf(String::isNotEmpty) }
                .orEmpty()
            if (candidates.isEmpty()) return

            val match = candidates
                .asSequence()
                .map { WakeWordDetector.detect(it) }
                .firstOrNull { it.matched } ?: return

            mainHandler.removeCallbacks(partialWakeRunnable)
            sawPartialWake = true
            pendingPartialTrailing = match.trailingCommand
            val debounceMs = if (match.trailingCommand.isBlank()) 260L else 520L
            mainHandler.postDelayed(partialWakeRunnable, debounceMs)
        }

        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }

    private fun pickBestCommandCandidate(candidates: List<String>): String {
        if (candidates.isEmpty()) return ""
        return candidates.firstOrNull { candidate ->
            CommandProcessor.isNainaOffCommand(candidate) ||
                CommandProcessor.isNainaOnCommand(candidate) ||
                CommandProcessor.parseInterruptCommand(candidate).first ||
                CommandProcessor.isStopSessionCommand(candidate) ||
                (bgPendingCall != null && CommandProcessor.parseVoiceConfirmation(candidate) != null) ||
                (bgContactSelection != null && CommandProcessor.parseContactSelectionChoice(candidate, bgContactSelection.orEmpty()) != null) ||
                ((bgIncomingCallPending || wakeWordCoordinator.isIncomingCallRinging.value) &&
                    CommandProcessor.parseIncomingCallDecision(candidate) != null)
        } ?: candidates.first()
    }

    private fun handleWakeWordTriggered(trailingCommand: String) {
        mainHandler.removeCallbacks(restartRunnable)
        mainHandler.removeCallbacks(partialWakeRunnable)
        pendingPartialTrailing = ""
        sawPartialWake = false
        isListening = false
        try {
            speechRecognizer?.destroy()
        } catch (_: Exception) {
        } finally {
            speechRecognizer = null
        }

        val cleanTrailing = trailingCommand.trim()
        val settings = settingsRepository.settings.value
        val language = settings.preferredLanguage

        // If Naina is sleeping, stay asleep on "band ho ja"; otherwise wake up with chime
        if (wakeWordCoordinator.isNainaSleeping.value) {
            if (cleanTrailing.isNotBlank() && CommandProcessor.isNainaOffCommand(cleanTrailing)) {
                scheduleListen(delayMs = 700L)
                return
            }
            wakeWordCoordinator.setNainaSleeping(false)
            wakeWordCoordinator.playActivationChime()
            if (wakeWordCoordinator.isAppInForeground.value) {
                wakeWordCoordinator.notifyWakeWordDetected(
                    trailingCommand = if (cleanTrailing.isBlank()) "on" else cleanTrailing,
                    chimePlayed = true
                )
                return
            }
            if (cleanTrailing.isBlank() || CommandProcessor.isNainaOnCommand(cleanTrailing)) {
                val spoke = settings.autoSpeakResponses &&
                    textToSpeechManager.speak(pick(language, "I'm on.", "ऑन हो गई।"), language)
                serviceScope.launch {
                    waitForTtsThenContinueInBackground(spoke)
                }
            } else {
                executeBackgroundCommand(cleanTrailing)
            }
            return
        }

        if (cleanTrailing.isNotBlank() && CommandProcessor.isNainaOffCommand(cleanTrailing)) {
            wakeWordCoordinator.setNainaSleeping(true)
            isCommandListenMode = false
            commandRetryCount = 0
            bgPendingCall = null
            if (wakeWordCoordinator.isAppInForeground.value) {
                wakeWordCoordinator.notifyWakeWordDetected(
                    trailingCommand = cleanTrailing,
                    chimePlayed = true
                )
            } else {
                if (settings.autoSpeakResponses) {
                    textToSpeechManager.speak(pick(language, "Paused.", "बंद हो गई।"), language)
                }
                scheduleListen(delayMs = 1100L)
            }
            return
        }

        // Play activation tone exactly once and keep active for 1 hour until stopped
        wakeWordCoordinator.startOneHourSession()
        wakeWordCoordinator.playActivationChime()

        if (wakeWordCoordinator.isAppInForeground.value) {
            wakeWordCoordinator.notifyWakeWordDetected(
                trailingCommand = cleanTrailing,
                chimePlayed = true
            )
            return
        }

        // App is in the background: execute hands-free right from the service
        if (cleanTrailing.isNotBlank()) {
            executeBackgroundCommand(cleanTrailing)
        } else {
            isCommandListenMode = true
            commandRetryCount = 0
            // Wait 380ms so activation chime finishes before opening microphone
            scheduleListen(delayMs = 380L)
        }
    }

    private fun executeBackgroundCommand(rawCommand: String) {
        val clean = rawCommand.trim()
        val settings = settingsRepository.settings.value
        val language = settings.preferredLanguage

        if (CommandProcessor.isNainaOffCommand(clean)) {
            wakeWordCoordinator.setNainaSleeping(true)
            isCommandListenMode = false
            bgPendingCall = null
            bgContactSelection = null
            textToSpeechManager.stop()
            if (settings.autoSpeakResponses) {
                textToSpeechManager.speak(pick(language, "Paused.", "बंद हो गई।"), language)
            }
            scheduleListen(delayMs = 1200L)
            return
        }

        if (CommandProcessor.isNainaOnCommand(clean)) {
            val wasSleeping = wakeWordCoordinator.isNainaSleeping.value
            wakeWordCoordinator.setNainaSleeping(false)
            val msg = if (wasSleeping) {
                pick(language, "I'm on.", "ऑन हो गई।")
            } else {
                pick(language, "Already on.", "पहले से ऑन हूँ।")
            }
            val spoke = settings.autoSpeakResponses && textToSpeechManager.speak(msg, language)
            serviceScope.launch {
                waitForTtsThenContinueInBackground(spoke)
            }
            return
        }

        val (interrupted, trailingAfterInterrupt) = CommandProcessor.parseInterruptCommand(clean)
        if (interrupted) {
            textToSpeechManager.stop()
            bgPendingCall = null
            bgContactSelection = null
            if (trailingAfterInterrupt.isNotBlank()) {
                executeBackgroundCommand(trailingAfterInterrupt)
                return
            }
            val isHindiSpeech = language == AssistantLanguage.HINDI ||
                Regex("[\\u0900-\\u097F]").containsMatchIn(clean) ||
                Regex("\\b(?:nahi|ruko|mat|are|chhodo|rehne)\\b", RegexOption.IGNORE_CASE).containsMatchIn(clean)
            val askText = if (isHindiSpeech) {
                "क्या हुआ यार, क्या करूँ?"
            } else {
                "What happened, buddy? What should I do?"
            }
            val askLang = if (isHindiSpeech) AssistantLanguage.HINDI else AssistantLanguage.ENGLISH
            val spoke = settings.autoSpeakResponses && textToSpeechManager.speak(askText, askLang)
            serviceScope.launch {
                waitForTtsThenContinueInBackground(spoke)
            }
            return
        }

        if (CommandProcessor.isStopSessionCommand(clean)) {
            isCommandListenMode = false
            bgPendingCall = null
            bgContactSelection = null
            bgIncomingCallPending = false
            if (settings.autoSpeakResponses) {
                textToSpeechManager.speak(pick(language, "Okay.", "ठीक है।"), language)
            }
            scheduleListen(delayMs = 1200L)
            return
        }

        if (bgIncomingCallPending || wakeWordCoordinator.isIncomingCallRinging.value) {
            when (CommandProcessor.parseIncomingCallDecision(clean)) {
                true -> {
                    bgIncomingCallPending = false
                    wakeWordCoordinator.setIncomingCallRinging(false)
                    isCommandListenMode = false
                    val result = offlineCommandRepository.answerIncomingCall(language)
                    handleIncomingCallActionResult("Answer call", result, language, settings.autoSpeakResponses)
                    return
                }
                false -> {
                    bgIncomingCallPending = false
                    wakeWordCoordinator.setIncomingCallRinging(false)
                    isCommandListenMode = false
                    val result = offlineCommandRepository.rejectIncomingCall(language)
                    handleIncomingCallActionResult("Reject call", result, language, settings.autoSpeakResponses)
                    return
                }
                null -> Unit
            }
        }

        val selectionMatches = bgContactSelection
        if (!selectionMatches.isNullOrEmpty()) {
            val chosen = CommandProcessor.parseContactSelectionChoice(clean, selectionMatches)
            val chosenPhone = chosen?.phoneNumbers?.firstOrNull()?.number
            if (chosen != null && !chosenPhone.isNullOrBlank()) {
                bgContactSelection = null
                bgPendingCall = null
                isCommandListenMode = false
                val useDirectCall = settings.preferDirectCall &&
                    offlineCommandRepository.hasCallPhonePermission()
                val callIntent = offlineCommandRepository.buildCallIntent(
                    phoneNumber = chosenPhone,
                    useDirectCall = useDirectCall
                )
                val spoken = if (useDirectCall) {
                    pick(language, "Calling ${chosen.displayName}.", "${chosen.displayName} को कॉल कर रही हूँ।")
                } else {
                    pick(language, "Opening dialer.", "डायलर खोल रही हूँ।")
                }
                historyRepository.addEntry("Call ${chosen.displayName}", spoken, isOffline = true)
                if (settings.autoSpeakResponses) {
                    textToSpeechManager.speak(spoken, language)
                }
                launchSafeFromService(callIntent)
                scheduleListen(delayMs = 1500L)
                return
            }
        }

        val pendingCall = bgPendingCall
        if (pendingCall != null) {
            when (CommandProcessor.parseVoiceConfirmation(clean)) {
                true -> {
                    bgPendingCall = null
                    isCommandListenMode = false
                    val useDirectCall = settings.preferDirectCall &&
                        offlineCommandRepository.hasCallPhonePermission()
                    val callIntent = offlineCommandRepository.buildCallIntent(
                        phoneNumber = pendingCall.phoneNumber,
                        useDirectCall = useDirectCall
                    )
                    val target = pendingCall.displayName ?: pendingCall.phoneNumber
                    val spoken = if (useDirectCall) {
                        pick(language, "Calling $target.", "$target को कॉल कर रही हूँ।")
                    } else {
                        pick(language, "Opening dialer.", "डायलर खोल रही हूँ।")
                    }
                    historyRepository.addEntry("Call $target", spoken, isOffline = true)
                    if (settings.autoSpeakResponses) {
                        textToSpeechManager.speak(spoken, language)
                    }
                    launchSafeFromService(callIntent)
                    scheduleListen(delayMs = 1500L)
                    return
                }
                false -> {
                    bgPendingCall = null
                    val spoke = settings.autoSpeakResponses && textToSpeechManager.speak(
                        pick(language, "Cancelled. What next?", "रद्द। क्या हुआ यार, क्या करूँ?"),
                        language
                    )
                    serviceScope.launch {
                        waitForTtsThenContinueInBackground(spoke)
                    }
                    return
                }
                null -> Unit
            }
        }

        serviceScope.launch {
            val (command, result) = executeCommandUseCase(clean)
            when (result) {
                is CommandExecutionResult.SpokenResponse -> {
                    historyRepository.addEntry(clean, result.message, isOffline = result.isOffline)
                    val spoke = settings.autoSpeakResponses &&
                        textToSpeechManager.speak(result.message, command.language)
                    if (result.launchIntent != null) {
                        isCommandListenMode = false
                        launchSafeFromService(result.launchIntent)
                        scheduleListen(delayMs = 1500L)
                    } else {
                        waitForTtsThenContinueInBackground(spoke)
                    }
                }

                is CommandExecutionResult.NeedsCallConfirmation -> {
                    bgPendingCall = result.request
                    isCommandListenMode = true
                    val prompt = "${result.promptMessage} ${
                        pick(command.language, "Yes or No?", "हाँ या ना?")
                    }"
                    val spoke = settings.autoSpeakResponses &&
                        textToSpeechManager.speak(prompt, command.language)
                    waitForTtsThenContinueInBackground(spoke)
                }

                is CommandExecutionResult.NeedsContactSelection -> {
                    if (result.matches.isNotEmpty()) {
                        bgContactSelection = result.matches
                        bgPendingCall = null
                        isCommandListenMode = true
                        val optionsText = result.matches
                            .take(3)
                            .mapIndexed { idx, c -> "${idx + 1} ${c.displayName}" }
                            .joinToString(", ")
                        val prompt = "${result.promptMessage} $optionsText"
                        val spoke = settings.autoSpeakResponses &&
                            textToSpeechManager.speak(prompt, command.language)
                        waitForTtsThenContinueInBackground(spoke)
                    } else {
                        bgContactSelection = null
                        isCommandListenMode = false
                        scheduleListen(delayMs = 1000L)
                    }
                }

                is CommandExecutionResult.NeedsPermission -> {
                    isCommandListenMode = false
                    if (settings.autoSpeakResponses) {
                        textToSpeechManager.speak(result.reason, command.language)
                    }
                    val launchMain = Intent(this@WakeWordService, MainActivity::class.java).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    }
                    try {
                        startActivity(launchMain)
                    } catch (_: Exception) {
                    }
                    scheduleListen(delayMs = 1500L)
                }

                is CommandExecutionResult.OfflineUnsupported -> {
                    historyRepository.addEntry(clean, result.message, isOffline = true, isError = true)
                    val spoke = settings.autoSpeakResponses &&
                        textToSpeechManager.speak(result.message, command.language)
                    waitForTtsThenContinueInBackground(spoke)
                }

                is CommandExecutionResult.Failure -> {
                    historyRepository.addEntry(clean, result.message, isOffline = result.isOffline, isError = true)
                    val spoke = settings.autoSpeakResponses &&
                        textToSpeechManager.speak(result.message, command.language)
                    waitForTtsThenContinueInBackground(spoke)
                }
            }
        }
    }

    private fun handleIncomingCallActionResult(
        queryLabel: String,
        result: CommandExecutionResult,
        language: AssistantLanguage,
        autoSpeak: Boolean
    ) {
        when (result) {
            is CommandExecutionResult.SpokenResponse -> {
                historyRepository.addEntry(queryLabel, result.message, isOffline = true)
                if (autoSpeak) {
                    textToSpeechManager.speak(result.message, language)
                }
                scheduleListen(delayMs = 1500L)
            }
            is CommandExecutionResult.NeedsPermission -> {
                if (autoSpeak) {
                    textToSpeechManager.speak(result.reason, language)
                }
                val launchMain = Intent(this@WakeWordService, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                }
                try {
                    startActivity(launchMain)
                } catch (_: Exception) {
                }
                scheduleListen(delayMs = 1500L)
            }
            is CommandExecutionResult.Failure -> {
                historyRepository.addEntry(queryLabel, result.message, isOffline = true, isError = true)
                if (autoSpeak) {
                    textToSpeechManager.speak(result.message, language)
                }
                scheduleListen(delayMs = 1200L)
            }
            else -> scheduleListen(delayMs = 1200L)
        }
    }

    private suspend fun waitForTtsThenContinueInBackground(didSpeak: Boolean) {
        if (didSpeak) {
            delay(250L)
            var waited = 0L
            while (textToSpeechManager.isSpeaking.value && waited < 10000L) {
                delay(150L)
                waited += 150L
            }
        }
        if (!wakeWordCoordinator.isNainaSleeping.value && !isInPhoneCall) {
            isCommandListenMode = true
            scheduleListen(delayMs = 220L)
        }
    }

    private fun launchSafeFromService(intent: Intent) {
        if (!InputSanitizer.sanitizeAndValidateIntent(this, intent, packageManager)) return
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            startActivity(intent)
        } catch (_: Exception) {
        }
    }

    private fun hasRecordAudioPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun ensureNotificationChannel() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        val existing = manager.getNotificationChannel(NOTIFICATION_CHANNEL_ID)
        if (existing == null) {
            val channel = NotificationChannel(
                NOTIFICATION_CHANNEL_ID,
                "Hey Naina Background Wake",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Listens in the background for the 'Hey Naina' wake command."
                setShowBadge(false)
            }
            manager.createNotificationChannel(channel)
        }
    }

    private fun updateNotification(language: AssistantLanguage) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val manager = getSystemService(NotificationManager::class.java) ?: return
        manager.notify(NOTIFICATION_ID, buildNotification(language))
    }

    private fun buildNotification(language: AssistantLanguage): Notification {
        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        val contentPendingIntent = PendingIntent.getActivity(
            this,
            0,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, WakeWordService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPendingIntent = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val sleeping = wakeWordCoordinator.isNainaSleeping.value
        return NotificationCompat.Builder(this, NOTIFICATION_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle(
                if (sleeping) {
                    pick(language, "Aether Voice • Paused", "Aether Voice • बंद")
                } else {
                    pick(
                        language,
                        "Aether Voice • \"Hey Naina\" Active",
                        "Aether Voice • \"Hey Naina\" सक्रिय"
                    )
                }
            )
            .setContentText(
                if (sleeping) {
                    pick(
                        language,
                        "Say \"Hey Naina on\" to activate.",
                        "चालू करने के लिए \"Hey Naina on\" बोलें।"
                    )
                } else {
                    pick(
                        language,
                        "Listening in background (offline & online).",
                        "बैकग्राउंड में सुन रहा है (ऑफ़लाइन और ऑनलाइन)।"
                    )
                }
            )
            .setContentIntent(contentPendingIntent)
            .setOngoing(true)
            .setSilent(true)
            .addAction(
                0,
                pick(language, "Stop", "बंद करें"),
                stopPendingIntent
            )
            .build()
    }

    private fun stopGracefully() {
        mainHandler.removeCallbacks(restartRunnable)
        mainHandler.removeCallbacks(partialWakeRunnable)
        wakeWordCoordinator.setServiceRunning(false)
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        isDestroyed = true
        mainHandler.removeCallbacks(restartRunnable)
        mainHandler.removeCallbacks(partialWakeRunnable)
        wakeWordCoordinator.setServiceRunning(false)
        wakeWordCoordinator.setIncomingCallRinging(false)
        wakeWordCoordinator.setInPhoneCall(false)
        try {
            unregisterReceiver(phoneStateReceiver)
        } catch (_: Exception) {
        }
        try {
            speechRecognizer?.destroy()
        } catch (_: Exception) {
        } finally {
            speechRecognizer = null
        }
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "com.example.voiceassistant.action.START_WAKE_WORD"
        const val ACTION_STOP = "com.example.voiceassistant.action.STOP_WAKE_WORD"
        const val EXTRA_WAKE_TRIGGERED = "extra_wake_triggered"
        const val EXTRA_TRAILING_COMMAND = "extra_trailing_command"
        private const val NOTIFICATION_CHANNEL_ID = "wake_word_channel"
        private const val NOTIFICATION_ID = 1001

        fun start(context: Context) {
            val hasMic = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
            if (!hasMic) return

            val intent = Intent(context, WakeWordService::class.java).apply {
                action = ACTION_START
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, WakeWordService::class.java))
        }
    }
}
