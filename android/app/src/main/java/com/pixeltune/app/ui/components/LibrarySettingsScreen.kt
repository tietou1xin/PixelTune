package com.pixeltune.app.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pixeltune.app.MainViewModel
import com.pixeltune.app.RepoSearchItem
import com.pixeltune.app.data.RepoScoreLibraryClient
import com.pixeltune.app.data.ScoreLibraryConfig
import com.pixeltune.app.ui.theme.Cyan
import com.pixeltune.app.ui.theme.Coral
import com.pixeltune.app.ui.theme.Ink
import com.pixeltune.app.ui.theme.Outline
import com.pixeltune.app.ui.theme.Surface1
import com.pixeltune.app.ui.theme.Surface2
import com.pixeltune.app.ui.theme.TextSecondary
import com.pixeltune.app.ui.theme.Violet

private fun repoKey(spec: String): String {
    val r = RepoScoreLibraryClient.parseRepo(spec) ?: return spec.trim().lowercase()
    return "${r.host}/${r.owner}/${r.name}".lowercase()
}

private fun repoLabel(spec: String): Pair<String, String> {
    val r = RepoScoreLibraryClient.parseRepo(spec)
    val host = if (r?.host == RepoScoreLibraryClient.Host.GITEE) "Gitee" else "GitHub"
    val name = r?.let { "${it.owner}/${it.name}" } ?: spec
    return host to name
}

