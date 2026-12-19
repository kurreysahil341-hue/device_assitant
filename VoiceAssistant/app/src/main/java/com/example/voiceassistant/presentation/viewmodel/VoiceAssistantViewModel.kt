package com.example.voiceassistant.presentation.viewmodel

import android.Manifest
import android.content.Intent
import android.speech.SpeechRecognizer
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.voiceassistant.data.speech.SpeechEvent
import com.example.voiceassistant.data.speech.SpeechRecognitionManager
import com.example.voiceassistant.data.speech.TextToSpeechManager
import com.example.voiceassistant.data.speech.WakeWordCoordinator
import com.example.voiceassistant.domain.intent.CommandProcessor
import com.example.voiceassistant.domain.intent.WakeWordDetector
import com.example.voiceassistant.domain.model.AssistantLanguage
import com.example.voiceassistant.domain.model.AssistantSettings
import com.example.voiceassistant.domain.model.AssistantStatus
import com.example.voiceassistant.domain.model.CommandExecutionResult
import com.example.voiceassistant.domain.model.ContactMatch
import com.example.voiceassistant.domain.model.NetworkState
import com.example.voiceassistant.domain.model.PendingCallRequest
import com.example.voiceassistant.domain.model.SecurityAssessment
import com.example.voiceassistant.domain.model.VoiceHistoryItem
import com.example.voiceassistant.domain.repository.DeviceSecurityChecker
import com.example.voiceassistant.domain.repository.HistoryRepository
import com.example.voiceassistant.domain.repository.NetworkRepository
import com.example.voiceassistant.domain.repository.OfflineCommandRepository
import com.example.voiceassistant.domain.repository.SettingsRepository
import com.example.voiceassistant.domain.usecase.ExecuteCommandUseCase
import com.example.voiceassistant.utils.BilingualTextProvider.pick
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class VoiceAssistantUiState(
    val status: AssistantStatus = AssistantStatus.Idle,
    val networkState: NetworkState = NetworkState(),
    val settings: AssistantSettings = AssistantSettings(),
    val history: List<VoiceHistoryItem> = emptyList(),
    val lastRecognizedText: String = "",
    val lastResponseText: String = "",
    val contactSelectionState: ContactSelectionUiState? = null,
    val pendingCallRequest: PendingCallRequest? = null,
    val isTtsAvailable: Boolean = true,
    val isNainaSleeping: Boolean = false,
    val isIncomingCallRinging: Boolean = false,
    val securityAssessment: SecurityAssessment = SecurityAssessment()
)

data class ContactSelectionUiState(
    val query: String,
    val matches: List<ContactMatch>
)

sealed interface AssistantUiEvent {
    data class LaunchActivity(val intent: Intent) : AssistantUiEvent
    data class RequestPermission(val permission: String, val reason: String?) : AssistantUiEvent
}

