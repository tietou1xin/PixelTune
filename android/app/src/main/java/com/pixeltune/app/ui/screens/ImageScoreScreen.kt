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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.pixeltune.app.MainViewModel
import com.pixeltune.app.data.AiConfig
import com.pixeltune.app.ui.components.SurfaceCard
import com.pixeltune.app.ui.theme.Cyan
import com.pixeltune.app.ui.theme.Ink
import com.pixeltune.app.ui.theme.Surface2
import com.pixeltune.app.ui.theme.TextSecondary
import com.pixeltune.app.ui.theme.Violet

/**
 * 图片简谱：拍照/选图 → OCR 识别数字 → 用户校对 → 转换。
 *
 * 说明：简谱的八度点、时值线等符号 OCR 无法可靠读取，因此识别结果必须由用户核对，
 * 这是把不可靠的自动识别 + 人工校对结合起来的务实做法。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImageScoreScreen(
    vm: MainViewModel,
    onImported: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val recognizer = remember { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }
    DisposableEffect(Unit) { onDispose { recognizer.close() } }

    var text by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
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
                text = normalizeOcr(result)
                status = "AI 识别完成，请务必校对"
            } else {
                aiError = err ?: "AI 识谱失败"
            }
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        imageUri = uri
        busy = true
        status = null
        val image = try {
            InputImage.fromFilePath(context, uri)
        } catch (e: Exception) {
            busy = false
            status = "无法读取图片：${e.message}"
            return@rememberLauncherForActivityResult
        }
        recognizer.process(image)
            .addOnSuccessListener { result ->
                busy = false
                text = normalizeOcr(result.text)
                if (text.isBlank()) status = "没识别到数字，试试更清晰的图片"
            }
            .addOnFailureListener { e ->
                busy = false
                status = "识别失败：${e.message}"
            }
    }

    Scaffold(
        containerColor = Ink,
        topBar = {
            TopAppBar(
                title = { Text("图片简谱") },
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
                        Text("选择或拍摄简谱图片", style = MaterialTheme.typography.titleSmall)
                        Text(
                            if (imageUri == null) "支持照片 / 截图，识别后可修改" else "已选择图片，可重新选择",
                            style = MaterialTheme.typography.bodySmall, color = TextSecondary
                        )
                    }
                    if (busy) CircularProgressIndicator(Modifier.size(20.dp), color = Cyan, strokeWidth = 2.dp)
                }
            }

            Spacer(Modifier.height(10.dp))
            SurfaceCard(
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    if (vm.aiConfig.enabled) {
                        val u = imageUri
                        if (u == null) aiError = "请先选择图片" else showAiConfirm = true
                    } else {
                        showAiSettings = true
                    }
                }
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.AutoAwesome, null, tint = Violet)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("AI 识谱（更准）", style = MaterialTheme.typography.titleSmall)
                        Text(
                            if (vm.aiConfig.enabled)
                                "会把图片上传到大模型，结果仍需校对"
                            else
                                "需配置大模型密钥；更擅长八度/时值，但需联网",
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
                            text.isBlank() -> status = "请先输入或识别简谱"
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
                modifier = Modifier.fillMaxWidth().height(260.dp),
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
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "提示：识别只负责数字，八度与时值务必核对，否则节奏会不对。",
                    style = MaterialTheme.typography.bodySmall, color = TextSecondary
                )
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    if (showAiConfirm) {
        AlertDialog(
            onDismissRequest = { showAiConfirm = false },
            title = { Text("上传图片？") },
            text = {
                Text("该功能会把这张简谱图片发送到你配置的大模型服务进行识别。图片会离开本机，请确认后再继续。识别结果仍需你自己校对。")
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
                Text("会把当前编辑器里的简谱文本发送到你配置的大模型服务，用于修正空格、粘连数字和全角符号。提示词要求它不改音高、不增删音符，但结果仍需你校对。")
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
        AlertDialog(
            onDismissRequest = { showAiSettings = false },
            title = { Text("大模型识谱设置") },
            text = {
                Column {
                    Text(
                        "填写 OpenAI 兼容的接口地址、模型名与密钥。密钥仅保存在本机应用私有目录，不会上传到我们的服务器。",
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
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.saveAiConfig(AiConfig(base, model, key))
                    showAiSettings = false
                }) { Text("保存", color = Cyan) }
            },
            dismissButton = { TextButton(onClick = { showAiSettings = false }) { Text("取消") } }
        )
    }
}

/** 全角数字、符号归一化，并剔除明显非简谱字符。 */
private fun normalizeOcr(raw: String): String {
    val sb = StringBuilder()
    val map = mapOf(
        '０' to '0', '１' to '1', '２' to '2', '３' to '3', '４' to '4',
        '５' to '5', '６' to '6', '７' to '7', '８' to '8', '９' to '9',
        '｜' to '|', '－' to '-', '—' to '-', '–' to '-', '＿' to '_',
        '’' to '\'', '‘' to '\'', '，' to ',', '。' to '.', '（' to '(', '）' to ')'
    )
    for (ch in raw) {
        val c = map[ch] ?: ch
        if (c.isDigit() || c in "|(),'_.-= #bmkey\t" || c == '\n') sb.append(c)
        else if (c.isWhitespace()) sb.append(' ')
    }
    return sb.toString().lines().map { raw ->
        val line = raw.replace(Regex(" {2,}"), " ").trim()
        val isHeader = line.contains('=') && line.any { it.isLetter() }
        if (isHeader) line
        // 简谱写法的每个音是单个数字；OCR 常把相邻数字粘在一起，插入空格拆开
        else line.replace(Regex("(?<=\\d)(?=\\d)"), " ")
    }.joinToString("\n").trim('\n')
}
