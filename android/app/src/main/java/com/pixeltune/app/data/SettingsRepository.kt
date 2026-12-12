package com.pixeltune.app.data

import android.content.Context
import android.net.Uri
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.pixeltune.audio.model.ChipStyle
import com.pixeltune.audio.model.QualityPreset
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "settings")

data class UserDefaults(
    val style: ChipStyle = ChipStyle.NES_CLASSIC,
    val quality: QualityPreset = QualityPreset.BALANCED,
    val melodyRetention: Float = 0.85f,
    val complexity: Float = 0.55f,
    val addDrums: Boolean = true,
    val snapToKey: Boolean = false
)

/** 可选的大模型识谱配置（OpenAI 兼容接口）。默认未启用。 */
data class AiConfig(
    val baseUrl: String = DEFAULT_BASE,
    val model: String = DEFAULT_MODEL,
    val apiKey: String = ""
) {
    val enabled: Boolean get() = apiKey.isNotBlank()
    companion object {
        // Magpie（局域网 OpenAI 兼容网关）
        const val DEFAULT_BASE = "http://192.168.50.123:3425/v1/chat/completions"
        const val DEFAULT_MODEL = "group/auto-deepseek-v4-1-flash"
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
    }

    val defaults: Flow<UserDefaults> = context.dataStore.data.map { prefs ->
        UserDefaults(
            style = runCatching { ChipStyle.valueOf(prefs[Keys.style] ?: "") }
                .getOrDefault(ChipStyle.NES_CLASSIC),
            quality = runCatching { QualityPreset.valueOf(prefs[Keys.quality] ?: "") }
                .getOrDefault(QualityPreset.BALANCED),
            melodyRetention = prefs[Keys.melody]?.toFloatOrNull() ?: 0.85f,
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
            apiKey = prefs[Keys.aiKey] ?: ""
        )
    }

    suspend fun saveAi(c: AiConfig) {
        context.dataStore.edit { prefs ->
            prefs[Keys.aiBase] = c.baseUrl.trim()
            prefs[Keys.aiModel] = c.model.trim()
            prefs[Keys.aiKey] = c.apiKey.trim()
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
