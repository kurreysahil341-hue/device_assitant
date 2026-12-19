package com.example.voiceassistant.domain.intent

import com.example.voiceassistant.domain.model.AssistantLanguage
import com.example.voiceassistant.domain.model.CommandIntent
import com.example.voiceassistant.domain.model.ContactMatch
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

        // 1b. Offline local time / date check
        if (isTimeDateQuery(lower)) {
            return CommandIntent.GetTimeDate
        }

        // 2. Incoming call pickup / reject voice commands
        parseAnswerCallIntent(lower)?.let { return it }
        parseRejectCallIntent(lower)?.let { return it }

        // 3. Calling commands (English + Hindi + Hinglish)
        parseCallIntent(text, lower)?.let { return it }

        // 4. Direct URL / website opening
        parseOpenUrlIntent(text, lower)?.let { return it }

        // 5. Camera / Settings / Files shortcuts & general app launch (before generic web search)
        parseOpenAppIntent(text, lower)?.let { return it }

        // 6. Web search intents (Google, YouTube, Maps)
        if (isCreatorQuery(lower)) {
            return CommandIntent.GetCreatorInfo
        }

        parseNavigationIntent(text, lower)?.let { return it }

        parseWebSearchIntent(text, lower)?.let { return it }

        // 7. General question or conversational query -> Online AI
        return CommandIntent.AskAI(text)
    }

    private fun parseAnswerCallIntent(lower: String): CommandIntent.AnswerCall? {
        val clean = lower.trimEnd('.', ',', '!', '?', '।').trim()
        val triggers = setOf(
            "pickup", "pick up", "pick up call", "pick up the call",
            "answer", "answer call", "answer the call",
            "receive", "receive call", "take call", "accept", "accept call",
            "uthao", "call uthao", "phone uthao", "receive karo", "call receive karo",
            "उठाओ", "कॉल उठाओ", "फ़ोन उठाओ", "फोन उठाओ", "रिसीव करो", "कॉल रिसीव करो",
            "कॉल उठा लो", "फ़ोन उठा लो", "फोन उठा लो"
        )
        return if (clean in triggers) CommandIntent.AnswerCall else null
    }

    private fun parseRejectCallIntent(lower: String): CommandIntent.RejectCall? {
        val clean = lower.trimEnd('.', ',', '!', '?', '।').trim()
        val triggers = setOf(
            "reject", "reject call", "decline", "decline call",
            "cut call", "cut the call", "hang up", "hangup",
            "kaat do", "call kaat do", "phone kaat do",
            "काटो", "कॉल काटो", "कॉल काट दो", "फोन काट दो", "फ़ोन काट दो"
        )
        return if (clean in triggers) CommandIntent.RejectCall else null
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

    private fun isTimeDateQuery(lower: String): Boolean {
        val clean = lower.trimEnd('.', ',', '!', '?', '।').trim()
        val exactTriggers = setOf(
            "time", "date", "time and date", "date and time",
            "समय", "तारीख", "टाइम", "समय और तारीख"
        )
        if (clean in exactTriggers) return true

        val phraseTriggers = listOf(
            "what time", "what is the time", "what's the time", "current time",
            "tell me the time", "tell me time", "time please",
            "today date", "today's date", "todays date", "what is the date",
            "what's the date", "what is today's date", "current date",
            "time kya", "kya time", "kitne baje", "kitna baja", "samay kya",
            "aaj ki tarikh", "aaj kya tarikh", "aaj kaun si tarikh", "tarikh kya", "aaj ka din",
            "समय क्या", "कितने बजे", "कितना बजा", "टाइम क्या", "क्या टाइम",
            "आज की तारीख", "आज क्या तारीख", "तारीख क्या"
        )
        return phraseTriggers.any { clean.contains(it) }
    }

    private fun stripPolitePrefix(text: String): String {
        val polite = listOf("please ", "plz ", "kindly ", "zara ", "जरा ", "कृपया ")
        var current = text.trim()
        for (p in polite) {
            if (current.lowercase().startsWith(p)) {
                current = current.substring(p.length).trim()
                break
            }
        }
        return current
    }

    private fun parseCallIntent(original: String, lower: String): CommandIntent.CallContact? {
        val candidate = stripPolitePrefix(original)
        val candidateLower = candidate.lowercase()

        val englishPrefixes = listOf(
            "make a call to ", "call lagao ", "phone lagao ", "call karo ", "phone karo ",
            "call ", "dial ", "phone ", "ring "
        )
        val hindiSuffixes = listOf(
            " को कॉल कर दो",
            " को कॉल लगा दो",
            " को कॉल करो",
            " को कॉल लगाओ",
            " को कॉल कर",
            " को कॉल",
            " को फोन कर दो",
            " को फोन लगा दो",
            " को फोन करो",
            " को फोन लगाओ",
            " को फोन कर",
            " को फोन",
            " पर कॉल कर दो",
            " पर कॉल करो",
            " ko call kar do",
            " ko call laga do",
            " ko call karo",
            " ko call lagao",
            " ko call kar",
            " ko call",
            " ko phone kar do",
            " ko phone karo",
            " ko phone lagao",
            " ko phone kar",
            " ko phone",
            " par call karo"
        )
        val hindiPrefixes = listOf(
            "कॉल लगाओ ", "फोन लगाओ ", "फ़ोन लगाओ ", "कॉल करो ", "फोन करो ",
            "कॉल ", "फ़ोन ", "फोन ", "डायल "
        )

        var target: String? = null

        for (prefix in englishPrefixes) {
            if (candidateLower.startsWith(prefix)) {
                target = candidate.substring(prefix.length).trim()
                break
            }
        }

        if (target == null) {
            for (prefix in hindiPrefixes) {
                if (candidateLower.startsWith(prefix)) {
                    target = candidate.substring(prefix.length).trim()
                    break
                }
            }
        }

        if (target == null) {
            for (suffix in hindiSuffixes) {
                if (candidateLower.endsWith(suffix)) {
                    target = candidate.substring(0, candidate.length - suffix.length).trim()
                    break
                }
            }
        }

        if (target == null && (lower == "call" || lower == "dial")) {
            return CommandIntent.CallContact(contactQuery = "", directNumber = null)
        }

        if (target == null) return null

        var cleanedTarget = target
            .removePrefix("to ")
            .removeSuffix(" please")
            .trim()
        if (cleanedTarget.lowercase().endsWith(" ko")) {
            cleanedTarget = cleanedTarget.dropLast(3).trim()
        } else if (cleanedTarget.endsWith(" को")) {
            cleanedTarget = cleanedTarget.dropLast(3).trim()
        }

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
            Regex("^search\\s+(.+?)\\s+on\\s+(?:google\\s+)?maps$", RegexOption.IGNORE_CASE)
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

    private fun isCreatorQuery(lower: String): Boolean {
        val triggers = listOf(
            "who made you", "who created you", "who built you", "who is your creator",
            "app nirmata", "app maker", "developer name", "kisne banaya", "nirmata kaun",
            "किसने बनाया", "ऐप निर्माता", "निर्माता कौन"
        )
        return triggers.any { lower.contains(it) }
    }

    private fun cleanNavigationPlaceQuery(raw: String): String {
        return raw
            .replace(Regex("^(?:to|for|mein|me|par|pe|on|in)\\s+", RegexOption.IGNORE_CASE), "")
            .replace(Regex("^(?:google\\s+maps?\\s+(?:mein|me|par|pe|on|in)\\s+)", RegexOption.IGNORE_CASE), "")
            .replace(Regex("^(?:maps?\\s+(?:mein|me|par|pe|on|in)\\s+)", RegexOption.IGNORE_CASE), "")
            .replace(Regex("^(?:गूगल\\s*मैप्स?\\s*(?:में|पर)\\s*)"), "")
            .replace(Regex("^(?:मैप्स?\\s*(?:में|पर)\\s*)"), "")
            .replace(
                Regex(
                    "\\s+(?:ka|ki|ke|ko|me|mein|par|pe|se|ka\\s+rasta|ka\\s+navigation|navigation|route|directions?|on\\s+google\\s+maps?|in\\s+google\\s+maps?|on\\s+maps?|please)$",
                    RegexOption.IGNORE_CASE
                ),
                ""
            )
            .replace(Regex("\\s+(?:का|की|के|को|में|पर|नेविगेशन|रास्ता)$"), "")
            .trimEnd('.', ',', '!', '?', '।')
            .trim()
    }

    private fun parseNavigationIntent(original: String, lower: String): CommandIntent.NavigatePlace? {
        val candidate = stripPolitePrefix(original)
        if (urlRegex.containsMatchIn(candidate)) return null

        val plainMapsOnly = Regex(
            "^(?:open|launch|start|chalu\\s+karo|kholo|खोलो)\\s+(?:the\\s+)?(?:google\\s+)?(?:maps?|मैप्स|गूगल\\s*मैप्स)(?:\\s+(?:app|ऐप))?$",
            RegexOption.IGNORE_CASE
        )
        if (plainMapsOnly.matches(lower)) return null

        val patterns = listOf(
            Regex("^(?:start\\s+|open\\s+|turn\\s+on\\s+)?navigation\\s+(?:to|for)\\s+(.+)$", RegexOption.IGNORE_CASE),
            Regex("^navigate\\s+(?:me\\s+)?(?:to\\s+)?(.+)$", RegexOption.IGNORE_CASE),
            Regex("^(?:get\\s+|show\\s+|give\\s+)?directions?\\s+(?:to|for)\\s+(.+)$", RegexOption.IGNORE_CASE),
            Regex("^(?:show\\s+|find\\s+)?route\\s+(?:to|for)\\s+(.+)$", RegexOption.IGNORE_CASE),
            Regex("^(?:take|guide|drive)\\s+me\\s+(?:to\\s+)?(.+)$", RegexOption.IGNORE_CASE),
            Regex("^go\\s+to\\s+(.+?)\\s+(?:on|in)\\s+(?:google\\s+)?maps?$", RegexOption.IGNORE_CASE),
            Regex("^(?:google\\s+)?maps?\\s+(?:mein|me|par|pe)\\s+(.+?)\\s+(?:ka\\s+)?(?:navigation|rasta|route)\\s*(?:chalu|on|start|lagao|laga\\s*do|batao|dikhao)?\\s*(?:karo|kar\\s*do)?$", RegexOption.IGNORE_CASE),
            Regex("^(?:गूगल\\s*)?(?:मैप्स?|नक्शे?)\\s*(?:में|पर)\\s+(.+?)\\s+(?:का\\s+)?(?:नेविगेशन|रास्ता|रूट)\\s*(?:चालू|ऑन|लगा|बता|दिखा)?\\s*(?:करो|कर\\s*दो|दो|ओ)?$"),
            Regex("^(?:google\\s+)?maps?\\s+(?:mein|me|par|pe)\\s+(.+?)\\s+(?:le\\s+chalo|navigate\\s+karo|lagao|laga\\s*do)$", RegexOption.IGNORE_CASE),
            Regex("^(?:गूगल\\s*)?(?:मैप्स?|नक्शे?)\\s*(?:में|पर)\\s+(.+?)\\s+(?:ले\\s*चलो|नेविगेट\\s*करो|लगाओ|लगा\\s*दो)$"),
            Regex("^(.+?)\\s+(?:ka|ki)\\s+(?:navigation|route|rasta)\\s+(?:chalu|on|start|batao|dikhao|lagao|laga\\s*do)(?:\\s+karo|\\s+kar\\s*do)?$", RegexOption.IGNORE_CASE),
            Regex("^(.+?)\\s+(?:navigation|navigate)\\s+(?:chalu|on|start|karo|kar\\s*do|lagao|laga\\s*do)$", RegexOption.IGNORE_CASE),
            Regex("^(.+?)\\s+(?:का|की)\\s+(?:नेविगेशन|रास्ता|रूट)\\s+(?:चालू|ऑन|बताओ|दिखाओ|लगाओ|लगा\\s*दो)(?:\\s+करो|\\s+कर\\s*दो)?$"),
            Regex("^(.+?)\\s+(?:नेविगेट|नेविगेशन)\\s+(?:करो|कर\\s*दो|चालू\\s*करो|ऑन\\s*करो)$"),
            Regex("^(.+?)\\s+(?:le\\s+chalo|jaana\\s+hai|jana\\s+hai|jane\\s+ka\\s+rasta(?:\\s+batao|\\s+dikhao)?)$", RegexOption.IGNORE_CASE),
            Regex("^(.+?)\\s+(?:ले\\s*चलो|जाना\\s*है|जाने\\s*का\\s*रास्ता(?:\\s*बताओ|\\s*दिखाओ)?)$")
        )

        for (regex in patterns) {
            regex.matchEntire(candidate)?.let { match ->
                val cleaned = cleanNavigationPlaceQuery(match.groupValues[1])
                if (cleaned.isNotBlank() && !Regex("^(?:google\\s+)?maps?$", RegexOption.IGNORE_CASE).matches(cleaned)) {
                    return CommandIntent.NavigatePlace(cleaned)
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
        val candidate = stripPolitePrefix(original)
        val candidateLower = candidate.lowercase()

        val prefixes = listOf(
            "open ", "launch ", "start ", "run ",
            "chalu karo ", "kholo ", "khol do ", "खोलो ", "चालू करो "
        )
        val hindiSuffixes = listOf(
            " को खोल दो", " को खोलो", " खोल दो", " खोलो", " खोले",
            " चालू कर दो", " चालू करो", " चालू कर", " चला दो", " चलाओ",
            " ऑन कर दो", " ऑन करो", " ओपन करो",
            " ko khol do", " ko kholo", " khol do", " kholo", " khol",
            " chalu kar do", " chalu karo", " chalu kar",
            " chala do", " chalao", " open kar do", " open karo",
            " on kar do", " on karo"
        )

        var appQuery: String? = null
        for (prefix in prefixes) {
            if (candidateLower.startsWith(prefix)) {
                appQuery = candidate.substring(prefix.length).trim()
                break
            }
        }
        if (appQuery == null) {
            for (suffix in hindiSuffixes) {
                if (candidateLower.endsWith(suffix)) {
                    appQuery = candidate.substring(0, candidate.length - suffix.length).trim()
                    break
                }
            }
        }
        if (appQuery == null) return null

        var cleaned = appQuery
            .removePrefix("the ")
            .removeSuffix(" app")
            .removeSuffix(" ऐप")
            .trim()
        if (cleaned.lowercase().endsWith(" ko")) {
            cleaned = cleaned.dropLast(3).trim()
        } else if (cleaned.endsWith(" को")) {
            cleaned = cleaned.dropLast(3).trim()
        }
        if (cleaned.isBlank()) return null

        val target = SystemAppTarget.fromQuery(cleaned)
        return when (target) {
            SystemAppTarget.CAMERA -> CommandIntent.OpenCamera
            SystemAppTarget.SETTINGS -> CommandIntent.OpenSettings
            SystemAppTarget.FILES -> CommandIntent.OpenFiles
            else -> CommandIntent.OpenApp(appName = cleaned, target = target)
        }
    }

    companion object {
        fun parseVoiceConfirmation(rawText: String): Boolean? {
            val clean = InputSanitizer.sanitizeCommandText(rawText).lowercase()
            if (clean.isBlank()) return null

            val noWords = listOf(
                "no", "nope", "nah", "cancel", "stop", "dont", "don't",
                "never mind", "nahi", "na", "mat", "mat kar", "mat karo", "rehne de",
                "ना", "नहीं", "रद्द", "रद्द करो", "मत कर", "मत करो", "रहने दे"
            )
            if (noWords.any { clean == it || clean.contains(it) }) return false

            val yesWords = listOf(
                "yes", "yeah", "yep", "ok", "okay", "sure", "confirm",
                "call", "call now", "do it", "go ahead",
                "haan", "ha", "han", "ji", "karo", "call karo",
                "हाँ", "हां", "जी", "ठीक है", "कॉल करो", "कर दो"
            )
            if (yesWords.any { clean == it || clean.contains(it) }) return true

            return null
        }

        fun parseContactSelectionChoice(
            rawText: String,
            matches: List<ContactMatch>
        ): ContactMatch? {
            val clean = InputSanitizer.sanitizeCommandText(rawText)
                .lowercase()
                .trimEnd('.', ',', '!', '?', '।')
                .trim()
            if (clean.isBlank() || matches.isEmpty()) return null

            val words = clean.split(Regex("\\s+")).filter { it.isNotEmpty() }
            val ordinalMatchers = listOf(
                0 to listOf("1", "one", "first", "1st", "पहला", "एक", "pehla"),
                1 to listOf("2", "two", "second", "2nd", "दूसरा", "दो", "doosra", "dusra"),
                2 to listOf("3", "three", "third", "3rd", "तीसरा", "तीन", "teesra"),
                3 to listOf("4", "four", "fourth", "4th", "चौथा", "चार", "chautha")
            )
            for ((index, tokens) in ordinalMatchers) {
                if (index < matches.size && tokens.any { clean == it || it in words }) {
                    return matches[index]
                }
            }

            // 1. Exact full displayName match inside spoken text
            matches.firstOrNull { clean.contains(it.displayName.trim().lowercase()) }?.let { return it }

            // 2. Unique surname or distinguishing word match (e.g. "Sharma" vs "Verma")
            val wordHits = matches.filter { match ->
                val nameTokens = match.displayName.lowercase().split(Regex("\\s+")).filter { it.length >= 2 }
                nameTokens.any { it in words }
            }
            if (wordHits.size == 1) return wordHits.first()
            if (wordHits.size > 1) {
                val scored = wordHits.map { match ->
                    val nameTokens = match.displayName.lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
                    match to nameTokens.count { it in words }
                }.sortedByDescending { it.second }
                if (scored[0].second > scored[1].second) return scored[0].first
            }

            // 3. Unique fuzzy / similar-spelling match (e.g. "Shrma" -> "Rahul Sharma")
            val fuzzyScored = matches.mapNotNull { match ->
                val nameNorm = match.displayName.trim().lowercase()
                val nameTokens = nameNorm.split(Regex("\\s+")).filter { it.length >= 3 }
                var best = Int.MAX_VALUE
                for (w in words) {
                    if (w.length < 3) continue
                    val maxD = if (w.length >= 6) 2 else 1
                    for (nt in nameTokens) {
                        val d = levenshteinDistance(w, nt)
                        if (d <= maxD && d < best) best = d
                    }
                }
                val fullD = levenshteinDistance(clean, nameNorm)
                val fullMax = if (nameNorm.length >= 6) 2 else 1
                if (fullD <= fullMax && fullD < best) best = fullD
                if (best != Int.MAX_VALUE) match to best else null
            }.sortedBy { it.second }

            if (fuzzyScored.size == 1) return fuzzyScored.first().first
            if (fuzzyScored.size > 1 && fuzzyScored[0].second < fuzzyScored[1].second) {
                return fuzzyScored[0].first
            }

            return null
        }

        fun levenshteinDistance(a: String, b: String): Int {
            val m = a.length
            val n = b.length
            if (m == 0) return n
            if (n == 0) return m
            val prev = IntArray(n + 1) { it }
            val curr = IntArray(n + 1)
            for (i in 1..m) {
                curr[0] = i
                val ca = a[i - 1]
                for (j in 1..n) {
                    val cost = if (ca == b[j - 1]) 0 else 1
                    curr[j] = minOf(curr[j - 1] + 1, prev[j] + 1, prev[j - 1] + cost)
                }
                System.arraycopy(curr, 0, prev, 0, n + 1)
            }
            return prev[n]
        }

        fun isNainaOffCommand(rawText: String): Boolean {
            val sanitized = InputSanitizer.sanitizeCommandText(rawText)
            val wakeMatch = WakeWordDetector.detect(sanitized)
            val effective = (if (wakeMatch.matched) wakeMatch.trailingCommand else sanitized)
                .lowercase()
                .trimEnd('.', ',', '!', '?', '।')
                .trim()
            if (effective.isBlank()) return false
            val offTriggers = setOf(
                "off", "turn off", "go off", "go to sleep", "sleep", "sleep mode",
                "deactivate", "pause", "mute", "standby", "stand by", "shut down", "stop listening",
                "band ho ja", "band ho jao", "band ho", "band kar", "band karo", "band kar do",
                "off ho ja", "off ho jao", "off karo", "so ja", "so jao", "chup ho ja", "chup raho",
                "बंद हो जा", "बंद हो जाओ", "बंद हो", "बंद करो", "बंद कर दो",
                "ऑफ हो जा", "ऑफ हो जाओ", "सो जा", "सो जाओ", "चुप हो जा"
            )
            return effective in offTriggers
        }

        fun isNainaOnCommand(rawText: String): Boolean {
            val sanitized = InputSanitizer.sanitizeCommandText(rawText)
            val wakeMatch = WakeWordDetector.detect(sanitized)
            val effective = (if (wakeMatch.matched) wakeMatch.trailingCommand else sanitized)
                .lowercase()
                .trimEnd('.', ',', '!', '?', '।')
                .trim()
            if (effective.isBlank()) return false
            val onTriggers = setOf(
                "on", "turn on", "on ho", "on ho ja", "on ho jao", "on karo",
                "chalu ho", "chalu ho ja", "chalu ho jao", "chalu karo",
                "shuru ho ja", "shuru karo", "activate", "activate ho ja", "wake up",
                "uth ja", "utho", "jago", "jag jao", "start", "resume", "unmute", "wapas aao",
                "ऑन हो जा", "ऑन हो जाओ", "ऑन हो", "ऑन करो",
                "चालू हो जा", "चालू हो जाओ", "चालू करो", "शुरू हो जा", "शुरू करो",
                "उठ जा", "जागो", "एक्टिवेट हो जा", "एक्टिवेट"
            )
            return effective in onTriggers
        }

        fun parseInterruptCommand(rawText: String): Pair<Boolean, String> {
            val sanitized = InputSanitizer.sanitizeCommandText(rawText)
            val wakeMatch = WakeWordDetector.detect(sanitized)
            val effective = (
                if (wakeMatch.matched && wakeMatch.trailingCommand.isNotBlank()) {
                    wakeMatch.trailingCommand
                } else {
                    sanitized
                }
            ).trim('.', ',', '!', '?', '।', ' ')
            if (effective.isBlank()) return false to ""

            val interruptPrefixes = listOf(
                "nahi nahi", "nahi-nahi", "no no", "nope nope", "are nahi", "ruko nahi",
                "nahi", "mat karo", "ruko", "cancel", "chhodo", "rehne do", "wait",
                "नहीं नहीं", "नहीं-नहीं", "अरे नहीं", "रुको नहीं",
                "नहीं", "मत करो", "रुको", "छोड़ो", "रहने दो"
            )
            val lower = effective.lowercase()
            for (prefix in interruptPrefixes) {
                if (lower == prefix) {
                    return true to ""
                }
                if (lower.startsWith("$prefix ")) {
                    val rest = effective.substring(prefix.length).trimStart(',', '.', ' ')
                    return true to rest
                }
            }
            return false to ""
        }

        fun parseIncomingCallDecision(rawText: String): Boolean? {
            val clean = InputSanitizer.sanitizeCommandText(rawText)
                .lowercase()
                .trimEnd('.', ',', '!', '?', '।')
                .trim()
            if (clean.isBlank()) return null

            val rejectWords = setOf(
                "reject", "reject call", "decline", "decline call",
                "cut", "cut call", "hang up", "hangup",
                "kaat do", "call kaat do", "phone kaat do",
                "काटो", "कॉल काटो", "कॉल काट दो", "फोन काट दो"
            )
            if (clean in rejectWords) return false

            val answerWords = setOf(
                "pickup", "pick up", "pick up call", "pick up the call",
                "answer", "answer call", "answer the call",
                "receive", "receive call", "take call", "accept", "accept call",
                "uthao", "call uthao", "phone uthao", "receive karo", "call receive karo",
                "उठाओ", "कॉल उठाओ", "फ़ोन उठाओ", "फोन उठाओ", "रिसीव करो", "कॉल रिसीव करो",
                "कॉल उठा लो", "फोन उठा लो"
            )
            if (clean in answerWords) return true

            return parseVoiceConfirmation(clean)
        }

        fun isStopSessionCommand(rawText: String): Boolean {
            val clean = InputSanitizer.sanitizeCommandText(rawText)
                .lowercase()
                .trimEnd('.', ',', '!', '?', '।')
                .trim()
            if (clean.isBlank()) return false
            val stopTriggers = setOf(
                "stop", "exit", "quit", "bye", "goodbye",
                "done", "that is all", "that's all", "thank you", "thanks",
                "bas", "shukriya", "dhanyawad",
                "बस", "धन्यवाद", "शुक्रिया"
            )
            return clean in stopTriggers
        }
    }
}
