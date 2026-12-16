package com.example.voiceassistant.presentation.viewmodel

import android.content.Intent
import android.net.Uri
import app.cash.turbine.test
import com.example.voiceassistant.MainDispatcherRule
import com.example.voiceassistant.data.speech.SpeechEvent
import com.example.voiceassistant.data.speech.SpeechRecognitionManager
import com.example.voiceassistant.data.speech.TextToSpeechManager
import com.example.voiceassistant.data.speech.WakeWordCoordinator
import com.example.voiceassistant.domain.intent.CommandProcessor
import com.example.voiceassistant.domain.model.AssistantLanguage
import com.example.voiceassistant.domain.model.AssistantSettings
import com.example.voiceassistant.domain.model.AssistantStatus
import com.example.voiceassistant.domain.model.CommandExecutionResult
import com.example.voiceassistant.domain.model.NetworkState
import com.example.voiceassistant.domain.model.SecurityAssessment
import com.example.voiceassistant.domain.model.VoiceHistoryItem
import com.example.voiceassistant.domain.repository.ContactRepository
import com.example.voiceassistant.domain.repository.DeviceSecurityChecker
import com.example.voiceassistant.domain.repository.HistoryRepository
import com.example.voiceassistant.domain.repository.NetworkRepository
import com.example.voiceassistant.domain.repository.OfflineCommandRepository
import com.example.voiceassistant.domain.repository.OnlineAIRepository
import com.example.voiceassistant.domain.repository.SettingsRepository
import com.example.voiceassistant.domain.usecase.ExecuteCommandUseCase
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class VoiceAssistantViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val networkFlow = MutableStateFlow(NetworkState())
    private val settingsFlow = MutableStateFlow(AssistantSettings())
    private val historyFlow = MutableStateFlow<List<VoiceHistoryItem>>(emptyList())
    private val rmsFlow = MutableStateFlow(0f)
    private val speechEventsFlow = MutableSharedFlow<SpeechEvent>(extraBufferCapacity = 8)
    private val ttsSpeakingFlow = MutableStateFlow(false)
    private val ttsAvailableFlow = MutableStateFlow(true)

    private lateinit var networkRepository: NetworkRepository
    private lateinit var settingsRepository: SettingsRepository
    private lateinit var historyRepository: HistoryRepository
    private lateinit var offlineCommandRepository: OfflineCommandRepository
    private lateinit var contactRepository: ContactRepository
    private lateinit var onlineAIRepository: OnlineAIRepository
    private lateinit var speechManager: SpeechRecognitionManager
    private lateinit var ttsManager: TextToSpeechManager
    private lateinit var deviceSecurityChecker: DeviceSecurityChecker
    private lateinit var wakeWordCoordinator: WakeWordCoordinator
    private lateinit var viewModel: VoiceAssistantViewModel

    @Before
    fun setup() {
        networkRepository = mockk(relaxed = true) {
            every { networkState } returns networkFlow
        }
        settingsRepository = mockk(relaxed = true) {
            every { settings } returns settingsFlow
        }
        historyRepository = mockk(relaxed = true) {
            every { history } returns historyFlow
            every { addEntry(any(), any(), any(), any()) } answers {
                val item = VoiceHistoryItem(
                    id = "1",
                    query = firstArg(),
                    response = secondArg(),
                    isOffline = thirdArg(),
                    isError = arg(3)
                )
                historyFlow.value = listOf(item) + historyFlow.value
            }
        }
        offlineCommandRepository = mockk(relaxed = true)
        contactRepository = mockk(relaxed = true)
        onlineAIRepository = mockk(relaxed = true)
        speechManager = mockk(relaxed = true) {
            every { rmsDb } returns rmsFlow
            every { events } returns speechEventsFlow
        }
        ttsManager = mockk(relaxed = true) {
            every { isSpeaking } returns ttsSpeakingFlow
            every { isAvailable } returns ttsAvailableFlow
            every { speak(any(), any()) } returns true
        }
        deviceSecurityChecker = mockk {
            every { assess() } returns SecurityAssessment()
        }
        wakeWordCoordinator = WakeWordCoordinator()

        val useCase = ExecuteCommandUseCase(
            commandProcessor = CommandProcessor(),
            networkRepository = networkRepository,
            contactRepository = contactRepository,
            offlineCommandRepository = offlineCommandRepository,
            onlineAIRepository = onlineAIRepository,
            settingsRepository = settingsRepository
        )

        viewModel = VoiceAssistantViewModel(
            networkRepository = networkRepository,
            settingsRepository = settingsRepository,
            historyRepository = historyRepository,
            offlineCommandRepository = offlineCommandRepository,
            executeCommandUseCase = useCase,
            speechRecognitionManager = speechManager,
            textToSpeechManager = ttsManager,
            deviceSecurityChecker = deviceSecurityChecker,
            wakeWordCoordinator = wakeWordCoordinator
        )
    }

    @Test
    fun `offline command executes without network and speaks response`() = runTest {
        every { offlineCommandRepository.openCamera(AssistantLanguage.ENGLISH) } returns
            CommandExecutionResult.SpokenResponse(
                message = "Opening camera.",
                isOffline = true,
                launchIntent = Intent("android.media.action.IMAGE_CAPTURE")
            )

        viewModel.events.test {
            viewModel.handleCommandText("Open camera")
            val event = awaitItem()
            assertTrue(event is AssistantUiEvent.LaunchActivity)
            cancelAndIgnoreRemainingEvents()
        }

        verify { ttsManager.speak("Opening camera.", AssistantLanguage.ENGLISH) }
        assertEquals(1, viewModel.uiState.value.history.size)
        coVerify(exactly = 0) { onlineAIRepository.askAssistant(any(), any(), any()) }
    }

    @Test
    fun `confirming call emits LaunchActivity intent`() = runTest {
        every { offlineCommandRepository.hasCallPhonePermission() } returns true
        every { offlineCommandRepository.buildCallIntent("9876543210", true) } returns
            Intent(Intent.ACTION_CALL, Uri.parse("tel:9876543210"))

        viewModel.handleCommandText("Call 9876543210")
        assertNotNull(viewModel.uiState.value.pendingCallRequest)

        viewModel.events.test {
            viewModel.onConfirmCall(forceDialerFallback = false)
            val event = awaitItem()
            assertTrue(event is AssistantUiEvent.LaunchActivity)
            assertEquals(Intent.ACTION_CALL, (event as AssistantUiEvent.LaunchActivity).intent.action)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `network state updates propagate immediately to uiState`() = runTest {
        networkFlow.value = NetworkState(isConnected = true, hasInternet = true, isWifi = true)
        assertTrue(viewModel.uiState.value.networkState.isWifi)

        networkFlow.value = NetworkState(isConnected = false, hasInternet = false)
        assertTrue(viewModel.uiState.value.networkState.isOffline)
    }

    @Test
    fun `toggleLanguage calls settingsRepository`() = runTest {
        viewModel.toggleLanguage()
        coVerify { settingsRepository.setPreferredLanguage(AssistantLanguage.HINDI) }
    }

    @Test
    fun `speech error updates status to Error`() = runTest {
        speechEventsFlow.tryEmit(SpeechEvent.Error(7, "No match"))
        assertTrue(viewModel.uiState.value.status is AssistantStatus.Error)
    }

    @Test
    fun `Hey Naina band ho ja pauses assistant and Hey Naina on ho ja wakes it`() = runTest {
        viewModel.handleCommandText("Hey Naina band ho ja")
        assertTrue(wakeWordCoordinator.isNainaSleeping.value)
        assertTrue(viewModel.uiState.value.isNainaSleeping)

        viewModel.handleCommandText("Hey Naina on ho ja")
        assertTrue(!wakeWordCoordinator.isNainaSleeping.value)
        assertTrue(!viewModel.uiState.value.isNainaSleeping)
    }

    @Test
    fun `nahi nahi mid action cancels pending call and asks kya hua yaar`() = runTest {
        every { offlineCommandRepository.hasCallPhonePermission() } returns true
        viewModel.handleCommandText("Call 9876543210")
        assertNotNull(viewModel.uiState.value.pendingCallRequest)

        viewModel.handleCommandText("नहीं नहीं")
        assertEquals(null, viewModel.uiState.value.pendingCallRequest)
        verify { ttsManager.speak("क्या हुआ यार, क्या करूँ?", AssistantLanguage.HINDI) }
    }

    @Test
    fun `incoming call auto-activates Naina and pickup answers call`() = runTest {
        every { offlineCommandRepository.answerIncomingCall(AssistantLanguage.ENGLISH) } returns
            CommandExecutionResult.SpokenResponse("Picking up.", isOffline = true)

        wakeWordCoordinator.setAppInForeground(true)
        wakeWordCoordinator.setNainaSleeping(true)
        wakeWordCoordinator.setIncomingCallRinging(true)

        assertTrue(!wakeWordCoordinator.isNainaSleeping.value)
        assertTrue(viewModel.uiState.value.isIncomingCallRinging)
        verify { ttsManager.speak("Incoming call. Pick up?", AssistantLanguage.ENGLISH) }

        viewModel.handleCommandText("pickup")
        verify { offlineCommandRepository.answerIncomingCall(AssistantLanguage.ENGLISH) }
        assertTrue(!viewModel.uiState.value.isIncomingCallRinging)
    }

    @Test
    fun `hands-free resumes listening when TTS speak fails even if engine reports available`() = runTest {
        every { ttsManager.speak(any(), any()) } returns false
        every { offlineCommandRepository.getTimeDate(AssistantLanguage.ENGLISH) } returns
            CommandExecutionResult.SpokenResponse("It's 7:30 PM, Tue 15 Dec.", isOffline = true)

        viewModel.startHandsFreeFromWake(
            trailingCommand = "time kya hua",
            hasRecordAudioPermission = true
        )
        advanceTimeBy(350)

        verify { speechManager.startListening(AssistantLanguage.ENGLISH, any(), any()) }
    }
}
