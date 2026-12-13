package com.pixeltune.app

import android.app.Application
import android.net.Uri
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
import com.pixeltune.app.util.Waveform
import com.pixeltune.audio.model.ChipStyle
import com.pixeltune.audio.model.EngineParams
import com.pixeltune.audio.model.QualityPreset
import kotlinx.coroutines.Dispatchers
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
    val parseError: String? = null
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

    fun pickScore(uri: Uri, displayName: String? = null) {
        lastCompletedId = null
        track = null
        score = null
        viewModelScope.launch {
            val info = withContext(Dispatchers.IO) {
                runCatching {
                    val app = getApplication<Application>()
                    val name = queryDisplayName(uri)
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
                    ScoreTrackInfo(uri, name, label, parsed.bpm, notes, parsed.tracks.size, dur)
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
        }
    }

    // ---------------- 大模型识谱（可选） ----------------

    var aiConfig by mutableStateOf(com.pixeltune.app.data.AiConfig())
        private set
    var aiBusy by mutableStateOf(false)
        private set

    fun saveAiConfig(c: com.pixeltune.app.data.AiConfig) {
        aiConfig = c
        viewModelScope.launch { settings.saveAi(c) }
    }

    var libraryConfig by mutableStateOf(com.pixeltune.app.data.ScoreLibraryConfig())
        private set

    fun saveLibraryConfig(c: com.pixeltune.app.data.ScoreLibraryConfig) {
        libraryConfig = c
        viewModelScope.launch { settings.saveScoreLibrary(c) }
    }

    /** 用视觉大模型识别图片简谱；结果交回调写入校对编辑器。 */
    fun recognizeWithAi(uri: Uri, onResult: (String?, String?) -> Unit) {
        if (aiBusy) return
        aiBusy = true
        viewModelScope.launch {
            val cfg = aiConfig
            val r = withContext(Dispatchers.IO) {
                runCatching {
                    val app = getApplication<Application>()
                    val bytes = app.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: error("无法读取图片")
                    val mime = com.pixeltune.app.data.AiScoreClient.mimeOf(bytes)
                    com.pixeltune.app.data.AiScoreClient.recognize(bytes, mime, cfg)
                }
            }
            aiBusy = false
            r.onSuccess { onResult(it, null) }
                .onFailure { onResult(null, it.message ?: "AI 识谱失败") }
        }
    }

    /** 让大模型只做格式整理（不改音高、不增删音符），用于识谱/粘贴后的简谱文本。 */
    fun refineWithAi(text: String, onResult: (String?, String?) -> Unit) {
        if (aiBusy) return
        if (text.isBlank()) {
            onResult(null, "请先输入或识别简谱")
            return
        }
        aiBusy = true
        viewModelScope.launch {
            val cfg = aiConfig
            val r = withContext(Dispatchers.IO) {
                runCatching { com.pixeltune.app.data.AiScoreClient.refine(text, cfg) }
            }
            aiBusy = false
            r.onSuccess { onResult(it, null) }
                .onFailure { onResult(null, it.message ?: "AI 整理失败") }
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
                runCatching { com.pixeltune.app.data.ScoreSearchClient.searchSmart(query, libraryConfig) }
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
                pickScore(uri, displayName = "${hit.title}.mid")
                onDone(null)
            }.onFailure {
                onDone(it.message ?: "乐谱下载失败，请重试")
            }
        }
    }

    /** 把编辑后的简谱文本写入文件并进入乐谱导入页。 */
    fun importJianpuText(text: String, onDone: (Boolean) -> Unit) {
        viewModelScope.launch {
            val uri = withContext(Dispatchers.IO) {
                runCatching {
                    val app = getApplication<Application>()
                    val dir = File(app.filesDir, "inbox").apply { mkdirs() }
                    val dest = File(dir, "photo_score.jianpu")
                    dest.writeText(text)
                    androidx.core.content.FileProvider.getUriForFile(
                        app, "${app.packageName}.fileprovider", dest
                    )
                }.getOrNull()
            }
            if (uri != null) {
                pickScore(uri, displayName = "图片简谱.jianpu")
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
            val title = s.fileName.substringBeforeLast('.')
            val id = repo.startScore(s.uri, s.fileName, title, s.formatLabel, p)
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
