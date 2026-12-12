package com.pixeltune.app.data

import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** 一条搜索到的乐谱。 */
data class ScoreHit(
    val title: String,
    val composer: String,
    val midiUrl: String,
    val instrumentation: String = ""
)

/**
 * Mutopia Project 乐谱搜索客户端。
 *
 * Mutopia 是公有领域 / 自由许可乐谱库（http://www.mutopiaproject.org），提供真实的
 * 标准 MIDI 文件，可直接被本应用的 MIDI 解析器处理。
 *
 * 只搜索**公有领域**作品：避免任何版权风险。流行歌曲不在其中。
 */
object MutopiaClient {

    private const val BASE = "https://www.mutopiaproject.org/cgibin/make-table.cgi?searchingfor="
    private val TABLE = Regex(
        "<table class=\"table-bordered result-table\">(.*?)</table>",
        setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
    )
    private val TD = Regex("<td[^>]*>(.*?)</td>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val TAG = Regex("<[^>]+>")
    private val MID = Regex("href=\"([^\"]+\\.mid)\"", setOf(RegexOption.IGNORE_CASE))

    class NetworkException(message: String, cause: Throwable? = null) : Exception(message, cause)

    fun search(query: String): List<ScoreHit> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        val url = BASE + URLEncoder.encode(q, "UTF-8")
        val html = getText(url)
        return parse(html).take(30)
    }

    /**
     * 智能搜索：中文查询先映射为英文（Mutopia 为英文曲库）。
     * 依候选顺序尝试，命中即返回；结果去重。
     */
    fun searchSmart(query: String): SearchOutcome {
        val candidates = expandQuery(query)
        var lastError: Exception? = null
        for (c in candidates) {
            try {
                val hits = search(c)
                if (hits.isNotEmpty()) {
                    val translated = c != query.trim()
                    return SearchOutcome(hits, c, translated)
                }
            } catch (e: Exception) {
                lastError = e
            }
        }
        if (lastError != null) throw lastError
        return SearchOutcome(emptyList(), null, false)
    }

    data class SearchOutcome(
        val hits: List<ScoreHit>,
        val usedQuery: String?,
        val translated: Boolean
    )

    /** 中文 / 俗称 → Mutopia 可检索的英文关键词。 */
    private val ALIASES: List<Pair<String, String>> = listOf(
        "贝多芬" to "Beethoven", "莫扎特" to "Mozart", "巴赫" to "Bach",
        "肖邦" to "Chopin", "勃拉姆斯" to "Brahms", "舒伯特" to "Schubert",
        "海顿" to "Haydn", "李斯特" to "Liszt", "德彪西" to "Debussy",
        "柴可夫斯基" to "Tchaikovsky", "门德尔松" to "Mendelssohn",
        "舒曼" to "Schumann", "亨德尔" to "Handel", "维瓦尔第" to "Vivaldi",
        "帕赫贝尔" to "Pachelbel", "格林卡" to "Glinka", "萨蒂" to "Satie",
        "卡农" to "Canon", "致爱丽丝" to "Elise", "爱丽丝" to "Elise",
        "月光" to "Moonlight", "小夜曲" to "Serenade", "夜曲" to "Nocturne",
        "圆舞曲" to "Waltz", "华尔兹" to "Waltz", "练习曲" to "Etude",
        "奏鸣曲" to "Sonata", "小奏鸣曲" to "Sonatina", "前奏曲" to "Prelude",
        "赋格" to "Fugue", "小步舞曲" to "Minuet", "摇篮曲" to "Lullaby",
        "欢乐颂" to "Ode to Joy", "小星星" to "Twinkle", "土耳其进行曲" to "Turkish March",
        "圣母颂" to "Ave Maria", "婚礼进行曲" to "Wedding March",
        "天鹅湖" to "Swan Lake", "四季" to "Seasons", "无词歌" to "Songs without Words"
    )

    fun expandQuery(query: String): List<String> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        val out = LinkedHashSet<String>()
        val hasChinese = q.any { it.code in 0x4E00..0x9FA5 }
        if (hasChinese) {
            val parts = ALIASES.filter { q.contains(it.first) }.map { it.second }
            // 去掉中文片段后的残余英文
            var rest = q
            ALIASES.forEach { rest = rest.replace(it.first, " ") }
            val restEn = rest.replace(Regex("[^A-Za-z0-9 ]"), " ").trim()
            if (parts.isNotEmpty()) {
                out.add((parts + listOfNotNull(restEn.takeIf { it.isNotBlank() })).joinToString(" "))
                parts.forEach { out.add(it) }
            }
            if (restEn.isNotBlank()) out.add(restEn)
        }
        out.add(q) // 原始查询兜底
        return out.toList()
    }

    fun downloadMidi(midiUrl: String): ByteArray {
        val conn = URL(midiUrl).openConnection() as HttpURLConnection
        conn.connectTimeout = 15000
        conn.readTimeout = 25000
        conn.instanceFollowRedirects = true
        conn.setRequestProperty("User-Agent", "PixelTune/1.1")
        return try {
            if (conn.responseCode !in 200..299) {
                throw NetworkException("下载失败：HTTP ${conn.responseCode}")
            }
            conn.inputStream.use { it.readBytes() }
        } finally {
            conn.disconnect()
        }
    }

    fun downloadTo(midiUrl: String, dest: File): File {
        dest.parentFile?.mkdirs()
        dest.writeBytes(downloadMidi(midiUrl))
        return dest
    }

    private fun getText(url: String): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 12000
        conn.readTimeout = 20000
        conn.setRequestProperty("User-Agent", "PixelTune/1.1")
        return try {
            if (conn.responseCode !in 200..299) {
                throw NetworkException("网络错误：HTTP ${conn.responseCode}")
            }
            conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } catch (e: NetworkException) {
            throw e
        } catch (e: Exception) {
            throw NetworkException("无法连接乐谱库，请检查网络", e)
        } finally {
            conn.disconnect()
        }
    }

    private fun parse(html: String): List<ScoreHit> {
        val out = ArrayList<ScoreHit>()
        for (m in TABLE.findAll(html)) {
            val block = m.groupValues[1]
            val cells = TD.findAll(block).map { clean(it.groupValues[1]) }.toList()
            if (cells.size < 3) continue
            val title = cells.getOrNull(0)?.takeIf { it.isNotBlank() && !it.startsWith("Download") } ?: continue
            var composer = cells.getOrNull(1) ?: ""
            composer = composer.removePrefix("by ").substringBefore("(").trim()
            val mid = MID.find(block)?.groupValues?.get(1) ?: continue
            val instrumentation = cells.getOrNull(4)?.takeIf { it.startsWith("for ") }?.removePrefix("for ") ?: ""
            val fullUrl = if (mid.startsWith("http")) mid else "https://www.mutopiaproject.org/$mid"
            out.add(ScoreHit(title, composer, fullUrl, instrumentation))
        }
        return out
    }

    private fun clean(s: String): String =
        TAG.replace(s, " ").replace("&nbsp;", " ").replace("&amp;", "&")
            .replace(Regex("\\s+"), " ").trim()
}
