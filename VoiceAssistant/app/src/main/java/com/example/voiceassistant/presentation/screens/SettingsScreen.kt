package com.example.voiceassistant.presentation.screens

import android.Manifest
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.voiceassistant.domain.model.AssistantLanguage
import com.example.voiceassistant.domain.model.AssistantSettings
import com.example.voiceassistant.domain.model.SecurityAssessment
import com.example.voiceassistant.presentation.theme.StatusOfflineAmber
import com.example.voiceassistant.presentation.theme.blueGradientBrush
import com.example.voiceassistant.presentation.viewmodel.PermissionUiState
import com.example.voiceassistant.presentation.viewmodel.SecureSaveFeedback
import com.example.voiceassistant.utils.BilingualTextProvider.pick

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    settings: AssistantSettings,
    permissionState: PermissionUiState,
    securityAssessment: SecurityAssessment,
    saveFeedback: SecureSaveFeedback,
    onBack: () -> Unit,
    onLanguageSelected: (AssistantLanguage) -> Unit,
    onSaveBackendUrl: (String) -> Unit,
    onSaveAuthToken: (String) -> Unit,
    onClearSecureSecrets: () -> Unit,
    onClearFeedback: () -> Unit,
    onAutoSpeakChanged: (Boolean) -> Unit,
    onPreferDirectCallChanged: (Boolean) -> Unit,
    onThemeModeChanged: (Boolean?) -> Unit,
    onRequestPermission: (String) -> Unit,
    onOpenAppSettings: () -> Unit,
    onClearHistory: () -> Unit,
    modifier: Modifier = Modifier,
    onWakeWordChanged: (Boolean) -> Unit = {}
) {
    val language = settings.preferredLanguage
    val darkTheme = settings.darkModeOverride ?: isSystemInDarkTheme()
    var urlInput by remember(settings.aiBackendUrl) { mutableStateOf(settings.aiBackendUrl) }
    var tokenInput by remember { mutableStateOf("") }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(blueGradientBrush(darkTheme))
            .statusBarsPadding()
    ) {
        TopAppBar(
            title = {
                Text(pick(language, "Assistant Settings", "सहायक सेटिंग्स"))
            },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back"
                    )
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = Color.Transparent
            )
        )

        Column(
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 8.dp)
        ) {
            // Security & Device Integrity Card
            SettingsSectionCard(title = pick(language, "Security & Integrity", "सुरक्षा और अखंडता")) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = if (securityAssessment.hasWarnings) {
                            Icons.Rounded.WarningAmber
                        } else {
                            Icons.Rounded.Security
                        },
                        contentDescription = null,
                        tint = if (securityAssessment.hasWarnings) {
                            StatusOfflineAmber
                        } else {
                            MaterialTheme.colorScheme.primary
                        }
                    )
                    Text(
                        text = when {
                            securityAssessment.isTamperSuspected -> pick(
                                language,
                                "Tamper or release-debugger flag detected. Online token transmission is blocked.",
                                "टेम्पर या डीबगर चेतावनी पाई गई। ऑनलाइन टोकन भेजना अवरुद्ध है।"
                            )
                            securityAssessment.isDeviceRooted -> pick(
                                language,
                                "Device appears rooted. Exercise caution with sensitive voice tokens.",
                                "डिवाइस रूटेड प्रतीत होता है। संवेदनशील टोकन के साथ सावधानी बरतें।"
                            )
                            !securityAssessment.isSecureStorageAvailable -> pick(
                                language,
                                "Android Keystore encrypted storage is unavailable on this device.",
                                "इस डिवाइस पर एन्क्रिप्टेड Keystore स्टोरेज उपलब्ध नहीं है।"
                            )
                            else -> pick(
                                language,
                                "HTTPS-only transport, R8 protection, and Keystore-backed EncryptedSharedPreferences are active.",
                                "HTTPS-केवल नेटवर्क, R8 सुरक्षा, और Keystore-आधारित एन्क्रिप्टेड स्टोरेज सक्रिय है।"
                            )
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (securityAssessment.hasWarnings) {
                            StatusOfflineAmber
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
            }

            // Language Card
            SettingsSectionCard(title = pick(language, "Voice Language", "आवाज़ की भाषा")) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    AssistantLanguage.entries.forEach { lang ->
                        FilterChip(
                            selected = settings.preferredLanguage == lang,
                            onClick = { onLanguageSelected(lang) },
                            label = { Text(lang.displayName) }
                        )
                    }
                }
            }

            // Behavior Toggles
            SettingsSectionCard(title = pick(language, "Voice & Calling", "वॉइस और कॉलिंग")) {
                ToggleSettingRow(
                    title = pick(language, "Speak Responses Automatically", "उत्तर अपने आप बोलकर सुनाएं"),
                    subtitle = pick(
                        language,
                        "Use Text-to-Speech for command feedback",
                        "कमांड उत्तर सुनाने के लिए टेक्स्ट-टू-स्पीच का उपयोग करें"
                    ),
                    checked = settings.autoSpeakResponses,
                    onCheckedChange = onAutoSpeakChanged
                )
                Spacer(modifier = Modifier.height(10.dp))
                ToggleSettingRow(
                    title = pick(language, "Direct Calling (ACTION_CALL)", "डायरेक्ट कॉलिंग (ACTION_CALL)"),
                    subtitle = pick(
                        language,
                        "Place confirmed calls directly when granted; otherwise open dialer",
                        "अनुमति होने पर पुष्टि के बाद सीधे कॉल करें; अन्यथा डायलर खोलें"
                    ),
                    checked = settings.preferDirectCall,
                    onCheckedChange = onPreferDirectCallChanged
                )
                Spacer(modifier = Modifier.height(10.dp))
                ToggleSettingRow(
                    title = pick(
                        language,
                        "Background Wake Word (\"Hey Naina\")",
                        "बैकग्राउंड वेक वर्ड (\"Hey Naina\")"
                    ),
                    subtitle = pick(
                        language,
                        "Keep listening in background offline & online and activate on \"Hey Naina\"",
                        "ऑफ़लाइन और ऑनलाइन बैकग्राउंड में सुनते रहें और \"Hey Naina\" बोलने पर सक्रिय हों"
                    ),
                    checked = settings.wakeWordEnabled,
                    onCheckedChange = onWakeWordChanged
                )
            }

            // Online AI Backend & Encrypted Token Card
            SettingsSectionCard(title = pick(language, "Online AI Backend (Encrypted)", "ऑनलाइन AI बैकएंड (एन्क्रिप्टेड)")) {
                Text(
                    text = pick(
                        language,
                        "HTTPS-only is enforced. Backend URL and optional Bearer token are stored inside Android Keystore-backed EncryptedSharedPreferences.",
                        "केवल HTTPS की अनुमति है। बैकएंड URL और वैकल्पिक टोकन Keystore-आधारित एन्क्रिप्टेड स्टोरेज में सुरक्षित रहते हैं।"
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedTextField(
                    value = urlInput,
                    onValueChange = {
                        urlInput = it
                        onClearFeedback()
                    },
                    label = { Text("https://your-backend.example.com/api/assistant") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                val feedbackMessage = when (saveFeedback) {
                    SecureSaveFeedback.Idle -> null
                    SecureSaveFeedback.UrlSaved -> pick(language, "HTTPS URL saved securely.", "HTTPS URL सुरक्षित रूप से सहेजा गया।")
                    SecureSaveFeedback.InvalidHttpsUrl -> pick(language, "Invalid URL. Must start with https:// and have a valid host.", "अमान्य URL। https:// से शुरू होना आवश्यक है।")
                    SecureSaveFeedback.TokenSaved -> pick(language, "Token encrypted and saved.", "टोकन एन्क्रिप्ट करके सहेजा गया।")
                    SecureSaveFeedback.SecretsCleared -> pick(language, "Stored secrets cleared.", "सहेजे गए सीक्रेट हटा दिए गए।")
                    SecureSaveFeedback.StorageUnavailable -> pick(language, "Encrypted storage unavailable on this device.", "इस डिवाइस पर एन्क्रिप्टेड स्टोरेज उपलब्ध नहीं है।")
                }

                Spacer(modifier = Modifier.height(8.dp))
                Button(onClick = { onSaveBackendUrl(urlInput) }) {
                    Text(pick(language, "Save HTTPS URL", "HTTPS URL सहेजें"))
                }
                if (feedbackMessage != null &&
                    (saveFeedback == SecureSaveFeedback.UrlSaved ||
                        saveFeedback == SecureSaveFeedback.InvalidHttpsUrl)
                ) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = feedbackMessage,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (saveFeedback == SecureSaveFeedback.InvalidHttpsUrl) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.primary
                        }
                    )
                }

                Spacer(modifier = Modifier.height(14.dp))
                OutlinedTextField(
                    value = tokenInput,
                    onValueChange = {
                        tokenInput = it
                        onClearFeedback()
                    },
                    label = {
                        Text(
                            if (settings.hasAuthToken) {
                                pick(language, "Bearer Token (Configured — enter to replace)", "टोकन सहेजा गया (बदलने के लिए दर्ज करें)")
                            } else {
                                pick(language, "Optional Bearer Auth Token", "वैकल्पिक Bearer Auth टोकन")
                            }
                        )
                    },
                    leadingIcon = {
                        Icon(imageVector = Icons.Rounded.Lock, contentDescription = null)
                    },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = {
                            onSaveAuthToken(tokenInput)
                            tokenInput = ""
                        },
                        enabled = tokenInput.isNotBlank()
                    ) {
                        Text(pick(language, "Save Token", "टोकन सहेजें"))
                    }
                    if (settings.hasAuthToken || settings.aiBackendUrl.isNotBlank()) {
                        TextButton(onClick = {
                            tokenInput = ""
                            onClearSecureSecrets()
                        }) {
                            Text(pick(language, "Clear Secrets", "सीक्रेट हटाएं"))
                        }
                    }
                }

                if (feedbackMessage != null &&
                    saveFeedback != SecureSaveFeedback.UrlSaved &&
                    saveFeedback != SecureSaveFeedback.InvalidHttpsUrl
                ) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = feedbackMessage,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (saveFeedback == SecureSaveFeedback.StorageUnavailable) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.primary
                        }
                    )
                }
            }

            // Theme Mode
            SettingsSectionCard(title = pick(language, "Appearance", "थीम")) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = settings.darkModeOverride == null,
                        onClick = { onThemeModeChanged(null) },
                        label = { Text(pick(language, "System", "सिस्टम")) }
                    )
                    FilterChip(
                        selected = settings.darkModeOverride == false,
                        onClick = { onThemeModeChanged(false) },
                        label = { Text(pick(language, "Light", "लाइट")) }
                    )
                    FilterChip(
                        selected = settings.darkModeOverride == true,
                        onClick = { onThemeModeChanged(true) },
                        label = { Text(pick(language, "Dark", "डार्क")) }
                    )
                }
            }

            // Permissions Overview
            SettingsSectionCard(title = pick(language, "Permissions", "अनुमतियाँ")) {
                PermissionStatusRow(
                    name = pick(language, "Microphone (RECORD_AUDIO)", "माइक्रोफ़ोन (RECORD_AUDIO)"),
                    granted = permissionState.snapshot.recordAudioGranted,
                    language = language,
                    onGrantClick = { onRequestPermission(Manifest.permission.RECORD_AUDIO) }
                )
                Spacer(modifier = Modifier.height(8.dp))
                PermissionStatusRow(
                    name = pick(language, "Contacts (READ_CONTACTS)", "कॉन्टैक्ट्स (READ_CONTACTS)"),
                    granted = permissionState.snapshot.readContactsGranted,
                    language = language,
                    onGrantClick = { onRequestPermission(Manifest.permission.READ_CONTACTS) }
                )
                Spacer(modifier = Modifier.height(8.dp))
                PermissionStatusRow(
                    name = pick(language, "Phone Call (CALL_PHONE)", "फ़ोन कॉल (CALL_PHONE)"),
                    granted = permissionState.snapshot.callPhoneGranted,
                    language = language,
                    onGrantClick = { onRequestPermission(Manifest.permission.CALL_PHONE) }
                )
                Spacer(modifier = Modifier.height(8.dp))
                PermissionStatusRow(
                    name = pick(
                        language,
                        "Incoming Call Detect (READ_PHONE_STATE)",
                        "कॉल पहचान (READ_PHONE_STATE)"
                    ),
                    granted = permissionState.snapshot.readPhoneStateGranted,
                    language = language,
                    onGrantClick = { onRequestPermission(Manifest.permission.READ_PHONE_STATE) }
                )
                Spacer(modifier = Modifier.height(8.dp))
                PermissionStatusRow(
                    name = pick(
                        language,
                        "Pick Up / Reject Call (ANSWER_PHONE_CALLS)",
                        "कॉल उठाएं / काटें (ANSWER_PHONE_CALLS)"
                    ),
                    granted = permissionState.snapshot.answerPhoneCallsGranted,
                    language = language,
                    onGrantClick = { onRequestPermission(Manifest.permission.ANSWER_PHONE_CALLS) }
                )
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedButton(onClick = onOpenAppSettings) {
                    Text(pick(language, "Open Android App Settings", "एंड्रॉइड ऐप सेटिंग्स खोलें"))
                }
            }

            // Data Management
            SettingsSectionCard(title = pick(language, "History", "इतिहास")) {
                OutlinedButton(onClick = onClearHistory) {
                    Text(pick(language, "Clear Command History", "कमांड इतिहास साफ़ करें"))
                }
            }

            // Creator & Features
            SettingsSectionCard(title = pick(language, "About & Features", "ऐप निर्माता और विशेषताएं")) {
                Text(
                    text = pick(language, "App Nirmata: Sahil Kurrey", "ऐप निर्माता: Sahil Kurrey"),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = pick(
                        language,
                        "• Smart voice calling with duplicate/fuzzy name check\n• Google Maps voice navigation\n• 1-hour continuous listening mode with Stop button\n• Offline apps, camera, time/date & network status\n• Bilingual Hindi & English voice + secure HTTPS AI backend",
                        "• स्मार्ट वॉइस कॉलिंग (समान नाम पर पूछकर कॉल)\n• गूगल मैप्स वॉइस नेविगेशन\n• 1 घंटे का लगातार सुनने वाला मोड और Stop बटन\n• ऑफ़लाइन ऐप्स, कैमरा, समय/तारीख और इंटरनेट स्थिति\n• हिंदी और अंग्रेज़ी आवाज़ + सुरक्षित HTTPS AI बैकएंड"
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

@Composable
private fun SettingsSectionCard(
    title: String,
    content: @Composable () -> Unit
) {
    Card(
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f)
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(modifier = Modifier.height(10.dp))
            content()
        }
    }
}

@Composable
private fun ToggleSettingRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun PermissionStatusRow(
    name: String,
    granted: Boolean,
    language: AssistantLanguage,
    onGrantClick: () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = name, style = MaterialTheme.typography.bodyMedium)
            Text(
                text = if (granted) {
                    pick(language, "Granted", "अनुमति मिली")
                } else {
                    pick(language, "Not granted", "अनुमति नहीं")
                },
                style = MaterialTheme.typography.labelMedium,
                color = if (granted) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.error
                }
            )
        }
        if (!granted) {
            OutlinedButton(onClick = onGrantClick) {
                Text(pick(language, "Allow", "अनुमति दें"))
            }
        }
    }
}
