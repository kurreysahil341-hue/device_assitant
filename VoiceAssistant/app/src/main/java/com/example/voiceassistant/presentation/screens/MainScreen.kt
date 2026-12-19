package com.example.voiceassistant.presentation.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Hearing
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.voiceassistant.domain.model.AssistantLanguage
import com.example.voiceassistant.domain.model.AssistantStatus
import com.example.voiceassistant.presentation.components.AnimatedMicButton
import com.example.voiceassistant.presentation.components.AssistantStatusChip
import com.example.voiceassistant.presentation.components.CallConfirmationDialog
import com.example.voiceassistant.presentation.components.ContactSelectionSheet
import com.example.voiceassistant.presentation.components.HistoryCard
import com.example.voiceassistant.presentation.components.NetworkStatusBanner
import com.example.voiceassistant.presentation.components.PermissionRationaleDialog
import com.example.voiceassistant.presentation.components.VoiceWaveform
import com.example.voiceassistant.presentation.theme.StatusOfflineAmber
import com.example.voiceassistant.presentation.theme.blueGradientBrush
import com.example.voiceassistant.presentation.viewmodel.PermissionUiState
import com.example.voiceassistant.presentation.viewmodel.VoiceAssistantUiState
import com.example.voiceassistant.utils.BilingualTextProvider.pick

