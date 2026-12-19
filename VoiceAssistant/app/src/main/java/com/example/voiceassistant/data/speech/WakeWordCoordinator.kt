package com.example.voiceassistant.data.speech

import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

data class WakeActivationEvent(
    val id: Long = System.nanoTime(),
    val trailingCommand: String = "",
    val chimePlayed: Boolean = false
)

@Singleton
class WakeWordCoordinator @Inject constructor() {

    private val _pendingWakeEvent = MutableStateFlow<WakeActivationEvent?>(null)
    val pendingWakeEvent: StateFlow<WakeActivationEvent?> = _pendingWakeEvent.asStateFlow()

    private val _isForegroundSpeechActive = MutableStateFlow(false)
    val isForegroundSpeechActive: StateFlow<Boolean> = _isForegroundSpeechActive.asStateFlow()

    private val _isForegroundBusy = MutableStateFlow(false)
    val isForegroundBusy: StateFlow<Boolean> = _isForegroundBusy.asStateFlow()

    private val _isServiceRunning = MutableStateFlow(false)
    val isServiceRunning: StateFlow<Boolean> = _isServiceRunning.asStateFlow()

    private val _isAppInForeground = MutableStateFlow(false)
    val isAppInForeground: StateFlow<Boolean> = _isAppInForeground.asStateFlow()

    private val _isNainaSleeping = MutableStateFlow(false)
    val isNainaSleeping: StateFlow<Boolean> = _isNainaSleeping.asStateFlow()

    private val _isIncomingCallRinging = MutableStateFlow(false)
    val isIncomingCallRinging: StateFlow<Boolean> = _isIncomingCallRinging.asStateFlow()

    private val _isInPhoneCall = MutableStateFlow(false)
    val isInPhoneCall: StateFlow<Boolean> = _isInPhoneCall.asStateFlow()

    private val _activeSessionUntilMs = MutableStateFlow(0L)
    val activeSessionUntilMs: StateFlow<Long> = _activeSessionUntilMs.asStateFlow()

    fun setForegroundSpeechActive(active: Boolean) {
        _isForegroundSpeechActive.value = active
    }

    fun setForegroundBusy(busy: Boolean) {
        _isForegroundBusy.value = busy
    }

    fun setServiceRunning(running: Boolean) {
        _isServiceRunning.value = running
    }

    fun setAppInForeground(inForeground: Boolean) {
        _isAppInForeground.value = inForeground
    }

    fun setNainaSleeping(sleeping: Boolean) {
        _isNainaSleeping.value = sleeping
    }

    fun setIncomingCallRinging(ringing: Boolean) {
        _isIncomingCallRinging.value = ringing
    }

    fun setInPhoneCall(inCall: Boolean) {
        _isInPhoneCall.value = inCall
    }

    fun startOneHourSession(durationMs: Long = SESSION_DURATION_MS) {
        _activeSessionUntilMs.value = System.currentTimeMillis() + durationMs
    }

    fun endActiveSession() {
        _activeSessionUntilMs.value = 0L
    }

    fun isSessionActive(): Boolean {
        return _activeSessionUntilMs.value > System.currentTimeMillis()
    }

    fun notifyWakeWordDetected(trailingCommand: String, chimePlayed: Boolean = false) {
        _pendingWakeEvent.value = WakeActivationEvent(
            id = System.nanoTime(),
            trailingCommand = trailingCommand.trim(),
            chimePlayed = chimePlayed
        )
    }

    fun consumeWakeEvent(eventId: Long) {
        if (_pendingWakeEvent.value?.id == eventId) {
            _pendingWakeEvent.value = null
        }
    }

    fun playActivationChime() {
        try {
            val toneGenerator = ToneGenerator(AudioManager.STREAM_MUSIC, 85)
            toneGenerator.startTone(ToneGenerator.TONE_PROP_BEEP2, 160)
            Handler(Looper.getMainLooper()).postDelayed({
                try {
                    toneGenerator.release()
                } catch (_: Throwable) {
                }
            }, 300L)
        } catch (_: Throwable) {
        }
    }

    companion object {
        const val SESSION_DURATION_MS: Long = 60L * 60L * 1000L
    }
}
