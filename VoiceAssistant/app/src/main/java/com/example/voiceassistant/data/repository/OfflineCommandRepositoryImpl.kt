package com.example.voiceassistant.data.repository

import android.Manifest
import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.telecom.TelecomManager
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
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
                    "$label not found.",
                    "$label नहीं मिला।"
                ),
                isOffline = true
            )

        return CommandExecutionResult.SpokenResponse(
            message = pick(language, "Opening $label.", "$label खुल रहा है।"),
            isOffline = true,
            launchIntent = intent
        )
    }

    override fun openCamera(language: AssistantLanguage): CommandExecutionResult {
        val intent = systemAppResolver.resolveCameraIntent()
            ?: return CommandExecutionResult.Failure(
                message = pick(
                    language,
                    "Camera unavailable.",
                    "कैमरा उपलब्ध नहीं है।"
                ),
                isOffline = true
            )

        return CommandExecutionResult.SpokenResponse(
            message = pick(language, "Opening camera.", "कैमरा खुल रहा है।"),
            isOffline = true,
            launchIntent = intent
        )
    }

    override fun openSettings(language: AssistantLanguage): CommandExecutionResult {
        val intent = systemAppResolver.resolveSettingsIntent()
            ?: return CommandExecutionResult.Failure(
                message = pick(
                    language,
                    "Settings unavailable.",
                    "सेटिंग्स नहीं खुल सकीं।"
                ),
                isOffline = true
            )

        return CommandExecutionResult.SpokenResponse(
            message = pick(language, "Opening settings.", "सेटिंग्स खुल रही हैं।"),
            isOffline = true,
            launchIntent = intent
        )
    }

    override fun openFiles(language: AssistantLanguage): CommandExecutionResult {
        val intent = systemAppResolver.resolveFilesIntent()
            ?: return CommandExecutionResult.Failure(
                message = pick(
                    language,
                    "File manager not found.",
                    "फाइल मैनेजर नहीं मिला।"
                ),
                isOffline = true
            )

        return CommandExecutionResult.SpokenResponse(
            message = pick(language, "Opening files.", "फाइल्स खुल रही हैं।"),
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

    override fun getTimeDate(language: AssistantLanguage): CommandExecutionResult {
        val now = Date()
        val timeFmt = SimpleDateFormat("h:mm a", Locale.ENGLISH).format(now)
        val enDateFmt = SimpleDateFormat("EEE d MMM", Locale.ENGLISH).format(now)
        val hiDateFmt = SimpleDateFormat("d MMMM", Locale.forLanguageTag("hi-IN")).format(now)
        val message = pick(
            language,
            "It's $timeFmt, $enDateFmt.",
            "अभी $timeFmt बजे हैं, $hiDateFmt।"
        )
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
                            "No browser available.",
                            "कोई ब्राउज़र उपलब्ध नहीं है।"
                        ),
                        isOffline = false
                    )
                } else {
                    val responseText = when (intent.engine) {
                        WebSearchEngine.GOOGLE -> pick(
                            language,
                            "Searching ${intent.query}.",
                            "${intent.query} खोज रही हूँ।"
                        )
                        WebSearchEngine.YOUTUBE -> pick(
                            language,
                            "YouTube: ${intent.query}.",
                            "यूट्यूब: ${intent.query}।"
                        )
                        WebSearchEngine.MAPS -> pick(
                            language,
                            "Maps: ${intent.query}.",
                            "मैप्स: ${intent.query}।"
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
                            "Invalid URL.",
                            "अमान्य URL।"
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
                            "No browser found.",
                            "कोई ब्राउज़र नहीं मिला।"
                        ),
                        isOffline = false
                    )
                } else {
                    CommandExecutionResult.SpokenResponse(
                        message = pick(
                            language,
                            "Opening link.",
                            "लिंक खुल रहा है।"
                        ),
                        isOffline = false,
                        launchIntent = viewIntent
                    )
                }
            }

            is CommandIntent.NavigatePlace -> {
                val safeQuery = InputSanitizer.sanitizeQueryParam(intent.query)
                val encoded = Uri.encode(safeQuery)
                val navIntent = Intent(
                    Intent.ACTION_VIEW,
                    Uri.parse("google.navigation:q=$encoded&mode=d")
                ).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                val fallbackWebIntent = Intent(
                    Intent.ACTION_VIEW,
                    Uri.parse("https://www.google.com/maps/dir/?api=1&destination=$encoded&travelmode=driving&dir_action=navigate")
                ).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                val launchIntent = when {
                    systemAppResolver.isResolvable(navIntent) -> navIntent
                    systemAppResolver.isResolvable(fallbackWebIntent) -> fallbackWebIntent
                    else -> null
                }
                if (launchIntent == null) {
                    CommandExecutionResult.Failure(
                        message = pick(
                            language,
                            "Google Maps is not available on this device.",
                            "इस डिवाइस पर गूगल मैप्स उपलब्ध नहीं है।"
                        ),
                        isOffline = false
                    )
                } else {
                    CommandExecutionResult.SpokenResponse(
                        message = pick(
                            language,
                            "Starting Google Maps navigation to $safeQuery.",
                            "$safeQuery के लिए गूगल मैप्स नेविगेशन चालू कर रही हूँ।"
                        ),
                        isOffline = false,
                        launchIntent = launchIntent
                    )
                }
            }

            else -> CommandExecutionResult.Failure(
                message = pick(language, "Unsupported command.", "कमांड सपोर्टेड नहीं है।"),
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

    override fun answerIncomingCall(language: AssistantLanguage): CommandExecutionResult {
        if (ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ANSWER_PHONE_CALLS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return CommandExecutionResult.NeedsPermission(
                permission = Manifest.permission.ANSWER_PHONE_CALLS,
                reason = pick(
                    language,
                    "Allow answer phone calls access to pick up calls by voice.",
                    "आवाज़ से कॉल उठाने के लिए कॉल उत्तर देने की अनुमति दें।"
                )
            )
        }
        val telecomManager = context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager
            ?: return CommandExecutionResult.Failure(
                message = pick(language, "Call service unavailable.", "कॉल सेवा उपलब्ध नहीं है।"),
                isOffline = true
            )
        return try {
            telecomManager.acceptRingingCall()
            CommandExecutionResult.SpokenResponse(
                message = pick(language, "Picking up.", "कॉल उठा रही हूँ।"),
                isOffline = true
            )
        } catch (_: SecurityException) {
            CommandExecutionResult.NeedsPermission(
                permission = Manifest.permission.ANSWER_PHONE_CALLS,
                reason = pick(
                    language,
                    "Allow answer phone calls access to pick up calls by voice.",
                    "आवाज़ से कॉल उठाने के लिए कॉल उत्तर देने की अनुमति दें।"
                )
            )
        } catch (_: Exception) {
            CommandExecutionResult.Failure(
                message = pick(language, "Couldn't pick up call.", "कॉल नहीं उठ सकी।"),
                isOffline = true
            )
        }
    }

    @Suppress("DEPRECATION")
    override fun rejectIncomingCall(language: AssistantLanguage): CommandExecutionResult {
        if (ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ANSWER_PHONE_CALLS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return CommandExecutionResult.NeedsPermission(
                permission = Manifest.permission.ANSWER_PHONE_CALLS,
                reason = pick(
                    language,
                    "Allow answer phone calls access to reject calls by voice.",
                    "आवाज़ से कॉल काटने के लिए कॉल अनुमति दें।"
                )
            )
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            return CommandExecutionResult.Failure(
                message = pick(language, "Reject requires Android 9+.", "कॉल काटना Android 9+ पर चलता है।"),
                isOffline = true
            )
        }
        val telecomManager = context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager
            ?: return CommandExecutionResult.Failure(
                message = pick(language, "Call service unavailable.", "कॉल सेवा उपलब्ध नहीं है।"),
                isOffline = true
            )
        return try {
            val ended = telecomManager.endCall()
            if (ended) {
                CommandExecutionResult.SpokenResponse(
                    message = pick(language, "Call rejected.", "कॉल काट दी।"),
                    isOffline = true
                )
            } else {
                CommandExecutionResult.Failure(
                    message = pick(language, "No active call.", "कोई कॉल नहीं है।"),
                    isOffline = true
                )
            }
        } catch (_: SecurityException) {
            CommandExecutionResult.NeedsPermission(
                permission = Manifest.permission.ANSWER_PHONE_CALLS,
                reason = pick(
                    language,
                    "Allow answer phone calls access to reject calls by voice.",
                    "आवाज़ से कॉल काटने के लिए कॉल अनुमति दें।"
                )
            )
        } catch (_: Exception) {
            CommandExecutionResult.Failure(
                message = pick(language, "Couldn't reject call.", "कॉल नहीं कट सकी।"),
                isOffline = true
            )
        }
    }
}
