package com.example.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.ui.theme.ArcCyan
import com.example.ui.theme.ArcCyanDim
import com.example.ui.theme.HudOutlineSubtle
import com.example.ui.theme.StarkAmber

enum class CoreVisualState {
    IDLE,
    LISTENING,
    THINKING,
    SPEAKING
}

@Composable
fun ArcReactorCore(
    state: CoreVisualState,
    rmsDb: Float = 0f,
    size: Dp = 76.dp,
    contentDesc: String = "Jarvis neural core",
    modifier: Modifier = Modifier
) {
    val transition = rememberInfiniteTransition(label = "arc_core")
    val slowRotation by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = when (state) {
                    CoreVisualState.THINKING -> 1800
                    CoreVisualState.LISTENING -> 3200
                    CoreVisualState.SPEAKING -> 4000
                    CoreVisualState.IDLE -> 9000
                },
                easing = LinearEasing
            )
        ),
        label = "slow_rotation"
    )

    val pulse by transition.animateFloat(
        initialValue = 0.85f,
        targetValue = 1.15f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = when (state) {
                    CoreVisualState.SPEAKING -> 450
                    CoreVisualState.LISTENING -> 600
                    CoreVisualState.THINKING -> 550
                    CoreVisualState.IDLE -> 1800
                }
            ),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse"
    )

    val primaryColor = when (state) {
        CoreVisualState.THINKING -> StarkAmber
        CoreVisualState.LISTENING -> Color(0xFF66F4FF)
        CoreVisualState.SPEAKING -> ArcCyan
        CoreVisualState.IDLE -> ArcCyanDim
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(size)
            .semantics { contentDescription = contentDesc }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val minDim = this.size.minDimension
            val center = Offset(this.size.width / 2f, this.size.height / 2f)
            val audioBoost = if (state == CoreVisualState.LISTENING) {
                (rmsDb / 12f).coerceIn(0f, 1f) * 0.14f
            } else {
                0f
            }

            // Outer ambient glow
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        primaryColor.copy(alpha = 0.24f * pulse),
                        Color.Transparent
                    ),
                    center = center,
                    radius = minDim * (0.5f + audioBoost)
                ),
                radius = minDim * (0.5f + audioBoost),
                center = center
            )

            // Outer segmented telemetry ring
            rotate(degrees = slowRotation, pivot = center) {
                val outerRadius = minDim * 0.42f
                val stroke = Stroke(width = minDim * 0.045f, cap = StrokeCap.Round)
                val arcSize = Size(outerRadius * 2f, outerRadius * 2f)
                val topLeft = Offset(center.x - outerRadius, center.y - outerRadius)
                for (i in 0 until 3) {
                    drawArc(
                        color = primaryColor.copy(alpha = 0.85f),
                        startAngle = i * 120f + 12f,
                        sweepAngle = 78f,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = stroke
                    )
                }
            }

            // Counter-rotating inner ring
            rotate(degrees = -slowRotation * 1.4f, pivot = center) {
                val innerRadius = minDim * 0.30f
                val stroke = Stroke(width = minDim * 0.032f, cap = StrokeCap.Round)
                val arcSize = Size(innerRadius * 2f, innerRadius * 2f)
                val topLeft = Offset(center.x - innerRadius, center.y - innerRadius)
                for (i in 0 until 4) {
                    drawArc(
                        color = ArcCyan.copy(alpha = 0.7f),
                        startAngle = i * 90f + 10f,
                        sweepAngle = 52f,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = stroke
                    )
                }
            }

            // Glowing core nucleus
            val coreRadius = minDim * (0.14f * pulse + audioBoost * 0.25f)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color.White, primaryColor, primaryColor.copy(alpha = 0.1f)),
                    center = center,
                    radius = coreRadius
                ),
                radius = coreRadius,
                center = center
            )
        }
    }
}

@Composable
fun HudGridBackground(
    visible: Boolean,
    modifier: Modifier = Modifier
) {
    if (!visible) return
    Canvas(modifier = modifier.fillMaxSize()) {
        val step = 44.dp.toPx()
        var x = 0f
        while (x < size.width) {
            drawLine(
                color = HudOutlineSubtle.copy(alpha = 0.35f),
                start = Offset(x, 0f),
                end = Offset(x, size.height),
                strokeWidth = 1f
            )
            x += step
        }
        var y = 0f
        while (y < size.height) {
            drawLine(
                color = HudOutlineSubtle.copy(alpha = 0.35f),
                start = Offset(0f, y),
                end = Offset(size.width, y),
                strokeWidth = 1f
            )
            y += step
        }
    }
}
