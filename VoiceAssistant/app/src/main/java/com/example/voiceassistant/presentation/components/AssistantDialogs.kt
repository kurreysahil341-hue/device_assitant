package com.example.voiceassistant.presentation.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.voiceassistant.domain.model.AssistantLanguage
import com.example.voiceassistant.domain.model.PendingCallRequest
import com.example.voiceassistant.presentation.viewmodel.ContactSelectionUiState
import com.example.voiceassistant.presentation.viewmodel.PermissionPromptState
import com.example.voiceassistant.utils.BilingualTextProvider.pick

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ContactSelectionSheet(
    state: ContactSelectionUiState,
    language: AssistantLanguage,
    onSelectNumber: (displayName: String, phoneNumber: String) -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp)
        ) {
            Text(
                text = pick(
                    language,
                    "Select a contact for \"${state.query}\"",
                    "\"${state.query}\" के लिए कॉन्टैक्ट चुनें"
                ),
                style = MaterialTheme.typography.titleLarge
            )
            Spacer(modifier = Modifier.height(12.dp))
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                items(state.matches, key = { it.id }) { contact ->
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Person,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = contact.displayName,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            contact.phoneNumbers.forEachIndexed { index, phone ->
                                if (index > 0) {
                                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            onSelectNumber(contact.displayName, phone.number)
                                        }
                                        .padding(vertical = 8.dp)
                                ) {
                                    Column {
                                        Text(
                                            text = phone.number,
                                            style = MaterialTheme.typography.bodyLarge
                                        )
                                        Text(
                                            text = phone.label,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Icon(
                                        imageVector = Icons.Rounded.Call,
                                        contentDescription = "Select ${phone.number}",
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

@Composable
fun CallConfirmationDialog(
    request: PendingCallRequest,
    language: AssistantLanguage,
    preferDirectCall: Boolean,
    onConfirmDirectCall: () -> Unit,
    onOpenDialerFallback: () -> Unit,
    onRequestCallPermission: () -> Unit,
    onDismiss: () -> Unit
) {
    val canDirectCall = preferDirectCall && request.hasCallPermission
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Rounded.Call,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        title = {
            Text(
                text = pick(language, "Confirm Phone Call", "फ़ोन कॉल की पुष्टि करें")
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = if (request.displayName != null) {
                        "${request.displayName}\n${request.phoneNumber}"
                    } else {
                        request.phoneNumber
                    },
                    style = MaterialTheme.typography.titleMedium
                )
                if (!request.hasCallPermission && preferDirectCall) {
                    Text(
                        text = pick(
                            language,
                            "Direct call permission is not granted. You can open the dialer immediately, or grant Call Phone permission for direct calling.",
                            "डायरेक्ट कॉल अनुमति नहीं दी गई है। आप तुरंत डायलर खोल सकते हैं या सीधे कॉल के लिए अनुमति दे सकते हैं।"
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = {
            if (canDirectCall) {
                Button(onClick = onConfirmDirectCall) {
                    Text(pick(language, "Call Now", "अभी कॉल करें"))
                }
            } else {
                Button(onClick = onOpenDialerFallback) {
                    Text(pick(language, "Open Dialer", "डायलर खोलें"))
                }
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!request.hasCallPermission && preferDirectCall) {
                    OutlinedButton(onClick = onRequestCallPermission) {
                        Text(pick(language, "Allow Direct Call", "सीधी कॉल अनुमति"))
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text(pick(language, "Cancel", "रद्द करें"))
                }
            }
        }
    )
}

@Composable
fun PermissionRationaleDialog(
    prompt: PermissionPromptState,
    language: AssistantLanguage,
    onProceedPermission: () -> Unit,
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = prompt.title) },
        text = { Text(text = prompt.rationale) },
        confirmButton = {
            if (prompt.isPermanentlyDenied) {
                Button(onClick = onOpenSettings) {
                    Text(pick(language, "Open App Settings", "ऐप सेटिंग्स खोलें"))
                }
            } else {
                Button(onClick = onProceedPermission) {
                    Text(pick(language, "Continue", "जारी रखें"))
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(pick(language, "Not Now", "अभी नहीं"))
            }
        }
    )
}
