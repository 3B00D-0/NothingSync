package com.nothingsync.app.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.nothingsync.app.data.FlashTimeline
import com.nothingsync.app.ui.theme.NothingColors

@Composable
fun NothingCard(
    modifier: Modifier = Modifier,
    borderColor: Color = NothingColors.Border,
    backgroundColor: Color = NothingColors.CardSurface,
    cornerRadius: Dp = 14.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(cornerRadius),
        color = backgroundColor,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            content = content
        )
    }
}

@Composable
fun NothingSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // Subtle dot-matrix pair prefix
            Canvas(modifier = Modifier.size(width = 10.dp, height = 10.dp)) {
                val r = 1.6.dp.toPx()
                drawCircle(NothingColors.NothingRed, radius = r, center = Offset(r, r))
                drawCircle(NothingColors.BorderStrong, radius = r, center = Offset(size.width - r, r))
                drawCircle(NothingColors.BorderStrong, radius = r, center = Offset(r, size.height - r))
                drawCircle(NothingColors.BorderStrong, radius = r, center = Offset(size.width - r, size.height - r))
            }
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = title.uppercase(),
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 11.sp,
                letterSpacing = 1.8.sp,
                color = NothingColors.TextSecondary
            )
        }
        trailing?.invoke()
    }
}

@Composable
fun NothingBadge(
    text: String,
    modifier: Modifier = Modifier,
    textColor: Color = NothingColors.TextSecondary,
    borderColor: Color = NothingColors.Border,
    backgroundColor: Color = NothingColors.Background
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(backgroundColor)
            .border(1.dp, borderColor, RoundedCornerShape(6.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text.uppercase(),
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.SemiBold,
            fontSize = 9.sp,
            letterSpacing = 0.8.sp,
            color = textColor
        )
    }
}

/**
 * Live Nothing Red pulsing indicator reacting in real time to active playback and torch state.
 */
@Composable
fun LivePulsingDot(
    isActive: Boolean,
    isTorchLit: Boolean,
    modifier: Modifier = Modifier,
    dotSize: Dp = 10.dp
) {
    val transition = rememberInfiniteTransition(label = "pulse")
    val haloScale by transition.animateFloat(
        initialValue = 1.0f,
        targetValue = 2.1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 700, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "haloScale"
    )

    Canvas(modifier = modifier.size(dotSize * 2.2f)) {
        val baseRadius = dotSize.toPx() / 2f
        val center = Offset(size.width / 2f, size.height / 2f)

        if (isActive) {
            val haloAlpha = if (isTorchLit) 0.45f else 0.18f
            val scale = if (isTorchLit) 2.15f else haloScale
            drawCircle(
                color = NothingColors.NothingRed.copy(alpha = haloAlpha),
                radius = baseRadius * scale,
                center = center
            )
            drawCircle(
                color = if (isTorchLit) Color(0xFFFF3B42) else NothingColors.NothingRed,
                radius = baseRadius * if (isTorchLit) 1.15f else 0.95f,
                center = center
            )
        } else {
            drawCircle(
                color = NothingColors.BorderStrong,
                radius = baseRadius * 0.85f,
                center = center
            )
        }
    }
}

/**
 * Dot-matrix LED visualizer displaying the cached FlashTimeline ON/OFF rhythm
 * plus a live Nothing Red playback cursor.
 */
@Composable
fun DotMatrixTimelineBar(
    timeline: FlashTimeline?,
    progress: Float,
    isPlaying: Boolean,
    isTorchLit: Boolean,
    modifier: Modifier = Modifier
) {
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(26.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(NothingColors.Background)
            .border(1.dp, NothingColors.Border, RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp, vertical = 5.dp)
    ) {
        val columns = 36
        val rows = 3
        val spacingX = size.width / columns
        val spacingY = size.height / rows
        val dotRadius = minOf(spacingX, spacingY) * 0.28f

        val totalMs = timeline?.totalDurationMs?.coerceAtLeast(1L) ?: 1L
        val segments = timeline?.segments.orEmpty()

        // Sample timeline ON/OFF density into 36 dot-matrix columns
        val columnLit = BooleanArray(columns)
        if (segments.isNotEmpty()) {
            var segIndex = 0
            var segEndMs = segments[0].durationMs
            for (c in 0 until columns) {
                val sampleStart = (c.toDouble() / columns * totalMs).toLong()
                val sampleEnd = ((c + 1).toDouble() / columns * totalMs).toLong()
                // Advance to overlapping segment
                while (segIndex < segments.lastIndex && segEndMs <= sampleStart) {
                    segIndex++
                    segEndMs += segments[segIndex].durationMs
                }
                var lit = segments[segIndex].on
                var scan = segIndex
                var scanEnd = segEndMs
                while (!lit && scan < segments.lastIndex && scanEnd < sampleEnd) {
                    scan++
                    if (segments[scan].on) lit = true
                    scanEnd += segments[scan].durationMs
                }
                columnLit[c] = lit
            }
        }

        val playheadCol = if (isPlaying) (progress * columns).toInt().coerceIn(0, columns - 1) else -1

        for (c in 0 until columns) {
            val cx = spacingX * c + spacingX / 2f
            val isOn = columnLit[c]
            val isPlayhead = c == playheadCol
            val isPast = isPlaying && c < playheadCol

            val color = when {
                isPlayhead -> if (isTorchLit || isOn) NothingColors.NothingRed else Color(0xFFFF6B70)
                isOn && isPast -> NothingColors.NothingRed.copy(alpha = 0.85f)
                isOn -> NothingColors.TextPrimary.copy(alpha = 0.88f)
                else -> NothingColors.Border
            }

            for (r in 0 until rows) {
                val cy = spacingY * r + spacingY / 2f
                val activeDot = isOn || isPlayhead || r == 1
                if (activeDot) {
                    drawCircle(
                        color = if (!isOn && !isPlayhead) NothingColors.Border.copy(alpha = 0.55f) else color,
                        radius = if (isPlayhead) dotRadius * 1.3f else dotRadius,
                        center = Offset(cx, cy)
                    )
                }
            }
        }

        if (isPlaying) {
            val px = (progress.coerceIn(0f, 1f) * size.width)
            drawRoundRect(
                color = NothingColors.NothingRed,
                topLeft = Offset(px - 1.dp.toPx(), 0f),
                size = Size(2.dp.toPx(), size.height),
                cornerRadius = CornerRadius(2f, 2f)
            )
        }
    }
}

