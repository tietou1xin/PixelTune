package com.pixeltune.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Search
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pixeltune.app.MainViewModel
import com.pixeltune.app.ui.components.SurfaceCard
import com.pixeltune.app.ui.theme.Cyan
import com.pixeltune.app.ui.theme.Ink
import com.pixeltune.app.ui.theme.Surface1
import com.pixeltune.app.ui.theme.Surface2
import com.pixeltune.app.ui.theme.TextSecondary
import com.pixeltune.app.ui.theme.Violet

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScoreSearchScreen(
    vm: MainViewModel,
    onImported: () -> Unit,
    onBack: () -> Unit
) {
    val keyboard = LocalSoftwareKeyboardController.current
    var actionError by remember { mutableStateOf<String?>(null) }

    Scaffold(
        containerColor = Ink,
        topBar = {
            TopAppBar(
                title = { Text("乐谱搜索") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null) }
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
                            "来源：Mutopia Project + Public Domain MIDI（CC0 / 公有领域）",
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

            if (vm.searchResults.isNotEmpty() && !vm.searching) {
                Text(
                    "找到 ${vm.searchResults.size} 条结果",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    modifier = Modifier.padding(vertical = 6.dp)
                )
            }
            LazyColumn(
                modifier = Modifier.weight(1f).navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(vm.searchResults, key = { it.midiUrl }) { hit ->
                    val busy = vm.downloadingKey == hit.midiUrl
                    SurfaceCard(
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            if (vm.downloadingKey == null) {
                                actionError = null
                                vm.importSearchHit(hit) { err ->
                                    if (err == null) onImported() else actionError = err
                                }
                            }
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
                                        hit.instrumentation.takeIf { it.isNotBlank() },
                                        hit.source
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
                                    Text("转换", color = Cyan, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                }
                item { Spacer(Modifier.height(12.dp)) }
            }
        }
    }
}
