package com.pixeltune.app.data

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * 可配置的远程乐谱库（默认面向 Gitee 镜像）。
 *
 * 约定仓库结构：
 * ```
 * catalog.json          # 条目：title/composer/categories/description/file
 * midi/<file>.mid
 * ```
 *
 * 设置里填两个地址即可：
 * - `catalogUrl`：catalog.json 的 raw 地址；
 * - `midiBaseUrl`：midi/ 目录的 raw 地址前缀。
 *
 * 适用于 Gitee、自建 Gitea 或任意静态 HTTPS 仓库；只应放公有领域 / CC0 曲谱。
 * 目录首次下载后缓存在内存，之后按关键词本地过滤。
 */
object RemoteScoreLibraryClient {

    private const val UA = "PixelTune/1.3"

    @Volatile
    private var catalogKey: String? = null

    @Volatile
    private var catalog: List<Entry>? = null

    internal data class Entry(
        val title: String,
        val composer: String,
        val categories: String,
        val description: String,
        val file: String,
        val license: String
    )

    class NetworkException(message: String, cause: Throwable? = null) : Exception(message, cause)

    /** 本地过滤目录；首次调用会下载目录。网络失败抛 [NetworkException]。 */
    fun search(query: String, cfg: ScoreLibraryConfig, limit: Int = 30): List<ScoreHit> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        if (!cfg.enabled || cfg.catalogUrl.isBlank() || cfg.midiBaseUrl.isBlank()) return emptyList()
        val entries = loadCatalog(cfg)
        val terms = q.lowercase().split(Regex("[\\s,;/]+")).filter { it.isNotBlank() }
        if (terms.isEmpty()) return emptyList()
        val ranked = entries.mapNotNull { e ->
            val title = e.title.lowercase()
            val composer = e.composer.lowercase()
            val meta = (e.categories + " " + e.description).lowercase()
            var score = 0
            for (t in terms) {
                score += when {
                    title.contains(t) -> 100
                    composer.contains(t) -> 70
                    meta.contains(t) -> 30
                    else -> return@mapNotNull null
                }
            }
            score to e
        }.sortedByDescending { it.first }
        return ranked.take(limit).map { (_, e) ->
            ScoreHit(
                title = e.title,
                composer = e.composer,
                midiUrl = joinUrl(cfg.midiBaseUrl, e.file, cfg.token),
                instrumentation = e.categories,
                source = "Gitee 乐谱库"
            )
        }
    }

    /** 下载远程乐谱库中的一条命中。 */
    fun downloadMidi(hit: ScoreHit, cfg: ScoreLibraryConfig): ByteArray {
        val conn = URL(hit.midiUrl).openConnection() as HttpURLConnection
        conn.connectTimeout = 20000
        conn.readTimeout = 60000
        conn.instanceFollowRedirects = true
        conn.setRequestProperty("User-Agent", UA)
        if (cfg.token.isNotBlank()) {
            conn.setRequestProperty("Authorization", "token " + cfg.token.trim())
        }
        return try {
            if (conn.responseCode !in 200..299) {
                throw NetworkException("下载失败：HTTP ${conn.responseCode}")
            }
            conn.inputStream.use { it.readBytes() }
        } catch (e: NetworkException) {
            throw e
        } catch (e: IOException) {
            throw NetworkException("MIDI 下载失败：${e.message ?: "网络异常"}", e)
        } finally {
            conn.disconnect()
        }
    }

    private fun loadCatalog(cfg: ScoreLibraryConfig): List<Entry> {
        val key = cfg.catalogUrl
        catalog?.takeIf { catalogKey == key }?.let { return it }
        synchronized(this) {
            catalog?.takeIf { catalogKey == key }?.let { return it }
            val text = getText(withToken(cfg.catalogUrl, cfg.token), cfg.token)
            val arr = runCatching { JSONArray(text) }.getOrElse {
                throw NetworkException("乐谱库目录格式异常", it)
            }
            val out = ArrayList<Entry>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val file = o.optString("file")
                if (file.isBlank()) continue
                val prov = o.optJSONObject("provenance") ?: JSONObject()
                out.add(
                    Entry(
                        title = o.optString("title"),
                        composer = o.optString("composer"),
                        categories = runCatching {
                            o.optJSONArray("categories")?.let { a ->
                                (0 until a.length()).joinToString(", ") { a.optString(it) }
                            } ?: ""
                        }.getOrDefault(""),
                        description = o.optString("description"),
                        file = file,
                        license = prov.optString("license")
                    )
                )
            }
            if (out.isEmpty()) throw NetworkException("乐谱库目录为空")
            catalog = out
            catalogKey = key
            return out
        }
    }

    private fun getText(url: String, token: String): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 20000
        conn.readTimeout = 60000
        conn.instanceFollowRedirects = true
        conn.setRequestProperty("User-Agent", UA)
        if (token.isNotBlank()) {
            conn.setRequestProperty("Authorization", "token " + token.trim())
        }
        return try {
            if (conn.responseCode !in 200..299) {
                throw NetworkException("乐谱库目录获取失败：HTTP ${conn.responseCode}")
            }
            conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } catch (e: NetworkException) {
            throw e
        } catch (e: Exception) {
            throw NetworkException("无法连接乐谱库：${e.message ?: "网络异常"}", e)
        } finally {
            conn.disconnect()
        }
    }

    private fun joinUrl(base: String, file: String, token: String): String {
        val cleanBase = base.trim().trimEnd('/')
        val url = cleanBase + "/" + encodePath(file.trimStart('/'))
        return withToken(url, token)
    }

    /** Gitee 私有库常用 access_token 查询参数；公开库不需要。 */
    private fun withToken(url: String, token: String): String {
        val t = token.trim()
        if (t.isBlank() || url.contains("access_token=")) return url
        return url + (if (url.contains('?')) "&" else "?") + "access_token=" +
            URLEncoder.encode(t, "UTF-8")
    }

    private fun encodePath(file: String): String =
        file.split('/').joinToString("/") { URLEncoder.encode(it, "UTF-8").replace("+", "%20") }

    /** 仅用于单元测试：注入固定目录，避免联网。 */
    internal fun setEntriesForTest(catalogUrl: String, entries: List<Entry>) {
        catalog = entries
        catalogKey = catalogUrl
    }

    internal fun clearCacheForTest() {
        catalog = null
        catalogKey = null
    }
}