@Composable
fun MainScreen(
    uiState: VoiceAssistantUiState,
    permissionState: PermissionUiState,
    onMicClick: () -> Unit,
    onStopClick: () -> Unit,
    onToggleLanguage: () -> Unit,
    onOpenSettings: () -> Unit,
    onQuickCommandClick: (String) -> Unit,
    onClearHistory: () -> Unit,
    onClearError: () -> Unit,
    onContactSelected: (displayName: String, phoneNumber: String) -> Unit,
    onDismissContactSheet: () -> Unit,
    onConfirmDirectCall: () -> Unit,
    onOpenDialerFallback: () -> Unit,
    onRequestCallPermission: () -> Unit,
    onDismissCallDialog: () -> Unit,
    onProceedPermission: (String) -> Unit,
    onOpenAppSettings: () -> Unit,
    onDismissPermissionDialog: () -> Unit,
    modifier: Modifier = Modifier,
    isWakeServiceRunning: Boolean = false,
    onToggleWakeWord: () -> Unit = {},
    onStopAssistant: () -> Unit = {},
    onAnswerIncomingCall: () -> Unit = {},
    onRejectIncomingCall: () -> Unit = {}
) {
    val language = uiState.settings.preferredLanguage
    val darkTheme = uiState.settings.darkModeOverride ?: isSystemInDarkTheme()
    val gradient = blueGradientBrush(darkTheme)

    val quickSuggestions = if (language == AssistantLanguage.HINDI) {
        listOf(
            "इंटरनेट चेक करो",
            "कैमरा खोलो",
            "यूट्यूब खोलो",
            "व्हाट्सएप खोलो",
            "सेटिंग्स खोलो"
        )
    } else {
        listOf(
            "Is internet connected",
            "Open camera",
            "Open YouTube",
            "Open WhatsApp",
            "Open settings"
        )
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(gradient)
            .statusBarsPadding()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 18.dp)
        ) {
            // Top Bar
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp, bottom = 8.dp)
            ) {
                Column {
                    Text(
                        text = "Aether Voice",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    NetworkStatusBanner(
                        networkState = uiState.networkState,
                        language = language
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(
                        onClick = onToggleLanguage,
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.primaryContainer
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Translate,
                                contentDescription = "Switch language",
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = if (language == AssistantLanguage.ENGLISH) "EN" else "HI",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }

                    IconButton(onClick = onOpenSettings) {
                        Icon(
                            imageVector = Icons.Rounded.Settings,
                            contentDescription = "Settings",
                            tint = MaterialTheme.colorScheme.onBackground
                        )
                    }
                }
            }

            if (uiState.securityAssessment.hasWarnings) {
                Surface(
                    color = StatusOfflineAmber.copy(alpha = 0.16f),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.WarningAmber,
                            contentDescription = null,
                            tint = StatusOfflineAmber,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = if (uiState.securityAssessment.isTamperSuspected) {
                                pick(
                                    language,
                                    "Integrity check warning: Online AI tokens are disabled.",
                                    "सुरक्षा चेतावनी: ऑनलाइन AI टोकन अक्षम हैं।"
                                )
                            } else {
                                pick(
                                    language,
                                    "Security notice: Rooted environment or Keystore limitation detected.",
                                    "सुरक्षा सूचना: रूटेड डिवाइस या Keystore सीमा पाई गई।"
                                )
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = StatusOfflineAmber
                        )
                    }
                }
            }

            if (uiState.isIncomingCallRinging) {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 10.dp)
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text(
                            text = pick(
                                language,
                                "Incoming Call • Naina Active",
                                "कॉल आ रही है • नैना सक्रिय"
                            ),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = pick(
                                language,
                                "Say \"Pick up\" or \"Reject\"",
                                "\"उठाओ\" या \"काट दो\" बोलें"
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(onClick = onAnswerIncomingCall) {
                                Icon(
                                    imageVector = Icons.Rounded.Call,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(pick(language, " Pick Up", " उठाएं"))
                            }
                            OutlinedButton(onClick = onRejectIncomingCall) {
                                Icon(
                                    imageVector = Icons.Rounded.CallEnd,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(pick(language, " Reject", " काटें"))
                            }
                        }
                    }
                }
            }

            // Voice Stage Card
            Card(
                shape = RoundedCornerShape(28.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.78f)
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 20.dp)
                ) {
                    AssistantStatusChip(
                        status = uiState.status,
                        isOffline = uiState.networkState.isOffline,
                        language = language
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    val wakeActive = uiState.settings.wakeWordEnabled &&
                        permissionState.snapshot.recordAudioGranted &&
                        !uiState.isNainaSleeping
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Surface(
                            onClick = onToggleWakeWord,
                            shape = RoundedCornerShape(50),
                            color = if (wakeActive) {
                                MaterialTheme.colorScheme.secondaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant
                            }
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Hearing,
                                    contentDescription = null,
                                    tint = if (wakeActive) {
                                        MaterialTheme.colorScheme.onSecondaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = when {
                                        !uiState.settings.wakeWordEnabled -> pick(
                                            language,
                                            "Wake-Up Mode: Off",
                                            "वेक-अप मोड: बंद"
                                        )
                                        !permissionState.snapshot.recordAudioGranted -> pick(
                                            language,
                                            "Enable Wake-Up Mode (Hey Naina)",
                                            "वेक-अप मोड चालू करें (Hey Naina)"
                                        )
                                        uiState.isNainaSleeping -> pick(
                                            language,
                                            "Wake-Up Mode: Paused • Say \"Hey Naina on\"",
                                            "वेक-अप मोड: बंद • \"Hey Naina on\" बोलें"
                                        )
                                        isWakeServiceRunning -> pick(
                                            language,
                                            "Wake-Up Mode: Active (1 Hr)",
                                            "वेक-अप मोड: सक्रिय (1 घंटा)"
                                        )
                                        else -> pick(
                                            language,
                                            "Wake-Up Mode: Ready (Hey Naina)",
                                            "वेक-अप मोड: तैयार (Hey Naina)"
                                        )
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (wakeActive) {
                                        MaterialTheme.colorScheme.onSecondaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                            }
                        }

                        if (uiState.settings.wakeWordEnabled ||
                            isWakeServiceRunning ||
                            uiState.status is AssistantStatus.Listening ||
                            uiState.status is AssistantStatus.Speaking
                        ) {
                            Surface(
                                onClick = onStopAssistant,
                                shape = RoundedCornerShape(50),
                                color = MaterialTheme.colorScheme.error
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Stop,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onError,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Text(
                                        text = pick(language, "Stop", "बंद करें"),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onError
                                    )
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    AnimatedMicButton(
                        status = uiState.status,
                        onClick = {
                            if (uiState.status is AssistantStatus.Speaking) {
                                onStopClick()
                            } else {
                                onMicClick()
                            }
                        }
                    )

                    Spacer(modifier = Modifier.height(10.dp))

                    VoiceWaveform(status = uiState.status)

                    Spacer(modifier = Modifier.height(12.dp))

                    val promptHeadline = when (val st = uiState.status) {
                        is AssistantStatus.Listening -> st.partialText.ifBlank {
                            pick(language, "Listening… speak now", "सुन रहा हूँ… अब बोलें")
                        }
                        is AssistantStatus.Processing ->
                            pick(language, "Processing your command…", "कमांड प्रोसेस हो रहा है…")
                        is AssistantStatus.Speaking -> st.text
                        is AssistantStatus.Error -> st.message
                        AssistantStatus.Idle -> uiState.lastResponseText.ifBlank {
                            pick(
                                language,
                                "Tap the microphone and speak in English or Hindi",
                                "माइक्रोफ़ोन दबाएं और हिंदी या अंग्रेज़ी में बोलें"
                            )
                        }
                    }

                    Text(
                        text = promptHeadline,
                        style = MaterialTheme.typography.bodyLarge,
                        textAlign = TextAlign.Center,
                        color = if (uiState.status is AssistantStatus.Error) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        }
                    )

                    AnimatedVisibility(visible = uiState.status is AssistantStatus.Error) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                            modifier = Modifier.padding(top = 6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ErrorOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(16.dp)
                            )
                            TextButton(onClick = onClearError) {
                                Text(pick(language, "Dismiss", "बंद करें"))
                            }
                        }
                    }

                    if (!permissionState.snapshot.recordAudioGranted) {
                        Text(
                            text = pick(
                                language,
                                "Microphone permission will be requested when you tap the mic.",
                                "माइक दबाने पर माइक्रोफ़ोन की अनुमति मांगी जाएगी।"
                            ),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(top = 6.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Quick voice command suggestions
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                items(quickSuggestions) { sample ->
                    AssistChip(
                        onClick = { onQuickCommandClick(sample) },
                        label = { Text(text = sample) }
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // History header
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = pick(language, "Command History", "कमांड इतिहास"),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onBackground
                )
                if (uiState.history.isNotEmpty()) {
                    TextButton(onClick = onClearHistory) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteSweep,
                            contentDescription = "Clear history",
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = pick(language, " Clear", " साफ़ करें"),
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }
            }

            // History list
            if (uiState.history.isEmpty()) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                ) {
                    Text(
                        text = pick(
                            language,
                            "Try saying \"Call Rahul\", \"Open YouTube\", \"Open Camera\", or \"Search Google for news\".",
                            "बोलकर देखें: \"राहुल को कॉल करो\", \"यूट्यूब खोलो\", \"कैमरा खोलो\", या \"गूगल पर न्यूज़ सर्च करो\"।"
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 24.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                ) {
                    items(uiState.history, key = { it.id }) { item ->
                        HistoryCard(item = item, language = language)
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = pick(language, "App Nirmata: Sahil Kurrey", "ऐप निर्माता: Sahil Kurrey"),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
            )
        }
    }

    // Contact Disambiguation Sheet
    uiState.contactSelectionState?.let { selectionState ->
        ContactSelectionSheet(
            state = selectionState,
            language = language,
            onSelectNumber = onContactSelected,
            onDismiss = onDismissContactSheet
        )
    }

    // Call Confirmation Dialog
    uiState.pendingCallRequest?.let { callRequest ->
        CallConfirmationDialog(
            request = callRequest,
            language = language,
            preferDirectCall = uiState.settings.preferDirectCall,
            onConfirmDirectCall = onConfirmDirectCall,
            onOpenDialerFallback = onOpenDialerFallback,
            onRequestCallPermission = onRequestCallPermission,
            onDismiss = onDismissCallDialog
        )
    }

    // Runtime Permission Rationale / Permanent Denial Dialog
    permissionState.activePrompt?.let { prompt ->
        PermissionRationaleDialog(
            prompt = prompt,
            language = language,
            onProceedPermission = { onProceedPermission(prompt.permission) },
            onOpenSettings = onOpenAppSettings,
            onDismiss = onDismissPermissionDialog
        )
    }
}
