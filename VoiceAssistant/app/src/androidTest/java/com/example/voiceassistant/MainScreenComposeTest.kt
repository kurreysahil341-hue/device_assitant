package com.example.voiceassistant

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import com.example.voiceassistant.domain.model.NetworkState
import com.example.voiceassistant.presentation.screens.MainScreen
import com.example.voiceassistant.presentation.theme.VoiceAssistantTheme
import com.example.voiceassistant.presentation.viewmodel.PermissionUiState
import com.example.voiceassistant.presentation.viewmodel.VoiceAssistantUiState
import org.junit.Rule
import org.junit.Test

class MainScreenComposeTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun mainScreenDisplaysVoiceControlsAndOfflineBadge() {
        composeRule.setContent {
            VoiceAssistantTheme {
                MainScreen(
                    uiState = VoiceAssistantUiState(
                        networkState = NetworkState(isConnected = false, hasInternet = false)
                    ),
                    permissionState = PermissionUiState(),
                    onMicClick = {},
                    onStopClick = {},
                    onToggleLanguage = {},
                    onOpenSettings = {},
                    onQuickCommandClick = {},
                    onClearHistory = {},
                    onClearError = {},
                    onContactSelected = { _, _ -> },
                    onDismissContactSheet = {},
                    onConfirmDirectCall = {},
                    onOpenDialerFallback = {},
                    onRequestCallPermission = {},
                    onDismissCallDialog = {},
                    onProceedPermission = {},
                    onOpenAppSettings = {},
                    onDismissPermissionDialog = {}
                )
            }
        }

        composeRule.onNodeWithText("Aether Voice").assertIsDisplayed()
        composeRule.onNodeWithText("Offline Mode").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Start voice command").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Settings").assertIsDisplayed()
    }
}
