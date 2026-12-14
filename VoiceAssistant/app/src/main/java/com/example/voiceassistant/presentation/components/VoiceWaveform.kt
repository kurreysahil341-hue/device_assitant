package com.example.voiceassistant.presentation.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.dp
import com.example.voiceassistant.domain.model.AssistantStatus
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

@Composable
fun VoiceWaveform(
    status: AssistantStatus,
    modifier: Modifier = Modifier
) {
    val infiniteTransition = rememberInfiniteTransition(label = "waveform")
    val phase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "wavePhase"
    )

    val barColor = when (status) {
        is AssistantStatus.Listening -> MaterialTheme.colorScheme.secondary
        is AssistantStatus.Speaking -> MaterialTheme.colorScheme.tertiary
        is AssistantStatus.Processing -> MaterialTheme.colorScheme.primary
        is AssistantStatus.Error -> MaterialTheme.colorScheme.error
        AssistantStatus.Idle -> MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
    }

    val activityLevel = when (status) {
        is AssistantStatus.Listening -> (0.35f + (status.rmsDb / 12f) * 0.65f).coerceIn(0.35f, 1f)
        is AssistantStatus.Speaking -> 0.72f
        is AssistantStatus.Processing -> 0.45f
        else -> 0.14f
    }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(52.dp)
    ) {
        val barCount = 24
        val spacing = size.width / (barCount * 1.6f)
        val barWidth = (size.width - spacing * (barCount - 1)) / barCount
        val centerY = size.height / 2f

        for (i in 0 until barCount) {
            val normalizedPos = i.toFloat() / (barCount - 1)
            val envelope = sin(normalizedPos * PI).toFloat().coerceAtLeast(0.2f)
            val wave = if (status is AssistantStatus.Idle || status is AssistantStatus.Error) {
                0.25f
            } else {
                abs(sin(phase + i * 0.55f)).coerceAtLeast(0.18f)
            }
            val barHeight = (size.height * 0.86f * envelope * wave * activityLevel)
                .coerceAtLeast(6.dp.toPx())

            val x = i * (barWidth + spacing)
            drawRoundRect(
                color = barColor,
                topLeft = Offset(x, centerY - barHeight / 2f),
                size = Size(barWidth, barHeight),
                cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f)
            )
        }
    }
}
