package com.example.voiceassistant.data.security

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.example.voiceassistant.BuildConfig
import com.example.voiceassistant.domain.repository.SecureStorageRepository
import com.example.voiceassistant.utils.InputSanitizer
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import java.security.GeneralSecurityException
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SecureStorageRepositoryImpl @Inject constructor(
    @ApplicationContext private val context: Context
) : SecureStorageRepository {

    private val encryptedPrefs: SharedPreferences? by lazy { createEncryptedPrefs() }

    override val isStorageAvailable: Boolean
        get() = encryptedPrefs != null

    @Suppress("DEPRECATION")
    private fun createEncryptedPrefs(): SharedPreferences? {
        return try {
            val masterKey = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()

            EncryptedSharedPreferences.create(
                context,
                SECURE_PREFS_FILE,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        } catch (_: GeneralSecurityException) {
            null
        } catch (_: IOException) {
            null
        } catch (_: RuntimeException) {
            null
        }
    }

    override fun getAiBackendUrl(): String {
        val stored = encryptedPrefs?.getString(KEY_AI_BACKEND_URL, null).orEmpty()
        val candidate = stored.ifBlank { BuildConfig.DEFAULT_AI_BACKEND_URL }
        return InputSanitizer.validateHttpsUrl(candidate).orEmpty()
    }

    override fun saveAiBackendUrl(url: String): Boolean {
        val prefs = encryptedPrefs ?: return false
        val normalized = InputSanitizer.normalizeBackendUrlInput(url)
        if (normalized.isEmpty()) {
            prefs.edit().remove(KEY_AI_BACKEND_URL).apply()
            return true
        }
        val validated = InputSanitizer.validateHttpsUrl(normalized) ?: return false
        prefs.edit().putString(KEY_AI_BACKEND_URL, validated).apply()
        return true
    }

    override fun getAiAuthToken(): String {
        return encryptedPrefs?.getString(KEY_AI_AUTH_TOKEN, null).orEmpty()
    }

    override fun saveAiAuthToken(token: String): Boolean {
        val prefs = encryptedPrefs ?: return false
        val sanitized = token.trim()
        if (sanitized.isEmpty()) {
            prefs.edit().remove(KEY_AI_AUTH_TOKEN).apply()
            return true
        }
        if (
            sanitized.length > MAX_TOKEN_LENGTH ||
            sanitized.any { it.isISOControl() || it.isWhitespace() }
        ) {
            return false
        }
        prefs.edit().putString(KEY_AI_AUTH_TOKEN, sanitized).apply()
        return true
    }

    override fun hasAiAuthToken(): Boolean {
        return getAiAuthToken().isNotBlank()
    }

    override fun clearAllSecrets(): Boolean {
        val prefs = encryptedPrefs ?: return false
        prefs.edit().clear().apply()
        return true
    }

    private companion object {
        const val SECURE_PREFS_FILE = "aether_voice_encrypted_prefs"
        const val KEY_AI_BACKEND_URL = "ai_backend_url"
        const val KEY_AI_AUTH_TOKEN = "ai_auth_token"
        const val MAX_TOKEN_LENGTH = 4096
    }
}
