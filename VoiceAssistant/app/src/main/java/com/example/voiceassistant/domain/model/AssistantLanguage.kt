package com.example.voiceassistant.domain.model

import java.util.Locale

enum class AssistantLanguage(
    val speechLocaleTag: String,
    val displayName: String,
    val locale: Locale
) {
    ENGLISH(
        speechLocaleTag = "en-IN",
        displayName = "English",
        locale = Locale("en", "IN")
    ),
    HINDI(
        speechLocaleTag = "hi-IN",
        displayName = "हिन्दी (Hindi)",
        locale = Locale("hi", "IN")
    )
}
