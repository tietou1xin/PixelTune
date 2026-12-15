package com.pixeltune.app.data

import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * 从 GitHub 搜索公开乐谱仓库（不限制许可证，由用户自行判断）。
 * 支持主题词与分页；仓库里是否真的有 .mid 在“添加”时校验。
 */
object GitHubRepoSearchClient {

    private const val UA = "PixelTune/1.7"

    data class Candidate(
        val fullName: String,
        val description: String,
        val stars: Int,
        val license: String,
        val sizeKb: Int = 0,
        val defaultBranch: String = "main",
        val source: String = "GitHub"
    )

    data class Page(val items: List<Candidate>, val hasMore: Boolean)

    class NetworkException(message: String, cause: Throwable? = null) : Exception(message, cause)

    fun search(
        token: String = "",
        query: String = "midi",
        page: Int = 1,
        perPage: Int = 20
    ): Page {
        val q = "$query in:name,description".trim()
        val url = "https://api.github.com/search/repositories?q=" +
            URLEncoder.encode(q, "UTF-8") +
            "&sort=stars&order=desc&per_page=$perPage&page=${page.coerceAtLeast(1)}"
        val text = getText(url, token)
        val arr = JSONObject(text).optJSONArray("items") ?: return Page(emptyList(), false)
        val parsed = parseItems(text)
        val items = parsed.filter { !isAwesomeList(it) && !looksLikeLibrary(it) }
        return Page(items, arr.length() >= perPage)
    }

    internal fun parseItems(text: String): List<Candidate> {
        val arr = JSONObject(text).optJSONArray("items") ?: return emptyList()
        val out = ArrayList<Candidate>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.optBoolean("archived", false)) continue
            val lic = o.optJSONObject("license")?.optString("spdx_id").orEmpty()
                .takeIf { it.isNotBlank() } ?: "未声明"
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
                    defaultBranch = o.optString("default_branch").ifBlank { "main" },
                    source = "GitHub"
                )
            )
        }
        return out
    }

    private fun isAwesomeList(c: Candidate): Boolean {
        val t = (c.fullName + " " + c.description).lowercase()
        return "awesome" in t || "public-apis" in t || "list of " in t
    }

    /** 过滤掉 MIDI 解析器/播放器这类工具仓库，留下更像乐谱/数据集的仓库。 */
    internal fun looksLikeLibrary(c: Candidate): Boolean {
        val t = (c.fullName + " " + c.description).lowercase()
        val hardTool = listOf(
            "downloader", "parser", "writer", "player", "editor", "visualizer", "library",
            "sdk", "framework", "binding", "wrapper", "extension", "plugin", "converter",
            "server", "mcp", "skill", "sequencer", "synthesizer", "synth", "transcri",
            "generat", "controller", "tokenizer", "toolkit", "midi.js", "web audio",
            "command line", "tool", "cli", "program", "online", "web app"
        )
        if (hardTool.any { it in t }) return true
        val softTool = listOf("api", "to-midi", "to midi", "midi-to", "midi to")
        val dataWords = listOf(
            "dataset", "song", "collection", "files", "corpus", "sheet", "score",
            "midi file", "pieces", "musicxml", "chords"
        )
        return softTool.any { it in t } && !dataWords.any { it in t }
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
