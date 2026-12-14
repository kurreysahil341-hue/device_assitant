package com.example.voiceassistant.domain.model

import android.content.Intent

sealed interface CommandExecutionResult {
    data class SpokenResponse(
        val message: String,
        val isOffline: Boolean,
        val launchIntent: Intent? = null
    ) : CommandExecutionResult

    data class NeedsContactSelection(
        val query: String,
        val matches: List<ContactMatch>,
        val promptMessage: String
    ) : CommandExecutionResult

    data class NeedsCallConfirmation(
        val request: PendingCallRequest,
        val promptMessage: String
    ) : CommandExecutionResult

    data class NeedsPermission(
        val permission: String,
        val reason: String,
        val fallbackIntent: Intent? = null,
        val fallbackMessage: String? = null
    ) : CommandExecutionResult

    data class OfflineUnsupported(
        val message: String
    ) : CommandExecutionResult

    data class Failure(
        val message: String,
        val isOffline: Boolean = true
    ) : CommandExecutionResult
}
