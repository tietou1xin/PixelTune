package com.pixeltune.app.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.pixeltune.app.MainViewModel
import com.pixeltune.app.ui.components.PixelBadge
import com.pixeltune.app.ui.components.SectionHeader
import com.pixeltune.app.ui.components.SurfaceCard
import com.pixeltune.app.ui.theme.Blue
import com.pixeltune.app.ui.theme.Cyan
import com.pixeltune.app.ui.theme.Coral
import com.pixeltune.app.ui.theme.Ink
import com.pixeltune.app.ui.theme.Outline
import com.pixeltune.app.ui.theme.Surface1
import com.pixeltune.app.ui.theme.Surface2
import com.pixeltune.app.ui.theme.TextSecondary
import com.pixeltune.app.ui.theme.Violet
import com.pixeltune.audio.model.ChipStyle
import com.pixeltune.audio.model.QualityPreset
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConfigureScreen(
    vm: MainViewModel,
    onStart: () -> Unit,
    onBack: () -> Unit
) {
    var advanced by remember { mutableStateOf(false) }
    val params = vm.params
    val isScore = vm.score != null
    val context = LocalContext.current
    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    fun startWithPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        onStart()
    }

    Scaffold(
        containerColor = Ink,
        topBar = {
            TopAppBar(
                title = { Text(if (isScore) "乐谱转换设置" else "转换配置") },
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
                    .padding(bottom = 10.dp)
            ) {
                Button(
                    onClick = { startWithPermission() },
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Violet, contentColor = Ink)
                ) {
                    Text("开始转换", fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                }
                Text(
                    if (isScore) "乐谱音高精确，通常几秒内完成转换；结果在试听页与原谱对比。"
                    else "3 分钟歌曲通常需要 10–40 秒，可在通知栏查看进度。",
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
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
            Spacer(Modifier.height(4.dp))
            Text(
                "音源风格",
                style = MaterialTheme.typography.titleMedium
            )
            Text(
                "不同风格对应真实的芯片声道配置与合成参数，不只是换颜色。",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
            Spacer(Modifier.height(12.dp))

            ChipStyle.entries.forEach { style ->
                StyleOption(
                    style = style,
                    selected = params.style == style,
                    onClick = { vm.setStyle(style) }
                )
                Spacer(Modifier.height(10.dp))
            }

            Spacer(Modifier.height(10.dp))
            SectionHeader("转换质量")
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                QualityPreset.entries.forEach { q ->
                    QualityChip(
                        label = q.label,
                        selected = params.quality == q,
                        onClick = { vm.setQuality(q) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            Spacer(Modifier.height(22.dp))
            SliderRow(
                title = "旋律保留",
                value = params.melodyRetention,
                label = "${(params.melodyRetention * 100).roundToInt()}%",
                onChange = { vm.setMelodyRetention(it) }
            )
            if (isScore) {
                Text(
                    "乐谱输入默认 100% 保留全部旋律音；调低后才会按比例精简短音（不再随机丢音）。",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    modifier = Modifier.padding(bottom = 6.dp)
                )
            }
            SliderRow(
                title = "编曲复杂度",
                value = params.complexity,
                label = "${(params.complexity * 100).roundToInt()}%",
                onChange = { vm.setComplexity(it) }
            )
            SliderRow(
                title = "速度",
                value = (params.tempoScale - 0.75f) / 0.5f,
                label = "×${"%.2f".format(params.tempoScale)}",
                onChange = { vm.setTempoScale(0.75f + it * 0.5f) }
            )

            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { advanced = !advanced }
                    .padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("高级选项", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.weight(1f))
                Icon(
                    if (advanced) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    null, tint = TextSecondary
                )
            }
            AnimatedVisibility(visible = advanced) {
                Column {
                    ToggleRow(
                        title = "生成鼓点",
                        subtitle = "根据原曲检测到的鼓点映射到噪声通道",
                        checked = params.addDrums,
                        onChange = { vm.setAddDrums(it) }
                    )
                    ToggleRow(
                        title = "调性吸附",
                        subtitle = "把明显的走音吸附到调内音，减少刺耳感",
                        checked = params.snapToKey,
                        onChange = { vm.setSnapToKey(it) }
                    )
                    SurfaceCard(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                        Text("输出格式", style = MaterialTheme.typography.titleSmall)
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PixelBadge("WAV · 44.1kHz / 16bit", Cyan)
                            PixelBadge("MP3 · 后续版本", TextSecondary)
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "WAV 无损，兼容所有播放器与剪辑软件。",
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

@Composable
private fun StyleOption(style: ChipStyle, selected: Boolean, onClick: () -> Unit) {
    val accent = when (style) {
        ChipStyle.NES_CLASSIC -> Violet
        ChipStyle.GAMEBOY -> Cyan
        ChipStyle.ARCADE -> Blue
        ChipStyle.RETRO_SYNTH -> TextSecondary
        ChipStyle.MSX -> Blue
        ChipStyle.C64_SID -> Coral
        ChipStyle.PICO8 -> Violet
        ChipStyle.PC98_FM -> Cyan
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(if (selected) accent.copy(alpha = 0.12f) else Surface1)
            .border(
                1.dp,
                if (selected) accent.copy(alpha = 0.7f) else Outline.copy(alpha = 0.5f),
                RoundedCornerShape(16.dp)
            )
            .clickable(onClick = onClick)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    style.label,
                    style = MaterialTheme.typography.titleSmall,
                    color = if (selected) accent else MaterialTheme.colorScheme.onSurface
                )
                if (selected) {
                    Spacer(Modifier.width(8.dp))
                    PixelBadge("已选", accent)
                }
            }
            Spacer(Modifier.height(3.dp))
            Text(
                style.description,
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
        }
    }
}

@Composable
private fun QualityChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) Violet.copy(alpha = 0.16f) else Surface1)
            .border(
                1.dp,
                if (selected) Violet.copy(alpha = 0.6f) else Surface2,
                RoundedCornerShape(12.dp)
            )
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
        horizontalArrangement = Arrangement.Center
    ) {
        Text(
            label,
            style = MaterialTheme.typography.titleSmall,
            color = if (selected) Violet else TextSecondary
        )
    }
}

@Composable
private fun SliderRow(
    title: String,
    value: Float,
    label: String,
    onChange: (Float) -> Unit
) {
    Column(Modifier.padding(vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.weight(1f))
            Text(
                label,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace
                ),
                color = Cyan
            )
        }
        Slider(value = value.coerceIn(0f, 1f), onValueChange = onChange)
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
        }
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(checkedTrackColor = Violet)
        )
    }
}
