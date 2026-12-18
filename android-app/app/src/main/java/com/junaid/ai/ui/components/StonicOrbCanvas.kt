package com.junaid.ai.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.junaid.ai.ui.theme.StonicCrimson
import com.junaid.ai.ui.theme.StonicEmerald
import com.junaid.ai.ui.theme.StonicEmeraldBright
import com.junaid.ai.ui.theme.StonicSurface
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

enum class OrbStatus { IDLE, LISTENING, THINKING, SPEAKING, ACTING }

private data class SpherePoint(val x: Float, val y: Float, val z: Float, val phase: Float)

/**
 * Module 02 & 03: Stonic-inspired glowing emerald particle sphere orb in Jetpack Compose.
 * Lightweight (220 points) to run smoothly at 60fps on Realme 5s (4GB RAM).
 */
@Composable
fun StonicOrbCanvas(
    status: OrbStatus,
    audioLevel: Float = 0f,
    orbSize: Dp = 210.dp,
    showTerminate: Boolean = false,
    onTerminate: (() -> Unit)? = null
) {
    val points = remember {
        val count = 220
        val golden = (1.0 + sqrt(5.0)) / 2.0
        List(count) { i ->
            val theta = 2.0 * PI * i / golden
            val phi = acos(1.0 - 2.0 * (i + 0.5) / count)
            SpherePoint(
                x = (cos(theta) * sin(phi)).toFloat(),
                y = (sin(theta) * sin(phi)).toFloat(),
                z = cos(phi).toFloat(),
                phase = ((i * 0.37) % (2.0 * PI)).toFloat()
            )
        }
    }

    val transition = rememberInfiniteTransition(label = "orb_rotation")
    val angle by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (status == OrbStatus.IDLE) 11000 else 5200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "angle"
    )

    val frameShape = CutCornerShape(16.dp)

    Box(
        modifier = Modifier
            .background(StonicSurface.copy(alpha = 0.9f), frameShape)
            .border(1.dp, StonicEmerald.copy(alpha = 0.35f), frameShape)
            .padding(horizontal = 22.dp, vertical = 18.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Canvas(modifier = Modifier.size(orbSize)) {
                val cx = size.width / 2f
                val cy = size.height / 2f
                val radius = size.minDimension * 0.35f

                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            StonicEmeraldBright.copy(alpha = 0.36f),
                            StonicEmerald.copy(alpha = 0.12f),
                            Color.Transparent
                        ),
                        center = Offset(cx, cy),
                        radius = radius * 1.45f
                    ),
                    radius = radius * 1.45f,
                    center = Offset(cx, cy)
                )

                drawCircle(
                    color = StonicEmerald.copy(alpha = if (status == OrbStatus.IDLE) 0.18f else 0.38f),
                    radius = radius * 1.18f,
                    center = Offset(cx, cy),
                    style = Stroke(width = 1.5f)
                )

                val cosY = cos(angle)
                val sinY = sin(angle)
                val cosX = cos(0.24f)
                val sinX = sin(0.24f)
                val amp = when (status) {
                    OrbStatus.SPEAKING, OrbStatus.LISTENING -> 0.08f + audioLevel * 0.14f
                    OrbStatus.THINKING, OrbStatus.ACTING -> 0.08f
                    OrbStatus.IDLE -> 0.03f
                }

                for (i in points.indices) {
                    val p = points[i]
                    val wave = 1f + sin(angle * 3f + p.phase) * amp
                    val x0 = p.x * wave
                    val y0 = p.y * wave
                    val z0 = p.z * wave

                    val x1 = x0 * cosY - z0 * sinY
                    val z1 = x0 * sinY + z0 * cosY
                    val y2 = y0 * cosX - z1 * sinX
                    val z2 = y0 * sinX + z1 * cosX

                    val depth = ((z2 + 1.4f) / 2.4f).coerceIn(0.15f, 1f)
                    val px = cx + x1 * radius
                    val py = cy + y2 * radius
                    val dotColor = if (status == OrbStatus.ACTING && i % 17 == 0) {
                        Color(0xFFFBBF24).copy(alpha = depth)
                    } else {
                        Color(0xFF4ADE80).copy(alpha = depth)
                    }
                    drawCircle(
                        color = dotColor,
                        radius = 1.5f + depth * 2.1f,
                        center = Offset(px, py)
                    )
                }
            }

            Text(
                text = when (status) {
                    OrbStatus.IDLE -> "Ready"
                    OrbStatus.LISTENING -> "Listening"
                    OrbStatus.THINKING -> "Thinking"
                    OrbStatus.SPEAKING -> "Speaking"
                    OrbStatus.ACTING -> "Executing"
                },
                color = StonicEmeraldBright,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium
            )

            if (showTerminate && onTerminate != null) {
                Spacer(modifier = Modifier.height(10.dp))
                Button(
                    onClick = onTerminate,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = StonicCrimson.copy(alpha = 0.85f),
                        contentColor = Color.White
                    ),
                    border = BorderStroke(1.dp, Color(0xFFF43F5E).copy(alpha = 0.6f)),
                    shape = CutCornerShape(8.dp)
                ) {
                    Text("TERMINATE", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
