package com.pixeltune.app.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pixeltune.app.MainViewModel
import com.pixeltune.app.data.AiConfig
import com.pixeltune.audio.score.JianpuTextNormalizer
import com.pixeltune.app.ui.components.SurfaceCard
import com.pixeltune.app.ui.theme.Cyan
import com.pixeltune.app.ui.theme.Ink
import com.pixeltune.app.ui.theme.Surface2
import com.pixeltune.app.ui.theme.TextSecondary
import com.pixeltune.app.ui.theme.Violet

/**
 * 图片简谱：选图 → 视觉大模型识谱 → 用户校对 → 转换。
 *
 * v1.4 起移除本地普通 OCR：普通 OCR 读不出八度点/减时线，结果不可用；
 * 统一交给视觉大模型，再由用户校对。可配置 Magpie、OpenAI 或局域网本地模型。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImageScoreScreen(
    vm: MainViewModel,
    onImported: () -> Unit,
    onBack: () -> Unit
) {
    var text by remember { mutableStateOf("") }
    var status by remember { mutableStateOf<String?>(null) }
    var imageUri by remember { mutableStateOf<Uri?>(null) }
    var showAiSettings by remember { mutableStateOf(false) }
    var showAiConfirm by remember { mutableStateOf(false) }
    var showAiRefineConfirm by remember { mutableStateOf(false) }
    var aiError by remember { mutableStateOf<String?>(null) }

    fun runAi(u: Uri) {
        aiError = null
        vm.recognizeWithAi(u) { result, err ->
            if (result != null) {
                text = JianpuTextNormalizer.normalize(result)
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
                        if (text.isNotBlank()) vm.importJianpuText(text) { ok -> if (ok) onImported() }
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
                        !vm.aiConfig.enabled -> showAiSettings = true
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
                                "上传图片给视觉大模型；八度 / 时值仍需人工校对"
                            else
                                "需先配置视觉大模型（Magpie / OpenAI / 本地兼容接口）",
                            style = MaterialTheme.typography.bodySmall, color = TextSecondary
                        )
                    }
                    if (vm.aiBusy) CircularProgressIndicator(Modifier.size(20.dp), color = Violet, strokeWidth = 2.dp)
                }
            }
            aiError?.let {
                Spacer(Modifier.height(6.dp))
                Text(it, color = Violet, style = MaterialTheme.typography.bodySmall)
            }

            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("识别结果（请校对）", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.weight(1f))
                TextButton(
                    onClick = {
                        when {
                            text.isBlank() -> status = "请先识别或手动输入简谱"
                            vm.aiConfig.enabled -> showAiRefineConfirm = true
                            else -> showAiSettings = true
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

    if (showAiSettings) {
        var base by remember { mutableStateOf(vm.aiConfig.baseUrl) }
        var model by remember { mutableStateOf(vm.aiConfig.model) }
        var key by remember { mutableStateOf(vm.aiConfig.apiKey) }
        var noKey by remember { mutableStateOf(vm.aiConfig.noKey) }
        AlertDialog(
            onDismissRequest = { showAiSettings = false },
            title = { Text("视觉模型设置") },
            text = {
                Column {
                    Text(
                        "OpenAI 兼容接口。可填 Magpie 网关、OpenAI，或局域网里的 Ollama / LM Studio " +
                            "（例如 http://192.168.1.10:11434/v1/chat/completions，模型 qwen2.5vl:7b）。" +
                            "密钥仅保存在本机应用私有目录。",
                        style = MaterialTheme.typography.bodySmall, color = TextSecondary
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = base, onValueChange = { base = it },
                        label = { Text("接口地址") }, singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        textStyle = MaterialTheme.typography.bodySmall
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = model, onValueChange = { model = it },
                        label = { Text("模型（需支持图片）") }, singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        textStyle = MaterialTheme.typography.bodySmall
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = key, onValueChange = { key = it },
                        label = { Text("API Key") }, singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                        textStyle = MaterialTheme.typography.bodySmall
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        androidx.compose.material3.Checkbox(
                            checked = noKey,
                            onCheckedChange = { noKey = it }
                        )
                        Text(
                            "本地 / 局域网服务，无需密钥",
                            style = MaterialTheme.typography.bodySmall, color = TextSecondary
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.saveAiConfig(AiConfig(base, model, key, noKey))
                    showAiSettings = false
                }) { Text("保存", color = Cyan) }
            },
            dismissButton = { TextButton(onClick = { showAiSettings = false }) { Text("取消") } }
        )
    }
}
