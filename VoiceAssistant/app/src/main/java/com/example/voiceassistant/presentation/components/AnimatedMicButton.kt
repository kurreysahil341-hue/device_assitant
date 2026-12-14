package com.example.voiceassistant.presentation.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.HourglassTop
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.example.voiceassistant.domain.model.AssistantStatus

@Composable
fun AnimatedMicButton(
    status: AssistantStatus,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isListening = status is AssistantStatus.Listening
    val isProcessing = status is AssistantStatus.Processing
    val isSpeaking = status is AssistantStatus.Speaking

    val infiniteTransition = rememberInfiniteTransition(label = "micPulse")
    val pulseScale by infiniteTransition.animateFloat(
        initialValue = 1f,
        targetValue = if (isListening) 1.28f else if (isSpeaking) 1.15f else 1.05f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (isListening) 800 else 1400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulseScale"
    )

    val rmsBoost by animateFloatAsState(
        targetValue = if (status is AssistantStatus.Listening) {
            1f + (status.rmsDb / 12f) * 0.18f
        } else {
            1f
        },
        animationSpec = tween(120),
        label = "rmsBoost"
    )

    val buttonColor by animateColorAsState(
        targetValue = when (status) {
            is AssistantStatus.Listening -> Color(0xFF00B0FF)
            is AssistantStatus.Processing -> MaterialTheme.colorScheme.secondary
            is AssistantStatus.Speaking -> MaterialTheme.colorScheme.tertiary
            is AssistantStatus.Error -> Color(0xFFD32F2F)
            AssistantStatus.Idle -> MaterialTheme.colorScheme.primary
        },
        animationSpec = tween(300),
        label = "buttonColor"
    )

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier.size(144.dp)
    ) {
        if (isListening || isSpeaking) {
            Box(
                modifier = Modifier
                    .size(124.dp)
                    .scale(pulseScale * rmsBoost)
                    .background(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                buttonColor.copy(alpha = 0.42f),
                                buttonColor.copy(alpha = 0.0f)
                            )
                        ),
                        shape = CircleShape
                    )
            )
        }

        FloatingActionButton(
            onClick = onClick,
            shape = CircleShape,
            containerColor = buttonColor,
            contentColor = Color.White,
            elevation = FloatingActionButtonDefaults.elevation(defaultElevation = 8.dp),
            modifier = Modifier
                .size(92.dp)
                .scale(if (isListening) rmsBoost else 1f)
        ) {
            val icon = when {
                isListening -> Icons.Rounded.Stop
                isProcessing -> Icons.Rounded.HourglassTop
                isSpeaking -> Icons.Rounded.GraphicEq
                else -> Icons.Rounded.Mic
            }
            val desc = when {
                isListening -> "Stop listening"
                isProcessing -> "Processing command"
                isSpeaking -> "Stop speaking"
                else -> "Start voice command"
            }
            Icon(
                imageVector = icon,
                contentDescription = desc,
                modifier = Modifier.size(40.dp)
            )
        }
    }
}
