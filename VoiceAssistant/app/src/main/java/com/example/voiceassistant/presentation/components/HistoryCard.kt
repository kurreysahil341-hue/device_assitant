package com.example.voiceassistant.presentation.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.voiceassistant.domain.model.AssistantLanguage
import com.example.voiceassistant.domain.model.VoiceHistoryItem
import com.example.voiceassistant.presentation.theme.StatusOfflineAmber
import com.example.voiceassistant.presentation.theme.StatusOnlineGreen
import com.example.voiceassistant.utils.BilingualTextProvider.pick
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun HistoryCard(
    item: VoiceHistoryItem,
    language: AssistantLanguage,
    modifier: Modifier = Modifier
) {
    val timeText = SimpleDateFormat("hh:mm a", Locale.getDefault())
        .format(Date(item.timestampMillis))

    val badgeColor = when {
        item.isError -> MaterialTheme.colorScheme.error
        item.isOffline -> StatusOfflineAmber
        else -> StatusOnlineGreen
    }
    val badgeText = when {
        item.isError && item.isOffline -> pick(language, "Offline", "ऑफ़लाइन")
        item.isError -> pick(language, "Error", "त्रुटि")
        item.isOffline -> pick(language, "Offline", "ऑफ़लाइन")
        else -> pick(language, "Online AI", "ऑनलाइन AI")
    }

    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f)
        ),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Surface(
                    color = badgeColor.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(50)
                ) {
                    Text(
                        text = badgeText,
                        style = MaterialTheme.typography.labelMedium,
                        color = badgeColor,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                    )
                }
                Text(
                    text = timeText,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = item.query,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )

            Spacer(modifier = Modifier.height(4.dp))

            Text(
                text = item.response,
                style = MaterialTheme.typography.bodyMedium,
                color = if (item.isError) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
            )
        }
    }
}
