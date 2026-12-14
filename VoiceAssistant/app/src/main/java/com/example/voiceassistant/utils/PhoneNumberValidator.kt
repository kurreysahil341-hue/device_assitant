package com.example.voiceassistant.utils

object PhoneNumberValidator {

    private val allowedCharsRegex = Regex("[^0-9+]")
    private val e164OrLocalRegex = Regex("^\\+?[0-9]{7,15}$")

    /**
     * Strips formatting characters (spaces, dashes, parentheses) while keeping a leading '+'.
     */
    fun normalize(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        val hasLeadingPlus = trimmed.startsWith("+")
        val digitsOnly = trimmed.replace(Regex("[^0-9]"), "")
        if (digitsOnly.isEmpty()) return ""
        return if (hasLeadingPlus) "+$digitsOnly" else digitsOnly
    }

    /**
     * Validates that the normalized phone number contains 7 to 15 digits and optional leading '+'.
     */
    fun isValid(raw: String): Boolean {
        val normalized = normalize(raw)
        return e164OrLocalRegex.matches(normalized)
    }

    /**
     * Extracts a phone number candidate from a spoken utterance if one is present and valid.
     */
    fun extractPhoneNumber(utterance: String): String? {
        val cleaned = utterance.replace(allowedCharsRegex, " ")
        val tokens = cleaned.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        // Try contiguous digit/plus groups first, then full concatenated digits if spoken with spaces
        for (token in tokens) {
            if (isValid(token)) {
                return normalize(token)
            }
        }
        val combined = normalize(utterance)
        return if (isValid(combined) && combined.replace("+", "").length in 7..15) {
            combined
        } else {
            null
        }
    }
}
