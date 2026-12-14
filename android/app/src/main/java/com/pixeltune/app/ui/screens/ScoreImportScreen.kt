package com.pixeltune.app.ui.screens

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Piano
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pixeltune.app.MainViewModel
import com.pixeltune.app.ui.components.PixelBadge
import com.pixeltune.app.ui.components.StatChip
import com.pixeltune.app.ui.components.SurfaceCard
import com.pixeltune.app.ui.theme.Cyan
import com.pixeltune.app.ui.theme.Ink
import com.pixeltune.app.ui.theme.Surface1
import com.pixeltune.app.ui.theme.Surface2
import com.pixeltune.app.ui.theme.TextSecondary
import com.pixeltune.app.ui.theme.Violet
import com.pixeltune.app.util.Formats

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScoreImportScreen(
    vm: MainViewModel,
    onConfirm: () -> Unit,
    onBack: () -> Unit
) {
    val score = vm.score
    val hasError = score?.parseError != null
    val context = LocalContext.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            vm.pickScore(uri)
        }
    }

    val openPicker = {
        picker.launch(
            arrayOf(
                "audio/midi", "audio/x-midi", "application/x-midi",
                "application/xml", "text/xml", "text/plain",
                "application/octet-stream", "*/*"
            )
        )
    }

    Scaffold(
        containerColor = Ink,
        topBar = {
            TopAppBar(
                title = { Text("导入乐谱") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, null)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Ink)
            )
        },
        bottomBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .navigationBarsPadding()
                    .padding(bottom = 12.dp)
            ) {
                Button(
                    onClick = onConfirm,
                    enabled = score != null && !hasError,
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Violet, contentColor = Ink,
                        disabledContainerColor = Surface2, disabledContentColor = TextSecondary
                    )
                ) {
                    Text("开始转换 8-bit", fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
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
        ) {
            Spacer(Modifier.height(8.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(160.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(
                        Brush.linearGradient(
                            listOf(Surface2, Surface1, Cyan.copy(alpha = 0.18f))
                        )
                    ),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Filled.Piano, null, tint = Cyan, modifier = Modifier.size(56.dp))
                    Spacer(Modifier.height(10.dp))
                    PixelBadge("乐谱 → 芯片音乐", Cyan)
                }
            }

            Spacer(Modifier.height(18.dp))
            if (score == null) {
                if (vm.scoreLoading) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(
                            Modifier.size(20.dp), color = Cyan, strokeWidth = 2.dp
                        )
                        Spacer(Modifier.width(10.dp))
                        Text("正在解析乐谱…", color = TextSecondary)
                    }
                    return@Column
                }
                Text("选择一份乐谱开始", color = TextSecondary)
                Spacer(Modifier.height(14.dp))
                SurfaceCard(
                    modifier = Modifier.fillMaxWidth(),
                    onClick = openPicker
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Piano, null, tint = Violet)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text("选择乐谱文件", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "支持 MIDI(.mid)、MusicXML(.musicxml/.xml)、简谱文本(.txt)",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                SurfaceCard(
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { vm.loadSampleScore() }
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Piano, null, tint = Cyan)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text("载入示例简谱", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "没有乐谱文件？先用内置的小调示例听听效果",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }
                    }
                }
                return@Column
            }

            Text(
                score.fileName,
                style = MaterialTheme.typography.titleLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatChip("格式", score.formatLabel)
                StatChip("速度", if (score.bpm > 1) "${score.bpm.toInt()} BPM" else "—")
                StatChip("音符", "${score.noteCount}")
            }

            Spacer(Modifier.height(12.dp))
            SurfaceCard(Modifier.fillMaxWidth(), onClick = openPicker) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Piano, null, tint = Cyan)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("更换乐谱", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "重新选择 MIDI / MusicXML / 简谱文本，或从乐谱搜索重新导入",
                            style = MaterialTheme.typography.bodySmall, color = TextSecondary
                        )
                    }
                }
            }

            Spacer(Modifier.height(20.dp))
            if (hasError) {
                SurfaceCard(Modifier.fillMaxWidth()) {
                    Text("无法解析这份乐谱", style = MaterialTheme.typography.titleSmall, color = Violet)
                    Spacer(Modifier.height(6.dp))
                    Text(score.parseError ?: "未知错误", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "支持 MIDI(.mid)、MusicXML(.musicxml/.xml) 和简谱文本(.txt)。",
                        style = MaterialTheme.typography.bodySmall, color = TextSecondary
                    )
                }
            } else {
                SurfaceCard(Modifier.fillMaxWidth()) {
                    Text("解析结果", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StatChip("声部", "${score.trackCount}")
                        StatChip("约时长", Formats.durationSec(score.estDurationSec))
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "主旋律进入脉冲波，和弦/低音自动补为三角波与琶音，节奏由编曲引擎生成。",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
                Spacer(Modifier.height(12.dp))
                SurfaceCard(Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier
                                .size(6.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(Cyan)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "乐谱音高精确，转换质量取决于编曲风格与复杂度设置。",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                }
            }

            Spacer(Modifier.height(24.dp))
        }
    }
}
