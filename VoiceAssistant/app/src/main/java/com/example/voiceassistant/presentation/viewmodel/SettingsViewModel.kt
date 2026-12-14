package com.example.voiceassistant.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.voiceassistant.domain.model.AssistantLanguage
import com.example.voiceassistant.domain.model.AssistantSettings
import com.example.voiceassistant.domain.model.SecurityAssessment
import com.example.voiceassistant.domain.repository.DeviceSecurityChecker
import com.example.voiceassistant.domain.repository.HistoryRepository
import com.example.voiceassistant.domain.repository.SettingsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface SecureSaveFeedback {
    data object Idle : SecureSaveFeedback
    data object UrlSaved : SecureSaveFeedback
    data object InvalidHttpsUrl : SecureSaveFeedback
    data object TokenSaved : SecureSaveFeedback
    data object SecretsCleared : SecureSaveFeedback
    data object StorageUnavailable : SecureSaveFeedback
}

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val settingsRepository: SettingsRepository,
    private val historyRepository: HistoryRepository,
    private val deviceSecurityChecker: DeviceSecurityChecker
) : ViewModel() {

    val settings: StateFlow<AssistantSettings> = settingsRepository.settings

    private val _securityAssessment = MutableStateFlow(deviceSecurityChecker.assess())
    val securityAssessment: StateFlow<SecurityAssessment> = _securityAssessment.asStateFlow()

    private val _saveFeedback = MutableStateFlow<SecureSaveFeedback>(SecureSaveFeedback.Idle)
    val saveFeedback: StateFlow<SecureSaveFeedback> = _saveFeedback.asStateFlow()

    fun refreshSecurityAssessment() {
        _securityAssessment.value = deviceSecurityChecker.assess()
    }

    fun setLanguage(language: AssistantLanguage) {
        viewModelScope.launch {
            settingsRepository.setPreferredLanguage(language)
        }
    }

    fun setAiBackendUrl(url: String) {
        viewModelScope.launch {
            val saved = settingsRepository.setAiBackendUrl(url)
            _saveFeedback.value = if (saved) {
                SecureSaveFeedback.UrlSaved
            } else if (!_securityAssessment.value.isSecureStorageAvailable) {
                SecureSaveFeedback.StorageUnavailable
            } else {
                SecureSaveFeedback.InvalidHttpsUrl
            }
        }
    }

    fun setAiAuthToken(token: String) {
        viewModelScope.launch {
            val saved = settingsRepository.setAiAuthToken(token)
            _saveFeedback.value = if (saved) {
                SecureSaveFeedback.TokenSaved
            } else {
                SecureSaveFeedback.StorageUnavailable
            }
        }
    }

    fun clearSecureSecrets() {
        viewModelScope.launch {
            val cleared = settingsRepository.clearSecureSecrets()
            _saveFeedback.value = if (cleared) {
                SecureSaveFeedback.SecretsCleared
            } else {
                SecureSaveFeedback.StorageUnavailable
            }
        }
    }

    fun clearSaveFeedback() {
        _saveFeedback.value = SecureSaveFeedback.Idle
    }

    fun setAutoSpeak(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setAutoSpeakResponses(enabled)
        }
    }

    fun setPreferDirectCall(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setPreferDirectCall(enabled)
        }
    }

    fun setWakeWordEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setWakeWordEnabled(enabled)
        }
    }

    fun setDarkModeOverride(darkMode: Boolean?) {
        viewModelScope.launch {
            settingsRepository.setDarkModeOverride(darkMode)
        }
    }

    fun clearHistory() {
        historyRepository.clearHistory()
    }
}
