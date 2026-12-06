package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.model.ConnectionStatus
import com.example.model.WaveformSnapshot
import com.example.ui.theme.DeepPurple
import com.example.ui.theme.ElectricViolet
import com.example.ui.theme.ErrorCoral
import com.example.ui.theme.MutedLavender
import com.example.ui.theme.NeonGlow
import com.example.ui.theme.NeonPurple
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.SubtleOutline
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.WarningAmber
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

@Composable
fun StudioCard(
    modifier: Modifier = Modifier,
    highlighted: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    val borderBrush = if (highlighted) {
        Brush.linearGradient(listOf(NeonPurple, ElectricViolet, NeonGlow))
    } else {
        Brush.linearGradient(listOf(SubtleOutline, DeepPurple))
    }

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(
            containerColor = SurfaceElevated.copy(alpha = 0.88f)
        ),
        border = BorderStroke(if (highlighted) 1.5.dp else 1.dp, borderBrush)
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            content = content
        )
    }
}

@Composable
fun GlowingAudioWaveLogo(
    modifier: Modifier = Modifier,
    size: Dp = 76.dp,
    active: Boolean = true
) {
    val transition = rememberInfiniteTransition(label = "wave_logo")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (active) 2200 else 5000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "wave_phase"
    )
    val pulse by transition.animateFloat(
        initialValue = 0.78f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(1400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "wave_pulse"
    )

    Canvas(modifier = modifier.size(size)) {
        val cx = this.size.width / 2f
        val cy = this.size.height / 2f
        val radius = this.size.minDimension * 0.45f

        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    NeonPurple.copy(alpha = 0.42f * pulse),
                    ElectricViolet.copy(alpha = 0.16f),
                    Color.Transparent
                ),
                center = Offset(cx, cy),
                radius = radius * 1.2f
            ),
            radius = radius * 1.2f,
            center = Offset(cx, cy)
        )

        drawCircle(
            color = NeonPurple.copy(alpha = 0.45f),
            radius = radius * 0.92f,
            center = Offset(cx, cy),
            style = Stroke(width = 2.dp.toPx())
        )

        val wavePath = Path()
        val steps = 48
        val startX = cx - radius * 0.72f
        val endX = cx + radius * 0.72f
        for (i in 0..steps) {
            val t = i.toFloat() / steps
            val x = startX + (endX - startX) * t
            val envelope = sin(t * PI).toFloat()
            val amp = radius * 0.45f * envelope * (if (active) 1f else 0.45f)
            val y = cy + sin(t * 4f * PI + phase).toFloat() * amp
            if (i == 0) wavePath.moveTo(x, y) else wavePath.lineTo(x, y)
        }

        drawPath(
            path = wavePath,
            color = NeonGlow.copy(alpha = 0.35f),
            style = Stroke(width = 7.dp.toPx(), cap = StrokeCap.Round)
        )
        drawPath(
            path = wavePath,
            brush = Brush.horizontalGradient(listOf(ElectricViolet, NeonPurple, NeonGlow)),
            style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
        )
    }
}

@Composable
fun ConnectionStatusPill(
    status: ConnectionStatus,
    modifier: Modifier = Modifier
) {
    val dotColor by animateColorAsState(
        targetValue = when (status) {
            ConnectionStatus.CONNECTED -> SignalEmerald
            ConnectionStatus.PAIRING, ConnectionStatus.DISCOVERING, ConnectionStatus.RECONNECTING -> WarningAmber
            ConnectionStatus.ERROR -> ErrorCoral
            ConnectionStatus.DISCONNECTED -> MutedLavender
        },
        label = "status_color"
    )

    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = dotColor.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, dotColor.copy(alpha = 0.45f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(dotColor)
            )
            Text(
                text = status.label,
                style = MaterialTheme.typography.labelMedium,
                color = dotColor
            )
        }
    }
}

