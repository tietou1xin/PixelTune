package com.pixeltune.app.ui.screens

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pixeltune.app.MainViewModel
import com.pixeltune.app.audio.AudioPlayer
import com.pixeltune.app.data.db.ConversionEntity
import com.pixeltune.app.export.Exporter
import com.pixeltune.app.ui.components.PixelBadge
import com.pixeltune.app.ui.components.SavedScoreScreen
import com.pixeltune.app.ui.components.StatChip
import com.pixeltune.app.ui.components.SurfaceCard
import com.pixeltune.app.ui.components.WaveformBars
import com.pixeltune.app.ui.theme.Blue
import com.pixeltune.app.ui.theme.Coral
import com.pixeltune.app.ui.theme.Cyan
import com.pixeltune.app.ui.theme.Ink
import com.pixeltune.app.ui.theme.Outline
import com.pixeltune.app.ui.theme.Surface1
import com.pixeltune.app.ui.theme.Surface2
import com.pixeltune.app.ui.theme.TextSecondary
import com.pixeltune.app.ui.theme.Violet
import com.pixeltune.app.util.Formats
import java.io.File
import kotlin.math.roundToInt

private enum class PlaybackSource { ORIGINAL, CHIPTUNE }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PreviewScreen(
    vm: MainViewModel,
    conversionId: Long,
    onExport: () -> Unit,
    onBack: () -> Unit,
    onHome: () -> Unit
) {
    val context = LocalContext.current
    var entity by remember { mutableStateOf<ConversionEntity?>(null) }
    var source by remember { mutableStateOf(PlaybackSource.CHIPTUNE) }
    val player = remember { AudioPlayer(context) }
    var playing by remember { mutableStateOf(false) }
    var positionMs by remember { mutableLongStateOf(0L) }
    var showSavedScore by remember { mutableStateOf(false) }

    LaunchedEffect(conversionId) {
        entity = vm.entity(conversionId)
        entity?.let { e ->
            originalPlaybackUri(context, e)?.let { vm.requestSourcePeaks(it) }
            vm.loadOutputPeaks(e.outputPath ?: "", e.id)
        }
    }

    DisposableEffect(Unit) {
        val listener = object : androidx.media3.common.Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playing = isPlaying
            }
        }
        player.addListener(listener)
        onDispose { player.release() }
    }

    LaunchedEffect(entity, source) {
        val e = entity ?: return@LaunchedEffect
        val uri = if (source == PlaybackSource.CHIPTUNE && e.outputPath != null) {
            Uri.fromFile(File(e.outputPath))
        } else {
            originalPlaybackUri(context, e)
        }
        if (uri == null) {
            // 乐谱记录没有参考音轨（旧版本转换）：退回 8-bit，避免把 .mid 交给播放器
            if (source == PlaybackSource.ORIGINAL) source = PlaybackSource.CHIPTUNE
            return@LaunchedEffect
        }
        val keep = positionMs
        player.load(uri, play = playing)
        player.seekToMs(keep)
    }

    LaunchedEffect(playing) {
        while (playing) {
            positionMs = player.positionMs
            if (!player.isPlaying) playing = false
            kotlinx.coroutines.delay(150)
        }
    }

    val e = entity
    if (showSavedScore && e != null) {
        SavedScoreScreen(e) { showSavedScore = false }
        return
    }
    val canPlayOriginal = e?.let { originalPlaybackUri(context, it) } != null
    val totalMs = when (source) {
        PlaybackSource.CHIPTUNE -> if (player.durationMs > 0) player.durationMs
        else ((e?.durationSec ?: 0.0) * 1000).toLong()
        PlaybackSource.ORIGINAL -> if (player.durationMs > 0) player.durationMs
        else ((e?.durationSec ?: 0.0) * 1000).toLong()
    }
    val progress = if (totalMs > 0) positionMs.toFloat() / totalMs else 0f

    Scaffold(
        containerColor = Ink,
        topBar = {
            TopAppBar(
                title = { Text("8-bit 试听") },
                navigationIcon = {
                    IconButton(onClick = {
                        player.player.pause()
                        onBack()
                    }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null) }
                },
                actions = {
                    IconButton(onClick = onHome) { Icon(Icons.Filled.Home, null) }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Ink)
            )
        },
        bottomBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .navigationBarsPadding()
                    .padding(top = 8.dp, bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = onExport,
                    modifier = Modifier.weight(1f).height(50.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Violet, contentColor = Ink)
                ) {
                    Icon(Icons.Filled.FileDownload, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("导出", fontWeight = FontWeight.SemiBold)
                }
                Button(
                    onClick = {
                        val path = e?.outputPath
                        if (path != null) e?.let { Exporter.share(context, File(path), Exporter.suggestedName(it.title, it.style)) }
                    },
                    modifier = Modifier.weight(1f).height(50.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Surface2,
                        contentColor = MaterialTheme.colorScheme.onSurface
                    )
                ) {
                    Icon(Icons.Filled.Share, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("分享")
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .navigationBarsPadding()
        ) {
            Spacer(Modifier.height(4.dp))
            Text(
                e?.title ?: "加载中…",
                style = MaterialTheme.typography.titleLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                e?.let { PixelBadge(styleLabel(it.style), Violet) }
                if (e?.status == "COMPLETED") PixelBadge("WAV 就绪", Cyan)
            }

            if (e != null && !e.scorePath.isNullOrBlank()) {
                Spacer(Modifier.height(10.dp))
                SurfaceCard(Modifier.fillMaxWidth(), onClick = { showSavedScore = true }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.MusicNote, null, tint = Cyan, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                if (isScoreRecord(e)) "查看本次转换的乐谱" else "查看乐谱",
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                "对照原图检查识谱误差 / 查看转换使用的谱面（已保存在转换结果中）",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowForward,
                            null,
                            tint = TextSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
            // A/B 切换
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Surface1)
                    .border(1.dp, Outline.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
                    .padding(4.dp)
            ) {
                Segment(
                    "原曲", source == PlaybackSource.ORIGINAL,
                    Modifier.weight(1f), enabled = canPlayOriginal
                ) {
                    if (canPlayOriginal && source != PlaybackSource.ORIGINAL) {
                        source = PlaybackSource.ORIGINAL
                        positionMs = 0
                        player.seekToMs(0)
                    }
                }
                Segment(
                    "8-bit", source == PlaybackSource.CHIPTUNE,
                    Modifier.weight(1f)
                ) {
                    if (source != PlaybackSource.CHIPTUNE) {
                        source = PlaybackSource.CHIPTUNE
                        positionMs = 0
                        player.seekToMs(0)
                    }
                }
            }

            if (e != null && isScoreRecord(e)) {
                Spacer(Modifier.height(6.dp))
                Text(
                    if (canPlayOriginal) "「原曲」是乐谱的钢琴参考音轨（乐谱输入没有原始录音），用于对比音高与节奏。"
                    else "这条旧记录没有参考音轨；重新转换一次即可生成「原曲」参考。",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            }

            Spacer(Modifier.height(18.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(
                        Brush.linearGradient(
                            listOf(Surface1, Surface1, Violet.copy(alpha = 0.10f))
                        )
                    )
                    .border(1.dp, Outline.copy(alpha = 0.4f), RoundedCornerShape(20.dp))
                    .padding(18.dp)
            ) {
                Column {
                    WaveformBars(
                        peaks = if (source == PlaybackSource.CHIPTUNE) {
                            e?.let { vm.peaksFor("out:${it.id}") } ?: FloatArray(0)
                        } else {
                            e?.let { rec ->
                                originalPlaybackUri(context, rec)?.let { uri -> vm.sourcePeaks(uri) }
                            } ?: FloatArray(0)
                        },
                        progress = progress,
                        height = 110.dp,
                        activeColor = if (source == PlaybackSource.CHIPTUNE) Cyan else Violet,
                        onSeek = { f ->
                            player.seekToFraction(f)
                            positionMs = player.positionMs
                        }
                    )
                    Spacer(Modifier.height(14.dp))
                    Slider(
                        value = progress.coerceIn(0f, 1f),
                        onValueChange = { f ->
                            player.seekToFraction(f)
                            positionMs = player.positionMs
                        },
                        colors = SliderDefaults.colors(
                            thumbColor = Cyan,
                            activeTrackColor = Cyan,
                            inactiveTrackColor = Surface2
                        )
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            Formats.position(positionMs),
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontFamily = FontFamily.Monospace
                            ),
                            color = TextSecondary
                        )
                        Spacer(Modifier.weight(1f))
                        Text(
                            Formats.duration(totalMs),
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontFamily = FontFamily.Monospace
                            ),
                            color = TextSecondary
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(62.dp)
                                .clip(CircleShape)
                                .background(if (source == PlaybackSource.CHIPTUNE) Cyan else Violet)
                                .clickable {
                                    player.toggle()
                                    playing = player.isPlaying
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                null,
                                tint = Ink,
                                modifier = Modifier.size(30.dp)
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(18.dp))
            Text("分析结果", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatChip("BPM", Formats.bpm(e?.bpm ?: 0.0))
                StatChip("调性（推测）", e?.keyLabel?.let { Formats.keyLabel(it) }?.ifEmpty { "--" } ?: "--")
                StatChip(
                    "旋律置信度",
                    if (e != null) "${(e.melodyConfidence * 100).roundToInt()}%" else "--"
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatChip("质量档位", e?.quality?.let { Formats.qualityLabel(it) } ?: "--")
                StatChip("时长", Formats.durationSec(e?.durationSec ?: 0.0))
            }

            val warnings = e?.warnings?.split(" | ")?.filter { it.isNotBlank() } ?: emptyList()
            if (warnings.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                SurfaceCard(Modifier.fillMaxWidth()) {
                    Text(
                        "提示",
                        style = MaterialTheme.typography.titleSmall,
                        color = Coral
                    )
                    Spacer(Modifier.height(6.dp))
                    warnings.forEach { w ->
                        Text(
                            "· $w",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                }
            }

            Spacer(Modifier.height(20.dp))
        }
    }
}

@Composable
private fun Segment(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(11.dp))
            .background(if (selected) Cyan.copy(alpha = 0.16f) else Surface1)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 11.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            style = MaterialTheme.typography.titleSmall,
            color = (if (selected) Cyan else TextSecondary).copy(alpha = if (enabled) 1f else 0.4f)
        )
    }
}

/**
 * 乐谱转换记录。
 *
 * 注意：转换完成后 keyLabel 会被写成调性（如 "A minor"），所以不能只看前缀；
 * 同时按源文件名后缀判断，兼容旧记录。
 */
private fun isScoreRecord(e: ConversionEntity): Boolean {
    if (e.keyLabel.startsWith("乐谱")) return true
    val name = e.sourceName.lowercase()
    return name.endsWith(".mid") || name.endsWith(".midi") ||
        name.endsWith(".musicxml") || name.endsWith(".mxl") ||
        name.endsWith(".xml") || name.endsWith(".jianpu") || name.endsWith(".txt")
}

/**
 * 试听页的“原曲”音源：
 * - 音频输入：直接播放用户选择的音频；
 * - 乐谱输入：播放转换时渲染的钢琴参考轨（pixeltune_<id>_ref.wav）；
 * - 旧版乐谱记录没有参考轨时返回 null，由 UI 退回 8-bit，避免把 .mid 交给播放器。
 */
private fun originalPlaybackUri(context: android.content.Context, e: ConversionEntity): Uri? {
    if (!isScoreRecord(e)) return runCatching { Uri.parse(e.sourceUri) }.getOrNull()
    val ref = File(File(context.filesDir, "exports"), "pixeltune_${e.id}_ref.wav")
    return if (ref.exists() && ref.length() > 44) Uri.fromFile(ref) else null
}
