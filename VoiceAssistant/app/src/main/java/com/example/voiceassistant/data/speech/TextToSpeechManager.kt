package com.example.voiceassistant.data.speech

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.example.voiceassistant.domain.model.AssistantLanguage
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class TextToSpeechManager @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var tts: TextToSpeech? = null

    private val _isReady = MutableStateFlow(false)
    val isReady: StateFlow<Boolean> = _isReady.asStateFlow()

    private val _isAvailable = MutableStateFlow(true)
    val isAvailable: StateFlow<Boolean> = _isAvailable.asStateFlow()

    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    private val safetyReleaseRunnable = Runnable {
        _isSpeaking.value = false
    }

    init {
        initialize()
    }

    private fun initialize() {
        try {
            tts = TextToSpeech(context) { status ->
                if (status == TextToSpeech.SUCCESS) {
                    _isReady.value = true
                    _isAvailable.value = true
                    configureListener()
                } else {
                    _isReady.value = false
                    _isAvailable.value = false
                }
            }
        } catch (_: Exception) {
            _isReady.value = false
            _isAvailable.value = false
        }
    }

    private fun configureListener() {
        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                _isSpeaking.value = true
            }

            override fun onDone(utteranceId: String?) {
                mainHandler.removeCallbacks(safetyReleaseRunnable)
                _isSpeaking.value = false
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                mainHandler.removeCallbacks(safetyReleaseRunnable)
                _isSpeaking.value = false
            }

            override fun onError(utteranceId: String?, errorCode: Int) {
                mainHandler.removeCallbacks(safetyReleaseRunnable)
                _isSpeaking.value = false
            }
        })
    }

    fun speak(text: String, language: AssistantLanguage): Boolean {
        mainHandler.removeCallbacks(safetyReleaseRunnable)
        val engine = tts
        if (engine == null || !_isReady.value || text.isBlank()) {
            _isSpeaking.value = false
            return false
        }

        val targetLocale = language.locale
        val langResult = engine.setLanguage(targetLocale)
        if (langResult == TextToSpeech.LANG_MISSING_DATA ||
            langResult == TextToSpeech.LANG_NOT_SUPPORTED
        ) {
            engine.setLanguage(Locale.US)
        }

        val utteranceId = UUID.randomUUID().toString()
        _isSpeaking.value = true
        val speakStatus = engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
        if (speakStatus == TextToSpeech.ERROR) {
            _isSpeaking.value = false
            return false
        }

        val estimatedMs = (text.length * 85L + 1800L).coerceIn(2500L, 9000L)
        mainHandler.postDelayed(safetyReleaseRunnable, estimatedMs)
        return true
    }

    fun stop() {
        mainHandler.removeCallbacks(safetyReleaseRunnable)
        try {
            tts?.stop()
        } catch (_: Exception) {
        } finally {
            _isSpeaking.value = false
        }
    }

    fun shutdown() {
        mainHandler.removeCallbacks(safetyReleaseRunnable)
        try {
            tts?.stop()
            tts?.shutdown()
        } catch (_: Exception) {
        } finally {
            tts = null
            _isReady.value = false
            _isSpeaking.value = false
        }
    }
}
