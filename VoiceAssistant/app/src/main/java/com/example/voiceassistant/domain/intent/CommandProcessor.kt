package com.example.voiceassistant.domain.intent

import com.example.voiceassistant.domain.model.AssistantLanguage
import com.example.voiceassistant.domain.model.CommandIntent
import com.example.voiceassistant.domain.model.SystemAppTarget
import com.example.voiceassistant.domain.model.VoiceCommand
import com.example.voiceassistant.domain.model.WebSearchEngine
import com.example.voiceassistant.utils.InputSanitizer
import com.example.voiceassistant.utils.PhoneNumberValidator
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class CommandProcessor @Inject constructor() {

    private val hindiUnicodeRegex = Regex("[\\u0900-\\u097F]")
    private val urlRegex = Regex(
        pattern = "(https?://\\S+|www\\.\\S+|\\b[a-zA-Z0-9-]+\\.(com|org|net|in|co\\.in|io|dev|edu|gov)\\b(/\\S*)?)",
        option = RegexOption.IGNORE_CASE
    )

    fun detectLanguage(text: String, preferred: AssistantLanguage): AssistantLanguage {
        return if (hindiUnicodeRegex.containsMatchIn(text)) {
            AssistantLanguage.HINDI
        } else {
            preferred
        }
    }

    fun process(rawText: String, preferredLanguage: AssistantLanguage): VoiceCommand {
        val sanitized = InputSanitizer.sanitizeCommandText(rawText)
        val wakeMatch = WakeWordDetector.detect(sanitized)
        val effectiveText = if (wakeMatch.matched && wakeMatch.trailingCommand.isNotBlank()) {
            wakeMatch.trailingCommand
        } else {
            sanitized
        }
        val detectedLang = detectLanguage(effectiveText, preferredLanguage)
        val intent = parseIntent(effectiveText)
        return VoiceCommand(
            rawText = effectiveText,
            language = detectedLang,
            intent = intent
        )
    }

    fun parseIntent(rawText: String): CommandIntent {
        val text = InputSanitizer.sanitizeCommandText(rawText)
        if (text.isBlank()) {
            return CommandIntent.Unknown(text)
        }

        val lower = text.lowercase()

        // 1. Network / internet status check
        if (isNetworkStatusQuery(lower)) {
            return CommandIntent.CheckNetworkStatus
        }

        // 2. Calling commands (English + Hindi + Hinglish)
        parseCallIntent(text, lower)?.let { return it }

        // 3. Web search intents (Google, YouTube, Maps)
        parseWebSearchIntent(text, lower)?.let { return it }

        // 4. Direct URL / website opening
        parseOpenUrlIntent(text, lower)?.let { return it }

        // 5. Camera / Settings / Files shortcuts & general app launch
        parseOpenAppIntent(text, lower)?.let { return it }

        // 6. General question or conversational query -> Online AI
        return CommandIntent.AskAI(text)
    }

    private fun isNetworkStatusQuery(lower: String): Boolean {
        val triggers = listOf(
            "internet is connected",
            "is internet connected",
            "internet connected",
            "check internet",
            "check network",
            "network status",
            "wifi connected",
            "is wifi on",
            "am i online",
            "am i offline",
            "internet status",
            "इंटरनेट",
            "नेटवर्क",
            "वाईफाई",
            "online hai",
            "internet chal raha"
        )
        return triggers.any { lower.contains(it) }
    }

    private fun parseCallIntent(original: String, lower: String): CommandIntent.CallContact? {
        val englishPrefixes = listOf("call ", "dial ", "phone ", "make a call to ", "ring ")
        val hindiSuffixes = listOf(
            " को कॉल करो",
            " को कॉल लगाओ",
            " को फोन करो",
            " को फोन लगाओ",
            " पर कॉल करो",
            " ko call karo",
            " ko call lagao",
            " ko phone karo",
            " ko phone lagao",
            " par call karo"
        )
        val hindiPrefixes = listOf("कॉल ", "फ़ोन ", "फोन ", "डायल ")

        var target: String? = null

        for (prefix in englishPrefixes) {
            if (lower.startsWith(prefix)) {
                target = original.substring(prefix.length).trim()
                break
            }
        }

        if (target == null) {
            for (prefix in hindiPrefixes) {
                if (lower.startsWith(prefix)) {
                    target = original.substring(prefix.length).trim()
                    break
                }
            }
        }

        if (target == null) {
            for (suffix in hindiSuffixes) {
                if (lower.endsWith(suffix)) {
                    target = original.substring(0, original.length - suffix.length).trim()
                    break
                }
            }
        }

        if (target == null && (lower == "call" || lower == "dial")) {
            return CommandIntent.CallContact(contactQuery = "", directNumber = null)
        }

        if (target == null) return null

        val cleanedTarget = target
            .removePrefix("to ")
            .removeSuffix(" please")
            .trim()

        val extractedNumber = PhoneNumberValidator.extractPhoneNumber(cleanedTarget)
        val hasLetters = cleanedTarget.any { it.isLetter() }

        return if (extractedNumber != null && !hasLetters) {
            CommandIntent.CallContact(
                contactQuery = extractedNumber,
                directNumber = extractedNumber
            )
        } else {
            CommandIntent.CallContact(
                contactQuery = cleanedTarget,
                directNumber = extractedNumber?.takeIf { cleanedTarget.count(Char::isDigit) >= 7 }
            )
        }
    }

    private fun parseWebSearchIntent(original: String, lower: String): CommandIntent.WebSearch? {
        // YouTube search
        val ytPatterns = listOf(
            Regex("^(?:search\\s+)?youtube\\s+(?:for\\s+)?(.+)$", RegexOption.IGNORE_CASE),
            Regex("^search\\s+(.+?)\\s+on\\s+youtube$", RegexOption.IGNORE_CASE),
            Regex("^(.+?)\\s+(?:यूट्यूब|youtube)\\s+(?:पर|par)\\s+(?:सर्च|search)\\s+(?:करो|karo)$", RegexOption.IGNORE_CASE)
        )
        for (regex in ytPatterns) {
            regex.matchEntire(original)?.let { match ->
                val query = match.groupValues[1].trim()
                if (query.isNotBlank()) {
                    return CommandIntent.WebSearch(query = query, engine = WebSearchEngine.YOUTUBE)
                }
            }
        }

        // Maps search
        val mapsPatterns = listOf(
            Regex("^(?:search\\s+)?(?:google\\s+)?maps\\s+(?:for\\s+)?(.+)$", RegexOption.IGNORE_CASE),
            Regex("^search\\s+(.+?)\\s+on\\s+(?:google\\s+)?maps$", RegexOption.IGNORE_CASE),
            Regex("^navigate\\s+to\\s+(.+)$", RegexOption.IGNORE_CASE)
        )
        for (regex in mapsPatterns) {
            regex.matchEntire(original)?.let { match ->
                val query = match.groupValues[1].trim()
                if (query.isNotBlank()) {
                    return CommandIntent.WebSearch(query = query, engine = WebSearchEngine.MAPS)
                }
            }
        }

        // Google / general web search
        val googlePatterns = listOf(
            Regex("^search\\s+(?:on\\s+)?google\\s+(?:for\\s+)?(.+)$", RegexOption.IGNORE_CASE),
            Regex("^search\\s+(.+?)\\s+on\\s+google$", RegexOption.IGNORE_CASE),
            Regex("^google\\s+(?:search\\s+)?(.+)$", RegexOption.IGNORE_CASE),
            Regex("^search\\s+(?:for\\s+)?(.+)$", RegexOption.IGNORE_CASE),
            Regex("^(?:गूगल|google)\\s+(?:पर|par)\\s+(.+?)\\s+(?:सर्च|search)\\s*(?:करो|karo)?$", RegexOption.IGNORE_CASE),
            Regex("^(.+?)\\s+(?:गूगल|google)\\s+(?:पर|par)\\s+(?:सर्च|search)\\s*(?:करो|karo)?$", RegexOption.IGNORE_CASE)
        )
        for (regex in googlePatterns) {
            regex.matchEntire(original)?.let { match ->
                val query = match.groupValues[1].trim()
                if (query.isNotBlank() && !lower.startsWith("search contact")) {
                    return CommandIntent.WebSearch(query = query, engine = WebSearchEngine.GOOGLE)
                }
            }
        }

        return null
    }

    private fun parseOpenUrlIntent(original: String, lower: String): CommandIntent.OpenUrl? {
        val isOpenCommand = lower.startsWith("open ") ||
            lower.startsWith("go to ") ||
            lower.startsWith("visit ") ||
            lower.contains("website") ||
            lower.startsWith("http://") ||
            lower.startsWith("https://")

        if (!isOpenCommand) return null

        val match = urlRegex.find(original) ?: return null
        val rawUrl = match.value.trim().trimEnd('.', ',', '!', '?')
        val validatedUrl = InputSanitizer.validateExternalWebUrl(rawUrl) ?: return null
        return CommandIntent.OpenUrl(validatedUrl)
    }

    private fun parseOpenAppIntent(original: String, lower: String): CommandIntent? {
        val prefixes = listOf("open ", "launch ", "start ", "run ")
        val hindiSuffixes = listOf(" खोलो", " चलाओ", " ऑन करो", " kholo", " chalao", " open karo")

        var appQuery: String? = null
        for (prefix in prefixes) {
            if (lower.startsWith(prefix)) {
                appQuery = original.substring(prefix.length).trim()
                break
            }
        }
        if (appQuery == null) {
            for (suffix in hindiSuffixes) {
                if (lower.endsWith(suffix)) {
                    appQuery = original.substring(0, original.length - suffix.length).trim()
                    break
                }
            }
        }
        if (appQuery == null) return null

        val cleaned = appQuery
            .removePrefix("the ")
            .removeSuffix(" app")
            .trim()
        if (cleaned.isBlank()) return null

        val target = SystemAppTarget.fromQuery(cleaned)
        return when (target) {
            SystemAppTarget.CAMERA -> CommandIntent.OpenCamera
            SystemAppTarget.SETTINGS -> CommandIntent.OpenSettings
            SystemAppTarget.FILES -> CommandIntent.OpenFiles
            else -> CommandIntent.OpenApp(appName = cleaned, target = target)
        }
    }
}
