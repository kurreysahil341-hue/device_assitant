package com.example.voiceassistant.data.speech

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

data class WakeActivationEvent(
    val id: Long = System.nanoTime(),
    val trailingCommand: String = ""
)

@Singleton
class WakeWordCoordinator @Inject constructor() {

    private val _pendingWakeEvent = MutableStateFlow<WakeActivationEvent?>(null)
    val pendingWakeEvent: StateFlow<WakeActivationEvent?> = _pendingWakeEvent.asStateFlow()

    private val _isForegroundSpeechActive = MutableStateFlow(false)
    val isForegroundSpeechActive: StateFlow<Boolean> = _isForegroundSpeechActive.asStateFlow()

    private val _isServiceRunning = MutableStateFlow(false)
    val isServiceRunning: StateFlow<Boolean> = _isServiceRunning.asStateFlow()

    fun setForegroundSpeechActive(active: Boolean) {
        _isForegroundSpeechActive.value = active
    }

    fun setServiceRunning(running: Boolean) {
        _isServiceRunning.value = running
    }

    fun notifyWakeWordDetected(trailingCommand: String) {
        _pendingWakeEvent.value = WakeActivationEvent(
            id = System.nanoTime(),
            trailingCommand = trailingCommand.trim()
        )
    }

    fun consumeWakeEvent(eventId: Long) {
        if (_pendingWakeEvent.value?.id == eventId) {
            _pendingWakeEvent.value = null
        }
    }
}
