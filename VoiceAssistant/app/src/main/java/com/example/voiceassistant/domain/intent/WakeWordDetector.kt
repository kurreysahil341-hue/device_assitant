package com.example.voiceassistant.domain.intent

data class WakeWordMatch(
    val matched: Boolean,
    val trailingCommand: String = ""
)

object WakeWordDetector {

    private val wakeWordRegex = Regex(
        pattern = "(?:^|\\s)(?:hey|he|hai|hay|hi|hii|a|ok|okay|हे|ऐ|है|ए|हाय|ओके)\\s*,?\\s*(?:naina|nena|nainaa|nina|neena|nyna|nana|नैना|नयना|नेना|नीना)(?=$|[\\s,.:!?।])[,.:!?।\\s]*(.*)$",
        option = RegexOption.IGNORE_CASE
    )

    private val standaloneWakeRegex = Regex(
        pattern = "^(?:हे\\s*,?\\s*(?:नैना|नेना|नीना)|ऐ\\s*,?\\s*(?:नैना|नेना|नीना)|है\\s*,?\\s*नैना|naina|nena|nainaa|नैना|नयना|नेना|नीना)(?=$|[\\s,.:!?।])[,.:!?।\\s]*(.*)$",
        option = RegexOption.IGNORE_CASE
    )

    fun detect(rawText: String): WakeWordMatch {
        val trimmed = rawText.trim()
        if (trimmed.isBlank()) return WakeWordMatch(matched = false)

        wakeWordRegex.find(trimmed)?.let { match ->
            val trailing = match.groupValues.getOrNull(1)?.trim().orEmpty()
            return WakeWordMatch(matched = true, trailingCommand = trailing)
        }

        standaloneWakeRegex.matchEntire(trimmed)?.let { match ->
            val trailing = match.groupValues.getOrNull(1)?.trim().orEmpty()
            return WakeWordMatch(matched = true, trailingCommand = trailing)
        }

        return WakeWordMatch(matched = false)
    }
}
