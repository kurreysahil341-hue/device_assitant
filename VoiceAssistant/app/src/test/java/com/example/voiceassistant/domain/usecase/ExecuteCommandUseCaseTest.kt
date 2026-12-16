package com.example.voiceassistant.domain.usecase

import android.Manifest
import com.example.voiceassistant.domain.intent.CommandProcessor
import com.example.voiceassistant.domain.model.AssistantLanguage
import com.example.voiceassistant.domain.model.AssistantSettings
import com.example.voiceassistant.domain.model.CommandExecutionResult
import com.example.voiceassistant.domain.model.ContactMatch
import com.example.voiceassistant.domain.model.NetworkState
import com.example.voiceassistant.domain.model.PhoneNumberEntry
import com.example.voiceassistant.domain.model.SystemAppTarget
import com.example.voiceassistant.domain.repository.ContactRepository
import com.example.voiceassistant.domain.repository.ContactSearchResult
import com.example.voiceassistant.domain.repository.NetworkRepository
import com.example.voiceassistant.domain.repository.OfflineCommandRepository
import com.example.voiceassistant.domain.repository.OnlineAIRepository
import com.example.voiceassistant.domain.repository.OnlineAIResult
import com.example.voiceassistant.domain.repository.SettingsRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ExecuteCommandUseCaseTest {

    private val processor = CommandProcessor()
    private val networkStateFlow = MutableStateFlow(NetworkState(isConnected = false, hasInternet = false))
    private val settingsFlow = MutableStateFlow(
        AssistantSettings(
            preferredLanguage = AssistantLanguage.ENGLISH,
            aiBackendUrl = "https://example.com/ai"
        )
    )

    private lateinit var networkRepository: NetworkRepository
    private lateinit var contactRepository: ContactRepository
    private lateinit var offlineCommandRepository: OfflineCommandRepository
    private lateinit var onlineAIRepository: OnlineAIRepository
    private lateinit var settingsRepository: SettingsRepository
    private lateinit var useCase: ExecuteCommandUseCase

    @Before
    fun setup() {
        networkRepository = mockk(relaxed = true) {
            every { networkState } returns networkStateFlow
        }
        contactRepository = mockk()
        offlineCommandRepository = mockk()
        onlineAIRepository = mockk()
        settingsRepository = mockk {
            every { settings } returns settingsFlow
        }

        useCase = ExecuteCommandUseCase(
            commandProcessor = processor,
            networkRepository = networkRepository,
            contactRepository = contactRepository,
            offlineCommandRepository = offlineCommandRepository,
            onlineAIRepository = onlineAIRepository,
            settingsRepository = settingsRepository
        )
    }

    @Test
    fun `offline local app command routes to offline repository and never calls online AI`() = runTest {
        every {
            offlineCommandRepository.launchSystemApp(SystemAppTarget.YOUTUBE, "YouTube", AssistantLanguage.ENGLISH)
        } returns CommandExecutionResult.SpokenResponse("Opening YouTube.", isOffline = true)

        val (_, result) = useCase("Open YouTube")

        assertTrue(result is CommandExecutionResult.SpokenResponse)
        assertTrue((result as CommandExecutionResult.SpokenResponse).isOffline)
        coVerify(exactly = 0) { onlineAIRepository.askAssistant(any(), any(), any()) }
    }

    @Test
    fun `offline mode blocks online AI and web searches immediately without calling AI backend`() = runTest {
        networkStateFlow.value = NetworkState(isConnected = false, hasInternet = false)

        val (_, aiResult) = useCase("Tell me a fun fact about space")
        val (_, webResult) = useCase("Search Google for Android")

        assertTrue(aiResult is CommandExecutionResult.OfflineUnsupported)
        assertTrue(webResult is CommandExecutionResult.OfflineUnsupported)
        coVerify(exactly = 0) { onlineAIRepository.askAssistant(any(), any(), any()) }
    }

    @Test
    fun `online AI command routes to OnlineAIRepository when internet is available`() = runTest {
        networkStateFlow.value = NetworkState(isConnected = true, hasInternet = true, isWifi = true)
        coEvery {
            onlineAIRepository.askAssistant("What is Kotlin", AssistantLanguage.ENGLISH, "https://example.com/ai")
        } returns OnlineAIResult.Success("Kotlin is a modern JVM language.")

        val (_, result) = useCase("What is Kotlin")

        assertTrue(result is CommandExecutionResult.SpokenResponse)
        assertEquals("Kotlin is a modern JVM language.", (result as CommandExecutionResult.SpokenResponse).message)
    }

    @Test
    fun `calling contact returns NeedsContactSelection when multiple matches exist`() = runTest {
        coEvery { contactRepository.searchContacts("Rahul") } returns ContactSearchResult.Success(
            listOf(
                ContactMatch("1", "Rahul Sharma", listOf(PhoneNumberEntry("9876543210"))),
                ContactMatch("2", "Rahul Verma", listOf(PhoneNumberEntry("9123456780")))
            )
        )

        val (_, result) = useCase("Call Rahul")

        assertTrue(result is CommandExecutionResult.NeedsContactSelection)
        assertEquals(2, (result as CommandExecutionResult.NeedsContactSelection).matches.size)
    }

    @Test
    fun `calling single contact requests confirmation instead of silent calling`() = runTest {
        coEvery { contactRepository.searchContacts("Rahul") } returns ContactSearchResult.Success(
            listOf(ContactMatch("1", "Rahul Sharma", listOf(PhoneNumberEntry("9876543210"))))
        )
        every { offlineCommandRepository.hasCallPhonePermission() } returns true

        val (_, result) = useCase("Call Rahul")

        assertTrue(result is CommandExecutionResult.NeedsCallConfirmation)
        val confirm = result as CommandExecutionResult.NeedsCallConfirmation
        assertEquals("Rahul Sharma", confirm.request.displayName)
        assertEquals("9876543210", confirm.request.phoneNumber)
    }

    @Test
    fun `calling contact requests READ_CONTACTS when permission denied`() = runTest {
        coEvery { contactRepository.searchContacts("Rahul") } returns ContactSearchResult.PermissionDenied

        val (_, result) = useCase("Call Rahul")

        assertTrue(result is CommandExecutionResult.NeedsPermission)
        assertEquals(Manifest.permission.READ_CONTACTS, (result as CommandExecutionResult.NeedsPermission).permission)
    }

    @Test
    fun `incoming call pickup and reject route to offline repository`() = runTest {
        every { offlineCommandRepository.answerIncomingCall(AssistantLanguage.ENGLISH) } returns
            CommandExecutionResult.SpokenResponse("Picking up.", isOffline = true)
        every { offlineCommandRepository.rejectIncomingCall(AssistantLanguage.ENGLISH) } returns
            CommandExecutionResult.SpokenResponse("Call rejected.", isOffline = true)

        val (_, pickupResult) = useCase("pickup")
        val (_, rejectResult) = useCase("reject call")

        assertTrue(pickupResult is CommandExecutionResult.SpokenResponse)
        assertEquals("Picking up.", (pickupResult as CommandExecutionResult.SpokenResponse).message)
        assertTrue(rejectResult is CommandExecutionResult.SpokenResponse)
        assertEquals("Call rejected.", (rejectResult as CommandExecutionResult.SpokenResponse).message)
    }

    @Test
    fun `offline time and date query routes to offline repository without network`() = runTest {
        networkStateFlow.value = NetworkState(isConnected = false, hasInternet = false)
        every { offlineCommandRepository.getTimeDate(AssistantLanguage.ENGLISH) } returns
            CommandExecutionResult.SpokenResponse("It's 7:30 PM, Tue 15 Dec.", isOffline = true)

        val (_, result) = useCase("time kya hua")

        assertTrue(result is CommandExecutionResult.SpokenResponse)
        assertTrue((result as CommandExecutionResult.SpokenResponse).isOffline)
        coVerify(exactly = 0) { onlineAIRepository.askAssistant(any(), any(), any()) }
    }
}
