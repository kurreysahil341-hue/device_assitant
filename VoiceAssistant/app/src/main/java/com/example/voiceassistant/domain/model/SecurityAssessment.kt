package com.example.voiceassistant.domain.model

enum class SecurityFlag {
    DEVICE_ROOTED,
    DEBUGGER_ATTACHED,
    TAMPER_DEBUGGABLE_RELEASE,
    INVALID_SIGNATURE,
    SECURE_STORAGE_UNAVAILABLE
}

data class SecurityAssessment(
    val isDeviceRooted: Boolean = false,
    val isDebuggerAttached: Boolean = false,
    val isDebuggableFlagSet: Boolean = false,
    val isTamperSuspected: Boolean = false,
    val isSecureStorageAvailable: Boolean = true,
    val flags: Set<SecurityFlag> = emptySet()
) {
    val hasWarnings: Boolean
        get() = isDeviceRooted || isTamperSuspected || !isSecureStorageAvailable
}
