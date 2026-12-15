package com.example.voiceassistant.utils

import com.example.voiceassistant.domain.model.AssistantLanguage
import com.example.voiceassistant.domain.model.NetworkState

object BilingualTextProvider {

    fun pick(language: AssistantLanguage, english: String, hindi: String): String {
        return when (language) {
            AssistantLanguage.ENGLISH -> english
            AssistantLanguage.HINDI -> hindi
        }
    }

    fun networkStatusMessage(language: AssistantLanguage, state: NetworkState): String {
        return when {
            state.hasInternet && state.isWifi -> pick(
                language,
                "Online, Wi-Fi.",
                "ऑनलाइन, वाई-फाई।"
            )
            state.hasInternet && state.isMobileData -> pick(
                language,
                "Online, mobile data.",
                "ऑनलाइन, मोबाइल डेटा।"
            )
            state.isConnected && !state.hasInternet -> pick(
                language,
                "Connected, no internet.",
                "नेटवर्क है, इंटरनेट नहीं।"
            )
            else -> pick(
                language,
                "Offline. Calls & apps work.",
                "ऑफ़लाइन। कॉल और ऐप्स चलेंगे।"
            )
        }
    }
}
