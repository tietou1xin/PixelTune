package com.pixeltune.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pixeltune.app.MainViewModel
import com.pixeltune.app.data.ScoreLibraryConfig
import com.pixeltune.app.data.RepoScoreLibraryClient
import com.pixeltune.app.audio.AudioPlayer
import androidx.media3.common.Player
import com.pixeltune.app.ui.components.SurfaceCard
import com.pixeltune.app.ui.theme.Cyan
import com.pixeltune.app.ui.theme.Ink
import com.pixeltune.app.ui.theme.Surface1
import com.pixeltune.app.ui.theme.Surface2
import com.pixeltune.app.ui.theme.TextSecondary
import com.pixeltune.app.ui.theme.Violet

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ScoreSearchScreen(
    vm: MainViewModel,
    onImported: () -> Unit,
    onBack: () -> Unit
) {
    val keyboard = LocalSoftwareKeyboardController.current
    var actionError by remember { mutableStateOf<String?>(null) }
    var showLibrarySettings by remember { mutableStateOf(false) }
    var visibleCount by remember { mutableStateOf(20) }
    var sheetOpen by remember { mutableStateOf(false) }
    LaunchedEffect(vm.searchResults) { visibleCount = 20 }

    val previewState = vm.scorePreview
    val sheetScore = previewState?.score
    if (sheetOpen && previewState != null && sheetScore != null &&
        previewState.error == null && !previewState.busy
    ) {
        androidx.activity.compose.BackHandler { sheetOpen = false }
        com.pixeltune.app.ui.components.ScoreSheetScreen(
            hit = previewState.hit,
            score = sheetScore,
            onBack = { sheetOpen = false },
            onUse = {
                vm.useScorePreview { err ->
                    sheetOpen = false
                    if (err == null) {
                        vm.closeScorePreview()
                        onImported()
                    } else {
                        actionError = err
                    }
                }
            }
        )
        return
    }

    Scaffold(
        containerColor = Ink,
        topBar = {
            TopAppBar(
                title = { Text("乐谱搜索") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null) }
                },
                actions = {
                    IconButton(onClick = { showLibrarySettings = true }) {
                        Icon(Icons.Filled.Settings, "乐谱库设置")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Ink)
            )
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 20.dp)) {
            Spacer(Modifier.height(8.dp))
            Text(
                "搜索公有领域乐谱（古典 / 民谣 / 儿歌 / 国歌）",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = vm.searchQuery,
                    onValueChange = { vm.updateSearchQuery(it) },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    placeholder = { Text("如：Beethoven / Canon / 练习曲") },
                    shape = RoundedCornerShape(14.dp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = {
                        keyboard?.hide()
                        vm.searchScores(vm.searchQuery)
                    })
                )
                Spacer(Modifier.width(10.dp))
                Button(
                    onClick = {
                        keyboard?.hide()
                        actionError = null
                        vm.searchScores(vm.searchQuery)
                    },
                    enabled = !vm.searching,
                    modifier = Modifier.height(52.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Violet, contentColor = Ink)
                ) {
                    Icon(Icons.Filled.Search, null, Modifier.size(18.dp))
                }
            }

            Spacer(Modifier.height(16.dp))
            when {
                vm.searching -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(20.dp), color = Cyan, strokeWidth = 2.dp)
                        Spacer(Modifier.width(10.dp))
                        Text("正在搜索…", color = TextSecondary)
                    }
                }
                vm.searchError != null -> {
                    SurfaceCard(Modifier.fillMaxWidth()) {
                        Text(vm.searchError ?: "", color = Violet, style = MaterialTheme.typography.bodySmall)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            if (vm.libraryConfig.enabled) "来源：Mutopia + 自建 Gitee 乐谱库（仅 PD/CC0）"
                            else "来源：Mutopia Project；可点右上角设置接入 Gitee 乐谱库",
                            color = TextSecondary, style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
                vm.searchResults.isEmpty() -> {
                    SurfaceCard(Modifier.fillMaxWidth()) {
                        Text("试试搜索你熟悉的古典曲名或作曲家", style = MaterialTheme.typography.titleSmall)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "例如 Beethoven、Chopin、Canon、Bach、Waltz。\n" +
                                "这里只收录可自由使用的作品，不含版权流行歌。",
                            style = MaterialTheme.typography.bodySmall, color = TextSecondary
                        )
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("Beethoven", "Chopin", "Bach").forEach { q ->
                                TextButton(onClick = { vm.searchScores(q) }) { Text(q, color = Cyan) }
                            }
                        }
                    }
                }
            }

            actionError?.let { msg ->
                Spacer(Modifier.height(8.dp))
                SurfaceCard(Modifier.fillMaxWidth()) {
                    Text(msg, color = Violet, style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "可重试，或换一个关键词。部分网络下访问海外乐谱库较慢。",
                        color = TextSecondary, style = MaterialTheme.typography.bodySmall
                    )
                }
            }

            val repoSpecs = remember(vm.libraryConfig.repos) {
                vm.libraryConfig.repos.lines().map { it.trim() }
                    .filter { it.isNotBlank() && !it.startsWith("#") }
            }
            LazyColumn(
                modifier = Modifier.weight(1f).navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (vm.libraryConfig.enabled && repoSpecs.isNotEmpty()) {
                    item {
                        Column {
                            Text(
                                "已添加的仓库（点开展示目录）",
                                style = MaterialTheme.typography.labelMedium,
                                color = TextSecondary
                            )
                            Spacer(Modifier.height(6.dp))
                            repoSpecs.forEach { spec ->
                                RepoDirectoryCard(vm, spec)
                                Spacer(Modifier.height(8.dp))
                            }
                        }
                    }
                }
                if (vm.searchResults.isNotEmpty() && !vm.searching) {
                    item {
                        Text(
                            "搜索结果 · 共 ${vm.searchResults.size} 条（按来源分组）",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                            modifier = Modifier.padding(vertical = 6.dp)
                        )
                    }
                }
                val visibleHits = vm.searchResults.take(visibleCount)
                itemsIndexed(visibleHits, key = { _, hit -> hit.midiUrl }) { index, hit ->
                    val busy = vm.downloadingKey == hit.midiUrl
                    Column {
                    if (index == 0 || visibleHits[index - 1].source != hit.source) {
                        Text(
                            "📦 ${if (hit.source == "Mutopia") "Mutopia Project" else hit.source}",
                            style = MaterialTheme.typography.labelMedium,
                            color = Cyan,
                            modifier = Modifier.padding(top = 6.dp, bottom = 2.dp)
                        )
                    }
                    SurfaceCard(
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            actionError = null
                            sheetOpen = false
                            vm.openScorePreview(hit)
                        }
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    hit.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    listOfNotNull(
                                        hit.composer.takeIf { it.isNotBlank() },
                                        hit.instrumentation.takeIf { it.isNotBlank() }
                                    ).joinToString(" · "),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            if (busy) {
                                CircularProgressIndicator(Modifier.size(20.dp), color = Cyan, strokeWidth = 2.dp)
                            } else {
                                Box(
                                    Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(Surface2)
                                        .padding(horizontal = 12.dp, vertical = 8.dp)
                                ) {
                                    Text("预览", color = Cyan, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                    }
                }
                if (vm.searchResults.size > visibleCount) {
                    item {
                        Button(
                            onClick = { visibleCount += 20 },
                            modifier = Modifier.fillMaxWidth().height(44.dp),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Surface2, contentColor = Cyan
                            )
                        ) {
                            Text(
                                "加载更多（还剩 ${vm.searchResults.size - visibleCount} 条）",
                                fontSize = 13.sp
                            )
                        }
                    }
                }
                item { Spacer(Modifier.height(12.dp)) }
            }
        }
    }

    if (showLibrarySettings) {
        var enabled by remember { mutableStateOf(vm.libraryConfig.enabled) }
        var repos by remember { mutableStateOf(vm.libraryConfig.repos) }
        var token by remember { mutableStateOf(vm.libraryConfig.token) }
        var err by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { showLibrarySettings = false },
            title = { Text("GitHub / Gitee 乐谱库") },
            text = {
                Column {
                    Text(
                        "直接填仓库地址，每行一个，例如 `Defiance99/midi-catalog` 或 " +
                            "`https://gitee.com/owner/repo`。会扫描仓库里的 MIDI 文件，并读取 " +
                            "catalog.json（如果有）。只用于公有领域 / CC0 曲谱。",
                        style = MaterialTheme.typography.bodySmall, color = TextSecondary
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = enabled, onCheckedChange = { enabled = it })
                        Text("启用这个来源", style = MaterialTheme.typography.bodySmall)
                    }
                    Text(
                        "推荐仓库（点击添加）：",
                        style = MaterialTheme.typography.labelSmall, color = TextSecondary
                    )
                    Spacer(Modifier.height(4.dp))
                    androidx.compose.foundation.layout.FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ScoreLibraryConfig.PRESET_REPOS.forEach { preset ->
                            TextButton(
                                onClick = {
                                    if (!repos.contains(preset)) {
                                        repos = (repos.trimEnd() + "\n" + preset).trim()
                                    }
                                }
                            ) { Text(preset, style = MaterialTheme.typography.labelSmall, color = Cyan) }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = repos, onValueChange = { repos = it },
                        label = { Text("仓库（每行一个）") },
                        modifier = Modifier.fillMaxWidth().height(150.dp),
                        textStyle = MaterialTheme.typography.bodySmall
                    )
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(
                        value = token, onValueChange = { token = it },
                        label = { Text("访问令牌（公开仓库可留空）") }, singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        textStyle = MaterialTheme.typography.bodySmall
                    )
                    err?.let {
                        Spacer(Modifier.height(6.dp))
                        Text(it, color = Violet, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (enabled && repos.isBlank()) {
                        err = "启用时至少填一个仓库"
                    } else {
                        vm.saveLibraryConfig(ScoreLibraryConfig(enabled, repos, token))
                        showLibrarySettings = false
                    }
                }) { Text("保存", color = Cyan) }
            },
            dismissButton = {
                TextButton(onClick = { showLibrarySettings = false }) { Text("取消") }
            }
        )
    }

    vm.scorePreview?.let { preview ->
        val context = LocalContext.current
        val player = remember { AudioPlayer(context) }
        var playing by remember { mutableStateOf(false) }

        LaunchedEffect(preview.wavUri) {
            preview.wavUri?.let { player.load(it) }
            playing = false
        }
        DisposableEffect(player) {
            val listener = object : Player.Listener {
                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    playing = isPlaying
                }
            }
            player.addListener(listener)
            onDispose {
                player.player.pause()
                player.release()
            }
        }

        AlertDialog(
            onDismissRequest = {
                sheetOpen = false
                vm.closeScorePreview()
            },
            title = {
                Text(
                    preview.hit.title,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            },
            text = {
                Column {
                    Text(
                        listOfNotNull(
                            preview.hit.composer.takeIf { it.isNotBlank() },
                            preview.hit.instrumentation.takeIf { it.isNotBlank() },
                            preview.hit.source
                        ).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                    Spacer(Modifier.height(10.dp))
                    when {
                        preview.busy -> Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(
                                Modifier.size(18.dp), color = Cyan, strokeWidth = 2.dp
                            )
                            Spacer(Modifier.width(10.dp))
                            Text("正在下载并生成试听…", style = MaterialTheme.typography.bodySmall)
                        }
                        preview.error != null -> Text(
                            preview.error ?: "预览失败",
                            style = MaterialTheme.typography.bodySmall,
                            color = Violet
                        )
                        else -> {
                            Text(
                                "${preview.bpm.toInt()} BPM · ${preview.trackCount} 轨 · " +
                                    "${preview.noteCount} 音符",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "试听为前 ${preview.durationSec.toInt()} 秒钢琴参考音轨，用于确认曲目与节奏。",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                            Spacer(Modifier.height(10.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = {
                                        val uri = preview.wavUri ?: return@Button
                                        if (playing) {
                                            player.player.pause()
                                        } else {
                                            player.load(uri, play = true)
                                        }
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = Surface2, contentColor = Cyan
                                    )
                                ) {
                                    Text(if (playing) "暂停试听" else "试听片段")
                                }
                                Button(
                                    onClick = { sheetOpen = true },
                                    enabled = preview.score != null,
                                    shape = RoundedCornerShape(12.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = Surface2, contentColor = Cyan
                                    )
                                ) {
                                    Text("查看谱子")
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !preview.busy && preview.midiUri != null,
                    onClick = {
                        vm.useScorePreview { err ->
                            if (err == null) {
                                vm.closeScorePreview()
                                onImported()
                            } else {
                                actionError = err
                            }
                        }
                    }
                ) { Text("用这个乐谱", color = Cyan) }
            },
            dismissButton = {
                TextButton(onClick = { vm.closeScorePreview() }) { Text("返回") }
            }
        )
    }
}

@Composable
private fun RepoDirectoryCard(vm: MainViewModel, spec: String) {
    val state = vm.repoTrees[spec]
    var expanded by remember { mutableStateOf(false) }
    var path by remember { mutableStateOf("") }
    var shown by remember(path) { mutableStateOf(60) }
    val repo = remember(spec) { RepoScoreLibraryClient.parseRepo(spec) }
    val hostLabel = if (repo?.host == RepoScoreLibraryClient.Host.GITEE) "Gitee" else "GitHub"
    val label = repo?.let { "$hostLabel · ${it.owner}/${it.name}" } ?: spec

    LaunchedEffect(expanded, spec, vm.repoTrees[spec]) {
        if (expanded && vm.repoTrees[spec] == null) vm.loadRepoTree(spec)
    }

    SurfaceCard(
        modifier = Modifier.fillMaxWidth(),
        onClick = {
            if (expanded) {
                expanded = false
            } else {
                if (state?.browse == null && state?.busy != true) vm.loadRepoTree(spec)
                expanded = true
            }
        }
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    when {
                        state?.busy == true -> "正在读取目录…"
                        state?.error != null -> state.error ?: ""
                        state?.browse != null -> "${state.browse!!.root.midiCount} 个 MIDI · ${cacheAgeLabel(state.browse.cachedAt)}"
                        else -> "点击展开目录"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (state?.error != null) Violet else TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (state?.busy == true) {
                CircularProgressIndicator(Modifier.size(18.dp), color = Cyan, strokeWidth = 2.dp)
            } else {
                Text(
                    if (expanded) "收起" else "展开",
                    color = Cyan,
                    fontSize = 12.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(Surface2)
                        .clickable {
                            if (!expanded) {
                                if (state?.browse == null && state?.busy != true) vm.loadRepoTree(spec)
                                expanded = true
                            } else expanded = false
                        }
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                )
                if (state?.browse != null) {
                    Spacer(Modifier.width(10.dp))
                    Text(
                        "刷新",
                        color = TextSecondary,
                        fontSize = 12.sp,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(Surface2)
                            .clickable { vm.loadRepoTree(spec, forceRefresh = true) }
                            .padding(horizontal = 10.dp, vertical = 8.dp)
                    )
                }
            }
        }

        if (expanded) {
            Spacer(Modifier.height(8.dp))
            when {
                state == null || state.busy -> Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(16.dp), color = Cyan, strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    Text("正在读取仓库目录…", style = MaterialTheme.typography.bodySmall)
                }
                state.error != null -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        state.error ?: "读取失败",
                        style = MaterialTheme.typography.bodySmall,
                        color = Violet,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        "重试",
                        color = Cyan,
                        fontSize = 12.sp,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { vm.loadRepoTree(spec, forceRefresh = true) }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
                else -> {
                    val root = state.browse!!.root
                    val dir = findRepoDir(root, path) ?: root
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "${root.name}/${dir.path}".trimEnd('/'),
                            style = MaterialTheme.typography.labelMedium,
                            color = Cyan,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (dir.path.isNotBlank()) {
                            Text(
                                "上一级",
                                color = Cyan,
                                fontSize = 12.sp,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(Surface2)
                                    .clickable { path = dir.path.substringBeforeLast('/', "") }
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    dir.dirs.forEach { child ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { path = child.path }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("▸", color = Cyan)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                child.name,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                "${child.midiCount} 个",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary
                            )
                        }
                    }
                    dir.files.take(shown).forEach { file ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { vm.openScorePreview(file.hit) }
                                .padding(vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("♪", color = Violet)
                            Spacer(Modifier.width(8.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    file.title,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (file.composer.isNotBlank()) {
                                    Text(
                                        file.composer,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextSecondary,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                    if (dir.files.size > shown) {
                        Button(
                            onClick = { shown += 60 },
                            modifier = Modifier.fillMaxWidth().height(38.dp),
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Surface2, contentColor = Cyan
                            )
                        ) {
                            Text("加载更多（还剩 ${dir.files.size - shown} 个）", fontSize = 12.sp)
                        }
                    }
                    if (dir.dirs.isEmpty() && dir.files.isEmpty()) {
                        Text("该目录没有 MIDI", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                    }
                }
            }
        }
    }
}

private fun cacheAgeLabel(at: Long): String {
    if (at <= 0) return "已缓存"
    val minutes = ((System.currentTimeMillis() - at) / 60000).coerceAtLeast(0)
    return when {
        minutes < 1 -> "刚刚更新"
        minutes < 60 -> "$minutes 分钟前"
        minutes < 24 * 60 -> "${minutes / 60} 小时前"
        else -> "${minutes / (24 * 60)} 天前"
    }
}

private fun findRepoDir(
    dir: RepoScoreLibraryClient.RepoDir,
    path: String
): RepoScoreLibraryClient.RepoDir? {
    if (path.isBlank()) return dir
    for (child in dir.dirs) {
        if (child.path == path) return child
        findRepoDir(child, path)?.let { return it }
    }
    return null
}
