package com.example.voiceassistant.domain.intent

data class WakeWordMatch(
    val matched: Boolean,
    val trailingCommand: String = ""
)

object WakeWordDetector {

    private val wakeWordRegex = Regex(
        pattern = "(?:^|\\s)(?:hey|he|hai|hi|ok|okay|हे|ऐ|हाय|ओके)\\s*,?\\s*(?:naina|nena|nainaa|नैना|नयना)\\b[,.:!?।\\s]*(.*)$",
        option = RegexOption.IGNORE_CASE
    )

    private val standaloneHindiWakeRegex = Regex(
        pattern = "^(?:हे\\s*,?\\s*नैना|ऐ\\s*,?\\s*नैना|नैना)[,.:!?।\\s]*(.*)$"
    )

    fun detect(rawText: String): WakeWordMatch {
        val trimmed = rawText.trim()
        if (trimmed.isBlank()) return WakeWordMatch(matched = false)

        wakeWordRegex.find(trimmed)?.let { match ->
            val trailing = match.groupValues.getOrNull(1)?.trim().orEmpty()
            return WakeWordMatch(matched = true, trailingCommand = trailing)
        }

        standaloneHindiWakeRegex.matchEntire(trimmed)?.let { match ->
            val trailing = match.groupValues.getOrNull(1)?.trim().orEmpty()
            return WakeWordMatch(matched = true, trailingCommand = trailing)
        }

        return WakeWordMatch(matched = false)
    }
}
