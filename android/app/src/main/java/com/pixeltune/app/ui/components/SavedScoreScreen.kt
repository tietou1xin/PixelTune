package com.pixeltune.app.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.pixeltune.app.data.ScoreHit
import com.pixeltune.app.data.db.ConversionEntity
import com.pixeltune.app.ui.theme.Cyan
import com.pixeltune.app.ui.theme.Ink
import com.pixeltune.app.ui.theme.TextSecondary
import com.pixeltune.app.ui.theme.Violet
import com.pixeltune.audio.score.ParsedScore
import com.pixeltune.audio.score.ScoreParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

private fun isTextScoreName(name: String): Boolean {
    val n = name.lowercase()
    return n.endsWith(".jianpu") || n.endsWith(".txt") || n.endsWith(".jp")
}

/**
 * 转换结果里保存的乐谱回看页：
 * - 简谱文本：显示排版预览 + 可选择的原始文本（方便查找识谱误差）；
 * - MIDI / MusicXML：解析后显示只读谱面。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SavedScoreScreen(entity: ConversionEntity, onBack: () -> Unit) {
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var jianpuText by remember { mutableStateOf<String?>(null) }
    var parsed by remember { mutableStateOf<ParsedScore?>(null) }

    BackHandler { onBack() }

    LaunchedEffect(entity.id, entity.scorePath) {
        loading = true
        error = null
        val path = entity.scorePath
        if (path.isNullOrBlank()) {
            loading = false
            error = "这条转换记录没有保存乐谱（旧版本记录）"
            return@LaunchedEffect
        }
        val file = File(path)
        if (!file.exists()) {
            loading = false
            error = "保存的乐谱文件已不存在"
            return@LaunchedEffect
        }
        val result: Result<Pair<String?, ParsedScore?>> = withContext(Dispatchers.IO) {
            runCatching {
                val bytes = file.readBytes()
                if (isTextScoreName(file.name) || isTextScoreName(entity.sourceName)) {
                    Pair(bytes.toString(Charsets.UTF_8), null)
                } else {
                    val name = entity.sourceName.ifBlank { file.name }
                    Pair(null, ScoreParser.parse(name, bytes))
                }
            }
        }
        loading = false
        result.onSuccess { (text, score) ->
            jianpuText = text
            parsed = score
            error = null
        }.onFailure { error = it.message ?: "读取乐谱失败" }
    }

    val loadedParsed = parsed
    val loadedJianpu = jianpuText
    when {
        loadedParsed != null -> {
            ScoreSheetScreen(
                hit = ScoreHit(
                    title = entity.title,
                    composer = "",
                    midiUrl = "",
                    instrumentation = entity.sourceName,
                    source = "转换记录"
                ),
                score = loadedParsed,
                onBack = onBack,
                onUse = null,
                title = "转换乐谱"
            )
        }
        loadedJianpu != null -> {
            Scaffold(
                containerColor = Ink,
                topBar = {
                    TopAppBar(
                        title = { Text("转换乐谱") },
                        navigationIcon = {
                            IconButton(onClick = onBack) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, null)
                            }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(containerColor = Ink)
                    )
                }
            ) { padding ->
                LazyColumn(
                    modifier = Modifier.fillMaxSize().padding(padding),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item {
                        Column {
                            Text(
                                entity.title,
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "本次转换使用的简谱内容（只读），可对照原图检查识谱误差。",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }
                    }
                    item {
                        SurfaceCard(Modifier.fillMaxWidth()) {
                            Text("简谱预览", style = MaterialTheme.typography.labelMedium, color = Cyan)
                            Spacer(Modifier.height(10.dp))
                            JianpuScoreView(loadedJianpu)
                        }
                    }
                    item {
                        SurfaceCard(Modifier.fillMaxWidth()) {
                            Text("原始简谱文本", style = MaterialTheme.typography.labelMedium, color = Cyan)
                            Spacer(Modifier.height(8.dp))
                            SelectionContainer {
                                Text(
                                    loadedJianpu,
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        fontFamily = FontFamily.Monospace
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState())
                                )
                            }
                        }
                    }
                    item {
                        Text(
                            "来源文件：${entity.sourceName}",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary
                        )
                    }
                }
            }
        }
        else -> {
            Scaffold(
                containerColor = Ink,
                topBar = {
                    TopAppBar(
                        title = { Text("转换乐谱") },
                        navigationIcon = {
                            IconButton(onClick = onBack) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, null)
                            }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(containerColor = Ink)
                    )
                }
            ) { padding ->
                Column(
                    Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .padding(20.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    if (loading) {
                        CircularProgressIndicator(color = Cyan)
                        Spacer(Modifier.height(10.dp))
                        Text("正在读取乐谱…", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                    } else {
                        Text(
                            error ?: "无法显示乐谱",
                            style = MaterialTheme.typography.bodySmall,
                            color = Violet
                        )
                    }
                }
            }
        }
    }
}
