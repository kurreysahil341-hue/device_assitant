package com.example.voiceassistant.domain.repository

import com.example.voiceassistant.domain.model.AssistantLanguage

sealed interface OnlineAIResult {
    data class Success(val reply: String) : OnlineAIResult
    data class Failure(val userMessage: String) : OnlineAIResult
}

interface OnlineAIRepository {
    suspend fun askAssistant(
        query: String,
        language: AssistantLanguage,
        backendUrl: String
    ): OnlineAIResult
}
