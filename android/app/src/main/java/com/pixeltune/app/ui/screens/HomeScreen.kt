package com.pixeltune.app.ui.screens

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Piano
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.pixeltune.app.MainViewModel
import com.pixeltune.app.ui.Routes
import com.pixeltune.app.ui.components.PixelBackdrop
import com.pixeltune.app.ui.components.PixelBadge
import com.pixeltune.app.ui.components.PixelLogo
import com.pixeltune.app.ui.components.SectionHeader
import com.pixeltune.app.ui.components.SurfaceCard
import com.pixeltune.app.ui.theme.Blue
import com.pixeltune.app.ui.theme.Cyan
import com.pixeltune.app.ui.theme.Ink
import com.pixeltune.app.ui.theme.Surface1
import com.pixeltune.app.ui.theme.Surface2
import com.pixeltune.app.ui.theme.TextSecondary
import com.pixeltune.app.ui.theme.Violet
import com.pixeltune.app.util.Formats
import com.pixeltune.audio.model.ChipStyle

@Composable
fun HomeScreen(
    vm: MainViewModel,
    onTrackPicked: () -> Unit,
    onOpenPreview: (Long) -> Unit,
    onOpenHistory: () -> Unit,
    onScorePicked: () -> Unit = {},
    onScoreSearch: () -> Unit = {},
    onImageScore: () -> Unit = {}
) {
    val context = LocalContext.current
    val history by vm.history.collectAsState()
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            vm.pickTrack(uri)
            onTrackPicked()
        }
    }


    Box(modifier = Modifier.fillMaxSize().background(Ink)) {
        PixelBackdrop()
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(top = 56.dp, bottom = 32.dp)
        ) {
            // 品牌区
            Row(verticalAlignment = Alignment.CenterVertically) {
                PixelLogo(46.dp)
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(
                        "PixelTune",
                        style = MaterialTheme.typography.headlineMedium,
                        letterSpacing = (-0.8).sp
                    )
                    Text(
                        "8-BIT MUSIC CONVERTER",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary,
                        fontSize = 9.sp
                    )
                }
            }
            Spacer(Modifier.height(28.dp))

            // 主视觉卡片
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(24.dp))
                    .background(
                        Brush.linearGradient(
                            listOf(Violet.copy(alpha = 0.18f), Surface1, Cyan.copy(alpha = 0.10f))
                        )
                    )
                    .border(
                        1.dp, Violet.copy(alpha = 0.35f), RoundedCornerShape(24.dp)
                    )
                    .padding(20.dp)
            ) {
                Column {
                    PixelBadge("LOCAL · 本地转换", Cyan)
                    Spacer(Modifier.height(14.dp))
                    Text(
                        "把一份乐谱\n变成 8-bit 芯片音乐",
                        style = MaterialTheme.typography.headlineSmall,
                        lineHeight = 32.sp
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "导入 MIDI 或简谱，用 NES 的脉冲波、三角波和噪声通道重新编曲演奏。乐谱音高精确，成品立刻听得出原曲。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                    Spacer(Modifier.height(20.dp))
                    Button(
                        onClick = onScorePicked,
                        modifier = Modifier.fillMaxWidth().height(52.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Violet,
                            contentColor = Ink
                        )
                    ) {
                        Icon(Icons.Filled.Piano, null, Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("从乐谱创建 8-bit", fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = onScoreSearch,
                            modifier = Modifier.weight(1f).height(46.dp),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Surface1, contentColor = Cyan)
                        ) {
                            Icon(Icons.Filled.Search, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("乐谱搜索", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                        Button(
                            onClick = onImageScore,
                            modifier = Modifier.weight(1f).height(46.dp),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Surface1, contentColor = Cyan)
                        ) {
                            Icon(Icons.Filled.Image, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("AI 识谱", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }

            Spacer(Modifier.height(28.dp))
            SectionHeader("选择音源风格")
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StylePill(ChipStyle.NES_CLASSIC, vm, Modifier.weight(1f))
                StylePill(ChipStyle.GAMEBOY, vm, Modifier.weight(1f))
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StylePill(ChipStyle.ARCADE, vm, Modifier.weight(1f))
                StylePill(ChipStyle.RETRO_SYNTH, vm, Modifier.weight(1f))
            }

            Spacer(Modifier.height(28.dp))
            SectionHeader("最近的转换") {
                TextButton(onClick = onOpenHistory) {
                    Text("全部", color = Cyan)
                    Icon(Icons.Filled.ArrowForward, null, Modifier.size(16.dp))
                }
            }
            Spacer(Modifier.height(10.dp))
            if (history.isEmpty()) {
                SurfaceCard(Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.History, null, tint = TextSecondary)
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text("还没有转换记录", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "导入一份乐谱，几秒钟后就能听到 8-bit 版本",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }
                    }
                }
            } else {
                history.take(3).forEach { item ->
                    SurfaceCard(
                        modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
                        onClick = { onOpenPreview(item.id) }
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(42.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Surface2),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Filled.PlayArrow, null, tint = Cyan)
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    item.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1
                                )
                                Text(
                                    "${styleLabel(item.style)} · ${Formats.durationSec(item.durationSec)} · ${Formats.relativeTime(item.createdAt)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary
                                )
                            }
                            Icon(Icons.Filled.ArrowForward, null, tint = TextSecondary)
                        }
                    }
                }
            }

            Spacer(Modifier.height(6.dp))
            TextButton(onClick = { launcher.launch(arrayOf("audio/*")) }) {
                Text(
                    "音频转换（实验性 · 仅限旋律清晰的曲目）",
                    color = TextSecondary,
                    fontSize = 12.sp
                )
            }

            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(6.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(Cyan)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    "全程本地处理，音频不会离开你的手机",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            }
        }
    }
}

@Composable
private fun StylePill(style: ChipStyle, vm: MainViewModel, modifier: Modifier = Modifier) {
    val selected = vm.params.style == style
    val accent = when (style) {
        ChipStyle.NES_CLASSIC -> Violet
        ChipStyle.GAMEBOY -> Cyan
        ChipStyle.ARCADE -> Blue
        ChipStyle.RETRO_SYNTH -> TextSecondary
    }
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(if (selected) accent.copy(alpha = 0.14f) else Surface1)
            .border(
                1.dp,
                if (selected) accent.copy(alpha = 0.6f) else Surface2,
                RoundedCornerShape(14.dp)
            )
            .padding(horizontal = 12.dp, vertical = 12.dp)
            .then(Modifier)
    ) {
        Text(
            style.label,
            style = MaterialTheme.typography.titleSmall,
            color = if (selected) accent else MaterialTheme.colorScheme.onSurface,
            fontSize = 13.sp
        )
        Spacer(Modifier.height(3.dp))
        Text(
            when (style) {
                ChipStyle.NES_CLASSIC -> "经典红白机"
                ChipStyle.GAMEBOY -> "清脆掌机"
                ChipStyle.ARCADE -> "街机高能"
                ChipStyle.RETRO_SYNTH -> "复古合成"
            },
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary,
            fontSize = 11.sp
        )
    }
}

fun styleLabel(name: String): String = runCatching {
    ChipStyle.valueOf(name).label
}.getOrDefault(name)
