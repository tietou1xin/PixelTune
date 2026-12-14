package com.pixeltune.app.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pixeltune.app.MainViewModel
import com.pixeltune.audio.score.JianpuTextNormalizer
import com.pixeltune.app.ui.components.SurfaceCard
import com.pixeltune.app.ui.components.JianpuScoreView
import com.pixeltune.app.ui.theme.Cyan
import com.pixeltune.app.ui.theme.Ink
import com.pixeltune.app.ui.theme.Surface2
import com.pixeltune.app.ui.theme.TextSecondary
import com.pixeltune.app.ui.theme.Violet
import kotlinx.coroutines.delay

/**
 * 图片简谱：选图 → 视觉大模型识谱 → 用户校对 → 转换。
 *
 * v1.4 起移除本地普通 OCR：普通 OCR 读不出八度点/减时线，结果不可用；
 * 统一交给视觉大模型，再由用户校对。可配置 Magpie、OpenAI 或局域网本地模型。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ImageScoreScreen(
    vm: MainViewModel,
    onImported: () -> Unit,
    onOpenAiSettings: () -> Unit,
    onBack: () -> Unit
) {
    var text by remember { mutableStateOf("") }
    var status by remember { mutableStateOf<String?>(null) }
    var imageUri by remember { mutableStateOf<Uri?>(null) }
    var showAiConfirm by remember { mutableStateOf(false) }
    var showAiRefineConfirm by remember { mutableStateOf(false) }
    var showFixConfirm by remember { mutableStateOf(false) }
    var fixNote by remember { mutableStateOf("") }
    var scoreTitle by remember { mutableStateOf("") }
    var aiError by remember { mutableStateOf<String?>(null) }
    var elapsedSec by remember { mutableStateOf(0) }

    LaunchedEffect(vm.aiBusy) {
        elapsedSec = 0
        while (vm.aiBusy) {
            delay(1000)
            elapsedSec++
        }
    }

    fun runAi(u: Uri) {
        aiError = null
        vm.recognizeWithAi(u) { result, err ->
            if (result != null) {
                val normalized = JianpuTextNormalizer.normalize(result)
                text = normalized
                if (scoreTitle.isBlank()) {
                    val detected = Regex(
                        "(?im)^(?:title|曲名|歌名|标题)\\s*[=:：]\\s*(.+)$"
                    ).find(normalized)?.groupValues?.get(1)?.trim()
                    if (!detected.isNullOrBlank()) scoreTitle = detected
                }
                status = "AI 识别完成，请务必校对"
            } else {
                aiError = err ?: "AI 识谱失败"
            }
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        imageUri = uri
        status = "图片已选择，点「AI 识谱」上传识别"
        aiError = null
    }

    Scaffold(
        containerColor = Ink,
        topBar = {
            TopAppBar(
                title = { Text("AI 图片识谱") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null) }
                },
                actions = {
                    IconButton(onClick = onOpenAiSettings) {
                        Icon(Icons.Filled.Settings, "视觉模型设置", tint = TextSecondary)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Ink)
            )
        },
        bottomBar = {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp)
                    .navigationBarsPadding().padding(bottom = 12.dp)
            ) {
                Button(
                    onClick = {
                        if (text.isNotBlank()) vm.importJianpuText(text, scoreTitle) { ok -> if (ok) onImported() }
                    },
                    enabled = text.isNotBlank(),
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Violet, contentColor = Ink,
                        disabledContainerColor = Surface2, disabledContentColor = TextSecondary
                    )
                ) { Text("用校对后的简谱转换", fontWeight = FontWeight.SemiBold, fontSize = 16.sp) }
            }
        }
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
        ) {
            Spacer(Modifier.height(8.dp))
            SurfaceCard(Modifier.fillMaxWidth(), onClick = { picker.launch("image/*") }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Image, null, tint = Cyan)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("选择简谱图片", style = MaterialTheme.typography.titleSmall)
                        Text(
                            if (imageUri == null) "支持照片 / 截图；识别后先校对再转换"
                            else "已选择图片，可重新选择",
                            style = MaterialTheme.typography.bodySmall, color = TextSecondary
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            SurfaceCard(
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    when {
                        !vm.aiConfig.enabled -> onOpenAiSettings()
                        imageUri == null -> aiError = "请先选择图片"
                        else -> showAiConfirm = true
                    }
                }
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.AutoAwesome, null, tint = Violet)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("AI 识谱", style = MaterialTheme.typography.titleSmall)
                        Text(
                            if (vm.aiConfig.enabled)
                                "${vm.aiConfig.model} · ${if (vm.aiConfig.protocol == "chat") "Chat" else if (vm.aiConfig.protocol == "responses") "Responses" else "自动"} · 推理 ${vm.aiConfig.reasoningEffort.ifBlank { "默认" }}；八度 / 时值仍需校对"
                            else
                                "需先配置视觉大模型（Magpie / OpenAI / 本地兼容接口）",
                            style = MaterialTheme.typography.bodySmall, color = TextSecondary
                        )
                    }
                    if (vm.aiBusy) {
                        CircularProgressIndicator(Modifier.size(20.dp), color = Violet, strokeWidth = 2.dp)
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "取消",
                            color = Violet,
                            fontSize = 12.sp,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable { vm.cancelAi() }
                                .padding(horizontal = 6.dp, vertical = 3.dp)
                        )
                    }
                }
            }
            aiError?.let {
                Spacer(Modifier.height(6.dp))
                Text(it, color = Violet, style = MaterialTheme.typography.bodySmall)
            }
            vm.aiStage?.let {
                Spacer(Modifier.height(6.dp))
                Text(
                    if (vm.aiBusy) "$it · 已等待 ${elapsedSec}s" else it,
                    color = Cyan,
                    style = MaterialTheme.typography.bodySmall
                )
                if (vm.aiBusy && elapsedSec >= 30) {
                    Text(
                        "部分网关不返回思考内容，正文会在模型思考完成后出现；可随时取消。",
                        color = TextSecondary,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
            if (vm.aiBusy || vm.aiReasoning.isNotBlank() || vm.aiPartialContent.isNotBlank()) {
                val step = when {
                    text.isNotBlank() && !vm.aiBusy -> 4
                    vm.aiPartialContent.isNotBlank() -> 3
                    vm.aiReasoningTokens > 0 || vm.aiReasoning.isNotBlank() -> 2
                    else -> 1
                }
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("上传", "思考", "生成简谱", "校对").forEachIndexed { index, label ->
                        Text(
                            label,
                            color = if (index + 1 <= step) Cyan else TextSecondary,
                            style = MaterialTheme.typography.labelSmall
                        )
                        if (index < 3) {
                            Text("›", color = TextSecondary, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
            if (vm.aiBusy || vm.aiReasoning.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                SurfaceCard(Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("模型思考（实时）", style = MaterialTheme.typography.labelMedium, color = Cyan)
                        Spacer(Modifier.weight(1f))
                        Text(
                            "${vm.aiReasoningTokens} tokens",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        vm.aiReasoning.takeLast(200).ifBlank { "等待模型输出…" },
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.fillMaxWidth().basicMarquee()
                    )
                }
            }

            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = scoreTitle,
                onValueChange = { scoreTitle = it },
                label = { Text("曲名（用于记录和导出文件名）") },
                placeholder = { Text("例如：茉莉花") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                textStyle = MaterialTheme.typography.bodySmall
            )

            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("识别结果（请校对）", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.weight(1f))
                TextButton(
                    onClick = {
                        when {
                            text.isBlank() -> status = "请先识别或手动输入简谱"
                            vm.aiConfig.enabled -> showAiRefineConfirm = true
                            else -> onOpenAiSettings()
                        }
                    },
                    enabled = !vm.aiBusy
                ) {
                    if (vm.aiBusy) {
                        CircularProgressIndicator(Modifier.size(16.dp), color = Cyan, strokeWidth = 2.dp)
                    } else {
                        Text("AI 整理格式", color = Cyan, style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                "把数字改成正确的简谱：1-7 为音级，0 为休止；' 升八度，, 降八度；" +
                    "「_」减半拍，「-」延长一拍，「.」附点；「|」小节线。可在开头加一行 key=Bb、bpm=130。",
                style = MaterialTheme.typography.bodySmall, color = TextSecondary
            )
            Spacer(Modifier.height(10.dp))
            if (text.isNotBlank()) {
                SurfaceCard(Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("乐谱预览", style = MaterialTheme.typography.labelMedium, color = Cyan)
                        Spacer(Modifier.weight(1f))
                        Text(
                            "只读 · 按小节排版",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    JianpuScoreView(text)
                }
                Spacer(Modifier.height(10.dp))
            }
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                modifier = Modifier.fillMaxWidth().height(280.dp),
                textStyle = MaterialTheme.typography.bodyLarge.copy(
                    fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace
                ),
                placeholder = { Text("key=Bb\nbpm=130\n1- 7,__ 7,__ 7,_ | 5,__ 5,__ 1_ |") },
                shape = RoundedCornerShape(14.dp)
            )

            Spacer(Modifier.height(14.dp))
            Text("结果不对？直接告诉模型怎么改", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(4.dp))
            OutlinedTextField(
                value = fixNote,
                onValueChange = { fixNote = it },
                modifier = Modifier.fillMaxWidth(),
                minLines = 2,
                placeholder = { Text("例如：第 3 小节第二个音是 6 不是 5；第 6 小节少了一拍；八度点没读出来") },
                shape = RoundedCornerShape(12.dp),
                textStyle = MaterialTheme.typography.bodySmall
            )
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = { showFixConfirm = true },
                enabled = imageUri != null && text.isNotBlank() && fixNote.isNotBlank() && !vm.aiBusy,
                modifier = Modifier.fillMaxWidth().height(46.dp),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Surface2, contentColor = Cyan,
                    disabledContainerColor = Surface2.copy(alpha = 0.5f),
                    disabledContentColor = TextSecondary
                )
            ) { Text("让 AI 按这些意见修正", fontSize = 14.sp) }

            status?.let {
                Spacer(Modifier.height(8.dp))
                Text(it, color = Violet, style = MaterialTheme.typography.bodySmall)
            }

            Spacer(Modifier.height(14.dp))
            Text(
                "提示：模型仍可能读错八度点、减时线和附点，务必逐句核对；校对后的文本会走与手动简谱相同的解析与编曲。",
                style = MaterialTheme.typography.bodySmall, color = TextSecondary
            )
            Spacer(Modifier.height(24.dp))
        }
    }

    if (showAiConfirm) {
        AlertDialog(
            onDismissRequest = { showAiConfirm = false },
            title = { Text("上传图片？") },
            text = {
                Text("该功能会把这张简谱图片发送到你配置的视觉大模型服务。图片会离开本机（若配置的是局域网本地模型，则只在局域网内）。识别结果仍需你自己校对。")
            },
            confirmButton = {
                TextButton(onClick = {
                    showAiConfirm = false
                    imageUri?.let { runAi(it) }
                }) { Text("上传并识别", color = Violet) }
            },
            dismissButton = { TextButton(onClick = { showAiConfirm = false }) { Text("取消") } }
        )
    }

    if (showAiRefineConfirm) {
        AlertDialog(
            onDismissRequest = { showAiRefineConfirm = false },
            title = { Text("上传简谱文本？") },
            text = {
                Text("会把当前编辑器里的简谱文本发送到你配置的模型，用于修正空格、粘连数字和全角符号。提示词要求它不改音高、不增删音符，但结果仍需你校对。")
            },
            confirmButton = {
                TextButton(onClick = {
                    showAiRefineConfirm = false
                    aiError = null
                    vm.refineWithAi(text) { result, err ->
                        if (result != null) {
                            text = result
                            status = "AI 已整理格式，请务必校对"
                        } else {
                            aiError = err ?: "AI 整理失败"
                        }
                    }
                }) { Text("整理", color = Violet) }
            },
            dismissButton = { TextButton(onClick = { showAiRefineConfirm = false }) { Text("取消") } }
        )
    }

    if (showFixConfirm) {
        AlertDialog(
            onDismissRequest = { showFixConfirm = false },
            title = { Text("重新上传图片修正？") },
            text = {
                Text("会把这张图片、当前简谱文本和你的修正要求一起发送给模型。修正结果仍会写回编辑器，需要你校对。")
            },
            confirmButton = {
                TextButton(onClick = {
                    showFixConfirm = false
                    val u = imageUri ?: return@TextButton
                    aiError = null
                    vm.reviseWithAi(u, text, fixNote) { result, err ->
                        if (result != null) {
                            text = JianpuTextNormalizer.normalize(result)
                            fixNote = ""
                            status = "AI 已按你的意见修正，请校对"
                        } else {
                            aiError = err ?: "AI 修正失败"
                        }
                    }
                }) { Text("上传并修正", color = Violet) }
            },
            dismissButton = { TextButton(onClick = { showFixConfirm = false }) { Text("取消") } }
        )
    }
}