@HiltViewModel
class VoiceAssistantViewModel @Inject constructor(
    private val networkRepository: NetworkRepository,
    private val settingsRepository: SettingsRepository,
    private val historyRepository: HistoryRepository,
    private val offlineCommandRepository: OfflineCommandRepository,
    private val executeCommandUseCase: ExecuteCommandUseCase,
    private val speechRecognitionManager: SpeechRecognitionManager,
    private val textToSpeechManager: TextToSpeechManager,
    private val deviceSecurityChecker: DeviceSecurityChecker,
    private val wakeWordCoordinator: WakeWordCoordinator
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        VoiceAssistantUiState(securityAssessment = deviceSecurityChecker.assess())
    )
    val uiState: StateFlow<VoiceAssistantUiState> = _uiState.asStateFlow()

    private val _events = MutableSharedFlow<AssistantUiEvent>(extraBufferCapacity = 16)
    val events: SharedFlow<AssistantUiEvent> = _events.asSharedFlow()

    private var lastPendingCallQuery: String? = null
    private var handsFreeSessionActive: Boolean = false
    private var launchedExternalActivity: Boolean = false
    private var hasRecordAudioCached: Boolean = false
    private var wasSpeaking: Boolean = false
    private var wasIncomingCallRinging: Boolean = false

    init {
        networkRepository.startMonitoring()
        observeCoreFlows()
        observeSpeechEvents()
    }

    private fun observeCoreFlows() {
        viewModelScope.launch {
            wakeWordCoordinator.isNainaSleeping.collect { sleeping ->
                _uiState.update { it.copy(isNainaSleeping = sleeping) }
            }
        }

        viewModelScope.launch {
            wakeWordCoordinator.isIncomingCallRinging.collect { ringing ->
                val justStarted = ringing && !wasIncomingCallRinging
                wasIncomingCallRinging = ringing
                _uiState.update { it.copy(isIncomingCallRinging = ringing) }

                if (justStarted &&
                    (wakeWordCoordinator.isAppInForeground.value || !wakeWordCoordinator.isServiceRunning.value)
                ) {
                    wakeWordCoordinator.setNainaSleeping(false)
                    launchedExternalActivity = false
                    val lang = _uiState.value.settings.preferredLanguage
                    val autoSpeak = _uiState.value.settings.autoSpeakResponses
                    val prompt = pick(lang, "Incoming call. Pick up?", "कॉल आ रही है। उठाऊँ?")
                    handsFreeSessionActive = hasRecordAudioCached
                    _uiState.update {
                        it.copy(
                            isIncomingCallRinging = true,
                            isNainaSleeping = false,
                            lastResponseText = prompt,
                            status = if (autoSpeak && it.isTtsAvailable) {
                                AssistantStatus.Speaking(prompt)
                            } else {
                                AssistantStatus.Idle
                            }
                        )
                    }
                    val spoke = autoSpeak && textToSpeechManager.speak(prompt, lang)
                    if (!spoke) {
                        _uiState.update {
                            if (it.status is AssistantStatus.Speaking) it.copy(status = AssistantStatus.Idle) else it
                        }
                    }
                    syncForegroundBusyFlag()
                    scheduleFollowUpIfNoSpeechStarted(spoke)
                }
            }
        }

        viewModelScope.launch {
            wakeWordCoordinator.isInPhoneCall.collect { inCall ->
                if (inCall) {
                    handsFreeSessionActive = false
                    speechRecognitionManager.cancel()
                    _uiState.update {
                        if (it.status is AssistantStatus.Listening) {
                            it.copy(status = AssistantStatus.Idle)
                        } else {
                            it
                        }
                    }
                }
            }
        }

        viewModelScope.launch {
            combine(
                networkRepository.networkState,
                settingsRepository.settings,
                historyRepository.history,
                textToSpeechManager.isSpeaking,
                textToSpeechManager.isAvailable
            ) { network, settings, history, speaking, ttsAvailable ->
                CoreSnapshot(network, settings, history, speaking, ttsAvailable)
            }.collect { snap ->
                val finishedSpeaking = wasSpeaking && !snap.speaking
                wasSpeaking = snap.speaking
                _uiState.update { current ->
                    val updatedStatus = when {
                        snap.speaking && current.status !is AssistantStatus.Listening ->
                            AssistantStatus.Speaking(current.lastResponseText)
                        !snap.speaking && current.status is AssistantStatus.Speaking ->
                            AssistantStatus.Idle
                        else -> current.status
                    }
                    val updatedPendingCall = current.pendingCallRequest?.copy(
                        hasCallPermission = offlineCommandRepository.hasCallPhonePermission()
                    )
                    current.copy(
                        status = updatedStatus,
                        networkState = snap.network,
                        settings = snap.settings,
                        history = snap.history,
                        isTtsAvailable = snap.ttsAvailable,
                        pendingCallRequest = updatedPendingCall
                    )
                }

                syncForegroundBusyFlag()

                if (finishedSpeaking &&
                    handsFreeSessionActive &&
                    !launchedExternalActivity &&
                    !wakeWordCoordinator.isNainaSleeping.value &&
                    hasRecordAudioCached
                ) {
                    val statusNow = _uiState.value.status
                    if (statusNow !is AssistantStatus.Listening &&
                        statusNow !is AssistantStatus.Processing
                    ) {
                        delay(260L)
                        if (handsFreeSessionActive &&
                            !launchedExternalActivity &&
                            !wakeWordCoordinator.isNainaSleeping.value
                        ) {
                            startListening(hasRecordAudioPermission = true)
                        }
                    }
                }
            }
        }

        viewModelScope.launch {
            speechRecognitionManager.rmsDb.collect { rms ->
                _uiState.update { current ->
                    val listening = current.status as? AssistantStatus.Listening
                    if (listening != null) {
                        current.copy(status = listening.copy(rmsDb = rms))
                    } else {
                        current
                    }
                }
            }
        }
    }

    private fun syncForegroundBusyFlag() {
        val status = _uiState.value.status
        val busy = handsFreeSessionActive ||
            status is AssistantStatus.Listening ||
            status is AssistantStatus.Processing ||
            status is AssistantStatus.Speaking
        wakeWordCoordinator.setForegroundBusy(busy)
    }

    private fun observeSpeechEvents() {
        viewModelScope.launch {
            speechRecognitionManager.events.collect { event ->
                when (event) {
                    SpeechEvent.ReadyForSpeech -> {
                        _uiState.update {
                            it.copy(status = AssistantStatus.Listening(rmsDb = 0f, partialText = ""))
                        }
                        syncForegroundBusyFlag()
                    }

                    is SpeechEvent.PartialResult -> {
                        _uiState.update { current ->
                            current.copy(
                                status = AssistantStatus.Listening(
                                    rmsDb = (current.status as? AssistantStatus.Listening)?.rmsDb ?: 0f,
                                    partialText = event.text
                                ),
                                lastRecognizedText = event.text
                            )
                        }
                    }

                    is SpeechEvent.FinalResult -> {
                        val chosen = pickBestRecognizedCandidate(event.text, event.alternatives)
                        handleCommandText(chosen)
                    }

                    is SpeechEvent.Error -> {
                        val isQuietTimeout = event.errorCode == SpeechRecognizer.ERROR_NO_MATCH ||
                            event.errorCode == SpeechRecognizer.ERROR_SPEECH_TIMEOUT
                        val sessionAlive = handsFreeSessionActive &&
                            wakeWordCoordinator.isSessionActive() &&
                            !wakeWordCoordinator.isNainaSleeping.value &&
                            hasRecordAudioCached
                        if (sessionAlive && isQuietTimeout) {
                            viewModelScope.launch {
                                delay(220L)
                                if (handsFreeSessionActive &&
                                    wakeWordCoordinator.isSessionActive() &&
                                    !wakeWordCoordinator.isNainaSleeping.value
                                ) {
                                    startListening(hasRecordAudioPermission = true)
                                }
                            }
                        } else if (handsFreeSessionActive && isQuietTimeout) {
                            handsFreeSessionActive = false
                            wakeWordCoordinator.endActiveSession()
                            _uiState.update { it.copy(status = AssistantStatus.Idle) }
                        } else {
                            handsFreeSessionActive = false
                            wakeWordCoordinator.endActiveSession()
                            _uiState.update {
                                it.copy(
                                    status = AssistantStatus.Error(event.message),
                                    lastResponseText = event.message
                                )
                            }
                        }
                        syncForegroundBusyFlag()
                    }
                }
            }
        }
    }

    private fun pickBestRecognizedCandidate(primary: String, alternatives: List<String>): String {
        val all = (listOf(primary) + alternatives).map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (all.size <= 1) return primary
        val cur = _uiState.value
        return all.firstOrNull { c ->
            CommandProcessor.isNainaOffCommand(c) ||
                CommandProcessor.isNainaOnCommand(c) ||
                CommandProcessor.parseInterruptCommand(c).first ||
                (cur.isIncomingCallRinging && CommandProcessor.parseIncomingCallDecision(c) != null) ||
                (cur.pendingCallRequest != null && CommandProcessor.parseVoiceConfirmation(c) != null)
        } ?: primary
    }

    fun startHandsFreeFromWake(
        trailingCommand: String,
        hasRecordAudioPermission: Boolean,
        listenDelayMs: Long = 220L
    ) {
        hasRecordAudioCached = hasRecordAudioPermission
        launchedExternalActivity = false
        if (trailingCommand.isNotBlank() && CommandProcessor.isNainaOffCommand(trailingCommand)) {
            handsFreeSessionActive = false
            handleCommandText(trailingCommand)
            return
        }
        wakeWordCoordinator.setNainaSleeping(false)
        wakeWordCoordinator.startOneHourSession()
        handsFreeSessionActive = hasRecordAudioPermission
        syncForegroundBusyFlag()
        if (trailingCommand.isNotBlank()) {
            handleCommandText(trailingCommand)
        } else {
            startListening(hasRecordAudioPermission = hasRecordAudioPermission, delayMs = listenDelayMs)
        }
    }

    fun startListening(hasRecordAudioPermission: Boolean, delayMs: Long = 0L) {
        val language = _uiState.value.settings.preferredLanguage
        if (!hasRecordAudioPermission) {
            handsFreeSessionActive = false
            syncForegroundBusyFlag()
            _events.tryEmit(
                AssistantUiEvent.RequestPermission(
                    permission = Manifest.permission.RECORD_AUDIO,
                    reason = null
                )
            )
            return
        }

        hasRecordAudioCached = true
        if (_uiState.value.status is AssistantStatus.Listening) {
            handsFreeSessionActive = false
            speechRecognitionManager.stopListening()
            syncForegroundBusyFlag()
            return
        }

        wakeWordCoordinator.setNainaSleeping(false)
        launchedExternalActivity = false
        textToSpeechManager.stop()
        val preferOffline = _uiState.value.networkState.isOffline
        _uiState.update {
            it.copy(
                status = AssistantStatus.Listening(rmsDb = 0f, partialText = "")
            )
        }
        syncForegroundBusyFlag()
        speechRecognitionManager.startListening(language, preferOffline, delayMs = delayMs)
    }

    fun stopListeningOrSpeaking() {
        handsFreeSessionActive = false
        launchedExternalActivity = false
        wakeWordCoordinator.endActiveSession()
        speechRecognitionManager.cancel()
        textToSpeechManager.stop()
        _uiState.update { it.copy(status = AssistantStatus.Idle) }
        syncForegroundBusyFlag()
    }

    fun stopAssistantCompletely() {
        handsFreeSessionActive = false
        launchedExternalActivity = false
        wakeWordCoordinator.endActiveSession()
        wakeWordCoordinator.setNainaSleeping(false)
        speechRecognitionManager.cancel()
        textToSpeechManager.stop()
        _uiState.update { it.copy(status = AssistantStatus.Idle) }
        syncForegroundBusyFlag()
        viewModelScope.launch {
            settingsRepository.setWakeWordEnabled(false)
        }
    }

    fun handleCommandText(rawText: String) {
        val cleanText = rawText.trim()
        if (cleanText.isBlank()) return

        val currentState = _uiState.value
        val language = currentState.settings.preferredLanguage

        // Voice Sleep / Off command ("Hey Naina band ho ja", "band ho ja", "sleep")
        if (CommandProcessor.isNainaOffCommand(cleanText)) {
            wakeWordCoordinator.setNainaSleeping(true)
            handsFreeSessionActive = false
            launchedExternalActivity = false
            speechRecognitionManager.cancel()
            textToSpeechManager.stop()
            val msg = pick(language, "Paused.", "बंद हो गई।")
            _uiState.update {
                it.copy(
                    pendingCallRequest = null,
                    contactSelectionState = null,
                    status = AssistantStatus.Idle,
                    lastResponseText = msg
                )
            }
            if (currentState.settings.autoSpeakResponses) {
                textToSpeechManager.speak(msg, language)
            }
            return
        }

        // Voice Wake / On command ("Hey Naina on ho ja", "on ho ja", "chalu ho ja")
        if (CommandProcessor.isNainaOnCommand(cleanText)) {
            val wasSleeping = wakeWordCoordinator.isNainaSleeping.value
            wakeWordCoordinator.setNainaSleeping(false)
            handsFreeSessionActive = hasRecordAudioCached
            launchedExternalActivity = false
            val msg = if (wasSleeping) {
                pick(language, "I'm on.", "ऑन हो गई।")
            } else {
                pick(language, "Already on.", "पहले से ऑन हूँ।")
            }
            _uiState.update {
                it.copy(
                    status = AssistantStatus.Idle,
                    lastResponseText = msg
                )
            }
            val spoke = currentState.settings.autoSpeakResponses &&
                textToSpeechManager.speak(msg, language)
            syncForegroundBusyFlag()
            scheduleFollowUpIfNoSpeechStarted(spoke)
            return
        }

        val wakeCheck = WakeWordDetector.detect(cleanText)
        if (wakeWordCoordinator.isNainaSleeping.value && !wakeCheck.matched) {
            return
        }
        if (wakeWordCoordinator.isNainaSleeping.value && wakeCheck.matched) {
            wakeWordCoordinator.setNainaSleeping(false)
        }

        // Mid-action interruption ("nahi nahi", "नहीं नहीं", "no no", "ruko", "cancel")
        val (interrupted, trailingAfterInterrupt) = CommandProcessor.parseInterruptCommand(cleanText)
        if (interrupted) {
            textToSpeechManager.stop()
            _uiState.update {
                it.copy(
                    pendingCallRequest = null,
                    contactSelectionState = null
                )
            }
            if (trailingAfterInterrupt.isNotBlank()) {
                handleCommandText(trailingAfterInterrupt)
                return
            }
            val isHindiSpeech = language == AssistantLanguage.HINDI ||
                Regex("[\\u0900-\\u097F]").containsMatchIn(cleanText) ||
                Regex("\\b(?:nahi|ruko|mat|are|chhodo|rehne)\\b", RegexOption.IGNORE_CASE).containsMatchIn(cleanText)
            val askText = if (isHindiSpeech) {
                "क्या हुआ यार, क्या करूँ?"
            } else {
                "What happened, buddy? What should I do?"
            }
            val askLang = if (isHindiSpeech) AssistantLanguage.HINDI else AssistantLanguage.ENGLISH
            handsFreeSessionActive = hasRecordAudioCached
            launchedExternalActivity = false
            _uiState.update {
                it.copy(
                    status = AssistantStatus.Idle,
                    lastResponseText = askText
                )
            }
            val spoke = currentState.settings.autoSpeakResponses &&
                textToSpeechManager.speak(askText, askLang)
            syncForegroundBusyFlag()
            scheduleFollowUpIfNoSpeechStarted(spoke)
            return
        }

        // Hands-free voice pickup/reject when an incoming call is ringing
        if (currentState.isIncomingCallRinging) {
            when (CommandProcessor.parseIncomingCallDecision(cleanText)) {
                true -> {
                    answerIncomingCall()
                    return
                }
                false -> {
                    rejectIncomingCall()
                    return
                }
                null -> Unit
            }
        }

        // Hands-free voice confirmation for pending call dialog
        if (currentState.pendingCallRequest != null) {
            when (CommandProcessor.parseVoiceConfirmation(cleanText)) {
                true -> {
                    onConfirmCall(forceDialerFallback = false)
                    return
                }
                false -> {
                    val cancelled = pick(
                        language,
                        "Cancelled. What next?",
                        "रद्द। क्या हुआ यार, क्या करूँ?"
                    )
                    _uiState.update {
                        it.copy(
                            pendingCallRequest = null,
                            status = AssistantStatus.Idle,
                            lastResponseText = cancelled
                        )
                    }
                    val spoke = currentState.settings.autoSpeakResponses &&
                        textToSpeechManager.speak(cancelled, language)
                    syncForegroundBusyFlag()
                    scheduleFollowUpIfNoSpeechStarted(spoke)
                    return
                }
                null -> Unit
            }
        }

        // Hands-free voice selection for multiple/similar contacts -> call immediately once clarified!
        currentState.contactSelectionState?.let { selection ->
            val chosen = CommandProcessor.parseContactSelectionChoice(cleanText, selection.matches)
            val phone = chosen?.phoneNumbers?.firstOrNull()?.number
            if (chosen != null && !phone.isNullOrBlank()) {
                placeImmediateCall(chosen.displayName, phone, forceDialerFallback = false)
                return
            }
        }

        if (CommandProcessor.isStopSessionCommand(cleanText)) {
            handsFreeSessionActive = false
            val bye = pick(language, "Okay.", "ठीक है।")
            _uiState.update {
                it.copy(
                    status = AssistantStatus.Idle,
                    lastResponseText = bye
                )
            }
            if (currentState.settings.autoSpeakResponses) {
                textToSpeechManager.speak(bye, language)
            }
            return
        }

        if (wakeCheck.matched && wakeCheck.trailingCommand.isBlank()) {
            handsFreeSessionActive = hasRecordAudioCached
            if (hasRecordAudioCached) {
                startListening(hasRecordAudioPermission = true)
            } else {
                val ack = pick(language, "Listening.", "हाँ, बोलो।")
                _uiState.update { it.copy(status = AssistantStatus.Idle, lastResponseText = ack) }
                if (currentState.settings.autoSpeakResponses) {
                    textToSpeechManager.speak(ack, language)
                }
            }
            return
        }

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    status = AssistantStatus.Processing,
                    lastRecognizedText = cleanText
                )
            }

            val (command, result) = executeCommandUseCase(cleanText)
            applyExecutionResult(cleanText, command.language, result)
        }
    }

    private fun applyExecutionResult(
        queryText: String,
        language: AssistantLanguage,
        result: CommandExecutionResult
    ) {
        val autoSpeak = _uiState.value.settings.autoSpeakResponses

        when (result) {
            is CommandExecutionResult.SpokenResponse -> {
                launchedExternalActivity = result.launchIntent != null
                historyRepository.addEntry(
                    query = queryText,
                    response = result.message,
                    isOffline = result.isOffline
                )
                val spoke = autoSpeak && textToSpeechManager.speak(result.message, language)
                _uiState.update {
                    it.copy(
                        status = if (spoke && it.isTtsAvailable) {
                            AssistantStatus.Speaking(result.message)
                        } else {
                            AssistantStatus.Idle
                        },
                        lastResponseText = result.message
                    )
                }
                syncForegroundBusyFlag()
                result.launchIntent?.let { intent ->
                    _events.tryEmit(AssistantUiEvent.LaunchActivity(intent))
                }
                scheduleFollowUpIfNoSpeechStarted(spoke)
            }

            is CommandExecutionResult.NeedsContactSelection -> {
                launchedExternalActivity = false
                val voiceChoices = result.matches
                    .take(3)
                    .mapIndexed { index, contact -> "${index + 1} ${contact.displayName}" }
                    .joinToString(", ")
                val prompt = "${result.promptMessage} $voiceChoices"
                _uiState.update {
                    it.copy(
                        status = AssistantStatus.Idle,
                        lastResponseText = prompt,
                        contactSelectionState = ContactSelectionUiState(
                            query = result.query,
                            matches = result.matches
                        )
                    )
                }
                val spoke = autoSpeak && textToSpeechManager.speak(prompt, language)
                syncForegroundBusyFlag()
                scheduleFollowUpIfNoSpeechStarted(spoke)
            }

            is CommandExecutionResult.NeedsCallConfirmation -> {
                launchedExternalActivity = false
                val prompt = "${result.promptMessage} ${
                    pick(language, "Yes or No?", "हाँ या ना?")
                }"
                _uiState.update {
                    it.copy(
                        status = AssistantStatus.Idle,
                        lastResponseText = prompt,
                        pendingCallRequest = result.request,
                        contactSelectionState = null
                    )
                }
                val spoke = autoSpeak && textToSpeechManager.speak(prompt, language)
                syncForegroundBusyFlag()
                scheduleFollowUpIfNoSpeechStarted(spoke)
            }

            is CommandExecutionResult.NeedsPermission -> {
                if (result.permission == Manifest.permission.READ_CONTACTS) {
                    lastPendingCallQuery = queryText
                }
                _uiState.update {
                    it.copy(
                        status = AssistantStatus.Error(result.reason),
                        lastResponseText = result.reason
                    )
                }
                syncForegroundBusyFlag()
                _events.tryEmit(
                    AssistantUiEvent.RequestPermission(
                        permission = result.permission,
                        reason = result.reason
                    )
                )
            }

            is CommandExecutionResult.OfflineUnsupported -> {
                launchedExternalActivity = false
                historyRepository.addEntry(
                    query = queryText,
                    response = result.message,
                    isOffline = true,
                    isError = true
                )
                _uiState.update {
                    it.copy(
                        status = AssistantStatus.Error(result.message),
                        lastResponseText = result.message
                    )
                }
                val spoke = autoSpeak && textToSpeechManager.speak(result.message, language)
                syncForegroundBusyFlag()
                scheduleFollowUpIfNoSpeechStarted(spoke)
            }

            is CommandExecutionResult.Failure -> {
                launchedExternalActivity = false
                historyRepository.addEntry(
                    query = queryText,
                    response = result.message,
                    isOffline = result.isOffline,
                    isError = true
                )
                _uiState.update {
                    it.copy(
                        status = AssistantStatus.Error(result.message),
                        lastResponseText = result.message
                    )
                }
                val spoke = autoSpeak && textToSpeechManager.speak(result.message, language)
                syncForegroundBusyFlag()
                scheduleFollowUpIfNoSpeechStarted(spoke)
            }
        }
    }

    private fun scheduleFollowUpIfNoSpeechStarted(didSpeak: Boolean) {
        if (didSpeak && _uiState.value.isTtsAvailable) return
        if (!handsFreeSessionActive || launchedExternalActivity || wakeWordCoordinator.isNainaSleeping.value || !hasRecordAudioCached) return
        viewModelScope.launch {
            delay(260L)
            if (handsFreeSessionActive && !launchedExternalActivity && !wakeWordCoordinator.isNainaSleeping.value) {
                startListening(hasRecordAudioPermission = true)
            }
        }
    }

    fun onContactNumberSelected(displayName: String, phoneNumber: String) {
        val language = _uiState.value.settings.preferredLanguage
        val hasCallPermission = offlineCommandRepository.hasCallPhonePermission()
        val prompt = pick(
            language,
            "Call $displayName? Yes or No?",
            "$displayName को कॉल करूँ? हाँ या ना?"
        )
        _uiState.update {
            it.copy(
                contactSelectionState = null,
                pendingCallRequest = PendingCallRequest(
                    displayName = displayName,
                    phoneNumber = phoneNumber,
                    hasCallPermission = hasCallPermission
                ),
                lastResponseText = prompt
            )
        }
        val autoSpeak = _uiState.value.settings.autoSpeakResponses
        val spoke = autoSpeak && textToSpeechManager.speak(prompt, language)
        syncForegroundBusyFlag()
        scheduleFollowUpIfNoSpeechStarted(spoke)
    }

    fun onConfirmCall(forceDialerFallback: Boolean = false) {
        val request = _uiState.value.pendingCallRequest ?: return
        placeImmediateCall(
            displayName = request.displayName,
            phoneNumber = request.phoneNumber,
            forceDialerFallback = forceDialerFallback
        )
    }

    private fun placeImmediateCall(
        displayName: String?,
        phoneNumber: String,
        forceDialerFallback: Boolean = false
    ) {
        val settings = _uiState.value.settings
        val language = settings.preferredLanguage
        val useDirectCall = !forceDialerFallback && settings.preferDirectCall &&
            offlineCommandRepository.hasCallPhonePermission()

        val callIntent = offlineCommandRepository.buildCallIntent(
            phoneNumber = phoneNumber,
            useDirectCall = useDirectCall
        )
        val targetLabel = displayName ?: phoneNumber
        val spoken = if (useDirectCall) {
            pick(language, "Calling $targetLabel.", "$targetLabel को कॉल कर रही हूँ।")
        } else {
            pick(language, "Opening dialer.", "डायलर खोल रही हूँ।")
        }

        historyRepository.addEntry(
            query = "Call $targetLabel",
            response = spoken,
            isOffline = true
        )

        handsFreeSessionActive = false
        launchedExternalActivity = true
        _uiState.update {
            it.copy(
                contactSelectionState = null,
                pendingCallRequest = null,
                lastResponseText = spoken,
                status = AssistantStatus.Idle
            )
        }
        if (settings.autoSpeakResponses) {
            textToSpeechManager.speak(spoken, language)
        }
        _events.tryEmit(AssistantUiEvent.LaunchActivity(callIntent))
    }

    fun onRequestCallPermissionFromDialog() {
        val language = _uiState.value.settings.preferredLanguage
        _events.tryEmit(
            AssistantUiEvent.RequestPermission(
                permission = Manifest.permission.CALL_PHONE,
                reason = pick(
                    language,
                    "Grant Phone Call permission to place the call directly, or use Open Dialer without extra permission.",
                    "सीधे कॉल करने के लिए फ़ोन कॉल अनुमति दें, या बिना अनुमति के डायलर खोलें।"
                )
            )
        )
    }

    fun answerIncomingCall() {
        val language = _uiState.value.settings.preferredLanguage
        handsFreeSessionActive = false
        val result = offlineCommandRepository.answerIncomingCall(language)
        if (result !is CommandExecutionResult.NeedsPermission) {
            wakeWordCoordinator.setIncomingCallRinging(false)
        }
        applyExecutionResult("Answer call", language, result)
    }

    fun rejectIncomingCall() {
        val language = _uiState.value.settings.preferredLanguage
        handsFreeSessionActive = false
        val result = offlineCommandRepository.rejectIncomingCall(language)
        if (result !is CommandExecutionResult.NeedsPermission) {
            wakeWordCoordinator.setIncomingCallRinging(false)
        }
        applyExecutionResult("Reject call", language, result)
    }

    fun onPermissionGrantedCallback(permission: String) {
        when (permission) {
            Manifest.permission.CALL_PHONE -> {
                _uiState.update { current ->
                    current.copy(
                        pendingCallRequest = current.pendingCallRequest?.copy(hasCallPermission = true)
                    )
                }
            }
            Manifest.permission.ANSWER_PHONE_CALLS -> {
                if (wakeWordCoordinator.isIncomingCallRinging.value) {
                    answerIncomingCall()
                }
            }
            Manifest.permission.READ_CONTACTS -> {
                val retryQuery = lastPendingCallQuery
                lastPendingCallQuery = null
                if (!retryQuery.isNullOrBlank()) {
                    handleCommandText(retryQuery)
                }
            }
        }
    }

    fun dismissContactSelection() {
        _uiState.update { it.copy(contactSelectionState = null, status = AssistantStatus.Idle) }
    }

    fun dismissCallConfirmation() {
        _uiState.update { it.copy(pendingCallRequest = null, status = AssistantStatus.Idle) }
    }

    fun toggleLanguage() {
        viewModelScope.launch {
            val next = when (_uiState.value.settings.preferredLanguage) {
                AssistantLanguage.ENGLISH -> AssistantLanguage.HINDI
                AssistantLanguage.HINDI -> AssistantLanguage.ENGLISH
            }
            settingsRepository.setPreferredLanguage(next)
        }
    }

    fun toggleWakeWord() {
        if (wakeWordCoordinator.isNainaSleeping.value) {
            wakeWordCoordinator.setNainaSleeping(false)
            wakeWordCoordinator.startOneHourSession()
            wakeWordCoordinator.playActivationChime()
            return
        }
        val nextEnabled = !_uiState.value.settings.wakeWordEnabled
        if (nextEnabled) {
            wakeWordCoordinator.setNainaSleeping(false)
            wakeWordCoordinator.startOneHourSession()
            wakeWordCoordinator.playActivationChime()
        } else {
            wakeWordCoordinator.endActiveSession()
        }
        viewModelScope.launch {
            settingsRepository.setWakeWordEnabled(nextEnabled)
        }
    }

    fun onLaunchActivityFailed(message: String) {
        _uiState.update {
            it.copy(
                status = AssistantStatus.Error(message),
                lastResponseText = message
            )
        }
    }

    fun clearError() {
        _uiState.update {
            if (it.status is AssistantStatus.Error) it.copy(status = AssistantStatus.Idle) else it
        }
    }

    fun clearHistory() {
        historyRepository.clearHistory()
    }

    override fun onCleared() {
        super.onCleared()
        networkRepository.stopMonitoring()
        speechRecognitionManager.destroy()
        textToSpeechManager.shutdown()
    }

    private data class CoreSnapshot(
        val network: NetworkState,
        val settings: AssistantSettings,
        val history: List<VoiceHistoryItem>,
        val speaking: Boolean,
        val ttsAvailable: Boolean
    )
}
