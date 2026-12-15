package com.pixeltune.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pixeltune.app.MainViewModel
import com.pixeltune.app.data.RepoScoreLibraryClient
import com.pixeltune.app.data.ScoreLibraryConfig
import com.pixeltune.app.ui.theme.Cyan
import com.pixeltune.app.ui.theme.Coral
import com.pixeltune.app.ui.theme.Surface2
import com.pixeltune.app.ui.theme.TextSecondary
import com.pixeltune.app.ui.theme.Violet

/** 乐谱库设置：列表式增删仓库、推荐仓库、一键搜索 GitHub、友好的校验报错。 */
@Composable
fun LibrarySettingsDialog(vm: MainViewModel, onDismiss: () -> Unit) {
    val initial = vm.libraryConfig
    var enabled by remember { mutableStateOf(initial.enabled) }
    var repos by remember {
        mutableStateOf(
            initial.repos.lines().map { it.trim() }
                .filter { it.isNotBlank() && !it.startsWith("#") }
                .distinct()
        )
    }
    var token by remember { mutableStateOf(initial.token) }
    var input by remember { mutableStateOf("") }
    var addBusy by remember { mutableStateOf(false) }
    var addError by remember { mutableStateOf<String?>(null) }
    var err by remember { mutableStateOf<String?>(null) }

    fun validateAndAdd(raw: String) {
        if (addBusy) return
        val spec = raw.trim()
        if (spec.isEmpty()) {
            addError = "请输入仓库地址"
            return
        }
        val bad = RepoScoreLibraryClient.validateRepoSpec(spec)
        if (bad != null) {
            addError = bad
            return
        }
        if (repos.any { it.equals(spec, ignoreCase = true) }) {
            addError = "这个仓库已经添加过了"
            return
        }
        addBusy = true
        addError = null
        vm.checkRepo(spec, token) { _, error ->
            addBusy = false
            if (error != null) {
                addError = error
            } else {
                repos = repos + spec
                input = ""
                addError = null
                err = null
            }
        }
    }

    fun addLocal(spec: String) {
        if (repos.any { it.equals(spec, ignoreCase = true) }) return
        repos = repos + spec
        addError = null
        err = null
    }

    AlertDialog(
        onDismissRequest = { if (!addBusy) onDismiss() },
        title = { Text("乐谱库设置") },
        text = {
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 520.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    "本项目仅供学习交流，不提供、不托管任何 MIDI 文件。默认预设为 MIT 许可证仓库；" +
                        "GitHub 搜索不限制许可证，乐谱来自第三方仓库，内容与授权请自行确认。",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = enabled, onCheckedChange = { enabled = it })
                    Text("启用 GitHub / Gitee 仓库来源", style = MaterialTheme.typography.bodySmall)
                }

                Spacer(Modifier.height(6.dp))
                Text("已添加的仓库（${repos.size}）", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(4.dp))
                if (repos.isEmpty()) {
                    Text(
                        "还没有添加仓库，可以从下面推荐里点击添加，或一键搜索 GitHub。",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                } else {
                    repos.forEach { spec ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    spec,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            TextButton(
                                onClick = { if (!addBusy) repos = repos - spec },
                                enabled = !addBusy
                            ) { Text("删除", color = Coral) }
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it; addError = null },
                    label = { Text("添加仓库") },
                    placeholder = { Text("owner/repo 或 https://github.com/owner/repo") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    textStyle = MaterialTheme.typography.bodySmall,
                    isError = addError != null
                )
                Spacer(Modifier.height(6.dp))
                Button(
                    onClick = { validateAndAdd(input) },
                    enabled = !addBusy && input.isNotBlank(),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Surface2, contentColor = Cyan,
                        disabledContainerColor = Surface2, disabledContentColor = TextSecondary
                    )
                ) {
                    if (addBusy) {
                        CircularProgressIndicator(Modifier.size(14.dp), color = Cyan, strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text("正在检查仓库…", style = MaterialTheme.typography.bodySmall)
                    } else {
                        Text("校验并添加", style = MaterialTheme.typography.bodySmall)
                    }
                }
                addError?.let {
                    Spacer(Modifier.height(4.dp))
                    Text(it, color = Violet, style = MaterialTheme.typography.bodySmall)
                }

                Spacer(Modifier.height(14.dp))
                Text("推荐仓库（MIT 许可证）", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(4.dp))
                ScoreLibraryConfig.PRESET_REPOS.forEach { spec ->
                    val added = repos.any { it.equals(spec, ignoreCase = true) }
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                spec,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                ScoreLibraryConfig.PRESET_LICENSE[spec] ?: "MIT",
                                style = MaterialTheme.typography.labelSmall,
                                color = Cyan
                            )
                        }
                        TextButton(
                            onClick = { addLocal(spec) },
                            enabled = !added && !addBusy
                        ) {
                            Text(
                                if (added) "已添加" else "添加",
                                color = if (added) TextSecondary else Cyan
                            )
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))
                Text("从 GitHub 搜索", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(4.dp))
                Button(
                    onClick = {
                        addError = null
                        vm.searchGitHubRepos(token)
                    },
                    enabled = !vm.repoSearchBusy && !addBusy,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Surface2, contentColor = Cyan,
                        disabledContainerColor = Surface2, disabledContentColor = TextSecondary
                    )
                ) {
                    if (vm.repoSearchBusy) {
                        CircularProgressIndicator(Modifier.size(14.dp), color = Cyan, strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text("正在搜索…", style = MaterialTheme.typography.bodySmall)
                    } else {
                        Text("一键搜索乐谱仓库", style = MaterialTheme.typography.bodySmall)
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    "不限制许可证：会搜索并校验含 .mid 的公开仓库，第三方内容请自行确认授权。",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary
                )
                vm.repoSearchError?.let {
                    Spacer(Modifier.height(4.dp))
                    Text(it, color = Violet, style = MaterialTheme.typography.bodySmall)
                }
                vm.repoSearchResults.forEach { c ->
                    val added = repos.any { it.equals(c.fullName, ignoreCase = true) }
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                c.fullName,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                listOfNotNull(
                                    c.description.takeIf { it.isNotBlank() },
                                    if (c.license.isBlank() || c.license.equals("NOASSERTION", true) || c.license.equals("OTHER", true)) "许可证未声明" else c.license,
                                    "★${c.stars}",
                                    "${c.midiCount} 个 MIDI"
                                ).joinToString(" · "),
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        TextButton(
                            onClick = { validateAndAdd(c.fullName) },
                            enabled = !added && !addBusy
                        ) {
                            Text(
                                if (added) "已添加" else "添加",
                                color = if (added) TextSecondary else Cyan
                            )
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = token,
                    onValueChange = { token = it },
                    label = { Text("访问令牌（公开仓库可留空）") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                    textStyle = MaterialTheme.typography.bodySmall
                )
                Text(
                    "私有仓库或遇到 GitHub 限流时填写，只保存在本机。",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary
                )
                err?.let {
                    Spacer(Modifier.height(4.dp))
                    Text(it, color = Coral, style = MaterialTheme.typography.bodySmall)
                }
                Spacer(Modifier.height(6.dp))
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val clean = repos.map { it.trim() }.filter { it.isNotBlank() }.distinct()
                if (enabled && clean.isEmpty()) {
                    err = "启用时至少添加一个仓库"
                } else {
                    vm.saveLibraryConfig(
                        ScoreLibraryConfig(enabled = enabled, repos = clean.joinToString("\n"), token = token.trim())
                    )
                    vm.clearRepoSearch()
                    onDismiss()
                }
            }) { Text("保存", color = Cyan) }
        },
        dismissButton = {
            TextButton(onClick = {
                vm.clearRepoSearch()
                onDismiss()
            }) { Text("取消", color = TextSecondary) }
        }
    )
}
