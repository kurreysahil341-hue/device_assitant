package com.example.voiceassistant.domain.model

sealed interface AssistantStatus {
    data object Idle : AssistantStatus
    data class Listening(val rmsDb: Float = 0f, val partialText: String = "") : AssistantStatus
    data object Processing : AssistantStatus
    data class Speaking(val text: String) : AssistantStatus
    data class Error(val message: String) : AssistantStatus
}

data class PendingCallRequest(
    val displayName: String?,
    val phoneNumber: String,
    val hasCallPermission: Boolean
)

data class VoiceHistoryItem(
    val id: String,
    val query: String,
    val response: String,
    val isOffline: Boolean,
    val isError: Boolean = false,
    val timestampMillis: Long = System.currentTimeMillis()
)

data class AssistantSettings(
    val preferredLanguage: AssistantLanguage = AssistantLanguage.ENGLISH,
    val aiBackendUrl: String = "",
    val hasAuthToken: Boolean = false,
    val autoSpeakResponses: Boolean = true,
    val preferDirectCall: Boolean = true,
    val darkModeOverride: Boolean? = null,
    val wakeWordEnabled: Boolean = true
)
