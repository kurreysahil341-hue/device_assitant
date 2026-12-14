package com.example.voiceassistant.data.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.voiceassistant.domain.model.AssistantLanguage
import com.example.voiceassistant.domain.model.AssistantSettings
import com.example.voiceassistant.domain.repository.SecureStorageRepository
import com.example.voiceassistant.domain.repository.SettingsRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "assistant_settings"
)

@Singleton
class SettingsRepositoryImpl @Inject constructor(
    @ApplicationContext private val context: Context,
    private val secureStorageRepository: SecureStorageRepository
) : SettingsRepository {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _settings = MutableStateFlow(
        AssistantSettings(
            aiBackendUrl = secureStorageRepository.getAiBackendUrl(),
            hasAuthToken = secureStorageRepository.hasAiAuthToken()
        )
    )
    override val settings: StateFlow<AssistantSettings> = _settings.asStateFlow()

    init {
        scope.launch {
            context.settingsDataStore.data
                .map { prefs ->
                    val langName = prefs[KEY_LANGUAGE]
                    val language = AssistantLanguage.entries.firstOrNull { it.name == langName }
                        ?: AssistantLanguage.ENGLISH
                    val autoSpeak = prefs[KEY_AUTO_SPEAK] ?: true
                    val preferDirectCall = prefs[KEY_PREFER_DIRECT_CALL] ?: true
                    val darkMode = when (prefs[KEY_DARK_MODE]) {
                        "dark" -> true
                        "light" -> false
                        else -> null
                    }
                    val wakeWordEnabled = prefs[KEY_WAKE_WORD] ?: true
                    AssistantSettings(
                        preferredLanguage = language,
                        aiBackendUrl = secureStorageRepository.getAiBackendUrl(),
                        hasAuthToken = secureStorageRepository.hasAiAuthToken(),
                        autoSpeakResponses = autoSpeak,
                        preferDirectCall = preferDirectCall,
                        darkModeOverride = darkMode,
                        wakeWordEnabled = wakeWordEnabled
                    )
                }
                .collect { loaded ->
                    _settings.value = loaded
                }
        }
    }

    override suspend fun setPreferredLanguage(language: AssistantLanguage) {
        context.settingsDataStore.edit { it[KEY_LANGUAGE] = language.name }
    }

    override suspend fun setAiBackendUrl(url: String): Boolean {
        val saved = secureStorageRepository.saveAiBackendUrl(url)
        if (saved) {
            _settings.update {
                it.copy(aiBackendUrl = secureStorageRepository.getAiBackendUrl())
            }
        }
        return saved
    }

    override suspend fun setAiAuthToken(token: String): Boolean {
        val saved = secureStorageRepository.saveAiAuthToken(token)
        if (saved) {
            _settings.update {
                it.copy(hasAuthToken = secureStorageRepository.hasAiAuthToken())
            }
        }
        return saved
    }

    override suspend fun clearSecureSecrets(): Boolean {
        val cleared = secureStorageRepository.clearAllSecrets()
        if (cleared) {
            _settings.update {
                it.copy(
                    aiBackendUrl = secureStorageRepository.getAiBackendUrl(),
                    hasAuthToken = false
                )
            }
        }
        return cleared
    }

    override suspend fun setAutoSpeakResponses(enabled: Boolean) {
        context.settingsDataStore.edit { it[KEY_AUTO_SPEAK] = enabled }
    }

    override suspend fun setPreferDirectCall(enabled: Boolean) {
        context.settingsDataStore.edit { it[KEY_PREFER_DIRECT_CALL] = enabled }
    }

    override suspend fun setDarkModeOverride(darkMode: Boolean?) {
        context.settingsDataStore.edit { prefs ->
            when (darkMode) {
                true -> prefs[KEY_DARK_MODE] = "dark"
                false -> prefs[KEY_DARK_MODE] = "light"
                null -> prefs.remove(KEY_DARK_MODE)
            }
        }
    }

    override suspend fun setWakeWordEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { it[KEY_WAKE_WORD] = enabled }
    }

    private companion object {
        val KEY_LANGUAGE = stringPreferencesKey("preferred_language")
        val KEY_AUTO_SPEAK = booleanPreferencesKey("auto_speak")
        val KEY_PREFER_DIRECT_CALL = booleanPreferencesKey("prefer_direct_call")
        val KEY_DARK_MODE = stringPreferencesKey("dark_mode_override")
        val KEY_WAKE_WORD = booleanPreferencesKey("wake_word_enabled")
    }
}