@Composable
fun LiveSpectrumVisualizer(
    waveform: WaveformSnapshot,
    isStreaming: Boolean,
    modifier: Modifier = Modifier
) {
    val transition = rememberInfiniteTransition(label = "idle_wave")
    val idleShift by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2 * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(2600, easing = LinearEasing)),
        label = "idle_shift"
    )

    Column(modifier = modifier.fillMaxWidth()) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(84.dp)
        ) {
            val bars = waveform.spectrumBars
            val count = bars.size.coerceAtLeast(1)
            val gap = 6.dp.toPx()
            val barWidth = ((size.width - gap * (count - 1)) / count).coerceAtLeast(4f)
            val maxH = size.height

            for (i in 0 until count) {
                val energy = if (isStreaming) {
                    bars[i].coerceIn(0.06f, 1f)
                } else {
                    0.12f + 0.08f * sin(idleShift + i * 0.45f).toFloat().let { (it + 1f) * 0.5f }
                }
                val h = (maxH * energy).coerceAtLeast(6.dp.toPx())
                val x = i * (barWidth + gap)
                val y = (maxH - h) / 2f
                drawRoundRect(
                    brush = Brush.verticalGradient(
                        listOf(
                            NeonGlow.copy(alpha = if (isStreaming) 0.95f else 0.35f),
                            NeonPurple.copy(alpha = if (isStreaming) 0.9f else 0.25f),
                            ElectricViolet.copy(alpha = if (isStreaming) 0.8f else 0.2f)
                        )
                    ),
                    topLeft = Offset(x, y),
                    size = Size(barWidth, h),
                    cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f)
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            ChannelMeterBar(label = "L", level = waveform.leftRms, modifier = Modifier.weight(1f))
            ChannelMeterBar(label = "R", level = waveform.rightRms, modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun ChannelMeterBar(label: String, level: Float, modifier: Modifier = Modifier) {
    val animatedLevel by animateFloatAsState(
        targetValue = level.coerceIn(0f, 1f),
        animationSpec = spring(stiffness = 500f),
        label = "meter_$label"
    )
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MutedLavender
        )
        Box(
            modifier = Modifier
                .weight(1f)
                .height(6.dp)
                .clip(CircleShape)
                .background(DeepPurple.copy(alpha = 0.65f))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(animatedLevel.coerceAtLeast(0.03f))
                    .height(6.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.horizontalGradient(listOf(ElectricViolet, NeonPurple, SignalEmerald))
                    )
            )
        }
    }
}

@Composable
fun VolumeChannelControl(
    title: String,
    subtitle: String,
    icon: ImageVector,
    volume: Float,
    isMuted: Boolean,
    onVolumeChange: (Float) -> Unit,
    onToggleMute: () -> Unit,
    sliderTestTag: String,
    muteTestTag: String,
    modifier: Modifier = Modifier
) {
    StudioCard(modifier = modifier, highlighted = !isMuted && volume > 0.01f) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.weight(1f)
            ) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = DeepPurple.copy(alpha = 0.8f),
                    modifier = Modifier.size(44.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = if (isMuted) MutedLavender else NeonPurple
                        )
                    }
                }
                Column {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MutedLavender
                    )
                }
            }

            Text(
                text = if (isMuted) "MUTED" else "${(volume * 100).roundToInt()}%",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = if (isMuted) ErrorCoral else NeonGlow
            )

            Spacer(modifier = Modifier.width(8.dp))

            IconButton(
                onClick = onToggleMute,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag(muteTestTag),
                colors = IconButtonDefaults.iconButtonColors(
                    containerColor = if (isMuted) ErrorCoral.copy(alpha = 0.2f) else DeepPurple.copy(alpha = 0.7f),
                    contentColor = if (isMuted) ErrorCoral else NeonPurple
                )
            ) {
                Icon(
                    imageVector = if (isMuted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                    contentDescription = if (isMuted) "Unmute $title" else "Mute $title"
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        Slider(
            value = volume,
            onValueChange = onVolumeChange,
            valueRange = 0f..1f,
            modifier = Modifier
                .fillMaxWidth()
                .testTag(sliderTestTag),
            colors = SliderDefaults.colors(
                thumbColor = if (isMuted) MutedLavender else NeonGlow,
                activeTrackColor = if (isMuted) MutedLavender.copy(alpha = 0.4f) else NeonPurple,
                inactiveTrackColor = DeepPurple.copy(alpha = 0.7f)
            )
        )
    }
}
