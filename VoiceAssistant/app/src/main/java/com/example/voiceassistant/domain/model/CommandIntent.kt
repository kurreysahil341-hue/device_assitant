package com.example.voiceassistant.domain.model

enum class WebSearchEngine {
    GOOGLE,
    YOUTUBE,
    MAPS
}

sealed interface CommandIntent {
    val requiresInternet: Boolean

    data class CallContact(
        val contactQuery: String,
        val directNumber: String? = null
    ) : CommandIntent {
        override val requiresInternet: Boolean = false
    }

    data object AnswerCall : CommandIntent {
        override val requiresInternet: Boolean = false
    }

    data object RejectCall : CommandIntent {
        override val requiresInternet: Boolean = false
    }

    data class OpenApp(
        val appName: String,
        val target: SystemAppTarget? = null
    ) : CommandIntent {
        override val requiresInternet: Boolean = false
    }

    data object OpenCamera : CommandIntent {
        override val requiresInternet: Boolean = false
    }

    data object OpenSettings : CommandIntent {
        override val requiresInternet: Boolean = false
    }

    data object OpenFiles : CommandIntent {
        override val requiresInternet: Boolean = false
    }

    data object CheckNetworkStatus : CommandIntent {
        override val requiresInternet: Boolean = false
    }

    data object GetTimeDate : CommandIntent {
        override val requiresInternet: Boolean = false
    }

    data object GetCreatorInfo : CommandIntent {
        override val requiresInternet: Boolean = false
    }

    data class NavigatePlace(
        val query: String
    ) : CommandIntent {
        override val requiresInternet: Boolean = true
    }

    data class WebSearch(
        val query: String,
        val engine: WebSearchEngine = WebSearchEngine.GOOGLE
    ) : CommandIntent {
        override val requiresInternet: Boolean = true
    }

    data class OpenUrl(
        val url: String
    ) : CommandIntent {
        override val requiresInternet: Boolean = true
    }

    data class AskAI(
        val prompt: String
    ) : CommandIntent {
        override val requiresInternet: Boolean = true
    }

    data class Unknown(
        val rawText: String
    ) : CommandIntent {
        override val requiresInternet: Boolean = false
    }
}
