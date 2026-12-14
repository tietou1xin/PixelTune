package com.pixeltune.app.ui.screens

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import com.pixeltune.app.ui.theme.ContentMaxWidth
import com.pixeltune.app.ui.theme.Cyan
import com.pixeltune.app.ui.theme.Ink
import com.pixeltune.app.ui.theme.Surface1
import com.pixeltune.app.ui.theme.Surface2
import com.pixeltune.app.ui.theme.TextSecondary
import com.pixeltune.app.ui.theme.Violet
import com.pixeltune.app.util.Formats
import com.pixeltune.audio.model.ChipStyle

@OptIn(ExperimentalMaterial3Api::class)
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
    val appVersion = remember {
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull() ?: "1.4.5"
    }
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
                .align(Alignment.TopCenter)
                .widthIn(max = ContentMaxWidth)
                .fillMaxHeight()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(top = 40.dp, bottom = 32.dp)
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
                        "把乐谱变成\n8-bit 芯片音乐",
                        style = MaterialTheme.typography.headlineSmall,
                        lineHeight = 30.sp
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "MIDI / MusicXML / 简谱，本地识别、编曲、合成。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                    Spacer(Modifier.height(16.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = onScorePicked,
                            modifier = Modifier.weight(1f).height(64.dp),
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(4.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Surface2,
                                contentColor = MaterialTheme.colorScheme.onSurface
                            )
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(Icons.Filled.Piano, null, Modifier.size(18.dp), tint = Cyan)
                                Spacer(Modifier.height(4.dp))
                                Text("从乐谱创建", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                            }
                        }
                        Button(
                            onClick = onScoreSearch,
                            modifier = Modifier.weight(1f).height(64.dp),
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(4.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Surface2, contentColor = MaterialTheme.colorScheme.onSurface)
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(Icons.Filled.Search, null, Modifier.size(18.dp), tint = Cyan)
                                Spacer(Modifier.height(4.dp))
                                Text("乐谱搜索", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                            }
                        }
                        Button(
                            onClick = onImageScore,
                            modifier = Modifier.weight(1f).height(64.dp),
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(4.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Surface2, contentColor = MaterialTheme.colorScheme.onSurface)
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(Icons.Filled.Image, null, Modifier.size(18.dp), tint = Cyan)
                                Spacer(Modifier.height(4.dp))
                                Text("AI 识谱", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(28.dp))
            SectionHeader("选择音源风格")
            Spacer(Modifier.height(12.dp))
            StyleDropdown(vm)

            Spacer(Modifier.height(20.dp))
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
            Text(
                "PixelTune v$appVersion · 作者 ixin · MIT License",
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StyleDropdown(vm: MainViewModel) {
    var expanded by remember { mutableStateOf(false) }
    val current = vm.params.style
    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { expanded = !expanded }
    ) {
        OutlinedTextField(
            value = current.label,
            onValueChange = {},
            readOnly = true,
            label = { Text("音源风格") },
            supportingText = {
                Text(
                    current.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier
                .fillMaxWidth()
                .menuAnchor()
        )
        ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            ChipStyle.entries.forEach { style ->
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(style.label, style = MaterialTheme.typography.bodyMedium)
                            Text(
                                style.description,
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary
                            )
                        }
                    },
                    onClick = {
                        vm.setStyle(style)
                        expanded = false
                    }
                )
            }
        }
    }
}

fun styleLabel(name: String): String = runCatching {
    ChipStyle.valueOf(name).label
}.getOrDefault(name)