@Composable
fun NothingSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        modifier = modifier,
        colors = SwitchDefaults.colors(
            checkedThumbColor = NothingColors.TextPrimary,
            checkedTrackColor = NothingColors.NothingRed,
            checkedBorderColor = NothingColors.NothingRed,
            uncheckedThumbColor = NothingColors.TextSecondary,
            uncheckedTrackColor = NothingColors.Background,
            uncheckedBorderColor = NothingColors.BorderStrong
        )
    )
}

@Composable
fun DotMatrixDivider(modifier: Modifier = Modifier) {
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(6.dp)
    ) {
        val step = 8.dp.toPx()
        var x = 2.dp.toPx()
        val y = size.height / 2f
        val r = 1.dp.toPx()
        while (x < size.width) {
            drawCircle(NothingColors.Border, radius = r, center = Offset(x, y))
            x += step
        }
    }
}

/**
 * Custom pure-dark Nothing OS time selector dialog for Quiet Hours Start / End.
 */
@Composable
fun QuietHoursTimeDialog(
    title: String,
    initialMinutesOfDay: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit
) {
    var hour by remember { mutableIntStateOf((initialMinutesOfDay / 60).coerceIn(0, 23)) }
    var minute by remember { mutableIntStateOf((initialMinutesOfDay % 60).coerceIn(0, 59)) }

    Dialog(onDismissRequest = onDismiss) {
        NothingCard(
            borderColor = NothingColors.BorderStrong,
            cornerRadius = 18.dp
        ) {
            Text(
                text = title.uppercase(),
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp,
                letterSpacing = 1.6.sp,
                color = NothingColors.TextPrimary
            )
            Spacer(modifier = Modifier.height(16.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TimeStepperColumn(
                    label = "HOUR",
                    value = String.format("%02d", hour),
                    onIncrement = { hour = (hour + 1) % 24 },
                    onDecrement = { hour = (hour + 23) % 24 }
                )
                Text(
                    text = ":",
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 32.sp,
                    color = NothingColors.NothingRed,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
                TimeStepperColumn(
                    label = "MIN",
                    value = String.format("%02d", minute),
                    onIncrement = { minute = (minute + 5) % 60 },
                    onDecrement = { minute = (minute + 55) % 60 }
                )
            }

            Spacer(modifier = Modifier.height(20.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(onClick = onDismiss) {
                    Text(
                        text = "CANCEL",
                        fontFamily = FontFamily.Monospace,
                        color = NothingColors.TextSecondary
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Button(
                    onClick = { onConfirm(hour * 60 + minute) },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = NothingColors.NothingRed,
                        contentColor = NothingColors.TextPrimary
                    ),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text(
                        text = "SAVE",
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@Composable
private fun TimeStepperColumn(
    label: String,
    value: String,
    onIncrement: () -> Unit,
    onDecrement: () -> Unit
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = label,
            fontFamily = FontFamily.Monospace,
            fontSize = 10.sp,
            letterSpacing = 1.2.sp,
            color = NothingColors.TextMuted
        )
        Spacer(modifier = Modifier.height(6.dp))
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(NothingColors.Background)
                .border(1.dp, NothingColors.Border, CircleShape)
                .clickable(onClick = onIncrement),
            contentAlignment = Alignment.Center
        ) {
            Text("+", fontFamily = FontFamily.Monospace, fontSize = 20.sp, color = NothingColors.TextPrimary)
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = value,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = 34.sp,
            color = NothingColors.TextPrimary
        )
        Spacer(modifier = Modifier.height(8.dp))
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(NothingColors.Background)
                .border(1.dp, NothingColors.Border, CircleShape)
                .clickable(onClick = onDecrement),
            contentAlignment = Alignment.Center
        ) {
            Text("-", fontFamily = FontFamily.Monospace, fontSize = 20.sp, color = NothingColors.TextPrimary)
        }
    }
}
