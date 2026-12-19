package com.example.voiceassistant.domain.usecase

import android.Manifest
import com.example.voiceassistant.domain.intent.CommandProcessor
import com.example.voiceassistant.domain.model.AssistantLanguage
import com.example.voiceassistant.domain.model.CommandExecutionResult
import com.example.voiceassistant.domain.model.CommandIntent
import com.example.voiceassistant.domain.model.PendingCallRequest
import com.example.voiceassistant.domain.model.VoiceCommand
import com.example.voiceassistant.domain.repository.ContactRepository
import com.example.voiceassistant.domain.repository.ContactSearchResult
import com.example.voiceassistant.domain.repository.NetworkRepository
import com.example.voiceassistant.domain.repository.OfflineCommandRepository
import com.example.voiceassistant.domain.repository.OnlineAIRepository
import com.example.voiceassistant.domain.repository.OnlineAIResult
import com.example.voiceassistant.domain.repository.SettingsRepository
import com.example.voiceassistant.utils.BilingualTextProvider.pick
import com.example.voiceassistant.utils.PhoneNumberValidator
import javax.inject.Inject

class ExecuteCommandUseCase @Inject constructor(
    private val commandProcessor: CommandProcessor,
    private val networkRepository: NetworkRepository,
    private val contactRepository: ContactRepository,
    private val offlineCommandRepository: OfflineCommandRepository,
    private val onlineAIRepository: OnlineAIRepository,
    private val settingsRepository: SettingsRepository
) {

    suspend operator fun invoke(rawText: String): Pair<VoiceCommand, CommandExecutionResult> {
        val currentSettings = settingsRepository.settings.value
        val command = commandProcessor.process(rawText, currentSettings.preferredLanguage)
        val result = executeIntent(command.intent, command.language, currentSettings.aiBackendUrl)
        return command to result
    }

    suspend fun executeIntent(
        intent: CommandIntent,
        language: AssistantLanguage,
        aiBackendUrl: String = settingsRepository.settings.value.aiBackendUrl
    ): CommandExecutionResult {
        val networkState = networkRepository.networkState.value

        return when (intent) {
            is CommandIntent.CallContact -> handleCallContact(intent, language)

            CommandIntent.AnswerCall -> offlineCommandRepository.answerIncomingCall(language)

            CommandIntent.RejectCall -> offlineCommandRepository.rejectIncomingCall(language)

            is CommandIntent.OpenApp -> offlineCommandRepository.launchSystemApp(
                target = intent.target,
                appName = intent.appName,
                language = language
            )

            CommandIntent.OpenCamera -> offlineCommandRepository.openCamera(language)

            CommandIntent.OpenSettings -> offlineCommandRepository.openSettings(language)

            CommandIntent.OpenFiles -> offlineCommandRepository.openFiles(language)

            CommandIntent.CheckNetworkStatus -> offlineCommandRepository.checkNetworkStatus(
                networkState = networkState,
                language = language
            )

            CommandIntent.GetTimeDate -> offlineCommandRepository.getTimeDate(language)

            is CommandIntent.GetCreatorInfo -> CommandExecutionResult.SpokenResponse(
                message = pick(
                    language,
                    "App Nirmata: Sahil Kurrey. I can call contacts, start Google Maps navigation, open apps, check time and internet, and answer online questions.",
                    "ऐप निर्माता: Sahil Kurrey। मैं कॉल लगाने, गूगल मैप्स नेविगेशन चालू करने, ऐप्स खोलने, समय और इंटरनेट बताने और ऑनलाइन सवालों के जवाब देने में मदद कर सकती हूँ।"
                ),
                isOffline = true
            )

            is CommandIntent.NavigatePlace,
            is CommandIntent.WebSearch,
            is CommandIntent.OpenUrl -> {
                if (networkState.isOffline) {
                    CommandExecutionResult.OfflineUnsupported(
                        pick(
                            language,
                            "Offline. Needs internet.",
                            "इंटरनेट बंद है।"
                        )
                    )
                } else {
                    offlineCommandRepository.executeWebIntent(intent, language)
                }
            }

            is CommandIntent.AskAI -> {
                if (networkState.isOffline) {
                    CommandExecutionResult.OfflineUnsupported(
                        pick(
                            language,
                            "Offline. Local commands work.",
                            "इंटरनेट नहीं है। ऑफ़लाइन काम चलेंगे।"
                        )
                    )
                } else {
                    when (val aiResult = onlineAIRepository.askAssistant(intent.prompt, language, aiBackendUrl)) {
                        is OnlineAIResult.Success -> CommandExecutionResult.SpokenResponse(
                            message = aiResult.reply,
                            isOffline = false
                        )
                        is OnlineAIResult.Failure -> CommandExecutionResult.Failure(
                            message = aiResult.userMessage,
                            isOffline = false
                        )
                    }
                }
            }

            is CommandIntent.Unknown -> CommandExecutionResult.Failure(
                message = pick(
                    language,
                    "Didn't catch that.",
                    "समझ नहीं आया।"
                ),
                isOffline = true
            )
        }
    }

    private suspend fun handleCallContact(
        intent: CommandIntent.CallContact,
        language: AssistantLanguage
    ): CommandExecutionResult {
        val direct = intent.directNumber
        if (direct != null) {
            val normalized = PhoneNumberValidator.normalize(direct)
            if (!PhoneNumberValidator.isValid(normalized)) {
                return CommandExecutionResult.Failure(
                    message = pick(
                        language,
                        "Invalid number.",
                        "नंबर गलत है।"
                    ),
                    isOffline = true
                )
            }
            val hasPermission = offlineCommandRepository.hasCallPhonePermission()
            return CommandExecutionResult.NeedsCallConfirmation(
                request = PendingCallRequest(
                    displayName = null,
                    phoneNumber = normalized,
                    hasCallPermission = hasPermission
                ),
                promptMessage = pick(
                    language,
                    "Call $normalized?",
                    "$normalized को कॉल करूँ?"
                )
            )
        }

        val query = intent.contactQuery.trim()
        if (query.isBlank()) {
            return CommandExecutionResult.Failure(
                message = pick(
                    language,
                    "Say a contact or number.",
                    "नाम या नंबर बोलें।"
                ),
                isOffline = true
            )
        }

        // If the query only has digits/punctuation, treat it as an invalid number attempt
        if (query.none { it.isLetter() } && query.any { it.isDigit() }) {
            return CommandExecutionResult.Failure(
                message = pick(
                    language,
                    "Invalid number.",
                    "नंबर गलत है।"
                ),
                isOffline = true
            )
        }

        return when (val searchResult = contactRepository.searchContacts(query)) {
            ContactSearchResult.PermissionDenied -> CommandExecutionResult.NeedsPermission(
                permission = Manifest.permission.READ_CONTACTS,
                reason = pick(
                    language,
                    "Allow contacts access for $query.",
                    "$query खोजने के लिए कॉन्टैक्ट अनुमति दें।"
                )
            )

            is ContactSearchResult.Error -> CommandExecutionResult.Failure(
                message = searchResult.message,
                isOffline = true
            )

            is ContactSearchResult.Success -> {
                val matches = searchResult.contacts
                val normQuery = query.lowercase().replace(Regex("\\s+"), " ").trim()
                val exactFullMatches = matches.filter {
                    it.displayName.lowercase().replace(Regex("\\s+"), " ").trim() == normQuery
                }

                if (matches.isEmpty()) {
                    CommandExecutionResult.Failure(
                        message = pick(
                            language,
                            "$query not found.",
                            "$query नहीं मिला।"
                        ),
                        isOffline = true
                    )
                } else if (exactFullMatches.size == 1 && exactFullMatches.first().phoneNumbers.size == 1) {
                    // Exact saved full name match with single phone number -> call immediately!
                    val contact = exactFullMatches.first()
                    val number = contact.phoneNumbers.firstOrNull()?.number.orEmpty()
                    if (!PhoneNumberValidator.isValid(number)) {
                        CommandExecutionResult.Failure(
                            message = pick(
                                language,
                                "Invalid number.",
                                "नंबर गलत है।"
                            ),
                            isOffline = true
                        )
                    } else {
                        val normalized = PhoneNumberValidator.normalize(number)
                        val useDirectCall = settingsRepository.settings.value.preferDirectCall &&
                            offlineCommandRepository.hasCallPhonePermission()
                        val callIntent = offlineCommandRepository.buildCallIntent(
                            phoneNumber = normalized,
                            useDirectCall = useDirectCall
                        )
                        val spoken = if (useDirectCall) {
                            pick(
                                language,
                                "Calling ${contact.displayName}.",
                                "${contact.displayName} को कॉल कर रही हूँ।"
                            )
                        } else {
                            pick(
                                language,
                                "Opening dialer for ${contact.displayName}.",
                                "${contact.displayName} के लिए डायलर खोल रही हूँ।"
                            )
                        }
                        CommandExecutionResult.SpokenResponse(
                            message = spoken,
                            isOffline = true,
                            launchIntent = callIntent
                        )
                    }
                } else if (matches.size > 1 || matches.first().phoneNumbers.size > 1) {
                    CommandExecutionResult.NeedsContactSelection(
                        query = query,
                        matches = matches,
                        promptMessage = pick(
                            language,
                            "Which $query?",
                            "कौन सा $query?"
                        )
                    )
                } else {
                    val contact = matches.first()
                    val number = contact.phoneNumbers.firstOrNull()?.number.orEmpty()
                    if (!PhoneNumberValidator.isValid(number)) {
                        CommandExecutionResult.Failure(
                            message = pick(
                                language,
                                "Invalid number.",
                                "नंबर गलत है।"
                            ),
                            isOffline = true
                        )
                    } else {
                        val hasPermission = offlineCommandRepository.hasCallPhonePermission()
                        val isSubstring = contact.displayName
                            .lowercase()
                            .replace(Regex("\\s+"), " ")
                            .contains(normQuery)
                        CommandExecutionResult.NeedsCallConfirmation(
                            request = PendingCallRequest(
                                displayName = contact.displayName,
                                phoneNumber = PhoneNumberValidator.normalize(number),
                                hasCallPermission = hasPermission
                            ),
                            promptMessage = if (isSubstring) {
                                pick(
                                    language,
                                    "Call ${contact.displayName}?",
                                    "${contact.displayName} को कॉल करूँ?"
                                )
                            } else {
                                pick(
                                    language,
                                    "Did you mean ${contact.displayName}?",
                                    "क्या आपका मतलब ${contact.displayName} है?"
                                )
                            }
                        )
                    }
                }
            }
        }
    }
}
