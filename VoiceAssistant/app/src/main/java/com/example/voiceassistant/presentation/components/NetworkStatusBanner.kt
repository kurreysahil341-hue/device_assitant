package com.example.voiceassistant.presentation.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CellTower
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.example.voiceassistant.domain.model.AssistantLanguage
import com.example.voiceassistant.domain.model.AssistantStatus
import com.example.voiceassistant.domain.model.NetworkState
import com.example.voiceassistant.presentation.theme.StatusOfflineAmber
import com.example.voiceassistant.presentation.theme.StatusOnlineGreen
import com.example.voiceassistant.utils.BilingualTextProvider.pick

@Composable
fun NetworkStatusBanner(
    networkState: NetworkState,
    language: AssistantLanguage,
    modifier: Modifier = Modifier
) {
    val isOnline = networkState.hasInternet
    val containerColor by animateColorAsState(
        targetValue = when {
            isOnline -> StatusOnlineGreen.copy(alpha = 0.16f)
            else -> StatusOfflineAmber.copy(alpha = 0.18f)
        },
        label = "netContainer"
    )
    val contentColor by animateColorAsState(
        targetValue = when {
            isOnline -> StatusOnlineGreen
            else -> StatusOfflineAmber
        },
        label = "netContent"
    )

    val icon = when {
        networkState.hasInternet && networkState.isWifi -> Icons.Rounded.Wifi
        networkState.hasInternet && networkState.isMobileData -> Icons.Rounded.CellTower
        networkState.hasInternet -> Icons.Rounded.Public
        else -> Icons.Rounded.CloudOff
    }

    val label = when {
        networkState.hasInternet && networkState.isWifi ->
            pick(language, "Online • Wi-Fi", "ऑनलाइन • वाई-फाई")
        networkState.hasInternet && networkState.isMobileData ->
            pick(language, "Online • Mobile Data", "ऑनलाइन • मोबाइल डेटा")
        networkState.hasInternet ->
            pick(language, "Online", "ऑनलाइन")
        networkState.isConnected ->
            pick(language, "No Internet • Offline Mode", "इंटरनेट नहीं • ऑफ़लाइन मोड")
        else ->
            pick(language, "Offline Mode", "ऑफ़लाइन मोड")
    }

    Surface(
        color = containerColor,
        contentColor = contentColor,
        shape = RoundedCornerShape(50),
        modifier = modifier
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = contentColor
            )
        }
    }
}

@Composable
fun AssistantStatusChip(
    status: AssistantStatus,
    isOffline: Boolean,
    language: AssistantLanguage,
    modifier: Modifier = Modifier
) {
    val (label, tint) = when (status) {
        is AssistantStatus.Listening ->
            pick(language, "Listening…", "सुन रहा हूँ…") to MaterialTheme.colorScheme.secondary
        is AssistantStatus.Processing ->
            pick(language, "Processing…", "प्रोसेस कर रहा हूँ…") to MaterialTheme.colorScheme.primary
        is AssistantStatus.Speaking ->
            pick(language, "Speaking…", "बोल रहा हूँ…") to MaterialTheme.colorScheme.tertiary
        is AssistantStatus.Error ->
            pick(language, "Attention Needed", "त्रुटि") to MaterialTheme.colorScheme.error
        AssistantStatus.Idle -> if (isOffline) {
            pick(language, "Ready (Offline)", "तैयार (ऑफ़लाइन)") to StatusOfflineAmber
        } else {
            pick(language, "Ready", "तैयार") to MaterialTheme.colorScheme.primary
        }
    }

    Surface(
        color = tint.copy(alpha = 0.14f),
        shape = RoundedCornerShape(50),
        modifier = modifier
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = tint,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
        )
    }
}
