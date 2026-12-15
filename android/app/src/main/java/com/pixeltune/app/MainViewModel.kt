package com.pixeltune.app

import android.app.Application
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.pixeltune.app.audio.AudioDecoder
import com.pixeltune.app.data.ConversionBus
import com.pixeltune.app.data.ConversionState
import com.pixeltune.app.data.ConversionRepository
import com.pixeltune.app.data.SettingsRepository
import com.pixeltune.app.data.UserDefaults
import com.pixeltune.app.data.db.ConversionEntity
import com.pixeltune.app.service.AiKeepAliveService
import com.pixeltune.audio.score.JianpuTextNormalizer
import com.pixeltune.app.util.FileNames
import com.pixeltune.app.util.Waveform
import com.pixeltune.audio.model.ChipStyle
import com.pixeltune.audio.model.EngineParams
import com.pixeltune.audio.model.QualityPreset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class TrackInfo(
    val uri: Uri,
    val title: String,
    val mime: String,
    val durationMs: Long
) {
    val formatLabel: String get() = mime.substringAfter('/').uppercase().ifEmpty { "AUDIO" }
}

/** 已选取的乐谱信息（导入乐谱流程用）。 */
data class ScoreTrackInfo(
    val uri: Uri,
    val fileName: String,
    val formatLabel: String,
    val bpm: Double,
    val noteCount: Int,
    val trackCount: Int,
    val estDurationSec: Double,
    val parseError: String? = null,
    /** 用于记录/导出显示的名称；优先使用乐谱内部标题。 */
    val displayTitle: String = fileName.substringBeforeLast('.')
)

/** 乐谱搜索结果的预览状态（下载 MIDI + 短试听）。 */
data class ScorePreviewState(
    val hit: com.pixeltune.app.data.ScoreHit,
    val busy: Boolean = true,
    val error: String? = null,
    val bpm: Double = 0.0,
    val noteCount: Int = 0,
    val trackCount: Int = 0,
    val durationSec: Double = 0.0,
    val midiUri: Uri? = null,
    val wavUri: Uri? = null,
    /** 解析后的完整乐谱，用于“查看谱子”页展示。 */
    val score: com.pixeltune.audio.score.ParsedScore? = null
)

/** 某个仓库的目录树加载状态。 */
data class RepoTreeState(
    val busy: Boolean = true,
    val browse: com.pixeltune.app.data.RepoScoreLibraryClient.RepoBrowse? = null,
    val error: String? = null
)

/** 一键搜索 GitHub 后、已校验含 MIDI 的仓库结果。 */
data class RepoSearchItem(
    val fullName: String,
    val description: String,
    val stars: Int,
    val license: String,
    val source: String
)

