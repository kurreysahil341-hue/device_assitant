package com.example.voiceassistant.utils

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import java.net.URI
import java.net.URISyntaxException

object InputSanitizer {

    private const val MAX_COMMAND_LENGTH = 500
    private const val MAX_QUERY_LENGTH = 250
    private const val MAX_URL_LENGTH = 2048

    private val zeroWidthRegex = Regex("[\\u200B-\\u200D\\uFEFF]")
    private val controlCharsRegex = Regex("[\\u0000-\\u001F\\u007F]")
    private val multiSpaceRegex = Regex("\\s+")
    private val hostRegex = Regex("^[a-zA-Z0-9.-]+\\.[a-zA-Z]{2,}$")
    private val ipv4Regex = Regex("^\\d{1,3}(\\.\\d{1,3}){3}$")

    private fun isDisallowedHost(host: String): Boolean {
        val lower = host.lowercase().trimEnd('.')
        if (lower.isEmpty()) return true
        if (
            lower == "localhost" ||
            lower.endsWith(".localhost") ||
            lower.endsWith(".local") ||
            lower.endsWith(".internal") ||
            lower.endsWith(".home.arpa") ||
            lower.contains(':')
        ) {
            return true
        }
        return ipv4Regex.matches(lower)
    }

    private val dangerousIntentFlags =
        Intent.FLAG_GRANT_READ_URI_PERMISSION or
            Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
            Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or
            Intent.FLAG_GRANT_PREFIX_URI_PERMISSION

    /**
     * Strips control characters/null bytes, collapses whitespace, and bounds length.
     */
    fun sanitizeCommandText(raw: String): String {
        return raw
            .replace(controlCharsRegex, " ")
            .replace(multiSpaceRegex, " ")
            .trim()
            .take(MAX_COMMAND_LENGTH)
    }

    fun sanitizeQueryParam(raw: String): String {
        return raw
            .replace(controlCharsRegex, " ")
            .replace(multiSpaceRegex, " ")
            .trim()
            .take(MAX_QUERY_LENGTH)
    }

    /**
     * Normalizes pasted backend URLs (e.g., Render links missing https:// or with stray whitespace)
     * before strict HTTPS validation.
     */
    fun normalizeBackendUrlInput(rawUrl: String): String {
        val cleaned = rawUrl
            .replace(zeroWidthRegex, "")
            .replace(controlCharsRegex, "")
            .replace(multiSpaceRegex, "")
        if (cleaned.isEmpty()) return ""
        return when {
            cleaned.startsWith("https://", ignoreCase = true) ||
                cleaned.startsWith("http://", ignoreCase = true) -> cleaned
            !cleaned.contains("://") && !cleaned.contains(":") -> "https://$cleaned"
            else -> cleaned
        }
    }

    /**
     * Validates strict HTTPS-only URLs (used for AI backend communication).
     * Rejects cleartext http://, embedded userInfo credentials, control chars, or invalid hosts.
     */
    fun validateHttpsUrl(rawUrl: String): String? {
        val cleaned = rawUrl
            .replace(zeroWidthRegex, "")
            .replace(controlCharsRegex, "")
            .trim()
        if (cleaned.isEmpty() || cleaned.length > MAX_URL_LENGTH || cleaned.any { it.isWhitespace() }) {
            return null
        }

        return try {
            val uri = URI(cleaned)
            val scheme = uri.scheme?.lowercase() ?: return null
            if (scheme != "https") return null
            if (!uri.userInfo.isNullOrEmpty()) return null
            val host = uri.host ?: return null
            if (!hostRegex.matches(host)) return null
            if (isDisallowedHost(host)) return null
            uri.toASCIIString()
        } catch (_: URISyntaxException) {
            null
        }
    }

    /**
     * Validates external web URLs for browser launch, upgrading cleartext http:// to https://
     * and rejecting dangerous schemes (javascript:, file:, content:, intent:, data:).
     */
    fun validateExternalWebUrl(rawUrl: String): String? {
        val cleaned = rawUrl.replace(controlCharsRegex, "").trim()
        if (cleaned.isEmpty() || cleaned.length > MAX_URL_LENGTH || cleaned.any { it.isWhitespace() }) {
            return null
        }

        val withScheme = when {
            cleaned.startsWith("https://", ignoreCase = true) -> cleaned
            cleaned.startsWith("http://", ignoreCase = true) ->
                "https://" + cleaned.substring("http://".length)
            cleaned.contains("://") -> return null
            cleaned.contains(":") -> return null
            else -> "https://$cleaned"
        }

        return validateHttpsUrl(withScheme)
    }

    /**
     * Sanitizes and validates an Intent before launching via startActivity().
     * Strips dangerous URI grant flags and ensures safe targets for CALL/DIAL/VIEW.
     */
    fun sanitizeAndValidateIntent(
        context: Context,
        intent: Intent,
        packageManager: PackageManager
    ): Boolean {
        // Strip URI grant flags to prevent unintended permission escalation
        intent.flags = intent.flags and dangerousIntentFlags.inv()

        val action = intent.action ?: return false
        val data = intent.data

        when (action) {
            Intent.ACTION_CALL, Intent.ACTION_DIAL -> {
                if (data == null || data.scheme?.lowercase() != "tel") return false
                val numberPart = data.schemeSpecificPart.orEmpty()
                if (!PhoneNumberValidator.isValid(numberPart)) return false
            }

            Intent.ACTION_VIEW -> {
                val scheme = data?.scheme?.lowercase() ?: return false
                if (scheme != "https" && scheme != "geo" && scheme != "google.navigation") return false
                if (scheme == "https" && validateHttpsUrl(data.toString()) == null) return false
                if (scheme == "google.navigation") {
                    val ssp = data.schemeSpecificPart.orEmpty()
                    if (!ssp.startsWith("q=") || ssp.length > 500 || ssp.any { it.isISOControl() }) {
                        return false
                    }
                }
            }
        }

        val resolvedInfo = try {
            @Suppress("DEPRECATION")
            packageManager.resolveActivity(intent, 0)
                ?: packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
        } catch (_: Exception) {
            null
        }

        val resolved = resolvedInfo?.activityInfo?.let {
            ComponentName(it.packageName, it.name)
        } ?: try {
            intent.resolveActivity(packageManager)
        } catch (_: Exception) {
            null
        } ?: return false

        // Prevent implicit/untrusted intents from bouncing back to an unexported or internal component
        if (intent.component == null && resolved.packageName == context.packageName) {
            return false
        }

        val info = try {
            @Suppress("DEPRECATION")
            packageManager.getActivityInfo(resolved, 0)
        } catch (_: Exception) {
            resolvedInfo?.activityInfo
        } ?: return false

        return info.exported
    }
}
