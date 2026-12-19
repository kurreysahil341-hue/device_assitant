package com.example.voiceassistant

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.app.ActivityCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.example.voiceassistant.data.speech.WakeWordCoordinator
import com.example.voiceassistant.domain.intent.CommandProcessor
import com.example.voiceassistant.domain.model.AssistantStatus
import com.example.voiceassistant.domain.repository.NetworkRepository
import com.example.voiceassistant.presentation.screens.MainScreen
import com.example.voiceassistant.presentation.screens.SettingsScreen
import com.example.voiceassistant.presentation.theme.VoiceAssistantTheme
import com.example.voiceassistant.presentation.viewmodel.AssistantUiEvent
import com.example.voiceassistant.presentation.viewmodel.PermissionViewModel
import com.example.voiceassistant.presentation.viewmodel.SettingsViewModel
import com.example.voiceassistant.presentation.viewmodel.VoiceAssistantViewModel
import com.example.voiceassistant.service.WakeWordService
import com.example.voiceassistant.utils.BilingualTextProvider.pick
import com.example.voiceassistant.utils.InputSanitizer
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.delay
import javax.inject.Inject

private object Routes {
    const val MAIN = "main"
    const val SETTINGS = "settings"
}

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var networkRepository: NetworkRepository

    @Inject
    lateinit var wakeWordCoordinator: WakeWordCoordinator

    private val assistantViewModel: VoiceAssistantViewModel by viewModels()
    private val permissionViewModel: PermissionViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            val uiState by assistantViewModel.uiState.collectAsStateWithLifecycle()
            val permissionState by permissionViewModel.uiState.collectAsStateWithLifecycle()
            val isWakeServiceRunning by wakeWordCoordinator.isServiceRunning.collectAsStateWithLifecycle()
            val pendingWakeEvent by wakeWordCoordinator.pendingWakeEvent.collectAsStateWithLifecycle()
            val navController = rememberNavController()
            var pendingPermissionKey by remember { mutableStateOf<String?>(null) }

            val permissionLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.RequestPermission()
            ) { granted ->
                val permission = pendingPermissionKey ?: return@rememberLauncherForActivityResult
                pendingPermissionKey = null
                val shouldShowRationale = ActivityCompat.shouldShowRequestPermissionRationale(
                    this@MainActivity,
                    permission
                )
                permissionViewModel.onPermissionResult(
                    permission = permission,
                    granted = granted,
                    shouldShowRationale = shouldShowRationale,
                    language = uiState.settings.preferredLanguage
                )
                if (granted) {
                    assistantViewModel.onPermissionGrantedCallback(permission)
                    if (permission == Manifest.permission.RECORD_AUDIO) {
                        wakeWordCoordinator.playActivationChime()
                        assistantViewModel.startHandsFreeFromWake(
                            trailingCommand = "",
                            hasRecordAudioPermission = true,
                            listenDelayMs = 280L
                        )
                    }
                }
            }

            LaunchedEffect(uiState.settings.wakeWordEnabled, permissionState.snapshot.recordAudioGranted) {
                syncWakeWordService(
                    wakeEnabled = uiState.settings.wakeWordEnabled,
                    hasMicPermission = permissionState.snapshot.recordAudioGranted
                )
            }

            LaunchedEffect(pendingWakeEvent) {
                val event = pendingWakeEvent ?: return@LaunchedEffect
                wakeWordCoordinator.consumeWakeEvent(event.id)
                val hasMic = permissionViewModel.isGranted(Manifest.permission.RECORD_AUDIO)
                val isOffCmd = event.trailingCommand.isNotBlank() &&
                    CommandProcessor.isNainaOffCommand(event.trailingCommand)
                if (!event.chimePlayed && !isOffCmd) {
                    wakeWordCoordinator.playActivationChime()
                }
                assistantViewModel.startHandsFreeFromWake(
                    trailingCommand = event.trailingCommand,
                    hasRecordAudioPermission = hasMic,
                    listenDelayMs = if (event.trailingCommand.isBlank()) 320L else 0L
                )
            }

            LaunchedEffect(Unit) {
                assistantViewModel.events.collect { event ->
                    when (event) {
                        is AssistantUiEvent.LaunchActivity -> {
                            launchIntentSafely(event.intent) { errMsg ->
                                assistantViewModel.onLaunchActivityFailed(errMsg)
                            }
                        }

                        is AssistantUiEvent.RequestPermission -> {
                            permissionViewModel.requestFeaturePermission(
                                permission = event.permission,
                                language = uiState.settings.preferredLanguage,
                                customReason = event.reason
                            )
                        }
                    }
                }
            }

            val darkTheme = uiState.settings.darkModeOverride ?: isSystemInDarkTheme()

            VoiceAssistantTheme(darkTheme = darkTheme) {
                NavHost(
                    navController = navController,
                    startDestination = Routes.MAIN
                ) {
                    composable(Routes.MAIN) {
                        MainScreen(
                            uiState = uiState,
                            permissionState = permissionState,
                            onMicClick = {
                                val hasMic = permissionViewModel.isGranted(Manifest.permission.RECORD_AUDIO)
                                if (hasMic && uiState.status !is AssistantStatus.Listening) {
                                    wakeWordCoordinator.playActivationChime()
                                    assistantViewModel.startHandsFreeFromWake(
                                        trailingCommand = "",
                                        hasRecordAudioPermission = true,
                                        listenDelayMs = 280L
                                    )
                                } else {
                                    assistantViewModel.startListening(hasRecordAudioPermission = hasMic)
                                }
                            },
                            onStopClick = { assistantViewModel.stopListeningOrSpeaking() },
                            onToggleLanguage = { assistantViewModel.toggleLanguage() },
                            onOpenSettings = { navController.navigate(Routes.SETTINGS) },
                            onQuickCommandClick = { assistantViewModel.handleCommandText(it) },
                            onClearHistory = { assistantViewModel.clearHistory() },
                            onClearError = { assistantViewModel.clearError() },
                            onContactSelected = { name, number ->
                                assistantViewModel.onContactNumberSelected(name, number)
                            },
                            onDismissContactSheet = { assistantViewModel.dismissContactSelection() },
                            onConfirmDirectCall = {
                                assistantViewModel.onConfirmCall(forceDialerFallback = false)
                            },
                            onOpenDialerFallback = {
                                assistantViewModel.onConfirmCall(forceDialerFallback = true)
                            },
                            onRequestCallPermission = {
                                assistantViewModel.onRequestCallPermissionFromDialog()
                            },
                            onDismissCallDialog = { assistantViewModel.dismissCallConfirmation() },
                            onProceedPermission = { permission ->
                                permissionViewModel.markLaunchSystemPrompt(permission)
                                pendingPermissionKey = permission
                                permissionLauncher.launch(permission)
                            },
                            onOpenAppSettings = {
                                permissionViewModel.dismissPrompt()
                                openApplicationSettings()
                            },
                            onDismissPermissionDialog = { permissionViewModel.dismissPrompt() },
                            isWakeServiceRunning = isWakeServiceRunning,
                            onToggleWakeWord = {
                                val hasMic = permissionViewModel.isGranted(Manifest.permission.RECORD_AUDIO)
                                if (!hasMic) {
                                    permissionViewModel.requestFeaturePermission(
                                        permission = Manifest.permission.RECORD_AUDIO,
                                        language = uiState.settings.preferredLanguage
                                    )
                                } else {
                                    assistantViewModel.toggleWakeWord()
                                }
                            },
                            onStopAssistant = {
                                assistantViewModel.stopAssistantCompletely()
                                WakeWordService.stop(this@MainActivity)
                            },
                            onAnswerIncomingCall = { assistantViewModel.answerIncomingCall() },
                            onRejectIncomingCall = { assistantViewModel.rejectIncomingCall() }
                        )
                    }

                    composable(Routes.SETTINGS) {
                        val settingsViewModel: SettingsViewModel = hiltViewModel()
                        val settingsState by settingsViewModel.settings.collectAsStateWithLifecycle()
                        val securityAssessment by settingsViewModel.securityAssessment.collectAsStateWithLifecycle()
                        val saveFeedback by settingsViewModel.saveFeedback.collectAsStateWithLifecycle()

                        SettingsScreen(
                            settings = settingsState,
                            permissionState = permissionState,
                            securityAssessment = securityAssessment,
                            saveFeedback = saveFeedback,
                            onBack = { navController.popBackStack() },
                            onLanguageSelected = { settingsViewModel.setLanguage(it) },
                            onSaveBackendUrl = { settingsViewModel.setAiBackendUrl(it) },
                            onSaveAuthToken = { settingsViewModel.setAiAuthToken(it) },
                            onClearSecureSecrets = { settingsViewModel.clearSecureSecrets() },
                            onClearFeedback = { settingsViewModel.clearSaveFeedback() },
                            onAutoSpeakChanged = { settingsViewModel.setAutoSpeak(it) },
                            onPreferDirectCallChanged = { settingsViewModel.setPreferDirectCall(it) },
                            onThemeModeChanged = { settingsViewModel.setDarkModeOverride(it) },
                            onRequestPermission = { permission ->
                                permissionViewModel.requestFeaturePermission(
                                    permission = permission,
                                    language = settingsState.preferredLanguage
                                )
                            },
                            onOpenAppSettings = { openApplicationSettings() },
                            onClearHistory = { settingsViewModel.clearHistory() },
                            onWakeWordChanged = { enabled ->
                                if (enabled && !permissionViewModel.isGranted(Manifest.permission.RECORD_AUDIO)) {
                                    permissionViewModel.requestFeaturePermission(
                                        permission = Manifest.permission.RECORD_AUDIO,
                                        language = settingsState.preferredLanguage
                                    )
                                }
                                settingsViewModel.setWakeWordEnabled(enabled)
                            }
                        )
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        wakeWordCoordinator.setAppInForeground(true)
    }

    override fun onResume() {
        super.onResume()
        permissionViewModel.refreshPermissions()
        networkRepository.startMonitoring()
        networkRepository.refreshNetworkState()
        syncWakeWordService(
            wakeEnabled = assistantViewModel.uiState.value.settings.wakeWordEnabled,
            hasMicPermission = permissionViewModel.isGranted(Manifest.permission.RECORD_AUDIO)
        )
    }

    override fun onStop() {
        wakeWordCoordinator.setAppInForeground(false)
        super.onStop()
    }

    private fun syncWakeWordService(wakeEnabled: Boolean, hasMicPermission: Boolean) {
        if (wakeEnabled && hasMicPermission) {
            WakeWordService.start(this)
        } else {
            WakeWordService.stop(this)
        }
    }

    private fun launchIntentSafely(intent: Intent, onError: (String) -> Unit) {
        val language = assistantViewModel.uiState.value.settings.preferredLanguage
        if (!InputSanitizer.sanitizeAndValidateIntent(this, intent, packageManager)) {
            onError(
                pick(
                    language,
                    "Blocked unsafe or unavailable app action.",
                    "असुरक्षित या अनुपलब्ध ऐप कार्य को रोक दिया गया।"
                )
            )
            return
        }
        try {
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            onError(
                pick(
                    language,
                    "No compatible app found on this device to handle that action.",
                    "इस कार्य को पूरा करने के लिए डिवाइस पर कोई उपयुक्त ऐप नहीं मिला।"
                )
            )
        } catch (_: SecurityException) {
            onError(
                pick(
                    language,
                    "Permission is required to perform that action.",
                    "इस कार्य के लिए अनुमति आवश्यक है।"
                )
            )
        } catch (e: Exception) {
            onError(
                e.localizedMessage ?: pick(
                    language,
                    "Unable to launch the requested action.",
                    "अनुरोधित कार्य शुरू करने में असमर्थ।"
                )
            )
        }
    }

    private fun openApplicationSettings() {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", packageName, null)
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        launchIntentSafely(intent) {}
    }
}
