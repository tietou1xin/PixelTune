package com.pixeltune.app.data

/**
 * 乐谱搜索聚合器。
 *
 * 当前来源：
 * 1. Mutopia Project（公有领域古典/民谣，网页检索）；
 * 2. Public Domain MIDI（GitHub 上 1,014 份 CC0/公有领域 MIDI，本地目录检索）。
 *
 * 两个来源互不依赖：任一失败仍返回另一个的结果，并把失败原因作为 warning 返回。
 */
object ScoreSearchClient {

    data class Result(
        val hits: List<ScoreHit>,
        val usedQuery: String?,
        val translated: Boolean,
        val warnings: List<String> = emptyList()
    )

    fun searchSmart(query: String): Result {
        val q = query.trim()
        if (q.isEmpty()) return Result(emptyList(), null, false)
        val candidates = MutopiaClient.expandQuery(q).ifEmpty { listOf(q) }
        val warnings = ArrayList<String>()
        val merged = LinkedHashMap<String, ScoreHit>()

        // 1) Mutopia 优先：当前网络下唯一稳定可达的来源
        var usedQuery: String? = null
        var translated = false
        try {
            val out = MutopiaClient.searchSmart(q)
            usedQuery = out.usedQuery
            translated = out.translated
            out.hits.forEach { hit -> merged.putIfAbsent(key(hit), hit) }
        } catch (e: Exception) {
            warnings.add("Mutopia：${e.message ?: "不可用"}")
        }

        // 2) 没有结果时尝试 Public Domain MIDI（目录首次下载约 2MB，需能访问 GitHub）
        var pdmQuery: String? = null
        if (merged.isEmpty()) {
            for (c in candidates) {
                try {
                    val hits = PublicDomainMidiClient.search(c)
                    if (hits.isNotEmpty()) {
                        hits.forEach { hit -> merged.putIfAbsent(key(hit), hit) }
                        pdmQuery = c
                        break
                    }
                } catch (e: Exception) {
                    warnings.add("Public Domain MIDI：${e.message ?: "不可用"}")
                    break
                }
            }
        }

        val hits = merged.values.take(40)
        if (hits.isEmpty() && warnings.isEmpty()) {
            warnings.add("没有找到相关乐谱，换个关键词试试")
        }
        return Result(
            hits = hits,
            usedQuery = usedQuery ?: pdmQuery?.takeIf { it != q },
            translated = translated,
            warnings = warnings
        )
    }

    fun downloadMidi(hit: ScoreHit): ByteArray =
        if (hit.source == "Public Domain MIDI") PublicDomainMidiClient.downloadMidi(hit)
        else MutopiaClient.downloadMidi(hit.midiUrl)

    private fun key(hit: ScoreHit): String =
        (hit.title + "|" + hit.composer).lowercase().replace(Regex("\\s+"), " ").trim()
}
