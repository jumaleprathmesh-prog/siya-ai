package com.siya.assistant.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.siya.assistant.ui.theme.SiyaCyan
import com.siya.assistant.ui.theme.SiyaPink
import com.siya.assistant.ui.theme.SiyaViolet

enum class OrbState {
    IDLE,
    LISTENING,
    THINKING,
    SPEAKING
}

@Composable
fun SiyaOrb(
    size: Dp,
    orbState: OrbState = OrbState.IDLE,
    rmsLevel: Float = 0f,
    modifier: Modifier = Modifier
) {
    val transition = rememberInfiniteTransition(label = "siya_orb")

    val rotation by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = when (orbState) {
                    OrbState.THINKING -> 2200
                    OrbState.SPEAKING -> 3600
                    OrbState.LISTENING -> 4200
                    OrbState.IDLE -> 9000
                },
                easing = LinearEasing
            ),
            repeatMode = RepeatMode.Restart
        ),
        label = "orb_rotation"
    )

    val breath by transition.animateFloat(
        initialValue = 0.92f,
        targetValue = 1.06f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = when (orbState) {
                    OrbState.SPEAKING -> 550
                    OrbState.LISTENING -> 850
                    OrbState.THINKING -> 700
                    OrbState.IDLE -> 2400
                },
                easing = FastOutSlowInEasing
            ),
            repeatMode = RepeatMode.Reverse
        ),
        label = "orb_breath"
    )

    val smoothRms by animateFloatAsState(
        targetValue = if (orbState == OrbState.LISTENING) rmsLevel.coerceIn(0f, 1f) else 0f,
        animationSpec = tween(durationMillis = 110),
        label = "orb_rms"
    )

    val activeScale = breath + (smoothRms * 0.22f)

    Canvas(modifier = modifier.size(size)) {
        val center = Offset(this.size.width / 2f, this.size.height / 2f)
        val baseRadius = this.size.minDimension / 2f

        // Outer ambient halo
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    when (orbState) {
                        OrbState.LISTENING -> SiyaCyan.copy(alpha = 0.38f)
                        OrbState.SPEAKING -> SiyaPink.copy(alpha = 0.38f)
                        OrbState.THINKING -> SiyaViolet.copy(alpha = 0.42f)
                        OrbState.IDLE -> SiyaViolet.copy(alpha = 0.24f)
                    },
                    Color.Transparent
                ),
                center = center,
                radius = baseRadius * (1.0f + smoothRms * 0.1f)
            ),
            radius = baseRadius * (0.98f * activeScale).coerceAtMost(1.0f),
            center = center
        )

        // Subtle second ring
        drawCircle(
            color = when (orbState) {
                OrbState.LISTENING -> SiyaCyan.copy(alpha = 0.28f)
                OrbState.SPEAKING -> SiyaPink.copy(alpha = 0.28f)
                else -> SiyaViolet.copy(alpha = 0.22f)
            },
            radius = baseRadius * (0.72f * activeScale).coerceAtMost(0.92f),
            center = center
        )

        // Core rotating gradient sphere
        rotate(degrees = rotation, pivot = center) {
            val coreRadius = baseRadius * (0.56f * breath + smoothRms * 0.08f).coerceAtMost(0.76f)
            drawCircle(
                brush = Brush.linearGradient(
                    colors = when (orbState) {
                        OrbState.LISTENING -> listOf(SiyaCyan, SiyaViolet, Color(0xFF38BDF8))
                        OrbState.SPEAKING -> listOf(SiyaPink, SiyaViolet, SiyaCyan)
                        OrbState.THINKING -> listOf(SiyaViolet, SiyaCyan, SiyaPink)
                        OrbState.IDLE -> listOf(SiyaViolet, SiyaPink, SiyaCyan)
                    },
                    start = Offset(center.x - coreRadius, center.y - coreRadius),
                    end = Offset(center.x + coreRadius, center.y + coreRadius)
                ),
                radius = coreRadius,
                center = center
            )

            // Gloss highlight
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color.White.copy(alpha = 0.55f), Color.Transparent),
                    center = Offset(center.x - coreRadius * 0.28f, center.y - coreRadius * 0.30f),
                    radius = coreRadius * 0.65f
                ),
                radius = coreRadius * 0.55f,
                center = Offset(center.x - coreRadius * 0.22f, center.y - coreRadius * 0.24f)
            )
        }
    }
}
