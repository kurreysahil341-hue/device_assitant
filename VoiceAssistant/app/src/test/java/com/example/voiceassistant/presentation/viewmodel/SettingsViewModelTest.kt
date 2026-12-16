package com.example.voiceassistant.presentation.viewmodel

import com.example.voiceassistant.MainDispatcherRule
import com.example.voiceassistant.domain.model.AssistantLanguage
import com.example.voiceassistant.domain.model.AssistantSettings
import com.example.voiceassistant.domain.model.SecurityAssessment
import com.example.voiceassistant.domain.repository.DeviceSecurityChecker
import com.example.voiceassistant.domain.repository.HistoryRepository
import com.example.voiceassistant.domain.repository.SettingsRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val settingsFlow = MutableStateFlow(AssistantSettings())
    private lateinit var settingsRepository: SettingsRepository
    private lateinit var historyRepository: HistoryRepository
    private lateinit var deviceSecurityChecker: DeviceSecurityChecker
    private lateinit var viewModel: SettingsViewModel

    @Before
    fun setup() {
        settingsRepository = mockk(relaxed = true) {
            every { settings } returns settingsFlow
        }
        historyRepository = mockk(relaxed = true)
        deviceSecurityChecker = mockk {
            every { assess() } returns SecurityAssessment(isSecureStorageAvailable = true)
        }
        viewModel = SettingsViewModel(
            settingsRepository = settingsRepository,
            historyRepository = historyRepository,
            deviceSecurityChecker = deviceSecurityChecker
        )
    }

    @Test
    fun `setAiBackendUrl updates saveFeedback for valid HTTPS and invalid URLs`() = runTest {
        coEvery { settingsRepository.setAiBackendUrl("https://api.example.com/ai") } returns true
        viewModel.setAiBackendUrl("https://api.example.com/ai")
        assertEquals(SecureSaveFeedback.UrlSaved, viewModel.saveFeedback.value)

        coEvery { settingsRepository.setAiBackendUrl("http://insecure.example.com") } returns false
        viewModel.setAiBackendUrl("http://insecure.example.com")
        assertEquals(SecureSaveFeedback.InvalidHttpsUrl, viewModel.saveFeedback.value)
    }

    @Test
    fun `setLanguage and clearHistory delegate cleanly to repositories`() = runTest {
        viewModel.setLanguage(AssistantLanguage.HINDI)
        coVerify { settingsRepository.setPreferredLanguage(AssistantLanguage.HINDI) }

        viewModel.clearHistory()
        verify { historyRepository.clearHistory() }
    }
}
