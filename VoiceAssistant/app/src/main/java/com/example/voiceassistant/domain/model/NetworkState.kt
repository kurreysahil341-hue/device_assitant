package com.example.voiceassistant.domain.model

data class NetworkState(
    val isConnected: Boolean = false,
    val hasInternet: Boolean = false,
    val isWifi: Boolean = false,
    val isMobileData: Boolean = false
) {
    val isOffline: Boolean
        get() = !isConnected || !hasInternet
}
