package com.pixeltune.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pixeltune.app.data.ScoreHit
import com.pixeltune.app.ui.theme.Blue
import com.pixeltune.app.ui.theme.Coral
import com.pixeltune.app.ui.theme.Cyan
import com.pixeltune.app.ui.theme.Ink
import com.pixeltune.app.ui.theme.Outline
import com.pixeltune.app.ui.theme.Surface2
import com.pixeltune.app.ui.theme.TextSecondary
import com.pixeltune.app.ui.theme.Violet
import com.pixeltune.audio.score.ParsedScore

private val TrackPalette = listOf(Cyan, Violet, Blue, Coral)

/** 搜索结果乐谱的只读谱面预览（卷帘谱：横向时间、纵向音高）。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScoreSheetScreen(
    hit: ScoreHit,
    score: ParsedScore,
    onBack: () -> Unit,
    onUse: (() -> Unit)? = null,
    title: String = "乐谱预览"
) {
    val sheet = remember(score) { buildScoreSheet(score) }
    Scaffold(
        containerColor = Ink,
        topBar = {
            TopAppBar(
                title = { Text(title) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, null)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Ink)
            )
        },
        bottomBar = {
            if (onUse != null) {
                Surface(color = Ink) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 20.dp, vertical = 12.dp)
                    ) {
                        Button(
                            onClick = onUse,
                            modifier = Modifier.fillMaxWidth().height(52.dp),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Violet, contentColor = Ink
                            )
                        ) {
                            Text("用这个乐谱", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 20.dp)
        ) {
            item { SheetHeader(hit, score, sheet) }
            if (sheet.systems.isEmpty()) {
                item {
                    SurfaceCard(Modifier.fillMaxWidth()) {
                        Text(
                            "这个乐谱里没有可显示的音符",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                }
            } else {
                items(sheet.systems, key = { it.index }) { system ->
                    SheetSystemCard(system, sheet)
                    Spacer(Modifier.height(10.dp))
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SheetHeader(hit: ScoreHit, score: ParsedScore, sheet: ScoreSheet) {
    Column(Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
        Text(hit.title, style = MaterialTheme.typography.titleLarge)
        val sub = listOfNotNull(
            hit.composer.takeIf { it.isNotBlank() },
            hit.instrumentation.takeIf { it.isNotBlank() },
            hit.source
        ).joinToString(" · ")
        if (sub.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(sub, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
        }
        Spacer(Modifier.height(10.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            PixelBadge("${score.bpm.toInt()} BPM", Cyan)
            PixelBadge("${sheet.timeSigNumerator}/${sheet.timeSigDenominator}", Blue)
            PixelBadge("${sheet.totalBars} 小节", Violet)
            PixelBadge("${sheet.notes.size} 音符", Cyan)
        }
        if (sheet.tracks.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                sheet.tracks.take(4).forEachIndexed { i, name ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(TrackPalette[i % TrackPalette.size])
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            name,
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary
                        )
                    }
                }
                if (sheet.tracks.size > 4) {
                    Text(
                        "+${sheet.tracks.size - 4} 声部",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary
                    )
                }
            }
        }
        if (sheet.hiddenDrumNotes > 0) {
            Spacer(Modifier.height(6.dp))
            Text(
                "鼓轨 ${sheet.hiddenDrumNotes} 个音符未显示",
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "每行 ${sheet.barsPerSystem} 小节；横向为拍子，纵向为音高，C 音有参考线。",
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary
        )
    }
}

@Composable
private fun SheetSystemCard(system: SheetSystem, sheet: ScoreSheet) {
    val textMeasurer = rememberTextMeasurer()
    val span = (sheet.maxPitch - sheet.minPitch).coerceAtLeast(1)
    val density = androidx.compose.ui.platform.LocalDensity.current
    val topPadPx = with(density) { 14.dp.toPx() }
    val minNoteH = with(density) { 3.dp.toPx() }
    val minNoteW = with(density) { 3.dp.toPx() }
    val radius = with(density) { 2.dp.toPx() }
    val labelStyle = TextStyle(
        color = TextSecondary.copy(alpha = 0.75f),
        fontSize = 9.sp,
        fontFamily = FontFamily.Monospace
    )

    SurfaceCard(Modifier.fillMaxWidth()) {
        Column {
            Text(
                if (system.barCount > 1) "第 ${system.firstBar}–${system.firstBar + system.barCount - 1} 小节"
                else "第 ${system.firstBar} 小节",
                style = MaterialTheme.typography.labelSmall,
                color = Cyan
            )
            Spacer(Modifier.height(6.dp))
            Canvas(Modifier.fillMaxWidth().height(166.dp)) {
                val top = topPadPx
                val chartH = (size.height - top).coerceAtLeast(1f)
                val chartW = size.width
                val totalBeats = (system.endBeat - system.startBeat).coerceAtLeast(0.001)
                val step = chartH / (span + 1)
                fun yCenter(pitch: Int): Float =
                    top + (sheet.maxPitch - pitch + 0.5f) * step

                // 小节交替底色
                val barW = chartW / system.barCount.coerceAtLeast(1)
                for (b in 0 until system.barCount) {
                    if (b % 2 == 1) {
                        drawRect(
                            color = Surface2.copy(alpha = 0.35f),
                            topLeft = Offset(b * barW, top),
                            size = Size(barW, chartH)
                        )
                    }
                }

                // 拍线（细）与小节线（实）
                val beatCount = totalBeats.toInt()
                for (bt in 1 until beatCount) {
                    val x = (chartW * bt / totalBeats).toFloat()
                    drawLine(
                        color = Outline.copy(alpha = 0.35f),
                        start = Offset(x, top),
                        end = Offset(x, top + chartH),
                        strokeWidth = 1f
                    )
                }
                for (b in 0..system.barCount) {
                    val x = b * barW
                    drawLine(
                        color = Outline,
                        start = Offset(x, top),
                        end = Offset(x, top + chartH),
                        strokeWidth = 2f
                    )
                }

                // C 音参考线 + 八度标签
                var p = sheet.minPitch
                while (p <= sheet.maxPitch) {
                    if (p % 12 == 0) {
                        val y = yCenter(p)
                        drawLine(
                            color = Outline.copy(alpha = 0.55f),
                            start = Offset(0f, y),
                            end = Offset(chartW, y),
                            strokeWidth = 1f
                        )
                        drawText(
                            textMeasurer = textMeasurer,
                            text = "C${p / 12 - 1}",
                            topLeft = Offset(2f, (y - 12.dp.toPx()).coerceAtLeast(0f)),
                            style = labelStyle
                        )
                    }
                    p += 1
                }

                // 音符块
                val noteH = (step * 0.82f).coerceAtLeast(minNoteH)
                for (n in system.notes) {
                    val nStart = n.startBeat.coerceAtLeast(system.startBeat)
                    val nEnd = (n.startBeat + n.durBeats).coerceAtMost(system.endBeat)
                    if (nEnd <= nStart) continue
                    val x1 = (chartW * (nStart - system.startBeat) / totalBeats).toFloat()
                    val x2 = (chartW * (nEnd - system.startBeat) / totalBeats).toFloat()
                    val w = (x2 - x1).coerceAtLeast(minNoteW)
                    val cy = yCenter(n.pitch)
                    val y = (cy - noteH / 2).coerceIn(top, top + chartH - noteH)
                    drawRoundRect(
                        color = TrackPalette[n.trackIndex % TrackPalette.size].copy(alpha = 0.88f),
                        topLeft = Offset(x1, y),
                        size = Size(w, noteH),
                        cornerRadius = CornerRadius(radius, radius)
                    )
                }
            }
        }
    }
}
