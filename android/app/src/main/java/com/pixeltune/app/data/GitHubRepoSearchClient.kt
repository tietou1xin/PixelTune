package com.pixeltune.app.data

import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * 一键从 GitHub 搜索可用的乐谱仓库。
 *
 * 只返回 MIT 许可证、未归档、体积合理的仓库；候选仓库里的 .mid 实际数量由添加时校验。
 */
object GitHubRepoSearchClient {

    private const val UA = "PixelTune/1.6"

    data class Candidate(
        val fullName: String,
        val description: String,
        val stars: Int,
        val license: String,
        val sizeKb: Int,
        val defaultBranch: String
    )

    class NetworkException(message: String, cause: Throwable? = null) : Exception(message, cause)

    fun search(token: String = "", limit: Int = 24): List<Candidate> {
        val queries = listOf(
            "midi in:name,description license:mit stars:>1",
            "midi in:name,description,readme license:mit stars:>20",
            "musicxml in:name,description license:mit"
        )
        val found = LinkedHashMap<String, Candidate>()
        var errors = 0
        var lastError: String? = null
        for (q in queries) {
            val url = "https://api.github.com/search/repositories?q=" +
                URLEncoder.encode(q, "UTF-8") + "&sort=stars&order=desc&per_page=30"
            try {
                val text = getText(url, token)
                for (c in parseItems(text)) found.putIfAbsent(c.fullName.lowercase(), c)
            } catch (e: Exception) {
                errors++
                lastError = e.message ?: "搜索失败"
                if (lastError.contains("限流") || lastError.contains("频繁") || lastError.contains("受限")) break
            }
        }
        if (found.isEmpty() && errors > 0) throw NetworkException(lastError ?: "搜索失败")
        return found.values
            .filter { isRelevant(it) }
            .sortedWith(compareByDescending<Candidate> { it.stars }.thenBy { it.sizeKb })
            .take(limit)
    }

    internal fun parseItems(text: String): List<Candidate> {
        val arr = JSONObject(text).optJSONArray("items") ?: return emptyList()
        val out = ArrayList<Candidate>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.optBoolean("archived", false)) continue
            val lic = o.optJSONObject("license")?.optString("spdx_id").orEmpty()
            if (!lic.equals("MIT", ignoreCase = true)) continue
            val size = o.optInt("size")
            if (size > 400_000) continue // >400MB 的仓库扫文件列表会太慢
            val full = o.optString("full_name").trim()
            if (full.isBlank()) continue
            out.add(
                Candidate(
                    fullName = full,
                    description = o.optString("description").trim(),
                    stars = o.optInt("stargazers_count"),
                    license = lic,
                    sizeKb = size,
                    defaultBranch = o.optString("default_branch").ifBlank { "main" }
                )
            )
        }
        return out
    }

    /** 过滤掉 MIDI 解析器/播放器这类工具仓库和 awesome 列表，留下更像乐谱/数据集的仓库。 */
    internal fun isRelevant(c: Candidate): Boolean {
        val t = (c.fullName + " " + c.description).lowercase()
        if ("awesome" in t || "public-apis" in t || "list of " in t) return false
        val hasMusic = "midi" in t || "musicxml" in t || "piano" in t || "sheet music" in t || "乐谱" in t
        if (!hasMusic) return false
        return !looksLikeLibrary(c)
    }

    internal fun looksLikeLibrary(c: Candidate): Boolean {
        val t = (c.fullName + " " + c.description).lowercase()
        val libWords = listOf(
            "library", "parser", "writer", "player", "editor", "visualizer", "tokenizer",
            "toolkit", "converter", "downloader", "extension", "plugin", "framework",
            "sdk", "synthesizer", "synth", "sequencer", "midi.js", "web audio", "api",
            "transcri", "download", "controller", "server", "mcp", "skill", "binding",
            "wrapper", "generator", "animator", "component", "recognition", "to-midi",
            "to midi", "midi-to", "midi to"
        )
        val dataWords = listOf(
            "dataset", "song", "collection", "files", "corpus", "sheet", "score",
            "midi file", "pieces", "musicxml", "chords", "dataset"
        )
        val lib = libWords.any { it in t }
        val data = dataWords.any { it in t }
        return lib && !data
    }

    private fun getText(url: String, token: String): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 12000
        conn.readTimeout = 25000
        conn.instanceFollowRedirects = true
        conn.setRequestProperty("User-Agent", UA)
        conn.setRequestProperty("Accept", "application/vnd.github+json")
        if (token.isNotBlank()) conn.setRequestProperty("Authorization", "Bearer " + token.trim())
        try {
            val code = conn.responseCode
            if (code !in 200..299) throw NetworkException(
                when (code) {
                    401, 404 -> "GitHub 搜索接口不可用（HTTP $code）"
                    403, 429 -> "GitHub 搜索太频繁，请稍后重试或填写访问令牌"
                    in 500..599 -> "GitHub 暂时不可用（HTTP $code），请稍后重试"
                    else -> "搜索失败（HTTP $code）"
                }
            )
            return conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } catch (e: NetworkException) {
            throw e
        } catch (e: java.net.SocketTimeoutException) {
            throw NetworkException("网络超时，请检查网络后重试", e)
        } catch (e: IOException) {
            val m = (e.message ?: "").lowercase()
            throw NetworkException(
                if ("timed out" in m || "timeout" in m) "网络超时，请检查网络后重试"
                else "无法连接 GitHub，请检查网络后重试",
                e
            )
        } finally {
            conn.disconnect()
        }
    }
}
