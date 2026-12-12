package com.pixeltune.app.data

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Public Domain MIDI 乐库（GitHub：tactilegalactic/public-domain-midi）。
 *
 * 1,014 份带逐文件许可证据的公有领域 / CC0 MIDI。目录 `catalog.json` 约 2MB，
 * 首次搜索时下载到内存缓存，之后在本地过滤，不再联网。
 *
 * 下载走 GitHub Contents API（`Accept: application/vnd.github.raw`），
 * 因为 `raw.githubusercontent.com` 在部分网络下会被重置。
 */
object PublicDomainMidiClient {

    private const val API = "https://api.github.com/repos/tactilegalactic/public-domain-midi/contents/"
    private const val CATALOG = API + "catalog.json"
    private const val UA = "PixelTune/1.3"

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

    /** 本地过滤目录；首次调用会下载目录（约 2MB）。网络失败抛 [NetworkException]。 */
    fun search(query: String, limit: Int = 30): List<ScoreHit> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        val entries = loadCatalog()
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
                midiUrl = API + "midi/" + encodePath(e.file) + "?ref=main",
                instrumentation = e.categories,
                source = "Public Domain MIDI"
            )
        }
    }

    /** 下载任意一条命中（GitHub API 或 Mutopia 直链）。 */
    fun downloadMidi(hit: ScoreHit): ByteArray {
        val conn = URL(hit.midiUrl).openConnection() as HttpURLConnection
        conn.connectTimeout = 20000
        conn.readTimeout = 60000
        conn.instanceFollowRedirects = true
        conn.setRequestProperty("User-Agent", UA)
        if (hit.source == "Public Domain MIDI" || hit.midiUrl.startsWith(API)) {
            conn.setRequestProperty("Accept", "application/vnd.github.raw")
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

    private fun loadCatalog(): List<Entry> {
        catalog?.let { return it }
        synchronized(this) {
            catalog?.let { return it }
            val text = getText(CATALOG)
            val arr = runCatching { JSONArray(text) }.getOrElse {
                throw NetworkException("乐库目录格式异常", it)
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
            if (out.isEmpty()) throw NetworkException("乐库目录为空")
            catalog = out
            return out
        }
    }

    private fun getText(url: String): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 20000
        conn.readTimeout = 60000
        conn.instanceFollowRedirects = true
        conn.setRequestProperty("User-Agent", UA)
        conn.setRequestProperty("Accept", "application/vnd.github.raw")
        return try {
            if (conn.responseCode !in 200..299) {
                throw NetworkException("乐库目录获取失败：HTTP ${conn.responseCode}")
            }
            conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } catch (e: NetworkException) {
            throw e
        } catch (e: Exception) {
            throw NetworkException("无法连接乐谱目录（GitHub）：${e.message ?: "网络异常"}", e)
        } finally {
            conn.disconnect()
        }
    }

    private fun encodePath(file: String): String =
        file.split('/').joinToString("/") { URLEncoder.encode(it, "UTF-8").replace("+", "%20") }

    /** 仅用于单元测试：注入固定目录，避免联网。 */
    internal fun setEntriesForTest(entries: List<Entry>) {
        catalog = entries
    }
}
