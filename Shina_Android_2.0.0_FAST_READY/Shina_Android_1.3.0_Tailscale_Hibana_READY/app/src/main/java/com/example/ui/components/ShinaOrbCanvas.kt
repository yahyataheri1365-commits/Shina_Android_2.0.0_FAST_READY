package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.system.ListeningMode
import com.example.ui.theme.ShinaCyan
import com.example.ui.theme.ShinaEmerald
import com.example.ui.theme.ShinaIndigo
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun ShinaOrb(
    listeningMode: ListeningMode,
    isSpeaking: Boolean,
    isThinking: Boolean,
    rmsLevel: Float,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    orbSize: Dp = 156.dp
) {
    val infiniteTransition = rememberInfiniteTransition(label = "shina_orb_anim")
    val pulseProgress by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "pulse"
    )
    val phaseAngle by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 4000, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "wave_phase"
    )

    val animatedRms by animateFloatAsState(
        targetValue = rmsLevel.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 90),
        label = "rms"
    )

    val auraColor by animateColorAsState(
        targetValue = when {
            isSpeaking -> ShinaEmerald
            listeningMode == ListeningMode.LISTENING_COMMAND -> ShinaCyan
            isThinking -> ShinaIndigo
            listeningMode == ListeningMode.WAITING_FOR_WAKE_WORD -> ShinaCyan.copy(alpha = 0.7f)
            else -> MaterialTheme.colorScheme.outline
        },
        label = "aura_color"
    )

    val interactionSource = remember { MutableInteractionSource() }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(orbSize + 56.dp)
            .testTag("shina_voice_orb")
            .clip(CircleShape)
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(bounded = false, color = ShinaCyan),
                onClick = onClick
            )
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val baseRadius = orbSize.toPx() / 2f

            // Outer ambient glow
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        auraColor.copy(alpha = 0.35f + animatedRms * 0.25f),
                        auraColor.copy(alpha = 0.08f),
                        Color.Transparent
                    ),
                    center = center,
                    radius = size.minDimension / 2f
                ),
                center = center,
                radius = size.minDimension / 2f
            )

            // Expanding sonar ring when active
            if (listeningMode != ListeningMode.IDLE || isSpeaking || isThinking) {
                val ringRadius = baseRadius + pulseProgress * 28.dp.toPx()
                val ringAlpha = (1f - pulseProgress) * 0.65f
                drawCircle(
                    color = auraColor.copy(alpha = ringAlpha),
                    radius = ringRadius,
                    center = center,
                    style = Stroke(width = 2.5.dp.toPx())
                )
            }

            // Dynamic voice waveform petal ring
            val waveScale = when {
                isSpeaking -> 0.55f
                listeningMode == ListeningMode.LISTENING_COMMAND -> 0.25f + animatedRms * 0.75f
                listeningMode == ListeningMode.WAITING_FOR_WAKE_WORD -> 0.15f + animatedRms * 0.45f
                else -> 0.05f
            }

            val ringPoints = 48
            for (i in 0 until ringPoints) {
                val theta = (2 * PI * i / ringPoints).toFloat()
                val amp = sin(theta * 5f + phaseAngle) * 8.dp.toPx() * waveScale
                val rInner = baseRadius + 4.dp.toPx()
                val rOuter = baseRadius + 8.dp.toPx() + kotlin.math.abs(amp)
                val start = Offset(
                    center.x + rInner * cos(theta),
                    center.y + rInner * sin(theta)
                )
                val end = Offset(
                    center.x + rOuter * cos(theta),
                    center.y + rOuter * sin(theta)
                )
                drawLine(
                    color = auraColor.copy(alpha = 0.75f),
                    start = start,
                    end = end,
                    strokeWidth = 2.dp.toPx()
                )
            }
        }

        Image(
            painter = painterResource(id = R.drawable.img_shina_avatar_1797164391603),
            contentDescription = stringResource(R.string.cd_shina_orb),
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(orbSize)
                .clip(CircleShape)
                .border(
                    width = 2.dp,
                    brush = Brush.linearGradient(
                        colors = listOf(auraColor, ShinaIndigo)
                    ),
                    shape = CircleShape
                )
        )
    }
}
