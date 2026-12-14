package com.example.voiceassistant.domain.repository

import com.example.voiceassistant.domain.model.AssistantLanguage
import com.example.voiceassistant.domain.model.AssistantSettings
import kotlinx.coroutines.flow.StateFlow

interface SettingsRepository {
    val settings: StateFlow<AssistantSettings>
    suspend fun setPreferredLanguage(language: AssistantLanguage)
    suspend fun setAiBackendUrl(url: String): Boolean
    suspend fun setAiAuthToken(token: String): Boolean
    suspend fun clearSecureSecrets(): Boolean
    suspend fun setAutoSpeakResponses(enabled: Boolean)
    suspend fun setPreferDirectCall(enabled: Boolean)
    suspend fun setDarkModeOverride(darkMode: Boolean?)
    suspend fun setWakeWordEnabled(enabled: Boolean)
}
