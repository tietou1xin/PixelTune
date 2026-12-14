package com.pixeltune.app.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pixeltune.app.ui.theme.Blue
import com.pixeltune.app.ui.theme.Cyan
import com.pixeltune.app.ui.theme.Outline
import com.pixeltune.app.ui.theme.Surface1
import com.pixeltune.app.ui.theme.Surface2
import com.pixeltune.app.ui.theme.TextSecondary
import com.pixeltune.app.ui.theme.Violet
import kotlin.math.roundToInt

/** 8x8 像素风的 “P” 标记 + 播放三角，代表 PixelTune。 */
private val LOGO_MASK = arrayOf(
    "11111100",
    "11111110",
    "11000111",
    "11000111",
    "11111110",
    "11111100",
    "11000000",
    "11000000"
)

@Composable
fun PixelLogo(size: Dp = 64.dp) {
    Canvas(modifier = Modifier.size(size)) {
        val cell = this.size.minDimension / 8f
        for (y in 0 until 8) {
            for (x in 0 until 8) {
                if (LOGO_MASK[y][x] == '1') {
                    val c = when (x) {
                        in 0..2 -> Violet
                        in 3..4 -> Cyan
                        else -> Blue
                    }
                    drawRect(
                        brush = Brush.linearGradient(
                            listOf(c, c.copy(alpha = 0.82f)),
                            start = Offset(x * cell, y * cell),
                            end = Offset((x + 1) * cell, (y + 1) * cell)
                        ),
                        topLeft = Offset(x * cell, y * cell),
                        size = Size(cell - 0.6f, cell - 0.6f)
                    )
                }
            }
        }
    }
}

/** 背景：极淡的像素网格，替代廉价的霓虹光效。 */
@Composable
fun PixelBackdrop(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.fillMaxSize()) {
        val step = 24.dp.toPx()
        val color = Color.White.copy(alpha = 0.018f)
        var x = 0f
        while (x < size.width) {
            drawLine(color, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1f)
            x += step
        }
        var y = 0f
        while (y < size.height) {
            drawLine(color, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
            y += step
        }
    }
}

@Composable
fun SurfaceCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable () -> Unit
) {
    val shape = RoundedCornerShape(18.dp)
    Column(
        modifier = modifier
            .clip(shape)
            .background(Surface1)
            .border(
                1.dp,
                if (onClick != null) Cyan.copy(alpha = 0.28f) else Outline.copy(alpha = 0.55f),
                shape
            )
            .then(
                if (onClick != null) {
                    Modifier
                        .semantics { role = Role.Button }
                        .clickable(onClick = onClick)
                } else Modifier
            )
            .padding(16.dp)
    ) { content() }
}

@Composable
fun WaveformBars(
    peaks: FloatArray,
    progress: Float,
    modifier: Modifier = Modifier,
    height: Dp = 88.dp,
    activeColor: Color = Cyan,
    showBaseline: Boolean = true,
    onSeek: ((Float) -> Unit)? = null
) {
    val animated by animateFloatAsState(targetValue = progress, label = "wave-progress")
    val seekModifier = if (onSeek == null) {
        Modifier
    } else {
        Modifier
            .pointerInput(onSeek) {
                detectTapGestures { offset ->
                    onSeek((offset.x / size.width).coerceIn(0f, 1f))
                }
            }
            .pointerInput(onSeek) {
                detectHorizontalDragGestures { change, _ ->
                    onSeek((change.position.x / size.width).coerceIn(0f, 1f))
                }
            }
    }
    Canvas(modifier = modifier.fillMaxWidth().height(height).then(seekModifier)) {
        if (peaks.isEmpty()) {
            drawLine(
                Outline, Offset(0f, size.height / 2), Offset(size.width, size.height / 2),
                strokeWidth = 2f
            )
            return@Canvas
        }
        val barCount = peaks.size
        val gap = size.width / barCount * 0.32f
        val barWidth = (size.width / barCount) - gap
        for (i in 0 until barCount) {
            val h = (peaks[i].coerceIn(0f, 1f) * size.height * 0.88f).coerceAtLeast(2f)
            val x = i * (barWidth + gap)
            val played = (i.toFloat() / barCount) <= animated
            val color = if (played) activeColor else Surface2.copy(alpha = 0.9f)
            drawRoundRect(
                color = color,
                topLeft = Offset(x, (size.height - h) / 2),
                size = Size(barWidth, h),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(barWidth / 2)
            )
        }
        if (showBaseline) {
            drawLine(
                Color.White.copy(alpha = 0.06f),
                Offset(0f, size.height / 2), Offset(size.width, size.height / 2), strokeWidth = 1f
            )
        }
    }
}

@Composable
fun StatChip(label: String, value: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Surface2.copy(alpha = 0.7f))
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Text(
            label.uppercase(),
            style = MaterialTheme.typography.labelSmall,
            color = TextSecondary,
            fontSize = 9.sp
        )
        Spacer(Modifier.height(2.dp))
        Text(
            value,
            style = MaterialTheme.typography.titleSmall.copy(
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Medium
            ),
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
fun SectionHeader(title: String, trailing: (@Composable () -> Unit)? = null) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        trailing?.invoke()
    }
}

@Composable
fun PixelBadge(text: String, color: Color = Violet) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(color.copy(alpha = 0.16f))
            .border(1.dp, color.copy(alpha = 0.45f), RoundedCornerShape(6.dp))
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelSmall,
            color = color,
            fontSize = 10.sp
        )
    }
}

@Composable
fun MiniEq(active: Boolean, modifier: Modifier = Modifier, bars: Int = 4, height: Dp = 18.dp) {
    val heights = listOf(0.45f, 0.9f, 0.65f, 1f, 0.5f, 0.8f)
    Canvas(modifier = modifier.height(height).width((bars * 5).dp)) {
        val w = size.width / bars
        for (i in 0 until bars) {
            val h = size.height * if (active) heights[i % heights.size] else 0.35f
            drawRoundRect(
                color = if (active) Cyan else TextSecondary.copy(alpha = 0.5f),
                topLeft = Offset(i * w, (size.height - h) / 2),
                size = Size(w * 0.55f, h),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(2f)
            )
        }
    }
}
