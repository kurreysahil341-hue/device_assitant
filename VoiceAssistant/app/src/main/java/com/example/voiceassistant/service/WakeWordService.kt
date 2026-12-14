package com.example.voiceassistant.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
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
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.voiceassistant.MainActivity
import com.example.voiceassistant.data.speech.WakeWordCoordinator
import com.example.voiceassistant.domain.intent.WakeWordDetector
import com.example.voiceassistant.domain.model.AssistantLanguage
import com.example.voiceassistant.domain.repository.NetworkRepository
import com.example.voiceassistant.domain.repository.SettingsRepository
import com.example.voiceassistant.utils.BilingualTextProvider.pick
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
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

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mainHandler = Handler(Looper.getMainLooper())

    private var speechRecognizer: SpeechRecognizer? = null
    private var isListening = false
    private var isDestroyed = false
    private var currentLanguage: AssistantLanguage = AssistantLanguage.ENGLISH
    private var isWakeEnabled: Boolean = true
    private var isForegroundSpeechActive: Boolean = false

    private val restartRunnable = Runnable {
        startWakeListeningIfEligible()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel()
        observeState()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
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
                wakeWordCoordinator.isForegroundSpeechActive
            ) { settings, foregroundActive ->
                Pair(settings, foregroundActive)
            }.collect { (settings, foregroundActive) ->
                val languageChanged = currentLanguage != settings.preferredLanguage
                currentLanguage = settings.preferredLanguage
                isWakeEnabled = settings.wakeWordEnabled
                isForegroundSpeechActive = foregroundActive

                if (!settings.wakeWordEnabled) {
                    stopGracefully()
                    return@collect
                }

                if (languageChanged && wakeWordCoordinator.isServiceRunning.value) {
                    updateNotification(settings.preferredLanguage)
                }

                if (foregroundActive) {
                    pauseRecognizer()
                } else {
                    scheduleListen(delayMs = 350L)
                }
            }
        }
    }

    private fun scheduleListen(delayMs: Long) {
        mainHandler.removeCallbacks(restartRunnable)
        if (!isDestroyed && isWakeEnabled && !isForegroundSpeechActive) {
            mainHandler.postDelayed(restartRunnable, delayMs)
        }
    }

    private fun pauseRecognizer() {
        mainHandler.removeCallbacks(restartRunnable)
        mainHandler.post {
            isListening = false
            try {
                speechRecognizer?.cancel()
            } catch (_: Exception) {
            }
        }
    }

    private fun startWakeListeningIfEligible() {
        if (isDestroyed || !isWakeEnabled || isForegroundSpeechActive || isListening) return
        if (!hasRecordAudioPermission()) {
            stopGracefully()
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            return
        }

        try {
            if (speechRecognizer == null) {
                speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this).apply {
                    setRecognitionListener(createListener())
                }
            } else {
                speechRecognizer?.cancel()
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
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, preferOffline)
            }

            isListening = true
            speechRecognizer?.startListening(intent)
        } catch (_: Exception) {
            isListening = false
            scheduleListen(delayMs = 1500L)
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
            isListening = false
            if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                stopGracefully()
                return
            }
            val retryDelay = when (error) {
                SpeechRecognizer.ERROR_NO_MATCH,
                SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> 450L
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY,
                SpeechRecognizer.ERROR_AUDIO -> 1500L
                else -> 1200L
            }
            scheduleListen(delayMs = retryDelay)
        }

        override fun onResults(results: Bundle?) {
            isListening = false
            val candidates = results
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                .orEmpty()

            val wakeMatch = candidates
                .asSequence()
                .map { WakeWordDetector.detect(it) }
                .firstOrNull { it.matched }

            if (wakeMatch != null) {
                handleWakeWordTriggered(wakeMatch.trailingCommand)
            } else {
                scheduleListen(delayMs = 350L)
            }
        }

        override fun onPartialResults(partialResults: Bundle?) = Unit
        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }

    private fun handleWakeWordTriggered(trailingCommand: String) {
        mainHandler.removeCallbacks(restartRunnable)
        isListening = false
        try {
            speechRecognizer?.cancel()
        } catch (_: Exception) {
        }

        wakeWordCoordinator.notifyWakeWordDetected(trailingCommand)

        val launchIntent = Intent(this, MainActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
            )
            putExtra(EXTRA_WAKE_TRIGGERED, true)
            putExtra(EXTRA_TRAILING_COMMAND, trailingCommand)
        }
        try {
            startActivity(launchIntent)
        } catch (_: Exception) {
        }

        scheduleListen(delayMs = 1500L)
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

        return NotificationCompat.Builder(this, NOTIFICATION_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle(
                pick(
                    language,
                    "Aether Voice • \"Hey Naina\" Active",
                    "Aether Voice • \"Hey Naina\" सक्रिय"
                )
            )
            .setContentText(
                pick(
                    language,
                    "Listening in background (offline & online).",
                    "बैकग्राउंड में सुन रहा है (ऑफ़लाइन और ऑनलाइन)।"
                )
            )
            .setContentIntent(contentPendingIntent)
            .setOngoing(true)
            .setSilent(true)
            .addAction(
                0,
                pick(language, "Pause", "रोकें"),
                stopPendingIntent
            )
            .build()
    }

    private fun stopGracefully() {
        mainHandler.removeCallbacks(restartRunnable)
        wakeWordCoordinator.setServiceRunning(false)
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        isDestroyed = true
        mainHandler.removeCallbacks(restartRunnable)
        wakeWordCoordinator.setServiceRunning(false)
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
