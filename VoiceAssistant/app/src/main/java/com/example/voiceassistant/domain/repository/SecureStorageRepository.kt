package com.example.voiceassistant.domain.repository

interface SecureStorageRepository {
    val isStorageAvailable: Boolean
    fun getAiBackendUrl(): String
    fun saveAiBackendUrl(url: String): Boolean
    fun getAiAuthToken(): String
    fun saveAiAuthToken(token: String): Boolean
    fun hasAiAuthToken(): Boolean
    fun clearAllSecrets(): Boolean
}
