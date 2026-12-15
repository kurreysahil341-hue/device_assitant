package com.example.voiceassistant.presentation.viewmodel

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import com.example.voiceassistant.domain.model.AssistantLanguage
import com.example.voiceassistant.utils.BilingualTextProvider.pick
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import javax.inject.Inject

data class PermissionStatusSnapshot(
    val recordAudioGranted: Boolean = false,
    val readContactsGranted: Boolean = false,
    val callPhoneGranted: Boolean = false,
    val readPhoneStateGranted: Boolean = false,
    val answerPhoneCallsGranted: Boolean = false
)

data class PermissionPromptState(
    val permission: String,
    val title: String,
    val rationale: String,
    val isPermanentlyDenied: Boolean
)

data class PermissionUiState(
    val snapshot: PermissionStatusSnapshot = PermissionStatusSnapshot(),
    val activePrompt: PermissionPromptState? = null,
    val permanentlyDeniedPermissions: Set<String> = emptySet()
)

@HiltViewModel
class PermissionViewModel @Inject constructor(
    @ApplicationContext private val context: Context
) : androidx.lifecycle.ViewModel() {

    private val _uiState = MutableStateFlow(PermissionUiState())
    val uiState: StateFlow<PermissionUiState> = _uiState.asStateFlow()

    private val requestedBefore = mutableSetOf<String>()

    init {
        refreshPermissions()
    }

    fun refreshPermissions() {
        _uiState.update { state ->
            val snapshot = PermissionStatusSnapshot(
                recordAudioGranted = isGranted(Manifest.permission.RECORD_AUDIO),
                readContactsGranted = isGranted(Manifest.permission.READ_CONTACTS),
                callPhoneGranted = isGranted(Manifest.permission.CALL_PHONE),
                readPhoneStateGranted = isGranted(Manifest.permission.READ_PHONE_STATE),
                answerPhoneCallsGranted = isGranted(Manifest.permission.ANSWER_PHONE_CALLS)
            )
            val clearedPermanent = state.permanentlyDeniedPermissions.filterNot { isGranted(it) }.toSet()
            state.copy(
                snapshot = snapshot,
                permanentlyDeniedPermissions = clearedPermanent
            )
        }
    }

    fun isGranted(permission: String): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            permission
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun requestFeaturePermission(
        permission: String,
        language: AssistantLanguage,
        customReason: String? = null
    ) {
        if (isGranted(permission)) {
            refreshPermissions()
            return
        }

        val permanentlyDenied = permission in _uiState.value.permanentlyDeniedPermissions
        _uiState.update { state ->
            state.copy(
                activePrompt = PermissionPromptState(
                    permission = permission,
                    title = titleFor(permission, language),
                    rationale = customReason ?: rationaleFor(permission, language),
                    isPermanentlyDenied = permanentlyDenied
                )
            )
        }
    }

    fun markLaunchSystemPrompt(permission: String) {
        requestedBefore.add(permission)
        _uiState.update { it.copy(activePrompt = null) }
    }

    fun onPermissionResult(
        permission: String,
        granted: Boolean,
        shouldShowRationale: Boolean,
        language: AssistantLanguage
    ) {
        refreshPermissions()
        if (granted) {
            _uiState.update { state ->
                state.copy(
                    activePrompt = null,
                    permanentlyDeniedPermissions = state.permanentlyDeniedPermissions - permission
                )
            }
            return
        }

        val permanentlyDenied = requestedBefore.contains(permission) && !shouldShowRationale
        _uiState.update { state ->
            state.copy(
                permanentlyDeniedPermissions = if (permanentlyDenied) {
                    state.permanentlyDeniedPermissions + permission
                } else {
                    state.permanentlyDeniedPermissions
                },
                // Show settings prompt once if permanently denied; otherwise avoid nagging repeatedly
                activePrompt = if (permanentlyDenied) {
                    PermissionPromptState(
                        permission = permission,
                        title = titleFor(permission, language),
                        rationale = permanentDenialMessageFor(permission, language),
                        isPermanentlyDenied = true
                    )
                } else {
                    null
                }
            )
        }
    }

    fun dismissPrompt() {
        _uiState.update { it.copy(activePrompt = null) }
    }

    private fun titleFor(permission: String, language: AssistantLanguage): String {
        return when (permission) {
            Manifest.permission.RECORD_AUDIO -> pick(
                language,
                "Microphone Access",
                "माइक्रोफ़ोन अनुमति"
            )
            Manifest.permission.READ_CONTACTS -> pick(
                language,
                "Contacts Access",
                "कॉन्टैक्ट्स अनुमति"
            )
            Manifest.permission.CALL_PHONE -> pick(
                language,
                "Direct Phone Calling",
                "डायरेक्ट कॉल अनुमति"
            )
            Manifest.permission.READ_PHONE_STATE -> pick(
                language,
                "Incoming Call Detection",
                "इनकमिंग कॉल पहचान"
            )
            Manifest.permission.ANSWER_PHONE_CALLS -> pick(
                language,
                "Answer / Pick Up Calls",
                "कॉल उठाने की अनुमति"
            )
            else -> pick(language, "Permission Required", "अनुमति आवश्यक")
        }
    }

    private fun rationaleFor(permission: String, language: AssistantLanguage): String {
        return when (permission) {
            Manifest.permission.RECORD_AUDIO -> pick(
                language,
                "Aether Voice needs microphone access to listen to your spoken Hindi and English commands.",
                "आपके हिंदी और अंग्रेज़ी वॉइस कमांड सुनने के लिए माइक्रोफ़ोन की अनुमति आवश्यक है।"
            )
            Manifest.permission.READ_CONTACTS -> pick(
                language,
                "Contacts access lets the assistant find contacts locally on your device for offline calling. Contacts are never uploaded.",
                "ऑफ़लाइन कॉलिंग के लिए डिवाइस पर कॉन्टैक्ट्स खोजने हेतु यह अनुमति ज़रूरी है। कॉन्टैक्ट्स कभी अपलोड नहीं किए जाते।"
            )
            Manifest.permission.CALL_PHONE -> pick(
                language,
                "Phone call permission allows placing calls directly after your confirmation. Without it, the dialer screen will open instead.",
                "आपकी पुष्टि के बाद सीधे कॉल करने के लिए यह अनुमति ज़रूरी है। इसके बिना डायलर स्क्रीन खुलेगी।"
            )
            Manifest.permission.READ_PHONE_STATE -> pick(
                language,
                "Allows Naina to wake up automatically when an incoming call rings.",
                "इनकमिंग कॉल आने पर नैना के अपने आप एक्टिव होने के लिए यह अनुमति ज़रूरी है।"
            )
            Manifest.permission.ANSWER_PHONE_CALLS -> pick(
                language,
                "Allows Naina to pick up or reject incoming calls hands-free on your voice command.",
                "आपकी आवाज़ से इनकमिंग कॉल उठाने या काटने के लिए यह अनुमति ज़रूरी है।"
            )
            else -> pick(
                language,
                "This permission is needed for the requested feature.",
                "इस सुविधा के लिए यह अनुमति आवश्यक है।"
            )
        }
    }

    private fun permanentDenialMessageFor(
        permission: String,
        language: AssistantLanguage
    ): String {
        return when (permission) {
            Manifest.permission.RECORD_AUDIO -> pick(
                language,
                "Microphone permission was permanently denied. Open App Settings to enable it for voice commands.",
                "माइक्रोफ़ोन अनुमति स्थायी रूप से अस्वीकार कर दी गई है। इसे चालू करने के लिए ऐप सेटिंग्स खोलें।"
            )
            Manifest.permission.READ_CONTACTS -> pick(
                language,
                "Contacts permission was permanently denied. Open App Settings to enable searching device contacts.",
                "कॉन्टैक्ट्स अनुमति स्थायी रूप से अस्वीकार कर दी गई है। इसे चालू करने के लिए ऐप सेटिंग्स खोलें।"
            )
            Manifest.permission.CALL_PHONE -> pick(
                language,
                "Direct call permission is disabled in App Settings. You can enable it there or continue using the dialer fallback.",
                "डायरेक्ट कॉल अनुमति ऐप सेटिंग्स में बंद है। आप इसे वहाँ चालू कर सकते हैं या डायलर का उपयोग जारी रख सकते हैं।"
            )
            Manifest.permission.READ_PHONE_STATE -> pick(
                language,
                "Incoming call detection permission is disabled. Open App Settings to enable it.",
                "कॉल पहचान अनुमति बंद है। चालू करने के लिए ऐप सेटिंग्स खोलें।"
            )
            Manifest.permission.ANSWER_PHONE_CALLS -> pick(
                language,
                "Call pickup permission is disabled. Open App Settings to allow voice call pickup.",
                "कॉल उठाने की अनुमति बंद है। चालू करने के लिए ऐप सेटिंग्स खोलें।"
            )
            else -> pick(
                language,
                "Permission was denied. Open App Settings to grant it.",
                "अनुमति अस्वीकार की गई। इसे देने के लिए ऐप सेटिंग्स खोलें।"
            )
        }
    }
}
