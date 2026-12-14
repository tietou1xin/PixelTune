package com.pixeltune.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pixeltune.app.MainViewModel
import com.pixeltune.app.data.AiConfig
import com.pixeltune.app.data.AiScoreClient
import com.pixeltune.app.ui.components.SurfaceCard
import com.pixeltune.app.ui.theme.Coral
import com.pixeltune.app.ui.theme.Cyan
import com.pixeltune.app.ui.theme.Ink
import com.pixeltune.app.ui.theme.Outline
import com.pixeltune.app.ui.theme.Surface2
import com.pixeltune.app.ui.theme.Surface3
import com.pixeltune.app.ui.theme.TextPrimary
import com.pixeltune.app.ui.theme.TextSecondary
import com.pixeltune.app.ui.theme.Violet

/**
 * 视觉大模型设置：地址 / 密钥 →「拉取模型」→ 从真实清单里选模型 → 推理强度 / 输出预算。
 *
 * v1.4.3 新增：模型清单来自服务端 `/v1/models`，不再要求用户手填模型 ID；
 * 推理强度默认 low（不建议 high），既保留识别质量，又避免把输出预算全花在思考上。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AiSettingsScreen(
    vm: MainViewModel,
    onBack: () -> Unit
) {
    var base by remember { mutableStateOf(vm.aiConfig.baseUrl) }
    var model by remember { mutableStateOf(vm.aiConfig.model) }
    var key by remember { mutableStateOf(vm.aiConfig.apiKey) }
    var noKey by remember { mutableStateOf(vm.aiConfig.noKey) }
    var tokens by remember { mutableStateOf(vm.aiConfig.maxTokens.toString()) }
    var effort by remember {
        mutableStateOf(vm.aiConfig.reasoningEffort.ifBlank { AiConfig.DEFAULT_REASONING })
    }
    var protocol by remember { mutableStateOf(vm.aiConfig.protocol.ifBlank { "auto" }) }
    var imageOnly by remember { mutableStateOf(true) }

    val canSave = base.isNotBlank() && model.isNotBlank() && (key.isNotBlank() || noKey)
    val selected = vm.aiModels.firstOrNull { it.id == model }
    val visible = remember(vm.aiModels, imageOnly) {
        if (imageOnly) vm.aiModels.filter { it.image } else vm.aiModels
    }

    fun save() {
        vm.saveAiConfig(
            AiConfig(
                baseUrl = base.trim(),
                model = model.trim(),
                apiKey = key.trim(),
                noKey = noKey,
                maxTokens = tokens.toIntOrNull()?.let { v ->
                    if (v <= 0) 0 else v.coerceIn(512, 384000)
                } ?: AiConfig.DEFAULT_MAX_TOKENS,
                reasoningEffort = effort,
                protocol = protocol
            )
        )
        onBack()
    }

    Scaffold(
        containerColor = Ink,
        topBar = {
            TopAppBar(
                title = { Text("视觉模型设置") },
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
                Modifier.fillMaxWidth().padding(horizontal = 20.dp)
                    .navigationBarsPadding().padding(bottom = 12.dp)
            ) {
                Button(
                    onClick = { save() },
                    enabled = canSave,
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Violet, contentColor = Ink,
                        disabledContainerColor = Surface2, disabledContentColor = TextSecondary
                    )
                ) { Text("保存", fontWeight = FontWeight.SemiBold, fontSize = 16.sp) }
            }
        }
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
        ) {
            Spacer(Modifier.height(8.dp))
            Text(
                "OpenAI 兼容接口。可填 Magpie 网关、DeepSeek 官方、OpenAI，或局域网 Ollama / LM Studio。" +
                    "地址填到 /v1 或 /v1/chat/completions 都可以，模型清单会自动补 /models。" +
                    "DeepSeek 官方 API 是否能识图取决于所选模型，建议先「拉取模型清单」确认。",
                style = MaterialTheme.typography.bodySmall, color = TextSecondary
            )

            Spacer(Modifier.height(10.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (AiConfig.DEFAULT_BASE.isNotBlank()) {
                    // 只有 debug 构建（local.properties 已配置）才显示本机网关预设。
                    PresetButton("Magpie") {
                        base = AiConfig.DEFAULT_BASE
                        model = AiConfig.DEFAULT_MODEL
                    }
                }
                PresetButton("DeepSeek 官方") {
                    base = AiConfig.DEEPSEEK_BASE
                    model = AiConfig.DEEPSEEK_MODEL
                }
                PresetButton("OpenAI") {
                    base = AiConfig.OPENAI_BASE
                    model = AiConfig.OPENAI_MODEL
                }
            }
            Spacer(Modifier.height(8.dp))

            Spacer(Modifier.height(12.dp))
            SurfaceCard(Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = base, onValueChange = { base = it },
                    label = { Text("接口地址") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("http://192.168.1.10:11434/v1") },
                    textStyle = MaterialTheme.typography.bodySmall
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = key, onValueChange = { key = it },
                    label = { Text("API Key") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    visualTransformation = PasswordVisualTransformation(),
                    textStyle = MaterialTheme.typography.bodySmall
                )
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = noKey, onCheckedChange = { noKey = it })
                    Text(
                        "本地 / 局域网服务，无需密钥",
                        style = MaterialTheme.typography.bodySmall, color = TextSecondary
                    )
                }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = { vm.fetchAiModels(base, key, noKey, model) },
                    enabled = !vm.aiModelsBusy && (key.isNotBlank() || noKey),
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    if (vm.aiModelsBusy) {
                        CircularProgressIndicator(Modifier.size(16.dp), color = Cyan, strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text("正在拉取模型清单…", color = Cyan)
                    } else {
                        Text("拉取模型清单", color = Cyan)
                    }
                }
                vm.aiModelsError?.let {
                    Spacer(Modifier.height(6.dp))
                    Text(it, style = MaterialTheme.typography.bodySmall, color = Coral)
                }
                if (vm.aiModels.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "已获取 ${vm.aiModels.size} 个模型，点选即可切换",
                        style = MaterialTheme.typography.bodySmall, color = Cyan
                    )
                }
            }

            if (vm.aiModels.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                SurfaceCard(Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("模型清单", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "共 ${vm.aiModels.size} 个，当前显示 ${visible.size} 个",
                                style = MaterialTheme.typography.bodySmall, color = TextSecondary
                            )
                        }
                        Text("只看支持图片", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                        Spacer(Modifier.width(6.dp))
                        Switch(checked = imageOnly, onCheckedChange = { imageOnly = it })
                    }
                    Spacer(Modifier.height(4.dp))
                    if (visible.isEmpty()) {
                        Text(
                            "没有标为支持图片的模型；关闭筛选后可看全部。",
                            style = MaterialTheme.typography.bodySmall, color = TextSecondary
                        )
                    } else {
                        Column(
                            Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState())
                        ) {
                            visible.forEach { m ->
                                ModelRow(
                                    model = m,
                                    selected = m.id == model,
                                    onSelect = { model = m.id }
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
            SurfaceCard(Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = model, onValueChange = { model = it },
                    label = { Text("模型 ID") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("deepseek-chat / gpt-4o …") },
                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
                )
                if (selected != null) {
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(selected.displayName, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                        Spacer(Modifier.width(8.dp))
                        Badge("图片", selected.image)
                        Spacer(Modifier.width(4.dp))
                        Badge("推理", selected.reasoning)
                    }
                }

                Spacer(Modifier.height(14.dp))
                Text("接口协议", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(2.dp))
                Text(
                    "自动：Magpie/OpenAI 优先 Responses，本地 Ollama/LM Studio 走 Chat；失败会自动回退。",
                    style = MaterialTheme.typography.bodySmall, color = TextSecondary
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    EffortChip("auto", "自动", protocol) { protocol = it }
                    EffortChip("chat", "Chat", protocol) { protocol = it }
                    EffortChip("responses", "Responses", protocol) { protocol = it }
                }

                Spacer(Modifier.height(14.dp))
                Text("推理强度", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(2.dp))
                Text(
                    "推理模型会先花 token 思考；默认「低」。",
                    style = MaterialTheme.typography.bodySmall, color = TextSecondary
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    EffortChip("low", "低（默认）", effort) { effort = it }
                    EffortChip("minimal", "最少", effort) { effort = it }
                    EffortChip("high", "高", effort) { effort = it }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    "默认选「低」即可；不建议选高推理强度——视觉识谱会因此耗时很长，甚至把输出预算耗在思考上。",
                    style = MaterialTheme.typography.bodySmall, color = TextSecondary
                )

                Spacer(Modifier.height(14.dp))
                OutlinedTextField(
                    value = tokens, onValueChange = { tokens = it.filter { c -> c.isDigit() } },
                    label = { Text("最大输出 tokens（0 = 不限制）") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("0") },
                    supportingText = {
                        Text(
                            "默认 0：不发送 max_tokens，由服务端决定上限，和直接聊天一致；只有服务端要求时才填。",
                            style = MaterialTheme.typography.bodySmall, color = TextSecondary
                        )
                    },
                    textStyle = MaterialTheme.typography.bodySmall
                )
            }

            Spacer(Modifier.height(14.dp))
            Text(
                "密钥只保存在本机应用私有目录；识别时图片会上传到你填写的服务。",
                style = MaterialTheme.typography.bodySmall, color = TextSecondary
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun EffortChip(
    value: String,
    label: String,
    selected: String,
    onSelect: (String) -> Unit
) {
    FilterChip(
        selected = selected == value,
        onClick = { onSelect(value) },
        label = { Text(label) }
    )
}

@Composable
private fun Badge(text: String, on: Boolean) {
    Text(
        text,
        style = MaterialTheme.typography.labelSmall,
        color = if (on) Cyan else TextSecondary,
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(if (on) Surface3 else Surface2)
            .border(1.dp, Outline.copy(alpha = 0.6f), RoundedCornerShape(6.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp)
    )
}

@Composable
private fun ModelRow(
    model: AiScoreClient.AiModel,
    selected: Boolean,
    onSelect: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 1.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) Surface3 else Surface2.copy(alpha = 0.35f))
            .clickable(onClick = onSelect)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, onClick = onSelect)
        Spacer(Modifier.width(4.dp))
        Column(Modifier.weight(1f)) {
            Text(
                model.id,
                style = MaterialTheme.typography.bodyMedium,
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Badge("图片", model.image)
                Spacer(Modifier.width(4.dp))
                Badge("推理", model.reasoning)
                if (model.reasoningLevels.isNotEmpty()) {
                    Spacer(Modifier.width(6.dp))
                    Text(
                        model.reasoningLevels.joinToString("/"),
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary
                    )
                }
            }
        }
    }
}

@Composable
private fun PresetButton(label: String, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
    ) {
        Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
    }
}
