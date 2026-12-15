package com.pixeltune.app.data

import android.content.Context
import android.net.Uri
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.pixeltune.app.BuildConfig
import com.pixeltune.audio.model.ChipStyle
import com.pixeltune.audio.model.QualityPreset
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "settings")

data class UserDefaults(
    val style: ChipStyle = ChipStyle.NES_CLASSIC,
    val quality: QualityPreset = QualityPreset.BALANCED,
    val melodyRetention: Float = 1.0f,
    val complexity: Float = 0.55f,
    val addDrums: Boolean = true,
    val snapToKey: Boolean = false
)

/** 可选的大模型识谱配置（OpenAI 兼容接口）。默认未启用。 */
data class AiConfig(
    val baseUrl: String = DEFAULT_BASE,
    val model: String = DEFAULT_MODEL,
    val apiKey: String = "",
    /** 本地 / 局域网服务（Ollama、LM Studio）可能不需要密钥。 */
    val noKey: Boolean = false,
    /**
     * 单次回答的最大输出 token 数；0 表示不限制（交给服务端默认上限，与直接聊天一致）。
     * 推理模型会把预算先花在思考上，限制过小会导致空回复，因此默认不限制。
     */
    val maxTokens: Int = DEFAULT_MAX_TOKENS,
    /**
     * 推理强度：minimal / low / high / max。空字符串表示不发送。
     * 视觉识谱默认 low：兼顾识别质量与耗时，不建议 high。
     */
    val reasoningEffort: String = DEFAULT_REASONING,
    /** 接口协议：auto / chat / responses。 */
    val protocol: String = "auto"
) {
    val enabled: Boolean get() = apiKey.isNotBlank() || noKey
    companion object {
        const val DEFAULT_MAX_TOKENS = 0
        const val DEFAULT_REASONING = "low"
        // 默认接口地址/模型：debug 构建由 android/local.properties 注入，release 为空。
        // 这样内网网关、自建模型路由不会进入公开仓库和发布包。
        val DEFAULT_BASE: String = BuildConfig.AI_DEFAULT_BASE
        val DEFAULT_MODEL: String = BuildConfig.AI_DEFAULT_MODEL

        // DeepSeek 官方 API（是否支持图片取决于所选模型，可用「拉取模型」查看）
        const val DEEPSEEK_BASE = "https://api.deepseek.com/v1/chat/completions"
        const val DEEPSEEK_MODEL = "deepseek-chat"

        // OpenAI 官方
        const val OPENAI_BASE = "https://api.openai.com/v1/chat/completions"
        const val OPENAI_MODEL = "gpt-4o"
    }
}


/**
 * 远程乐谱库（GitHub / Gitee 仓库）。
 *
 * 用户只需填仓库（每行一个，如 `Defiance99/midi-catalog` 或
 * `https://gitee.com/owner/repo`），客户端会自动扫描仓库里的 MIDI 文件；
 * 若仓库带 `catalog.json`，会读取标题/作曲家/许可证。
 */
data class ScoreLibraryConfig(
    val enabled: Boolean = true,
    val repos: String = DEFAULT_REPOS,
    val token: String = "",
    // 旧版 catalog.json + midi/ 配置，保留用于兼容旧数据，不再在 UI 中展示。
    val catalogUrl: String = "",
    val midiBaseUrl: String = ""
) {
    companion object {
        // 默认预设：4 个 MIT 仓库 + 4 个最早的仓库；许可证状态在 UI 中展示，由用户自行判断。
        val PRESET_REPOS = listOf(
            "music-x-lab/POP909-Dataset",
            "lexcast/orchestra",
            "willaccc/classicalMusic",
            "CharlieSL1/Jazz_With_Li",
            "Defiance99/midi-catalog",
            "tactilegalactic/public-domain-midi",
            "sudara/bach",
            "https://gitee.com/Rsslosc/simple-staff"
        )
        val PRESET_LICENSE: Map<String, String> = mapOf(
            "music-x-lab/POP909-Dataset" to "MIT",
            "lexcast/orchestra" to "MIT",
            "willaccc/classicalMusic" to "MIT",
            "CharlieSL1/Jazz_With_Li" to "MIT",
            "Defiance99/midi-catalog" to "未声明许可证",
            "tactilegalactic/public-domain-midi" to "PD / CC0",
            "sudara/bach" to "未声明许可证",
            "https://gitee.com/Rsslosc/simple-staff" to "GPL-3.0"
        )
        val DEFAULT_REPOS: String = PRESET_REPOS.joinToString("\n")
    }
}

class SettingsRepository(private val context: Context) {