/** 乐谱库设置（整页）：免责声明、已添加仓库、推荐仓库、GitHub + Gitee 搜索分页、访问令牌。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibrarySettingsScreen(vm: MainViewModel, onDismiss: () -> Unit) {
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
    var topic by remember { mutableStateOf(vm.repoSearchQuery) }

    fun isAdded(spec: String): Boolean {
        val k = repoKey(spec)
        return repos.any { repoKey(it) == k }
    }

    fun validateAndAdd(rawSpec: String) {
        if (addBusy) return
        val spec = rawSpec.trim()
        if (spec.isEmpty()) {
            addError = "请输入仓库地址"
            return
        }
        val bad = RepoScoreLibraryClient.validateRepoSpec(spec)
        if (bad != null) {
            addError = bad
            return
        }
        if (isAdded(spec)) {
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
        if (isAdded(spec)) return
        repos = repos + spec
        addError = null
        err = null
    }

    fun resultSpec(item: RepoSearchItem): String =
        if (item.source == "Gitee") "https://gitee.com/${item.fullName}" else item.fullName

    BackHandler { if (!addBusy) onDismiss() }

    Scaffold(
        containerColor = Ink,
        topBar = {
            TopAppBar(
                title = { Text("乐谱库设置") },
                navigationIcon = {
                    IconButton(onClick = { if (!addBusy) onDismiss() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, null)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Ink)
            )
        },
        bottomBar = {
            Surface(color = Ink) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 20.dp, vertical = 10.dp)
                ) {
                    err?.let {
                        Text(it, color = Coral, style = MaterialTheme.typography.bodySmall)
                        Spacer(Modifier.height(6.dp))
                    }
                    Button(
                        onClick = {
                            val clean = repos.map { it.trim() }.filter { it.isNotBlank() }
                                .distinctBy { repoKey(it) }
                            if (enabled && clean.isEmpty()) {
                                err = "启用时至少添加一个仓库"
                            } else {
                                vm.saveLibraryConfig(
                                    ScoreLibraryConfig(
                                        enabled = enabled,
                                        repos = clean.joinToString("\n"),
                                        token = token.trim()
                                    )
                                )
                                vm.clearRepoSearch()
                                onDismiss()
                            }
                        },
                        enabled = !addBusy,
                        modifier = Modifier.fillMaxWidth().height(50.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Violet, contentColor = Ink)
                    ) {
                        Text("保存设置", fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                    }
                }
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 免责声明
            item {
                SurfaceCard(Modifier.fillMaxWidth()) {
                    Text(
                        "本项目仅供学习交流，不提供、不托管任何 MIDI 文件。默认预设与搜索到的仓库都来自第三方，" +
                            "许可证状态仅供参考，内容与授权请自行确认。",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
            }

            // 搜索 GitHub + Gitee
            item {
                SurfaceCard(Modifier.fillMaxWidth()) {
                    Text("搜索更多仓库", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        "同时搜索 GitHub 和 Gitee（不限制许可证）；点击添加时会校验仓库内是否含 MIDI 文件。",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = topic,
                            onValueChange = { topic = it },
                            label = { Text("搜索主题词") },
                            placeholder = { Text("如 midi / piano / musicxml") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                            textStyle = MaterialTheme.typography.bodySmall
                        )
                        Spacer(Modifier.width(8.dp))
                        Button(
                            onClick = { vm.searchRepos(topic, 1, token) },
                            enabled = !vm.repoSearchBusy && !addBusy && topic.isNotBlank(),
                            modifier = Modifier.height(52.dp),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Cyan, contentColor = Ink)
                        ) {
                            if (vm.repoSearchBusy) {
                                CircularProgressIndicator(Modifier.size(16.dp), color = Ink, strokeWidth = 2.dp)
                            } else {
                                Icon(Icons.Filled.Search, null, Modifier.size(18.dp))
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "GitHub / Gitee 搜索都会返回公开仓库；许可证未声明的仓库请自行判断是否可用。",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary
                    )
                }
            }

            if (vm.repoSearchResults.isNotEmpty() || vm.repoSearchError != null || vm.repoSearchBusy) {
                item {
                    SurfaceCard(Modifier.fillMaxWidth()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                if (vm.repoSearchResults.isEmpty()) "搜索结果"
                                else "搜索结果 · 第 ${vm.repoSearchPage} 页 · ${vm.repoSearchResults.size} 条",
                                style = MaterialTheme.typography.labelMedium,
                                color = Cyan
                            )
                            Spacer(Modifier.weight(1f))
                            if (vm.repoSearchBusy) {
                                CircularProgressIndicator(Modifier.size(16.dp), color = Cyan, strokeWidth = 2.dp)
                            }
                        }
                        vm.repoSearchError?.let {
                            Spacer(Modifier.height(4.dp))
                            Text(it, color = Violet, style = MaterialTheme.typography.bodySmall)
                        }
                        vm.repoSearchResults.forEach { item ->
                            val spec = resultSpec(item)
                            val added = isAdded(spec)
                            val license = if (item.license.isBlank() || item.license.equals("NOASSERTION", true)) {
                                "未声明许可证"
                            } else item.license
                            Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    PixelBadge(
                                        item.source,
                                        if (item.source == "Gitee") Coral else Cyan
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        item.fullName,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.weight(1f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    TextButton(
                                        onClick = { validateAndAdd(spec) },
                                        enabled = !added && !addBusy && !vm.repoSearchBusy
                                    ) {
                                        Text(
                                            if (added) "已添加" else "添加",
                                            color = if (added) TextSecondary else Cyan
                                        )
                                    }
                                }
                                Text(
                                    listOfNotNull(
                                        item.description.takeIf { it.isNotBlank() },
                                        license,
                                        "★${item.stars}"
                                    ).joinToString(" · "),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextSecondary,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        if (vm.repoSearchResults.isNotEmpty() || vm.repoSearchPage > 1) {
                            Spacer(Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                TextButton(
                                    onClick = {
                                        vm.searchRepos(topic, (vm.repoSearchPage - 1).coerceAtLeast(1), token)
                                    },
                                    enabled = vm.repoSearchPage > 1 && !vm.repoSearchBusy
                                ) { Text("上一页", color = if (vm.repoSearchPage > 1) Cyan else TextSecondary) }
                                Text(
                                    "第 ${vm.repoSearchPage} 页",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextSecondary
                                )
                                TextButton(
                                    onClick = { vm.searchRepos(topic, vm.repoSearchPage + 1, token) },
                                    enabled = vm.repoSearchHasMore && !vm.repoSearchBusy
                                ) {
                                    Text(
                                        "下一页",
                                        color = if (vm.repoSearchHasMore) Cyan else TextSecondary
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 已添加仓库
            item {
                SurfaceCard(Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = enabled, onCheckedChange = { enabled = it })
                        Text("启用 GitHub / Gitee 仓库来源", style = MaterialTheme.typography.titleSmall)
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "已添加的仓库（${repos.size}）",
                        style = MaterialTheme.typography.labelMedium,
                        color = Cyan
                    )
                    Spacer(Modifier.height(6.dp))
                    if (repos.isEmpty()) {
                        Text(
                            "还没有添加仓库，可以从下面推荐里添加，或搜索公开仓库。",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    } else {
                        repos.forEach { spec ->
                            val (host, name) = repoLabel(spec)
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                PixelBadge(host, if (host == "Gitee") Coral else Cyan)
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    name,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                TextButton(
                                    onClick = { if (!addBusy) repos = repos - spec },
                                    enabled = !addBusy
                                ) { Text("删除", color = Coral) }
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = input,
                            onValueChange = { input = it; addError = null },
                            label = { Text("手动添加仓库") },
                            placeholder = { Text("owner/repo 或仓库链接") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                            textStyle = MaterialTheme.typography.bodySmall,
                            isError = addError != null
                        )
                        Spacer(Modifier.width(8.dp))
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
                                CircularProgressIndicator(Modifier.size(16.dp), color = Cyan, strokeWidth = 2.dp)
                            } else {
                                Text("校验添加", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                    addError?.let {
                        Spacer(Modifier.height(6.dp))
                        Text(it, color = Violet, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }

            // 推荐仓库
            item {
                SurfaceCard(Modifier.fillMaxWidth()) {
                    Text("推荐仓库", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        "默认预设（MIT 仓库 + 最早的 4 个来源），点击添加",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary
                    )
                    Spacer(Modifier.height(8.dp))
                    ScoreLibraryConfig.PRESET_REPOS.forEach { spec ->
                        val (_, name) = repoLabel(spec)
                        val license = ScoreLibraryConfig.PRESET_LICENSE[spec] ?: "MIT"
                        val added = isAdded(spec)
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    name,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    listOf(
                                        if (spec.startsWith("https://gitee.com", true)) "Gitee" else "GitHub",
                                        license
                                    ).joinToString(" · "),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (license == "MIT") Cyan else TextSecondary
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
                }
            }

            // 访问令牌
            item {
                SurfaceCard(Modifier.fillMaxWidth()) {
                    Text("访问令牌（可选）", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(
                        value = token,
                        onValueChange = { token = it },
                        label = { Text("GitHub / Gitee 访问令牌") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                        textStyle = MaterialTheme.typography.bodySmall
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "私有仓库或 GitHub 搜索限流时填写，只保存在本机，不会上传到其他服务器。",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary
                    )
                }
            }

            item { Spacer(Modifier.height(8.dp)) }
        }
    }
}
