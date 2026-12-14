package com.example.voiceassistant.presentation.viewmodel

import android.Manifest
import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.voiceassistant.data.speech.SpeechEvent
import com.example.voiceassistant.data.speech.SpeechRecognitionManager
import com.example.voiceassistant.data.speech.TextToSpeechManager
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
    private val deviceSecurityChecker: DeviceSecurityChecker
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        VoiceAssistantUiState(securityAssessment = deviceSecurityChecker.assess())
    )
    val uiState: StateFlow<VoiceAssistantUiState> = _uiState.asStateFlow()

    private val _events = MutableSharedFlow<AssistantUiEvent>(extraBufferCapacity = 16)
    val events: SharedFlow<AssistantUiEvent> = _events.asSharedFlow()

    private var lastPendingCallQuery: String? = null

    init {
        networkRepository.startMonitoring()
        observeCoreFlows()
        observeSpeechEvents()
    }

    private fun observeCoreFlows() {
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

    private fun observeSpeechEvents() {
        viewModelScope.launch {
            speechRecognitionManager.events.collect { event ->
                when (event) {
                    SpeechEvent.ReadyForSpeech -> {
                        _uiState.update {
                            it.copy(status = AssistantStatus.Listening(rmsDb = 0f, partialText = ""))
                        }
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
                        handleCommandText(event.text)
                    }

                    is SpeechEvent.Error -> {
                        _uiState.update {
                            it.copy(
                                status = AssistantStatus.Error(event.message),
                                lastResponseText = event.message
                            )
                        }
                    }
                }
            }
        }
    }

    fun startListening(hasRecordAudioPermission: Boolean) {
        val language = _uiState.value.settings.preferredLanguage
        if (!hasRecordAudioPermission) {
            _events.tryEmit(
                AssistantUiEvent.RequestPermission(
                    permission = Manifest.permission.RECORD_AUDIO,
                    reason = null
                )
            )
            return
        }

        if (_uiState.value.status is AssistantStatus.Listening) {
            speechRecognitionManager.stopListening()
            return
        }

        textToSpeechManager.stop()
        val preferOffline = _uiState.value.networkState.isOffline
        _uiState.update {
            it.copy(
                status = AssistantStatus.Listening(rmsDb = 0f, partialText = ""),
                contactSelectionState = null,
                pendingCallRequest = null
            )
        }
        speechRecognitionManager.startListening(language, preferOffline)
    }

    fun stopListeningOrSpeaking() {
        speechRecognitionManager.cancel()
        textToSpeechManager.stop()
        _uiState.update { it.copy(status = AssistantStatus.Idle) }
    }

    fun handleCommandText(rawText: String) {
        val cleanText = rawText.trim()
        if (cleanText.isBlank()) return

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
                historyRepository.addEntry(
                    query = queryText,
                    response = result.message,
                    isOffline = result.isOffline
                )
                _uiState.update {
                    it.copy(
                        status = if (autoSpeak && it.isTtsAvailable) {
                            AssistantStatus.Speaking(result.message)
                        } else {
                            AssistantStatus.Idle
                        },
                        lastResponseText = result.message
                    )
                }
                if (autoSpeak) {
                    textToSpeechManager.speak(result.message, language)
                }
                result.launchIntent?.let { intent ->
                    _events.tryEmit(AssistantUiEvent.LaunchActivity(intent))
                }
            }

            is CommandExecutionResult.NeedsContactSelection -> {
                _uiState.update {
                    it.copy(
                        status = AssistantStatus.Idle,
                        lastResponseText = result.promptMessage,
                        contactSelectionState = ContactSelectionUiState(
                            query = result.query,
                            matches = result.matches
                        )
                    )
                }
                if (autoSpeak) {
                    textToSpeechManager.speak(result.promptMessage, language)
                }
            }

            is CommandExecutionResult.NeedsCallConfirmation -> {
                _uiState.update {
                    it.copy(
                        status = AssistantStatus.Idle,
                        lastResponseText = result.promptMessage,
                        pendingCallRequest = result.request,
                        contactSelectionState = null
                    )
                }
                if (autoSpeak) {
                    textToSpeechManager.speak(result.promptMessage, language)
                }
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
                _events.tryEmit(
                    AssistantUiEvent.RequestPermission(
                        permission = result.permission,
                        reason = result.reason
                    )
                )
            }

            is CommandExecutionResult.OfflineUnsupported -> {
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
                if (autoSpeak) {
                    textToSpeechManager.speak(result.message, language)
                }
            }

            is CommandExecutionResult.Failure -> {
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
                if (autoSpeak) {
                    textToSpeechManager.speak(result.message, language)
                }
            }
        }
    }

    fun onContactNumberSelected(displayName: String, phoneNumber: String) {
        val language = _uiState.value.settings.preferredLanguage
        val hasCallPermission = offlineCommandRepository.hasCallPhonePermission()
        val prompt = pick(
            language,
            "Call $displayName at $phoneNumber?",
            "क्या $displayName को $phoneNumber पर कॉल करें?"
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
    }

    fun onConfirmCall(forceDialerFallback: Boolean = false) {
        val request = _uiState.value.pendingCallRequest ?: return
        val settings = _uiState.value.settings
        val language = settings.preferredLanguage
        val useDirectCall = !forceDialerFallback && settings.preferDirectCall &&
            offlineCommandRepository.hasCallPhonePermission()

        val callIntent = offlineCommandRepository.buildCallIntent(
            phoneNumber = request.phoneNumber,
            useDirectCall = useDirectCall
        )
        val targetLabel = request.displayName ?: request.phoneNumber
        val spoken = if (useDirectCall) {
            pick(language, "Calling $targetLabel.", "$targetLabel को कॉल कर रहा हूँ।")
        } else {
            pick(language, "Opening dialer for $targetLabel.", "$targetLabel के लिए डायलर खोल रहा हूँ।")
        }

        historyRepository.addEntry(
            query = "Call $targetLabel",
            response = spoken,
            isOffline = true
        )

        _uiState.update {
            it.copy(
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

    fun onPermissionGrantedCallback(permission: String) {
        when (permission) {
            Manifest.permission.CALL_PHONE -> {
                _uiState.update { current ->
                    current.copy(
                        pendingCallRequest = current.pendingCallRequest?.copy(hasCallPermission = true)
                    )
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
        viewModelScope.launch {
            settingsRepository.setWakeWordEnabled(!_uiState.value.settings.wakeWordEnabled)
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
