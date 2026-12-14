package com.example.voiceassistant.data.repository

import android.Manifest
import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.core.content.ContextCompat
import com.example.voiceassistant.domain.model.AssistantLanguage
import com.example.voiceassistant.domain.model.CommandExecutionResult
import com.example.voiceassistant.domain.model.CommandIntent
import com.example.voiceassistant.domain.model.NetworkState
import com.example.voiceassistant.domain.model.SystemAppTarget
import com.example.voiceassistant.domain.model.WebSearchEngine
import com.example.voiceassistant.domain.repository.OfflineCommandRepository
import com.example.voiceassistant.utils.BilingualTextProvider
import com.example.voiceassistant.utils.BilingualTextProvider.pick
import com.example.voiceassistant.utils.InputSanitizer
import com.example.voiceassistant.utils.PhoneNumberValidator
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class OfflineCommandRepositoryImpl @Inject constructor(
    @ApplicationContext private val context: Context,
    private val systemAppResolver: SystemAppResolver
) : OfflineCommandRepository {

    override fun launchSystemApp(
        target: SystemAppTarget?,
        appName: String,
        language: AssistantLanguage
    ): CommandExecutionResult {
        val label = target?.displayName ?: appName
        val intent = systemAppResolver.resolveAppLaunchIntent(target, appName)
            ?: return CommandExecutionResult.Failure(
                message = pick(
                    language,
                    "$label is not installed or cannot be opened on this device.",
                    "$label इस डिवाइस पर इंस्टॉल नहीं है या खोला नहीं जा सकता।"
                ),
                isOffline = true
            )

        return CommandExecutionResult.SpokenResponse(
            message = pick(language, "Opening $label.", "$label खोल रहा हूँ।"),
            isOffline = true,
            launchIntent = intent
        )
    }

    override fun openCamera(language: AssistantLanguage): CommandExecutionResult {
        val intent = systemAppResolver.resolveCameraIntent()
            ?: return CommandExecutionResult.Failure(
                message = pick(
                    language,
                    "Camera app is not available on this device.",
                    "इस डिवाइस पर कैमरा ऐप उपलब्ध नहीं है।"
                ),
                isOffline = true
            )

        return CommandExecutionResult.SpokenResponse(
            message = pick(language, "Opening camera.", "कैमरा खोल रहा हूँ।"),
            isOffline = true,
            launchIntent = intent
        )
    }

    override fun openSettings(language: AssistantLanguage): CommandExecutionResult {
        val intent = systemAppResolver.resolveSettingsIntent()
            ?: return CommandExecutionResult.Failure(
                message = pick(
                    language,
                    "Unable to open device settings.",
                    "डिवाइस की सेटिंग्स खोलने में असमर्थ।"
                ),
                isOffline = true
            )

        return CommandExecutionResult.SpokenResponse(
            message = pick(language, "Opening settings.", "सेटिंग्स खोल रहा हूँ।"),
            isOffline = true,
            launchIntent = intent
        )
    }

    override fun openFiles(language: AssistantLanguage): CommandExecutionResult {
        val intent = systemAppResolver.resolveFilesIntent()
            ?: return CommandExecutionResult.Failure(
                message = pick(
                    language,
                    "No file manager app found on this device.",
                    "इस डिवाइस पर कोई फाइल मैनेजर ऐप नहीं मिला।"
                ),
                isOffline = true
            )

        return CommandExecutionResult.SpokenResponse(
            message = pick(language, "Opening files.", "फाइल्स खोल रहा हूँ।"),
            isOffline = true,
            launchIntent = intent
        )
    }

    override fun checkNetworkStatus(
        networkState: NetworkState,
        language: AssistantLanguage
    ): CommandExecutionResult {
        val message = BilingualTextProvider.networkStatusMessage(language, networkState)
        return CommandExecutionResult.SpokenResponse(
            message = message,
            isOffline = true
        )
    }

    override fun buildCallIntent(
        phoneNumber: String,
        useDirectCall: Boolean
    ): Intent {
        val normalized = PhoneNumberValidator.normalize(phoneNumber)
        require(PhoneNumberValidator.isValid(normalized)) {
            "Invalid phone number"
        }
        val action = if (useDirectCall && hasCallPhonePermission()) {
            Intent.ACTION_CALL
        } else {
            Intent.ACTION_DIAL
        }
        return Intent(action, Uri.parse("tel:${Uri.encode(normalized)}")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    override fun hasCallPhonePermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CALL_PHONE
        ) == PackageManager.PERMISSION_GRANTED
    }

    override fun executeWebIntent(
        intent: CommandIntent,
        language: AssistantLanguage
    ): CommandExecutionResult {
        return when (intent) {
            is CommandIntent.WebSearch -> {
                val androidIntent = buildWebSearchIntent(intent)
                if (!systemAppResolver.isResolvable(androidIntent)) {
                    CommandExecutionResult.Failure(
                        message = pick(
                            language,
                            "No browser or search app is available to handle this request.",
                            "इस सर्च को खोलने के लिए कोई ब्राउज़र या सर्च ऐप उपलब्ध नहीं है।"
                        ),
                        isOffline = false
                    )
                } else {
                    val responseText = when (intent.engine) {
                        WebSearchEngine.GOOGLE -> pick(
                            language,
                            "Searching Google for ${intent.query}.",
                            "गूगल पर ${intent.query} खोज रहा हूँ।"
                        )
                        WebSearchEngine.YOUTUBE -> pick(
                            language,
                            "Searching YouTube for ${intent.query}.",
                            "यूट्यूब पर ${intent.query} खोज रहा हूँ।"
                        )
                        WebSearchEngine.MAPS -> pick(
                            language,
                            "Searching Google Maps for ${intent.query}.",
                            "गूगल मैप्स पर ${intent.query} खोज रहा हूँ।"
                        )
                    }
                    CommandExecutionResult.SpokenResponse(
                        message = responseText,
                        isOffline = false,
                        launchIntent = androidIntent
                    )
                }
            }

            is CommandIntent.OpenUrl -> {
                val safeUrl = InputSanitizer.validateExternalWebUrl(intent.url)
                    ?: return CommandExecutionResult.Failure(
                        message = pick(
                            language,
                            "The requested URL is invalid or unsafe.",
                            "अनुरोधित URL अमान्य या असुरक्षित है।"
                        ),
                        isOffline = false
                    )
                val viewIntent = Intent(Intent.ACTION_VIEW, Uri.parse(safeUrl)).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                if (!systemAppResolver.isResolvable(viewIntent)) {
                    CommandExecutionResult.Failure(
                        message = pick(
                            language,
                            "No browser found to open $safeUrl.",
                            "$safeUrl खोलने के लिए कोई ब्राउज़र नहीं मिला।"
                        ),
                        isOffline = false
                    )
                } else {
                    CommandExecutionResult.SpokenResponse(
                        message = pick(
                            language,
                            "Opening $safeUrl.",
                            "$safeUrl खोल रहा हूँ।"
                        ),
                        isOffline = false,
                        launchIntent = viewIntent
                    )
                }
            }

            else -> CommandExecutionResult.Failure(
                message = pick(language, "Unsupported web command.", "असमर्थित वेब कमांड।"),
                isOffline = false
            )
        }
    }

    private fun buildWebSearchIntent(intent: CommandIntent.WebSearch): Intent {
        val safeQuery = InputSanitizer.sanitizeQueryParam(intent.query)
        return when (intent.engine) {
            WebSearchEngine.GOOGLE -> {
                val webSearch = Intent(Intent.ACTION_WEB_SEARCH).apply {
                    putExtra(SearchManager.QUERY, safeQuery)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                if (systemAppResolver.isResolvable(webSearch)) {
                    webSearch
                } else {
                    val encoded = Uri.encode(safeQuery)
                    Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=$encoded")).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                }
            }

            WebSearchEngine.YOUTUBE -> {
                val encoded = Uri.encode(safeQuery)
                Intent(
                    Intent.ACTION_VIEW,
                    Uri.parse("https://www.youtube.com/results?search_query=$encoded")
                ).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }

            WebSearchEngine.MAPS -> {
                val encoded = Uri.encode(safeQuery)
                Intent(
                    Intent.ACTION_VIEW,
                    Uri.parse("geo:0,0?q=$encoded")
                ).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
        }
    }
}
