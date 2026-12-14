package com.example.voiceassistant.domain.model

data class VoiceCommand(
    val rawText: String,
    val language: AssistantLanguage,
    val intent: CommandIntent,
    val timestampMillis: Long = System.currentTimeMillis()
)