    private object Keys {
        val style = stringPreferencesKey("style")
        val quality = stringPreferencesKey("quality")
        val melody = stringPreferencesKey("melody_retention")
        val complexity = stringPreferencesKey("complexity")
        val drums = stringPreferencesKey("add_drums")
        val snap = stringPreferencesKey("snap_to_key")
        val lastUri = stringPreferencesKey("last_uri")
        val lastTitle = stringPreferencesKey("last_title")
        val aiBase = stringPreferencesKey("ai_base")
        val aiModel = stringPreferencesKey("ai_model")
        val aiKey = stringPreferencesKey("ai_key")
        val aiNoKey = stringPreferencesKey("ai_no_key")
        val aiMaxTokens = stringPreferencesKey("ai_max_tokens")
        val aiReasoning = stringPreferencesKey("ai_reasoning")
        val aiProtocol = stringPreferencesKey("ai_protocol")
        val libEnabled = stringPreferencesKey("lib_enabled")
        val libRepos = stringPreferencesKey("lib_repos")
        val libCatalog = stringPreferencesKey("lib_catalog")
        val libMidi = stringPreferencesKey("lib_midi")
        val libToken = stringPreferencesKey("lib_token")
    }

    val defaults: Flow<UserDefaults> = context.dataStore.data.map { prefs ->
        UserDefaults(
            style = runCatching { ChipStyle.valueOf(prefs[Keys.style] ?: "") }
                .getOrDefault(ChipStyle.NES_CLASSIC),
            quality = runCatching { QualityPreset.valueOf(prefs[Keys.quality] ?: "") }
                .getOrDefault(QualityPreset.BALANCED),
            // 旧版本默认值 0.85 会让 MIDI 乐谱里力度偏低的短音被随机删掉，升级后统一迁移为 1.0
            melodyRetention = prefs[Keys.melody]?.toFloatOrNull()
                ?.let { if (it == 0.85f) 1.0f else it } ?: 1.0f,
            complexity = prefs[Keys.complexity]?.toFloatOrNull() ?: 0.55f,
            addDrums = prefs[Keys.drums]?.toBooleanStrictOrNull() ?: true,
            snapToKey = prefs[Keys.snap]?.toBooleanStrictOrNull() ?: false
        )
    }

    suspend fun save(d: UserDefaults) {
        context.dataStore.edit { prefs ->
            prefs[Keys.style] = d.style.name
            prefs[Keys.quality] = d.quality.name
            prefs[Keys.melody] = d.melodyRetention.toString()
            prefs[Keys.complexity] = d.complexity.toString()
            prefs[Keys.drums] = d.addDrums.toString()
            prefs[Keys.snap] = d.snapToKey.toString()
        }
    }

    val aiConfig: Flow<AiConfig> = context.dataStore.data.map { prefs ->
        AiConfig(
            baseUrl = prefs[Keys.aiBase] ?: AiConfig.DEFAULT_BASE,
            model = prefs[Keys.aiModel] ?: AiConfig.DEFAULT_MODEL,
            apiKey = prefs[Keys.aiKey] ?: "",
            noKey = prefs[Keys.aiNoKey]?.toBooleanStrictOrNull() ?: false,
            maxTokens = prefs[Keys.aiMaxTokens]?.toIntOrNull()
                ?.takeIf { it == 0 || it in 512..384000 }
                ?: AiConfig.DEFAULT_MAX_TOKENS,
            reasoningEffort = prefs[Keys.aiReasoning]?.ifBlank { AiConfig.DEFAULT_REASONING }
                ?: AiConfig.DEFAULT_REASONING,
            protocol = prefs[Keys.aiProtocol] ?: "auto"
        )
    }

    suspend fun saveAi(c: AiConfig) {
        context.dataStore.edit { prefs ->
            prefs[Keys.aiBase] = c.baseUrl.trim()
            prefs[Keys.aiModel] = c.model.trim()
            prefs[Keys.aiKey] = c.apiKey.trim()
            prefs[Keys.aiNoKey] = c.noKey.toString()
            prefs[Keys.aiMaxTokens] = c.maxTokens.toString()
            prefs[Keys.aiReasoning] = c.reasoningEffort
            prefs[Keys.aiProtocol] = c.protocol
        }
    }

    val scoreLibrary: Flow<ScoreLibraryConfig> = context.dataStore.data.map { prefs ->
        ScoreLibraryConfig(
            enabled = prefs[Keys.libEnabled]?.toBooleanStrictOrNull() ?: true,
            repos = prefs[Keys.libRepos] ?: ScoreLibraryConfig.DEFAULT_REPOS,
            token = prefs[Keys.libToken] ?: "",
            catalogUrl = prefs[Keys.libCatalog] ?: "",
            midiBaseUrl = prefs[Keys.libMidi] ?: ""
        )
    }

    suspend fun saveScoreLibrary(c: ScoreLibraryConfig) {
        context.dataStore.edit { prefs ->
            prefs[Keys.libEnabled] = c.enabled.toString()
            prefs[Keys.libRepos] = c.repos.trim()
            prefs[Keys.libCatalog] = c.catalogUrl.trim()
            prefs[Keys.libMidi] = c.midiBaseUrl.trim()
            prefs[Keys.libToken] = c.token.trim()
        }
    }

    suspend fun saveLastSource(uri: Uri, title: String) {
        context.dataStore.edit { prefs ->
            prefs[Keys.lastUri] = uri.toString()
            prefs[Keys.lastTitle] = title
        }
    }

    suspend fun lastSource(): Pair<String, String>? {
        val prefs = context.dataStore.data.first()
        val uri = prefs[Keys.lastUri] ?: return null
        return uri to (prefs[Keys.lastTitle] ?: "")
    }
}