class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val repo: ConversionRepository = (app as PixelTuneApp).repository
    private val settings: SettingsRepository = (app as PixelTuneApp).settings

    val history: StateFlow<List<ConversionEntity>> =
        repo.history.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val conversion: StateFlow<ConversionState> = ConversionBus.state

    var track by mutableStateOf<TrackInfo?>(null)
        private set

    /** 乐谱导入模式下的当前文件。非空表示走乐谱转换流程。 */
    var score by mutableStateOf<ScoreTrackInfo?>(null)
        private set

    /** 正在解析刚选中的乐谱（用于导入页显示加载态，避免闪一下“选择一份乐谱”）。 */
    var scoreLoading by mutableStateOf(false)
        private set

    var params by mutableStateOf(EngineParams())
        private set

    var defaultsLoaded by mutableStateOf(false)
        private set

    /** 波形缓存：key = "src:<uri>" / "out:<path>" */
    private val peaksCache = mutableStateMapOf<String, FloatArray>()

    var lastCompletedId by mutableStateOf<Long?>(null)

    init {
        viewModelScope.launch {
            settings.aiConfig.collect { c -> aiConfig = c }
        }
        viewModelScope.launch {
            settings.scoreLibrary.collect { c -> libraryConfig = c }
        }
        viewModelScope.launch {
            settings.defaults.collect { d ->
                if (!defaultsLoaded) {
                    params = params.copy(
                        style = d.style,
                        quality = d.quality,
                        melodyRetention = d.melodyRetention,
                        complexity = d.complexity,
                        addDrums = d.addDrums,
                        snapToKey = d.snapToKey
                    )
                    defaultsLoaded = true
                }
            }
        }
    }

    fun pickTrack(uri: Uri) {
        score = null
        val (name, size) = queryName(uri)
        val (mime, durationMs) = AudioDecoder.probe(getApplication(), uri)
        track = TrackInfo(uri, name, mime.lowercase(), durationMs)
        lastCompletedId = null
        viewModelScope.launch {
            settings.saveLastSource(uri, name)
            // 不在选取时解码：否则会和转换服务的解码抢硬件解码器（4 分钟歌曲实测慢 5×）
        }
    }

    private fun queryName(uri: Uri): Pair<String, Long> {
        return try {
            getApplication<Application>().contentResolver
                .query(uri, null, null, null, null)?.use { c ->
                    val nameIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = c.getColumnIndex(OpenableColumns.SIZE)
                    if (c.moveToFirst()) {
                        val name = if (nameIdx >= 0) c.getString(nameIdx) else null
                        val size = if (sizeIdx >= 0 && !c.isNull(sizeIdx)) c.getLong(sizeIdx) else 0L
                        (name ?: uri.lastPathSegment ?: "audio").substringBeforeLast('.') to size
                    } else (uri.lastPathSegment ?: "audio") to 0L
                } ?: ((uri.lastPathSegment ?: "audio") to 0L)
        } catch (e: Exception) {
            (uri.lastPathSegment ?: "audio") to 0L
        }
    }

    fun updateParams(block: (EngineParams) -> EngineParams) {
        params = block(params)
    }

    fun setStyle(style: ChipStyle) {
        params = params.copy(style = style)
        persistDefaults()
    }

    fun setQuality(q: QualityPreset) {
        params = params.copy(quality = q)
        persistDefaults()
    }

    fun setMelodyRetention(v: Float) {
        params = params.copy(melodyRetention = v)
    }

    fun setComplexity(v: Float) {
        params = params.copy(complexity = v)
    }

    fun setTempoScale(v: Float) {
        params = params.copy(tempoScale = v)
    }

    fun setAddDrums(v: Boolean) {
        params = params.copy(addDrums = v)
        persistDefaults()
    }

    fun setSnapToKey(v: Boolean) {
        params = params.copy(snapToKey = v)
        persistDefaults()
    }

    fun setBpmOverride(bpm: Double?) {
        params = params.copy(bpmOverride = bpm)
    }

    private fun persistDefaults() {
        val p = params
        viewModelScope.launch {
            settings.save(
                UserDefaults(
                    style = p.style, quality = p.quality,
                    melodyRetention = p.melodyRetention, complexity = p.complexity,
                    addDrums = p.addDrums, snapToKey = p.snapToKey
                )
            )
        }
    }

    fun startConversion() {
        val t = track ?: return
        val p = params
        viewModelScope.launch {
            val id = repo.start(t.uri, t.title, t.durationMs / 1000.0, t.mime, p)
            lastCompletedId = id
        }
    }

    // ---------------- 乐谱导入 ----------------

    fun pickScore(uri: Uri, displayName: String? = null, preferredTitle: String? = null) {
        lastCompletedId = null
        track = null
        score = null
        scoreLoading = true
        viewModelScope.launch {
            try {
                val info = withContext(Dispatchers.IO) {
                runCatching {
                    val app = getApplication<Application>()
                    val name = displayName ?: queryDisplayName(uri)
                    val bytes = app.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: error("无法读取文件")
                    val parsed = com.pixeltune.audio.score.ScoreParser.parse(name, bytes)
                    val format = com.pixeltune.audio.score.ScoreParser.detectFormat(name, bytes)
                    val label = when (format) {
                        com.pixeltune.audio.score.ScoreParser.Format.MIDI -> "MIDI"
                        com.pixeltune.audio.score.ScoreParser.Format.MUSICXML -> "MusicXML"
                        com.pixeltune.audio.score.ScoreParser.Format.JIANPU -> "简谱"
                    }
                    val notes = parsed.tracks.sumOf { it.notes.size }
                    val dur = if (parsed.bpm > 1) parsed.totalBeats * 60.0 / parsed.bpm else 0.0
                    val title = preferredTitle?.trim()?.takeIf { it.isNotBlank() }
                        ?: parsed.title.ifBlank { name.substringBeforeLast('.') }
                    ScoreTrackInfo(
                        uri, name, label, parsed.bpm, notes, parsed.tracks.size, dur,
                        displayTitle = FileNames.clean(title)
                    )
                }.getOrElse { e ->
                    ScoreTrackInfo(
                        uri = uri,
                        fileName = queryDisplayName(uri),
                        formatLabel = "未知",
                        bpm = 0.0,
                        noteCount = 0,
                        trackCount = 0,
                        estDurationSec = 0.0,
                        parseError = e.message ?: "无法解析乐谱"
                    )
                }
                }
                score = info
                info.fileName.let { name ->
                    runCatching { settings.saveLastSource(uri, name) }
                }
            } finally {
                scoreLoading = false
            }
        }
    }

    // ---------------- 大模型识谱（可选） ----------------

    var aiConfig by mutableStateOf(com.pixeltune.app.data.AiConfig())
        private set

    private fun startAiKeepAlive() {
        runCatching { AiKeepAliveService.start(getApplication()) }
    }

    private fun stopAiKeepAlive() {
        runCatching { AiKeepAliveService.stop(getApplication()) }
    }

    /** 取消正在进行的识谱/修正，并断开 socket。 */
    fun cancelAi() {
        aiRunId++
        aiJob?.cancel()
        aiJob = null
        runCatching { com.pixeltune.app.data.AiScoreClient.cancelActive() }
        aiBusy = false
        aiStage = null
        aiReasoning = ""
        aiReasoningTokens = 0
        aiPartialContent = ""
        stopAiKeepAlive()
    }

    var aiBusy by mutableStateOf(false)
        private set
    var aiStage by mutableStateOf<String?>(null)
        private set

    private var aiJob: Job? = null

    /** 模型实时思考文本（UI 跑马灯用，只保留尾部）。 */
    var aiReasoning by mutableStateOf("")
        private set
    /** 思考总字数（不受尾部截断影响）。 */
    var aiReasoningTokens by mutableStateOf(0)
        private set
    /** 流式正文（用于步骤条判断“已开始生成简谱”）。 */
    var aiPartialContent by mutableStateOf("")
        private set

    fun saveAiConfig(c: com.pixeltune.app.data.AiConfig) {
        aiConfig = c
        viewModelScope.launch { settings.saveAi(c) }
    }

    // 视觉模型清单（由用户点「拉取模型」填充，仅内存缓存）
    var aiModels by mutableStateOf<List<com.pixeltune.app.data.AiScoreClient.AiModel>>(emptyList())
        private set
    var aiModelsBusy by mutableStateOf(false)
        private set
    var aiModelsError by mutableStateOf<String?>(null)
        private set

    /** 用当前草稿（地址 / 密钥）拉取 `/v1/models`，供设置页选择。 */
    fun fetchAiModels(baseUrl: String, apiKey: String, noKey: Boolean, model: String = "") {
        if (aiModelsBusy) return
        aiModelsBusy = true
        aiModelsError = null
        viewModelScope.launch {
            val cfg = com.pixeltune.app.data.AiConfig(
                baseUrl = baseUrl.trim(),
                model = model.trim().ifBlank { aiConfig.model },
                apiKey = apiKey.trim(),
                noKey = noKey,
                maxTokens = aiConfig.maxTokens,
                reasoningEffort = aiConfig.reasoningEffort
            )
            val r = withContext(Dispatchers.IO) {
                runCatching { com.pixeltune.app.data.AiScoreClient.listModels(cfg) }
            }
            aiModelsBusy = false
            r.onSuccess { list ->
                aiModels = list
                if (list.isEmpty()) aiModelsError = "接口返回了空模型列表"
            }.onFailure { e ->
                aiModelsError = e.message ?: "拉取模型清单失败"
            }
        }
    }

    var libraryConfig by mutableStateOf(com.pixeltune.app.data.ScoreLibraryConfig())
        private set

    fun saveLibraryConfig(c: com.pixeltune.app.data.ScoreLibraryConfig) {
        libraryConfig = c
        repoTrees = emptyMap()
        viewModelScope.launch { settings.saveScoreLibrary(c) }
    }

    /** 已配置仓库的目录树缓存，key = 仓库原始行。 */
    var repoTrees by mutableStateOf<Map<String, RepoTreeState>>(emptyMap())
        private set

    fun loadRepoTree(spec: String, forceRefresh: Boolean = false) {
        val existing = repoTrees[spec]
        if (!forceRefresh && existing != null && (existing.busy || existing.browse != null)) return
        repoTrees = repoTrees + (spec to RepoTreeState(busy = true))
        viewModelScope.launch {
            val r = withContext(Dispatchers.IO) {
                runCatching {
                    val app = getApplication<Application>()
                    com.pixeltune.app.data.RepoScoreLibraryClient.browse(
                        spec, libraryConfig,
                        cacheDir = File(app.filesDir, "repo_index"),
                        forceRefresh = forceRefresh
                    )
                }
            }
            repoTrees = repoTrees + (spec to r.fold(
                onSuccess = { RepoTreeState(busy = false, browse = it) },
                onFailure = { RepoTreeState(busy = false, error = it.message ?: "读取仓库失败") }
            ))
        }
    }

    /** 设置页：校验一个仓库能否读取（成功时缓存目录树并返回 MIDI 数量）。 */
    fun checkRepo(spec: String, token: String, onResult: (Int?, String?) -> Unit) {
        viewModelScope.launch {
            val r = withContext(Dispatchers.IO) {
                runCatching {
                    val app = getApplication<Application>()
                    val cfg = libraryConfig.copy(enabled = true, repos = spec, token = token)
                    com.pixeltune.app.data.RepoScoreLibraryClient.browse(
                        spec, cfg, cacheDir = File(app.filesDir, "repo_index")
                    )
                }
            }
            r.onSuccess { b ->
                repoTrees = repoTrees + (spec to RepoTreeState(busy = false, browse = b))
                onResult(b.root.midiCount, null)
            }.onFailure { onResult(null, it.message ?: "读取仓库失败") }
        }
    }

    var repoSearchBusy by mutableStateOf(false)
        private set
    var repoSearchError by mutableStateOf<String?>(null)
        private set
    var repoSearchResults by mutableStateOf<List<RepoSearchItem>>(emptyList())
        private set
    var repoSearchPage by mutableStateOf(1)
        private set
    var repoSearchHasMore by mutableStateOf(false)
        private set
    var repoSearchQuery by mutableStateOf("midi")
        private set

    /** 同时搜索 GitHub 和 Gitee 的公开仓库（不限制许可证），支持主题词与分页。 */
    fun searchRepos(query: String, page: Int, token: String) {
        if (repoSearchBusy) return
        val q = query.trim()
        if (q.isEmpty()) {
            repoSearchError = "请输入搜索主题词"
            return
        }
        repoSearchBusy = true
        repoSearchError = null
        val targetPage = page.coerceAtLeast(1)
        viewModelScope.launch {
            val r = withContext(Dispatchers.IO) {
                kotlinx.coroutines.coroutineScope {
                    val gh = async {
                        runCatching { com.pixeltune.app.data.GitHubRepoSearchClient.search(token, q, targetPage) }
                    }
                    val gitee = async {
                        runCatching { com.pixeltune.app.data.GiteeRepoSearchClient.search(q, targetPage) }
                    }
                    val ghR = gh.await()
                    val giteeR = gitee.await()
                    val items = (ghR.getOrNull()?.items.orEmpty() + giteeR.getOrNull()?.items.orEmpty())
                        .distinctBy { it.source + "/" + it.fullName.lowercase() }
                        .map { c ->
                            RepoSearchItem(
                                fullName = c.fullName,
                                description = c.description,
                                stars = c.stars,
                                license = c.license,
                                source = c.source
                            )
                        }
                    val warnings = ArrayList<String>()
                    ghR.exceptionOrNull()?.let { warnings.add("GitHub：${it.message ?: "搜索失败"}") }
                    giteeR.exceptionOrNull()?.let { warnings.add("Gitee：${it.message ?: "搜索失败"}") }
                    Triple(
                        items,
                        ghR.getOrNull()?.hasMore == true || giteeR.getOrNull()?.hasMore == true,
                        warnings
                    )
                }
            }
            repoSearchBusy = false
            val (items, hasMore, warnings) = r
            repoSearchQuery = q
            repoSearchPage = targetPage
            repoSearchHasMore = hasMore
            repoSearchResults = items
            repoSearchError = when {
                items.isEmpty() && warnings.isNotEmpty() -> warnings.joinToString("\n")
                items.isEmpty() -> "没有搜索到相关仓库，换个关键词试试"
                warnings.isNotEmpty() -> warnings.joinToString("\n")
                else -> null
            }
        }
    }

    fun clearRepoSearch() {
        repoSearchResults = emptyList()
        repoSearchError = null
        repoSearchPage = 1
        repoSearchHasMore = false
    }

    // 识谱页可见状态放在 ViewModel：锁屏、Activity 重建、去设置页再返回都不会丢结果，也不依赖旧闭包。
    var aiImageUri by mutableStateOf<Uri?>(null)
    var aiInputText by mutableStateOf("")
    var aiScoreTitle by mutableStateOf("")
    var aiStatusMessage by mutableStateOf<String?>(null)
    var aiErrorMessage by mutableStateOf<String?>(null)

    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var aiRunId = 0

    /** 流式回调运行在 IO 线程，统一切回主线程更新 Compose 状态，避免息屏/恢复时界面状态错乱。 */
    private fun postAiProgress(runId: Int, reasoning: String, content: String, tokens: Int) {
        val r = reasoning.takeLast(800)
        val c = content.takeLast(400)
        mainHandler.post {
            if (!aiBusy || aiRunId != runId) return@post
            aiReasoning = r
            aiReasoningTokens = tokens
            aiPartialContent = c
        }
    }

    private fun beginAiStage(stage: String): Int {
        aiRunId++
        aiBusy = true
        aiStage = stage
        aiReasoning = ""
        aiReasoningTokens = 0
        aiPartialContent = ""
        aiErrorMessage = null
        startAiKeepAlive()
        return aiRunId
    }

    private fun finishAiStage() {
        aiBusy = false
        aiStage = null
        stopAiKeepAlive()
    }

    /** 选择图片（状态由 ViewModel 持有，锁屏/重建后仍保留）。 */
    fun pickAiImage(uri: Uri) {
        aiImageUri = uri
        aiStatusMessage = "图片已选择，点「AI 识谱」上传识别"
        aiErrorMessage = null
    }

    /** 用视觉大模型识别图片简谱；结果直接写回 ViewModel 状态。 */
    fun recognizeImageWithAi(uri: Uri) {
        if (aiBusy) return
        val runId = beginAiStage("模型正在读谱…")
        aiJob = viewModelScope.launch {
            val cfg = aiConfig
            val r = try {
                withContext(Dispatchers.IO) {
                    runCatching {
                        val app = getApplication<Application>()
                        val bytes = app.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                            ?: error("无法读取图片")
                        val mime = com.pixeltune.app.data.AiScoreClient.mimeOf(bytes)
                        com.pixeltune.app.data.AiScoreClient.recognize(bytes, mime, cfg) { reasoning, content, rt, _ ->
                            postAiProgress(runId, reasoning, content, rt)
                        }
                    }
                }
            } finally {
                finishAiStage()
            }
            if (!isActive) return@launch
            r.onSuccess { result ->
                val normalized = JianpuTextNormalizer.normalize(result)
                aiInputText = normalized
                if (aiScoreTitle.isBlank()) {
                    val detected = Regex(
                        "(?im)^(?:title|曲名|歌名|标题)\\s*[=:：]\\s*(.+)$"
                    ).find(normalized)?.groupValues?.get(1)?.trim()
                    if (!detected.isNullOrBlank()) aiScoreTitle = detected
                }
                aiStatusMessage = "AI 识别完成，请务必校对"
                aiErrorMessage = null
            }.onFailure { e ->
                aiErrorMessage = e.message ?: "AI 识谱失败"
            }
        }
    }

    /** 带着图片 + 当前简谱 + 用户修正要求，让模型重出一版。 */
    fun reviseImageWithAi(uri: Uri, instruction: String) {
        if (aiBusy) return
        val runId = beginAiStage("模型正在按你的要求修正…")
        val current = aiInputText
        aiJob = viewModelScope.launch {
            val cfg = aiConfig
            val r = try {
                withContext(Dispatchers.IO) {
                    runCatching {
                        val app = getApplication<Application>()
                        val bytes = app.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                            ?: error("无法读取图片")
                        val mime = com.pixeltune.app.data.AiScoreClient.mimeOf(bytes)
                        com.pixeltune.app.data.AiScoreClient.revise(bytes, mime, current, instruction, cfg) { reasoning, content, rt, _ ->
                            postAiProgress(runId, reasoning, content, rt)
                        }
                    }
                }
            } finally {
                finishAiStage()
            }
            if (!isActive) return@launch
            r.onSuccess { result ->
                aiInputText = JianpuTextNormalizer.normalize(result)
                aiStatusMessage = "AI 已按你的意见修正，请校对"
                aiErrorMessage = null
            }.onFailure { e ->
                aiErrorMessage = e.message ?: "AI 修正失败"
            }
        }
    }

    /** 让大模型只做格式整理（不改音高、不增删音符），用于识谱/粘贴后的简谱文本。 */
    fun refineAiText() {
        if (aiBusy) return
        val text = aiInputText
        if (text.isBlank()) {
            aiErrorMessage = "请先输入或识别简谱"
            return
        }
        beginAiStage("模型正在整理格式…")
        aiJob = viewModelScope.launch {
            val cfg = aiConfig
            val r = try {
                withContext(Dispatchers.IO) {
                    runCatching { com.pixeltune.app.data.AiScoreClient.refine(text, cfg) }
                }
            } finally {
                finishAiStage()
            }
            if (!isActive) return@launch
            r.onSuccess { result ->
                aiInputText = result
                aiStatusMessage = "AI 已整理格式，请务必校对"
                aiErrorMessage = null
            }.onFailure { e ->
                aiErrorMessage = e.message ?: "AI 整理失败"
            }
        }
    }

    // ---------------- 乐谱搜索（Mutopia 公有领域库） ----------------

    var searchQuery by mutableStateOf("")
        private set
    var searching by mutableStateOf(false)
        private set
    var searchResults by mutableStateOf<List<com.pixeltune.app.data.ScoreHit>>(emptyList())
        private set
    var searchError by mutableStateOf<String?>(null)
        private set
    var searchTranslatedTo by mutableStateOf<String?>(null)
        private set
    var downloadingKey by mutableStateOf<String?>(null)
        private set

    /** 搜索结果预览（null = 未打开）。 */
    var scorePreview by mutableStateOf<ScorePreviewState?>(null)
        private set

    fun updateSearchQuery(q: String) { searchQuery = q }

    fun searchScores(query: String) {
        searchQuery = query
        if (query.isBlank()) {
            searchResults = emptyList()
            searchError = null
            searchTranslatedTo = null
            return
        }
        searching = true
        searchError = null
        viewModelScope.launch {
            val r = withContext(Dispatchers.IO) {
                runCatching {
                    val app = getApplication<Application>()
                    com.pixeltune.app.data.ScoreSearchClient.searchSmart(
                        query, libraryConfig, File(app.filesDir, "repo_index")
                    )
                }
            }
            searching = false
            r.onSuccess { out ->
                searchResults = out.hits
                searchTranslatedTo = if (out.translated) out.usedQuery else null
                if (out.hits.isEmpty()) {
                    searchError = out.warnings.joinToString("\n").ifBlank { "没有找到相关乐谱，换个关键词试试" }
                }
            }.onFailure {
                searchResults = emptyList()
                searchError = it.message ?: "搜索失败"
            }
        }
    }

    /** 下载搜索结果里的 MIDI 并进入乐谱导入页。error 为 null 表示成功。 */
    fun importSearchHit(hit: com.pixeltune.app.data.ScoreHit, onDone: (String?) -> Unit) {
        if (downloadingKey != null) return
        downloadingKey = hit.midiUrl
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val app = getApplication<Application>()
                    val dir = File(app.filesDir, "inbox").apply { mkdirs() }
                    val safe = hit.title.map { c ->
                        if (c.isLetterOrDigit() || c.code in 0x4E00..0x9FA5) c else '_'
                    }.joinToString("").take(40).ifBlank { "score" }
                    val dest = File(dir, "$safe.mid")
                    dest.writeBytes(com.pixeltune.app.data.ScoreSearchClient.downloadMidi(hit, libraryConfig))
                    androidx.core.content.FileProvider.getUriForFile(
                        app, "${app.packageName}.fileprovider", dest
                    )
                }
            }
            downloadingKey = null
            result.onSuccess { uri ->
                pickScore(uri, displayName = "${hit.title}.mid", preferredTitle = hit.title)
                onDone(null)
            }.onFailure {
                onDone(it.message ?: "乐谱下载失败，请重试")
            }
        }
    }

    /** 打开搜索结果预览：下载 MIDI、解析并渲染一段钢琴试听。 */
    fun openScorePreview(hit: com.pixeltune.app.data.ScoreHit) {
        scorePreview = ScorePreviewState(hit, busy = true)
        viewModelScope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { buildScorePreview(hit) } }
            r.onSuccess { scorePreview = it }
                .onFailure {
                    scorePreview = ScorePreviewState(
                        hit = hit,
                        busy = false,
                        error = it.message ?: "预览生成失败"
                    )
                }
        }
    }

    fun closeScorePreview() {
        scorePreview = null
    }

    /** 确认使用预览过的乐谱（复用已下载的 MIDI，不再重复下载）。 */
    fun useScorePreview(onDone: (String?) -> Unit) {
        val state = scorePreview
        val uri = state?.midiUri
        if (state == null || uri == null) {
            onDone(state?.error ?: "预览还没准备好")
            return
        }
        pickScore(uri, displayName = "${state.hit.title}.mid", preferredTitle = state.hit.title)
        onDone(null)
    }

    private fun buildScorePreview(hit: com.pixeltune.app.data.ScoreHit): ScorePreviewState {
        val app = getApplication<Application>()
        val dir = File(app.filesDir, "previews").apply { mkdirs() }
        val key = Integer.toHexString(hit.midiUrl.hashCode())
        val midiFile = File(dir, "$key.mid")
        val bytes = com.pixeltune.app.data.ScoreSearchClient.downloadMidi(hit, libraryConfig)
        midiFile.writeBytes(bytes)

        val parsed = com.pixeltune.audio.score.ScoreParser.parse("preview.mid", bytes)
        val bpm = parsed.bpm.coerceIn(20.0, 400.0)
        // 只试听前 12 秒左右，避免为整首大曲目做预览渲染。
        val maxBeats = (12.0 * bpm / 60.0).coerceIn(4.0, 32.0)
        val trimmed = parsed.copy(
            tracks = parsed.tracks.map { track ->
                track.copy(
                    notes = track.notes
                        .filter { it.startBeat < maxBeats }
                        .map { note ->
                            note.copy(
                                durBeats = minOf(note.durBeats, maxBeats - note.startBeat)
                                    .coerceAtLeast(0.05)
                            )
                        }
                )
            }
        )
        val wavFile = File(dir, "$key.wav")
        com.pixeltune.audio.score.ReferenceSynth.writeToFile(trimmed, wavFile, 22050)

        val midiUri = androidx.core.content.FileProvider.getUriForFile(
            app, "${app.packageName}.fileprovider", midiFile
        )
        val wavUri = androidx.core.content.FileProvider.getUriForFile(
            app, "${app.packageName}.fileprovider", wavFile
        )
        return ScorePreviewState(
            hit = hit,
            busy = false,
            bpm = bpm,
            noteCount = parsed.tracks.sumOf { it.notes.size },
            trackCount = parsed.tracks.size,
            durationSec = trimmed.totalBeats * 60.0 / bpm,
            midiUri = midiUri,
            wavUri = wavUri,
            score = parsed
        )
    }

    /** 把编辑后的简谱文本写入文件并进入乐谱导入页。 */
    fun importJianpuText(text: String, title: String = "", onDone: (Boolean) -> Unit) {
        val safeTitle = FileNames.clean(title, "AI识谱")
        viewModelScope.launch {
            val uri = withContext(Dispatchers.IO) {
                runCatching {
                    val app = getApplication<Application>()
                    val dir = File(app.filesDir, "inbox").apply { mkdirs() }
                    val dest = File(dir, "$safeTitle.jianpu")
                    dest.writeText(text)
                    androidx.core.content.FileProvider.getUriForFile(
                        app, "${app.packageName}.fileprovider", dest
                    )
                }.getOrNull()
            }
            if (uri != null) {
                pickScore(uri, displayName = "$safeTitle.jianpu", preferredTitle = safeTitle)
                onDone(true)
            } else onDone(false)
        }
    }

    /** 载入内置示例简谱（公有领域风格旋律），便于没有乐谱文件时直接体验。 */
    fun loadSampleScore() {
        viewModelScope.launch {
            val uri = withContext(Dispatchers.IO) {
                runCatching {
                    val app = getApplication<Application>()
                    val dir = File(app.filesDir, "inbox").apply { mkdirs() }
                    val dest = File(dir, "demo.jianpu")
                    app.assets.open("samples/demo.jianpu").use { input ->
                        dest.outputStream().use { out -> input.copyTo(out) }
                    }
                    androidx.core.content.FileProvider.getUriForFile(
                        app, "${app.packageName}.fileprovider", dest
                    )
                }.getOrNull()
            }
            if (uri != null) pickScore(uri)
        }
    }

    fun startScoreConversion() {
        val s = score ?: return
        val p = params
        viewModelScope.launch {
            val title = s.displayTitle.ifBlank {
                FileNames.titleFromFileName(s.fileName)
            }
            val id = repo.startScore(s.uri, s.fileName, FileNames.clean(title), s.formatLabel, p)
            lastCompletedId = id
        }
    }

    private fun queryDisplayName(uri: Uri): String {
        return try {
            getApplication<Application>().contentResolver
                .query(uri, null, null, null, null)?.use { c ->
                    val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (c.moveToFirst() && idx >= 0) c.getString(idx) else null
                } ?: (uri.lastPathSegment ?: "score")
        } catch (e: Exception) {
            uri.lastPathSegment ?: "score"
        }
    }

    fun cancelConversion() = repo.cancel()

    fun deleteConversion(id: Long) {
        viewModelScope.launch {
            repo.delete(id)
            peaksCache.keys.filter { it.startsWith("out:$id") }.forEach { peaksCache.remove(it) }
        }
    }

    suspend fun entity(id: Long): ConversionEntity? = repo.get(id)

    fun peaksFor(key: String): FloatArray? = peaksCache[key]

    suspend fun loadOutputPeaks(path: String, id: Long) {
        val key = "out:$id"
        if (peaksCache.containsKey(key)) return
        val peaks = withContext(Dispatchers.IO) {
            Waveform.peaksFromWavFile(File(path), 160)
        }
        peaksCache[key] = peaks
    }

    private suspend fun loadSourcePeaks(uri: Uri) {
        val key = "src:$uri"
        if (peaksCache.containsKey(key)) return
        val peaks = withContext(Dispatchers.IO) {
            runCatching {
                val decoded = AudioDecoder.decode(getApplication(), uri, targetRate = 8000)
                Waveform.peaks(decoded.pcm, 160)
            }.getOrNull()
        }
        if (peaks != null) peaksCache[key] = peaks
    }

    fun sourcePeaks(uri: Uri): FloatArray? = peaksCache["src:$uri"]

    fun requestSourcePeaks(uri: Uri) {
        if (peaksCache.containsKey("src:$uri")) return
        // 只在试听页（转换已结束）需要看原曲波形时才解码
        val state = com.pixeltune.app.data.ConversionBus.state.value
        if (state is com.pixeltune.app.data.ConversionState.Running) return
        viewModelScope.launch { loadSourcePeaks(uri) }
    }

    fun resetSession() {
        ConversionBus.reset()
        lastCompletedId = null
    }
}
