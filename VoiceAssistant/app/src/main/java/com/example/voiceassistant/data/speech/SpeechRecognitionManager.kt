package com.example.voiceassistant.data.speech

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import com.example.voiceassistant.domain.model.AssistantLanguage
import com.example.voiceassistant.utils.BilingualTextProvider.pick
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

sealed interface SpeechEvent {
    data object ReadyForSpeech : SpeechEvent
    data class PartialResult(val text: String) : SpeechEvent
    data class FinalResult(
        val text: String,
        val alternatives: List<String> = emptyList()
    ) : SpeechEvent
    data class Error(val errorCode: Int, val message: String) : SpeechEvent
}

@Singleton
class SpeechRecognitionManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val wakeWordCoordinator: WakeWordCoordinator
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var speechRecognizer: SpeechRecognizer? = null
    private var currentLanguage: AssistantLanguage = AssistantLanguage.ENGLISH
    private var pendingStartRunnable: Runnable? = null

    private val _rmsDb = MutableStateFlow(0f)
    val rmsDb: StateFlow<Float> = _rmsDb.asStateFlow()

    private val _isListening = MutableStateFlow(false)
    val isListening: StateFlow<Boolean> = _isListening.asStateFlow()

    private val _events = MutableSharedFlow<SpeechEvent>(extraBufferCapacity = 16)
    val events: SharedFlow<SpeechEvent> = _events.asSharedFlow()

    fun isAvailable(): Boolean = SpeechRecognizer.isRecognitionAvailable(context)

    fun startListening(language: AssistantLanguage, preferOffline: Boolean, delayMs: Long = 0L) {
        currentLanguage = language
        pendingStartRunnable?.let { mainHandler.removeCallbacks(it) }
        val task = Runnable {
            pendingStartRunnable = null
            startListeningInternal(language, preferOffline)
        }
        pendingStartRunnable = task
        wakeWordCoordinator.setForegroundSpeechActive(true)
        if (delayMs > 0L) {
            mainHandler.postDelayed(task, delayMs)
        } else {
            mainHandler.post(task)
        }
    }

    private fun startListeningInternal(language: AssistantLanguage, preferOffline: Boolean) {
        if (!isAvailable()) {
            _isListening.value = false
            wakeWordCoordinator.setForegroundSpeechActive(false)
            _events.tryEmit(
                SpeechEvent.Error(
                    SpeechRecognizer.ERROR_CLIENT,
                    pick(
                        language,
                        "Speech recognition service is unavailable on this device.",
                        "इस डिवाइस पर वॉइस रिकग्निशन सेवा उपलब्ध नहीं है।"
                    )
                )
            )
            return
        }

        try {
            wakeWordCoordinator.setForegroundSpeechActive(true)
            // Recreate cleanly if previously listening to prevent ERROR_RECOGNIZER_BUSY on OEM devices
            if (speechRecognizer != null) {
                try {
                    speechRecognizer?.destroy()
                } catch (_: Exception) {
                }
                speechRecognizer = null
            }

            speechRecognizer = SpeechRecognizer.createSpeechRecognizer(context).apply {
                setRecognitionListener(createListener())
            }

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(
                    RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                    RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                )
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, language.speechLocaleTag)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, language.speechLocaleTag)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, preferOffline)
            }

            _rmsDb.value = 0f
            _isListening.value = true
            speechRecognizer?.startListening(intent)
        } catch (e: Exception) {
            _isListening.value = false
            wakeWordCoordinator.setForegroundSpeechActive(false)
            _events.tryEmit(
                SpeechEvent.Error(
                    SpeechRecognizer.ERROR_CLIENT,
                    e.localizedMessage ?: pick(
                        language,
                        "Failed to start voice recognition.",
                        "वॉइस रिकग्निशन शुरू करने में विफल।"
                    )
                )
            )
        }
    }

    fun stopListening() {
        pendingStartRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingStartRunnable = null
        mainHandler.post {
            _isListening.value = false
            _rmsDb.value = 0f
            wakeWordCoordinator.setForegroundSpeechActive(false)
            try {
                speechRecognizer?.stopListening()
            } catch (_: Exception) {
            }
        }
    }

    fun cancel() {
        pendingStartRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingStartRunnable = null
        mainHandler.post {
            _isListening.value = false
            _rmsDb.value = 0f
            wakeWordCoordinator.setForegroundSpeechActive(false)
            try {
                speechRecognizer?.cancel()
            } catch (_: Exception) {
            }
        }
    }

    fun destroy() {
        pendingStartRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingStartRunnable = null
        mainHandler.post {
            _isListening.value = false
            _rmsDb.value = 0f
            wakeWordCoordinator.setForegroundSpeechActive(false)
            try {
                speechRecognizer?.destroy()
            } catch (_: Exception) {
            } finally {
                speechRecognizer = null
            }
        }
    }

    private fun createListener() = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            _events.tryEmit(SpeechEvent.ReadyForSpeech)
        }

        override fun onBeginningOfSpeech() = Unit

        override fun onRmsChanged(rmsdB: Float) {
            _rmsDb.value = rmsdB.coerceIn(0f, 12f)
        }

        override fun onBufferReceived(buffer: ByteArray?) = Unit

        override fun onEndOfSpeech() {
            // Keep foregroundSpeechActive true until onResults or onError finishes
            _isListening.value = false
            _rmsDb.value = 0f
        }

        override fun onError(error: Int) {
            _isListening.value = false
            _rmsDb.value = 0f
            wakeWordCoordinator.setForegroundSpeechActive(false)
            _events.tryEmit(SpeechEvent.Error(error, mapErrorMessage(error, currentLanguage)))
        }

        override fun onResults(results: Bundle?) {
            _isListening.value = false
            _rmsDb.value = 0f
            wakeWordCoordinator.setForegroundSpeechActive(false)
            val matches = results
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.mapNotNull { it?.trim()?.takeIf(String::isNotEmpty) }
                .orEmpty()
            val best = matches.firstOrNull().orEmpty()
            if (best.isNotBlank()) {
                _events.tryEmit(SpeechEvent.FinalResult(best, matches))
            } else {
                _events.tryEmit(
                    SpeechEvent.Error(
                        SpeechRecognizer.ERROR_NO_MATCH,
                        mapErrorMessage(SpeechRecognizer.ERROR_NO_MATCH, currentLanguage)
                    )
                )
            }
        }

        override fun onPartialResults(partialResults: Bundle?) {
            val matches = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
            val partial = matches?.firstOrNull()?.trim().orEmpty()
            if (partial.isNotBlank()) {
                _events.tryEmit(SpeechEvent.PartialResult(partial))
            }
        }

        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }

    internal fun mapErrorMessage(error: Int, language: AssistantLanguage): String {
        return when (error) {
            SpeechRecognizer.ERROR_NO_MATCH -> pick(
                language,
                "I could not understand that. Please speak clearly and try again.",
                "मैं समझ नहीं पाया। कृपया स्पष्ट बोलें और दोबारा कोशिश करें।"
            )
            SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> pick(
                language,
                "No speech was detected. Tap the microphone to try again.",
                "कोई आवाज़ नहीं सुनाई दी। दोबारा प्रयास करने के लिए माइक दबाएं।"
            )
            SpeechRecognizer.ERROR_AUDIO -> pick(
                language,
                "Microphone audio error. Check that no other app is recording.",
                "माइक्रोफ़ोन ऑडियो त्रुटि। जांचें कि कोई अन्य ऐप रिकॉर्डिंग नहीं कर रहा।"
            )
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> pick(
                language,
                "Microphone permission is required for voice commands.",
                "वॉइस कमांड के लिए माइक्रोफ़ोन अनुमति आवश्यक है।"
            )
            SpeechRecognizer.ERROR_NETWORK,
            SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> pick(
                language,
                "Offline speech pack is unavailable for this language. Please connect to the internet or download offline speech data.",
                "इस भाषा का ऑफ़लाइन स्पीच पैक उपलब्ध नहीं है। कृपया इंटरनेट से जुड़ें या ऑफ़लाइन भाषा डेटा डाउनलोड करें।"
            )
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> pick(
                language,
                "Voice recognizer is busy. Please wait a moment.",
                "वॉइस रिकग्निशन व्यस्त है। कृपया थोड़ी देर प्रतीक्षा करें।"
            )
            else -> pick(
                language,
                "Speech recognition failed. Please try again.",
                "वॉइस रिकग्निशन विफल रहा। कृपया पुनः प्रयास करें।"
            )
        }
    }
}
