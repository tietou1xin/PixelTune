package com.pixeltune.app.data

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * 从 Gitee 搜索公开乐谱仓库（不限制许可证）。
 *
 * Gitee API 的仓库搜索未授权时返回空列表，这里使用 Gitee 搜索页自身使用的公开搜索接口
 * （so.gitee.com），与网页搜索一致；分页用 from/size。
 */
object GiteeRepoSearchClient {

    private const val UA = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120 Mobile Safari/537.36"
    private const val WIDGET = "wong1slagnlmzwvsu5ya"
    private const val ENDPOINT = "https://so.gitee.com/v1/search/widget/$WIDGET"

    data class Page(val items: List<GitHubRepoSearchClient.Candidate>, val hasMore: Boolean)

    class NetworkException(message: String, cause: Throwable? = null) : Exception(message, cause)

    fun search(
        query: String,
        page: Int = 1,
        perPage: Int = 20
    ): Page {
        val p = page.coerceAtLeast(1)
        val from = (p - 1) * perPage
        val url = "$ENDPOINT?q=" + URLEncoder.encode(query, "UTF-8") +
            "&from=$from&size=$perPage"
        val text = getText(url)
        val root = JSONObject(text)
        val hits = root.optJSONObject("hits")?.optJSONArray("hits") ?: return Page(emptyList(), false)
        val items = ArrayList<GitHubRepoSearchClient.Candidate>()
        for (i in 0 until hits.length()) {
            val fields = hits.optJSONObject(i)?.optJSONObject("fields") ?: continue
            val repoUrl = str(fields, "url")
            val spec = parseSpec(repoUrl) ?: continue
            items.add(
                GitHubRepoSearchClient.Candidate(
                    fullName = spec,
                    description = str(fields, "description"),
                    stars = intArrayFirst(fields, "count.star"),
                    license = str(fields, "license").ifBlank { "未声明" },
                    source = "Gitee"
                )
            )
        }
        return Page(items, hits.length() >= perPage)
    }

    internal fun parseHits(text: String): List<GitHubRepoSearchClient.Candidate> =
        searchPageFromJson(text, 20).items

    internal fun searchPageFromJson(text: String, perPage: Int): Page {
        val root = JSONObject(text)
        val hits = root.optJSONObject("hits")?.optJSONArray("hits") ?: return Page(emptyList(), false)
        val items = ArrayList<GitHubRepoSearchClient.Candidate>()
        for (i in 0 until hits.length()) {
            val fields = hits.optJSONObject(i)?.optJSONObject("fields") ?: continue
            val repoUrl = str(fields, "url")
            val spec = parseSpec(repoUrl) ?: continue
            items.add(
                GitHubRepoSearchClient.Candidate(
                    fullName = spec,
                    description = str(fields, "description"),
                    stars = intArrayFirst(fields, "count.star"),
                    license = str(fields, "license").ifBlank { "未声明" },
                    source = "Gitee"
                )
            )
        }
        return Page(items, hits.length() >= perPage)
    }

    /** https://gitee.com/owner/repo -> owner/repo */
    internal fun parseSpec(url: String): String? {
        val s = url.trim().removePrefix("https://").removePrefix("http://")
            .removePrefix("gitee.com/").substringBefore('?').trim('/')
        val parts = s.split('/').filter { it.isNotBlank() }
        return if (parts.size >= 2) "${parts[0]}/${parts[1]}" else null
    }

    private fun str(fields: JSONObject, key: String): String {
        val v = fields.opt(key) ?: return ""
        return when (v) {
            is JSONArray -> v.optString(0)
            else -> v.toString()
        }.trim()
    }

    private fun intArrayFirst(fields: JSONObject, key: String): Int {
        val v = fields.opt(key) ?: return 0
        return when (v) {
            is JSONArray -> v.optString(0).toIntOrNull() ?: 0
            else -> v.toString().toIntOrNull() ?: 0
        }
    }

    private fun getText(url: String): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 12000
        conn.readTimeout = 20000
        conn.instanceFollowRedirects = true
        conn.setRequestProperty("User-Agent", UA)
        conn.setRequestProperty("Accept", "application/json")
        conn.setRequestProperty("Referer", "https://so.gitee.com/")
        conn.setRequestProperty("Origin", "https://so.gitee.com")
        try {
            val code = conn.responseCode
            if (code !in 200..299) throw NetworkException(
                when (code) {
                    403, 405, 429 -> "Gitee 搜索暂不可用或访问受限（HTTP $code），请稍后再试"
                    in 500..599 -> "Gitee 暂时不可用（HTTP $code），请稍后重试"
                    else -> "Gitee 搜索失败（HTTP $code）"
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
                else "无法连接 Gitee，请检查网络后重试",
                e
            )
        } finally {
            conn.disconnect()
        }
    }
}
