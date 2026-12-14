package com.pixeltune.app.data

/**
 * 乐谱搜索聚合器。
 *
 * 来源：
 * 1. Mutopia Project（公有领域古典/民谣，网页检索，默认）；
 * 2. 自建 Gitee / Git 乐谱库（可配置 catalog.json + midi/，仅 PD/CC0，兜底）。
 *
 * 两个来源互不依赖：任一失败仍返回另一个的结果，失败原因作为 warning 返回。
 */
object ScoreSearchClient {

    data class Result(
        val hits: List<ScoreHit>,
        val usedQuery: String?,
        val translated: Boolean,
        val warnings: List<String> = emptyList()
    )

    fun searchSmart(
        query: String,
        library: ScoreLibraryConfig,
        cacheDir: java.io.File? = null
    ): Result {
        val q = query.trim()
        if (q.isEmpty()) return Result(emptyList(), null, false)
        val candidates = MutopiaClient.expandQuery(q).ifEmpty { listOf(q) }
        val warnings = ArrayList<String>()

        // 1) 用户配置了 GitHub / Gitee 仓库时优先用它（本地目录过滤，快）
        if (library.enabled) {
            if (library.repos.isNotBlank()) {
                for (c in candidates) {
                    val out = RepoScoreLibraryClient.search(c, library, cacheDir = cacheDir)
                    if (out.hits.isNotEmpty()) {
                        return Result(
                            hits = out.hits.take(200),
                            usedQuery = c.takeIf { it != q },
                            translated = false,
                            warnings = warnings + out.warnings
                        )
                    }
                    warnings.addAll(out.warnings)
                }
            } else if (library.catalogUrl.isNotBlank() && library.midiBaseUrl.isNotBlank()) {
                for (c in candidates) {
                    try {
                        val hits = RemoteScoreLibraryClient.search(c, library)
                        if (hits.isNotEmpty()) {
                            return Result(
                                hits = hits.take(40),
                                usedQuery = c.takeIf { it != q },
                                translated = false,
                                warnings = warnings
                            )
                        }
                    } catch (e: Exception) {
                        warnings.add("乐谱库：${e.message ?: "不可用"}")
                        break
                    }
                }
            }
        }

        // 2) Mutopia：默认来源；Gitee 没配/没结果时使用
        try {
            val out = MutopiaClient.searchSmart(q)
            val merged = LinkedHashMap<String, ScoreHit>()
            out.hits.forEach { hit -> merged.putIfAbsent(key(hit), hit) }
            if (merged.isNotEmpty()) {
                return Result(
                    hits = merged.values.take(40),
                    usedQuery = out.usedQuery,
                    translated = out.translated,
                    warnings = warnings
                )
            }
        } catch (e: Exception) {
            warnings.add("Mutopia：${e.message ?: "不可用"}")
        }

        if (warnings.isEmpty()) warnings.add("没有找到相关乐谱，换个关键词试试")
        return Result(emptyList(), null, false, warnings)
    }

    fun downloadMidi(hit: ScoreHit, library: ScoreLibraryConfig): ByteArray =
        when {
            hit.repo.isNotBlank() -> RepoScoreLibraryClient.download(hit, library)
            hit.source == "Mutopia" -> MutopiaClient.downloadMidi(hit.midiUrl)
            else -> RemoteScoreLibraryClient.downloadMidi(hit, library)
        }

    private fun key(hit: ScoreHit): String =
        (hit.title + "|" + hit.composer).lowercase().replace(Regex("\\s+"), " ").trim()
}
