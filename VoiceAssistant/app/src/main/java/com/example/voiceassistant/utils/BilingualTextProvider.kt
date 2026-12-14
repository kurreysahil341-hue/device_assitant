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
                "Internet is connected via Wi-Fi.",
                "इंटरनेट वाई-फाई से जुड़ा हुआ है।"
            )
            state.hasInternet && state.isMobileData -> pick(
                language,
                "Internet is connected via mobile data.",
                "इंटरनेट मोबाइल डेटा से जुड़ा हुआ है।"
            )
            state.isConnected && !state.hasInternet -> pick(
                language,
                "Network is connected, but internet access is currently unavailable.",
                "नेटवर्क जुड़ा है, लेकिन अभी इंटरनेट उपलब्ध नहीं है।"
            )
            else -> pick(
                language,
                "You are currently offline. Local commands like calling, contacts, and opening apps still work.",
                "अभी इंटरनेट बंद है। कॉलिंग, कॉन्टैक्ट्स और ऐप खोलने जैसे ऑफ़लाइन काम अभी भी चलेंगे।"
            )
        }
    }
}
