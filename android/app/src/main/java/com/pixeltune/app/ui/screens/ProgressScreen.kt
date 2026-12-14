package com.pixeltune.app.ui.screens

import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pixeltune.app.MainViewModel
import com.pixeltune.app.data.ConversionState
import com.pixeltune.app.ui.components.PixelBadge
import com.pixeltune.app.ui.theme.Coral
import com.pixeltune.app.ui.theme.Cyan
import com.pixeltune.app.ui.theme.Ink
import com.pixeltune.app.ui.theme.Outline
import com.pixeltune.app.ui.theme.Surface1
import com.pixeltune.app.ui.theme.Surface2
import com.pixeltune.app.ui.theme.TextSecondary
import com.pixeltune.app.ui.theme.Violet
import com.pixeltune.audio.model.Stage

private val STAGES_AUDIO = listOf(
    Stage.DECODING to "读取音频",
    Stage.ANALYZING to "分析音频",
    Stage.PITCH to "提取旋律",
    Stage.RHYTHM to "识别节奏",
    Stage.ARRANGING to "自动编曲",
    Stage.SYNTHESIZING to "芯片合成",
    Stage.EXPORTING to "写入文件"
)

private val STAGES_SCORE = listOf(
    Stage.ANALYZING to "解析乐谱 · 匹配声部",
    Stage.ARRANGING to "编排伴奏 · 声道分配",
    Stage.SYNTHESIZING to "芯片合成",
    Stage.EXPORTING to "写入文件"
)

@Composable
fun ProgressScreen(
    vm: MainViewModel,
    state: ConversionState,
    onCompleted: (Long) -> Unit,
    onCancelled: () -> Unit
) {
    val isScore = vm.score != null
    val scoreStages = STAGES_SCORE.map { (stage, label) ->
        if (stage == Stage.SYNTHESIZING) stage to "${vm.params.style.label} 合成" else stage to label
    }
    val STAGES = if (isScore) scoreStages else STAGES_AUDIO
    var maxStage by remember { mutableIntStateOf(0) }
    var lastProgress by remember { mutableStateOf(0f) }

    val running = state as? ConversionState.Running
    LaunchedEffect(running?.stage) {
        if (running != null) {
            val idx = STAGES.indexOfFirst { it.first == running.stage }
            if (idx in STAGES.indices && idx > maxStage) maxStage = idx
            lastProgress = running.progress
        }
    }
    LaunchedEffect(state) {
        if (state is ConversionState.Completed) onCompleted(state.conversionId)
    }

    val progress = when (state) {
        is ConversionState.Running -> state.progress
        is ConversionState.Completed -> 1f
        else -> 0f
    }
    val animated by animateFloatAsState(progress, label = "conv-progress")

    Box(modifier = Modifier.fillMaxSize().background(Ink)) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 48.dp)
        ) {
            Spacer(Modifier.height(12.dp))
            PixelBadge("8-BIT ENGINE", Cyan)
            Spacer(Modifier.height(16.dp))
            Text(
                when (state) {
                    is ConversionState.Completed -> "转换完成"
                    is ConversionState.Failed -> "转换失败"
                    is ConversionState.Cancelled -> "已取消"
                    else -> "正在重编曲"
                },
                style = MaterialTheme.typography.headlineMedium
            )
            Spacer(Modifier.height(6.dp))
            Text(
                running?.title ?: vm.track?.title ?: vm.score?.fileName ?: "",
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary,
                maxLines = 1
            )

            Spacer(Modifier.height(28.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(Surface1)
                    .border(1.dp, Outline.copy(alpha = 0.5f), RoundedCornerShape(20.dp))
                    .padding(18.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(CircleShape)
                        .background(Violet.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    if (state is ConversionState.Running) {
                        CircularProgressIndicator(
                            progress = { animated },
                            modifier = Modifier.size(56.dp),
                            color = Cyan,
                            strokeWidth = 3.dp,
                            trackColor = Surface2
                        )
                    } else {
                        Icon(
                            if (state is ConversionState.Completed) Icons.Filled.Check
                            else Icons.Filled.ErrorOutline,
                            null,
                            tint = if (state is ConversionState.Completed) Cyan else Coral
                        )
                    }
                }
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        (if (state is ConversionState.Running) state.stage.label
                        else if (state is ConversionState.Completed) "完成"
                        else "已停止"),
                        style = MaterialTheme.typography.titleMedium
                    )
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(
                        progress = { if (state is ConversionState.Running) animated else if (state is ConversionState.Completed) 1f else 0f },
                        modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                        color = Cyan,
                        trackColor = Surface2
                    )
                }
                Spacer(Modifier.width(12.dp))
                Text(
                    "${(animated * 100).toInt()}%",
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold
                    ),
                    color = Cyan
                )
            }

            Spacer(Modifier.height(24.dp))
            STAGES.forEachIndexed { index, (stage, label) ->
                val done = index < maxStage || state is ConversionState.Completed
                val active = index == maxStage && state is ConversionState.Running
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 7.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(22.dp)
                            .clip(CircleShape)
                            .background(
                                when {
                                    done -> Cyan.copy(alpha = 0.25f)
                                    active -> Violet.copy(alpha = 0.25f)
                                    else -> Surface2
                                }
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        when {
                            done -> Icon(Icons.Filled.Check, null, tint = Cyan, modifier = Modifier.size(14.dp))
                            active -> Box(
                                Modifier.size(8.dp).clip(CircleShape).background(Violet)
                            )
                            else -> Text(
                                "${index + 1}",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary
                            )
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    Text(
                        label,
                        style = MaterialTheme.typography.bodyMedium,
                        color = when {
                            done -> MaterialTheme.colorScheme.onSurface
                            active -> Violet
                            else -> TextSecondary
                        }
                    )
                    Spacer(Modifier.height(24.dp))
                    if (active) {
                        Text(
                            "进行中",
                            style = MaterialTheme.typography.labelSmall,
                            color = Violet
                        )
                    }
                }
            }

            Spacer(Modifier.height(24.dp))

            if (state is ConversionState.Failed) {
                Text(
                    state.message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = Coral
                )
                Spacer(Modifier.height(12.dp))
            }
            if (state is ConversionState.Cancelled) {
                Text(
                    "已取消本次转换",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )
                Spacer(Modifier.height(12.dp))
            }

            when (state) {
                is ConversionState.Running -> {
                    OutlinedButton(
                        onClick = { vm.cancelConversion() },
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(Icons.Filled.Close, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("取消转换")
                    }
                }
                is ConversionState.Failed -> {
                    Button(
                        onClick = onCancelled,
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Surface2, contentColor = MaterialTheme.colorScheme.onSurface)
                    ) { Text("返回") }
                }
                is ConversionState.Cancelled -> {
                    Button(
                        onClick = onCancelled,
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Surface2, contentColor = MaterialTheme.colorScheme.onSurface)
                    ) { Text("返回配置") }
                }
                else -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.GraphicEq, null, tint = Cyan)
                        Spacer(Modifier.width(8.dp))
                        Text("演奏中…", color = TextSecondary)
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}
