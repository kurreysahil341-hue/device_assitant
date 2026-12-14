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

            is CommandIntent.WebSearch,
            is CommandIntent.OpenUrl -> {
                if (networkState.isOffline) {
                    CommandExecutionResult.OfflineUnsupported(
                        pick(
                            language,
                            "You are offline. Web search and opening links require an internet connection.",
                            "अभी इंटरनेट बंद है। वेब सर्च और लिंक खोलने के लिए इंटरनेट कनेक्शन आवश्यक है।"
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
                            "You are offline, so online AI assistance is unavailable. You can still call contacts, open apps, or check settings.",
                            "अभी इंटरनेट उपलब्ध नहीं है, इसलिए ऑनलाइन AI सहायता बंद है। आप अभी भी कॉल, कॉन्टैक्ट्स और ऐप खोलने जैसे ऑफ़लाइन काम कर सकते हैं।"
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
                    "I did not catch a command. Please try speaking again.",
                    "मुझे कोई कमांड समझ नहीं आया। कृपया दोबारा बोलें।"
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
                        "That phone number does not appear valid.",
                        "यह फ़ोन नंबर मान्य नहीं लग रहा है।"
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
                    "Ready to call $normalized. Please confirm.",
                    "$normalized पर कॉल करने के लिए तैयार हूँ। कृपया पुष्टि करें।"
                )
            )
        }

        val query = intent.contactQuery.trim()
        if (query.isBlank()) {
            return CommandExecutionResult.Failure(
                message = pick(
                    language,
                    "Please say the contact name or phone number you want to call.",
                    "कृपया बताएं कि आप किसे या किस नंबर पर कॉल करना चाहते हैं।"
                ),
                isOffline = true
            )
        }

        // If the query only has digits/punctuation, treat it as an invalid number attempt
        if (query.none { it.isLetter() } && query.any { it.isDigit() }) {
            return CommandExecutionResult.Failure(
                message = pick(
                    language,
                    "The phone number $query is incomplete or invalid.",
                    "फ़ोन नंबर $query अधूरा या अमान्य है।"
                ),
                isOffline = true
            )
        }

        return when (val searchResult = contactRepository.searchContacts(query)) {
            ContactSearchResult.PermissionDenied -> CommandExecutionResult.NeedsPermission(
                permission = Manifest.permission.READ_CONTACTS,
                reason = pick(
                    language,
                    "Contacts permission is needed to find $query on your device.",
                    "आपके डिवाइस में $query को खोजने के लिए कॉन्टैक्ट्स की अनुमति आवश्यक है।"
                )
            )

            is ContactSearchResult.Error -> CommandExecutionResult.Failure(
                message = searchResult.message,
                isOffline = true
            )

            is ContactSearchResult.Success -> {
                val matches = searchResult.contacts
                if (matches.isEmpty()) {
                    CommandExecutionResult.Failure(
                        message = pick(
                            language,
                            "No contact found matching $query.",
                            "$query नाम का कोई कॉन्टैक्ट नहीं मिला।"
                        ),
                        isOffline = true
                    )
                } else if (matches.size > 1 || matches.first().phoneNumbers.size > 1) {
                    CommandExecutionResult.NeedsContactSelection(
                        query = query,
                        matches = matches,
                        promptMessage = pick(
                            language,
                            "I found multiple matching contacts or numbers for $query. Please select one.",
                            "$query के लिए एक से अधिक कॉन्टैक्ट या नंबर मिले हैं। कृपया एक चुनें।"
                        )
                    )
                } else {
                    val contact = matches.first()
                    val number = contact.phoneNumbers.firstOrNull()?.number.orEmpty()
                    if (!PhoneNumberValidator.isValid(number)) {
                        CommandExecutionResult.Failure(
                            message = pick(
                                language,
                                "${contact.displayName} does not have a valid phone number.",
                                "${contact.displayName} का फ़ोन नंबर मान्य नहीं है।"
                            ),
                            isOffline = true
                        )
                    } else {
                        val hasPermission = offlineCommandRepository.hasCallPhonePermission()
                        CommandExecutionResult.NeedsCallConfirmation(
                            request = PendingCallRequest(
                                displayName = contact.displayName,
                                phoneNumber = PhoneNumberValidator.normalize(number),
                                hasCallPermission = hasPermission
                            ),
                            promptMessage = pick(
                                language,
                                "Call ${contact.displayName} at $number?",
                                "क्या ${contact.displayName} को $number पर कॉल करें?"
                            )
                        )
                    }
                }
            }
        }
    }
}
