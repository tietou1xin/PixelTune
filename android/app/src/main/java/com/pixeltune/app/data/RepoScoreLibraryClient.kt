package com.pixeltune.app.data

import org.json.JSONArray
import org.json.JSONObject
import android.util.Base64
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.io.File

/**
 * GitHub / Gitee 仓库乐谱库。
 *
 * 用户只填仓库（每行一个 `owner/repo` 或仓库 URL），这里自动：
 * 1. 扫描仓库里的 `.mid/.midi` 文件（GitHub 走 jsDelivr 扁平文件列表，Gitee 走 API）；
 * 2. 若存在 `catalog.json`，读取标题 / 作曲家 / 许可证；
 * 3. 生成可直接下载的 raw 地址（GitHub 用 jsDelivr CDN，Gitee 用 raw）。
 *
 * 不做音频处理；只应添加公有领域 / CC0 曲谱仓库。
 */
object RepoScoreLibraryClient {

    private const val UA = "PixelTune/1.5"
    private const val CACHE_TTL_MS = 60 * 60 * 1000L
    private const val MAX_FILES = 8000
    private const val DISK_TTL_MS = 7L * 24 * 60 * 60 * 1000

    enum class Host { GITHUB, GITEE }

    data class Repo(
        val host: Host,
        val owner: String,
        val name: String,
        val branch: String? = null
    ) {
        val label: String
            get() = (if (host == Host.GITEE) "Gitee" else "GitHub") + " · $owner/$name"
    }

    internal data class Entry(
        val path: String,
        val title: String,
        val composer: String,
        val license: String = "",
        val url: String = "",
        val branch: String = ""
    )

    data class Result(val hits: List<ScoreHit>, val warnings: List<String>)

    data class RepoFile(
        val name: String,
        val path: String,
        val title: String,
        val composer: String,
        val hit: ScoreHit
    )

    data class RepoDir(
        val name: String,
        val path: String,
        val dirs: List<RepoDir>,
        val files: List<RepoFile>,
        val midiCount: Int
    )

    data class RepoBrowse(val repo: Repo, val root: RepoDir, val cachedAt: Long = 0L)

    /** 读取仓库目录树（只保留含 MIDI 的目录）。 */
    fun browse(
        spec: String,
        cfg: ScoreLibraryConfig,
        cacheDir: File? = null,
        forceRefresh: Boolean = false
    ): RepoBrowse {
        val repo = parseRepo(spec) ?: throw NetworkException("仓库地址无效")
        val loaded = load(repo, cfg.token, cacheDir, forceRefresh)
        return RepoBrowse(repo, buildTree(repo, loaded.entries, cfg.token), loaded.at)
    }

    internal fun buildTree(repo: Repo, entries: List<Entry>, token: String): RepoDir {
        val root = MutableDir(repo.name, "")
        for (e in entries) {
            val parts = e.path.trimStart('/').split('/').filter { it.isNotBlank() }
            if (parts.isEmpty()) continue
            var dir = root
            var path = ""
            for (i in 0 until parts.size - 1) {
                path = if (path.isEmpty()) parts[i] else "$path/${parts[i]}"
                dir = dir.dirs.getOrPut(parts[i]) { MutableDir(parts[i], path) }
            }
            val name = parts.last()
            val hit = ScoreHit(
                title = e.title.ifBlank { prettyTitle(e.path) },
                composer = e.composer,
                midiUrl = e.url,
                instrumentation = e.license,
                source = repo.label,
                repoHost = if (repo.host == Host.GITHUB) "github" else "gitee",
                repo = "${repo.owner}/${repo.name}",
                repoPath = e.path,
                repoBranch = e.branch
            )
            dir.files.add(RepoFile(name, e.path, hit.title, e.composer, hit))
        }
        return root.toImmutable()
    }

    private class MutableDir(val name: String, val path: String) {
        val dirs = LinkedHashMap<String, MutableDir>()
        val files = ArrayList<RepoFile>()

        fun toImmutable(): RepoDir {
            val childDirs = dirs.values
                .map { it.toImmutable() }
                .sortedBy { it.name.lowercase() }
            val sortedFiles = files.sortedBy { it.name.lowercase() }
            val count = sortedFiles.size + childDirs.sumOf { it.midiCount }
            return RepoDir(name, path, childDirs, sortedFiles, count)
        }
    }

    private data class Cache(val at: Long, val entries: List<Entry>)

    private val cache = HashMap<String, Cache>()

    class NetworkException(message: String, cause: Throwable? = null) : Exception(message, cause)

    fun search(
        query: String,
        cfg: ScoreLibraryConfig,
        limit: Int = 200,
        cacheDir: File? = null,
        forceRefresh: Boolean = false
    ): Result {
        val q = query.trim()
        if (q.isEmpty()) return Result(emptyList(), emptyList())
        val repos = parseRepos(cfg.repos)
        if (repos.isEmpty()) return Result(emptyList(), listOf("没有配置仓库"))
        val terms = q.lowercase().split(Regex("[\\s,;/]+")).filter { it.isNotBlank() }
        if (terms.isEmpty()) return Result(emptyList(), emptyList())

        val warnings = ArrayList<String>()
        val ranked = ArrayList<Pair<Int, ScoreHit>>()
        for (repo in repos) {
            val entries = try {
                load(repo, cfg.token, cacheDir, forceRefresh).entries
            } catch (e: Exception) {
                warnings.add("${repo.label}：${e.message ?: "不可用"}")
                continue
            }
            for (e in entries) {
                val title = e.title.lowercase()
                val composer = e.composer.lowercase()
                val path = e.path.lowercase()
                var score = 0
                var matched = false
                for (t in terms) {
                    val s = when {
                        title.contains(t) -> 100
                        composer.contains(t) -> 70
                        path.contains(t) -> 30
                        else -> 0
                    }
                    if (s > 0) matched = true
                    score += s
                }
                if (!matched) continue
                ranked.add(
                    score to ScoreHit(
                        title = e.title.ifBlank { prettyTitle(e.path) },
                        composer = e.composer,
                        midiUrl = e.url,
                        instrumentation = e.license,
                        source = repo.label,
                        repoHost = if (repo.host == Host.GITHUB) "github" else "gitee",
                        repo = "${repo.owner}/${repo.name}",
                        repoPath = e.path,
                        repoBranch = e.branch
                    )
                )
            }
        }
        return Result(
            hits = ranked.sortedByDescending { it.first }.take(limit).map { it.second },
            warnings = warnings
        )
    }

    /** 下载 MIDI：优先 CDN/raw，失败时 GitHub 回退到 contents API（base64）。 */
    fun download(hit: ScoreHit, cfg: ScoreLibraryConfig): ByteArray {
        val errors = ArrayList<String>()
        runCatching { fetchBytes(hit.midiUrl, cfg.token) }
            .onSuccess { return it }
            .onFailure { errors.add(it.message ?: "直连失败") }
        if (hit.repoHost == "github" && hit.repo.isNotBlank()) {
            runCatching {
                val api = "https://api.github.com/repos/${hit.repo}/contents/" +
                    encodePath(hit.repoPath) + "?ref=" + hit.repoBranch
                val text = getText(api, cfg.token)
                val b64 = JSONObject(text).optString("content")
                    .replace("\n", "").replace("\r", "")
                if (b64.isBlank()) error("接口未返回文件内容")
                Base64.decode(b64, Base64.DEFAULT)
            }.onSuccess { return it }
                .onFailure { errors.add(it.message ?: "API 下载失败") }
        }
        throw NetworkException("MIDI 下载失败：${errors.firstOrNull() ?: "未知原因"}")
    }

    private fun fetchBytes(url: String, token: String): ByteArray {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 12000
        conn.readTimeout = 45000
        conn.instanceFollowRedirects = true
        conn.setRequestProperty("User-Agent", UA)
        try {
            val code = conn.responseCode
            if (code !in 200..299) throw NetworkException("HTTP $code")
            return conn.inputStream.use { it.readBytes() }
        } catch (e: NetworkException) {
            throw e
        } catch (e: IOException) {
            throw NetworkException(e.message ?: "网络异常", e)
        } finally {
            conn.disconnect()
        }
    }

    internal fun parseRepos(text: String): List<Repo> =
        text.lines().mapNotNull { parseRepo(it) }.distinctBy { "${it.host}/${it.owner}/${it.name}" }

    internal fun parseRepo(line: String): Repo? {
        var s = line.trim()
        if (s.isEmpty() || s.startsWith("#")) return null
        s = s.removePrefix("https://").removePrefix("http://")
        // Gitee 分享链接常带 ?svcp_stk=... 之类的会话参数，直接丢掉。
        s = s.substringBefore('?').substringBefore('#')
        var branch: String? = null
        if ('@' in s) {
            branch = s.substringAfterLast('@').takeIf { it.isNotBlank() }
            s = s.substringBeforeLast('@')
        }
        val host = when {
            s.startsWith("gitee.com", ignoreCase = true) -> Host.GITEE
            s.startsWith("github.com", ignoreCase = true) -> Host.GITHUB
            else -> Host.GITHUB
        }
        s = s.removePrefix("github.com/").removePrefix("gitee.com/")
            .removePrefix("www.github.com/").removePrefix("www.gitee.com/")
        val parts = s.split('/').filter { it.isNotBlank() }
        if (parts.size < 2) return null
        if (parts.size >= 4 && parts[2].equals("tree", true)) {
            branch = parts[3]
        }
        val owner = parts[0]
        val name = parts[1].removeSuffix(".git")
        if (owner.isBlank() || name.isBlank()) return null
        return Repo(host, owner, name, branch)
    }

    private data class Loaded(val entries: List<Entry>, val at: Long)

    private fun load(
        repo: Repo,
        token: String,
        cacheDir: File?,
        forceRefresh: Boolean
    ): Loaded {
        val key = "${repo.host}/${repo.owner}/${repo.name}@${repo.branch.orEmpty()}#${token.hashCode()}"
        if (forceRefresh) cache.remove(key)
        cache[key]?.takeIf { System.currentTimeMillis() - it.at < DISK_TTL_MS }?.let { return Loaded(it.entries, it.at) }
        cacheDir?.let { dir ->
            val file = diskFile(dir, key)
            if (file != null && file.exists()) {
                val loaded = runCatching { readDisk(file) }.getOrNull()
                if (loaded != null && System.currentTimeMillis() - loaded.at < DISK_TTL_MS) {
                    cache[key] = loaded
                    return Loaded(loaded.entries, loaded.at)
                }
            }
        }
        val (branch, paths) = try {
            listFiles(repo, token)
        } catch (e: Exception) {
            // 手动刷新失败时，继续用旧缓存，避免目录直接消失。
            val stale = cacheDir?.let { dir -> diskFile(dir, key)?.takeIf { it.exists() } }
                ?.let { file -> runCatching { readDisk(file) }.getOrNull() }
            if (stale != null && stale.entries.isNotEmpty()) {
                cache[key] = stale
                return Loaded(stale.entries, stale.at)
            }
            throw e
        }
        val midis = paths
            .filter { it.lowercase().endsWith(".mid") || it.lowercase().endsWith(".midi") }
            .distinct()
            .take(MAX_FILES)
        if (midis.isEmpty()) throw NetworkException("仓库里没有 MIDI 文件")
        val meta = runCatching { loadCatalog(repo, branch, paths, token) }.getOrDefault(emptyMap())
        val entries = midis.map { path ->
            val key = normalize(path)
            val m = meta[key]
            Entry(
                path = path,
                title = m?.title?.takeIf { it.isNotBlank() } ?: prettyTitle(path),
                composer = m?.composer.orEmpty(),
                license = m?.license.orEmpty(),
                url = rawUrl(repo, path, token, branch),
                branch = branch
            )
        }
        val stamped = Cache(System.currentTimeMillis(), entries)
        cache[key] = stamped
        if (cacheDir != null) {
            runCatching {
                cacheDir.mkdirs()
                diskFile(cacheDir, key)?.writeText(serialize(stamped))
            }
        }
        return Loaded(entries, stamped.at)
    }

    private fun diskFile(dir: File, key: String): File? {
        val safe = key.replace(Regex("[^A-Za-z0-9_.-]"), "_").take(80)
        return File(dir, "$safe.json")
    }

    private fun serialize(cache: Cache): String {
        val arr = JSONArray()
        for (e in cache.entries) {
            arr.put(
                JSONObject()
                    .put("path", e.path)
                    .put("title", e.title)
                    .put("composer", e.composer)
                    .put("license", e.license)
                    .put("url", e.url)
                    .put("branch", e.branch)
            )
        }
        return JSONObject()
            .put("savedAt", cache.at)
            .put("entries", arr)
            .toString()
    }

    private fun readDisk(file: File): Cache {
        val root = JSONObject(file.readText())
        val arr = root.optJSONArray("entries") ?: JSONArray()
        val out = ArrayList<Entry>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            out.add(
                Entry(
                    path = o.optString("path"),
                    title = o.optString("title"),
                    composer = o.optString("composer"),
                    license = o.optString("license"),
                    url = o.optString("url"),
                    branch = o.optString("branch")
                )
            )
        }
        return Cache(root.optLong("savedAt"), out)
    }

    private fun listFiles(repo: Repo, token: String): Pair<String, List<String>> {
        val branches = listOfNotNull(repo.branch) + listOf("main", "master")
        var lastError: Exception? = null
        for (branch in branches.distinct()) {
            try {
                val paths = when (repo.host) {
                    Host.GITHUB -> githubFiles(repo, branch)
                    Host.GITEE -> giteeFiles(repo, branch, token)
                }
                if (paths.isNotEmpty()) return branch to paths
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw NetworkException(lastError?.message ?: "无法读取仓库文件列表")
    }

    private fun githubFiles(repo: Repo, branch: String): List<String> {
        // jsDelivr 的扁平文件列表：国内通常比 api.github.com 更稳定。
        val url = "https://data.jsdelivr.com/v1/packages/gh/${repo.owner}/${repo.name}@$branch?structure=flat"
        val text = getText(url, token = "")
        val arr = runCatching { JSONObject(text).optJSONArray("files") }.getOrNull()
        if (arr != null && arr.length() > 0) {
            val out = ArrayList<String>(arr.length())
            for (i in 0 until arr.length()) {
                val name = arr.optJSONObject(i)?.optString("name").orEmpty().trimStart('/')
                if (name.isNotBlank()) out.add(name)
            }
            if (out.isNotEmpty()) return out
        }
        // 回退：GitHub API tree
        val api = "https://api.github.com/repos/${repo.owner}/${repo.name}/git/trees/$branch?recursive=1"
        val root = JSONObject(getText(api, token = ""))
        val tree = root.optJSONArray("tree") ?: return emptyList()
        val out = ArrayList<String>(tree.length())
        for (i in 0 until tree.length()) {
            val o = tree.optJSONObject(i) ?: continue
            if (o.optString("type") == "blob") out.add(o.optString("path"))
        }
        return out
    }

    private fun giteeFiles(repo: Repo, branch: String, token: String): List<String> {
        var url = "https://gitee.com/api/v5/repos/${repo.owner}/${repo.name}/git/trees/$branch?recursive=1"
        if (token.isNotBlank()) url += "&access_token=" + URLEncoder.encode(token, "UTF-8")
        val root = JSONObject(getText(url, token))
        val tree = root.optJSONArray("tree") ?: return emptyList()
        val out = ArrayList<String>(tree.length())
        for (i in 0 until tree.length()) {
            val o = tree.optJSONObject(i) ?: continue
            if (o.optString("type") == "blob") out.add(o.optString("path"))
        }
        return out
    }

    /** 读取仓库文本：CDN/raw 失败时 GitHub 回退到 contents API（base64）。 */
    private fun fetchRepoText(repo: Repo, path: String, branch: String, token: String): String {
        runCatching { getText(rawUrl(repo, path, token, branch), token) }
            .onSuccess { return it }
        if (repo.host == Host.GITHUB) {
            val api = "https://api.github.com/repos/${repo.owner}/${repo.name}/contents/" +
                encodePath(path.trimStart('/')) + "?ref=$branch"
            val root = JSONObject(getText(api, token))
            val b64 = root.optString("content").replace("\n", "").replace("\r", "")
            if (b64.isNotBlank()) {
                return String(Base64.decode(b64, Base64.DEFAULT), Charsets.UTF_8)
            }
            val direct = root.optString("download_url")
            if (direct.isNotBlank()) return getText(direct, token)
        }
        throw NetworkException("无法读取 $path")
    }

    private fun loadCatalog(
        repo: Repo,
        branch: String,
        paths: List<String>,
        token: String
    ): Map<String, Entry> {
        val catalogs = paths.filter {
            val l = it.lowercase()
            l == "catalog.json" || l.endsWith("/catalog.json")
        }.take(4)
        val pathSet = paths.map { normalize(it) }.toHashSet()
        for (catalogPath in catalogs) {
            val text = runCatching {
                fetchRepoText(repo, catalogPath, branch, token)
            }.getOrNull() ?: continue
            val map = runCatching { parseCatalog(text, catalogPath, pathSet) }.getOrNull()
            if (!map.isNullOrEmpty()) return map
        }
        return emptyMap()
    }

    /**
     * 兼容两种常见 catalog：
     * - `{"pieces":[{title,composer,file,license}]}`
     * - `[{title,composer,mid|file,license}]`
     */
    internal fun parseCatalog(
        text: String,
        catalogPath: String,
        paths: Set<String> = emptySet()
    ): Map<String, Entry> {
        val root = runCatching { JSONObject(text) }.getOrNull()
        val arr = root?.optJSONArray("pieces")
            ?: runCatching { JSONArray(text) }.getOrNull()
            ?: return emptyMap()
        val dir = catalogPath.substringBeforeLast('/', "")
        val out = HashMap<String, Entry>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val title = o.optString("title").trim()
            val composer = o.optString("composer").trim()
            val license = o.optString("license").trim()
            if (!licenseAllowed(license)) continue
            val rawFile = o.optString("file").ifBlank { o.optString("mid") }.trim()
            if (rawFile.isBlank() || rawFile.lowercase().endsWith(".zip")) continue
            val candidates = buildList {
                add(normalize(rawFile))
                if (dir.isNotBlank()) add(normalize("$dir/$rawFile"))
            }
            val path = candidates.firstOrNull { paths.isEmpty() || it in paths } ?: continue
            out[path] = Entry(path, title, composer, license)
        }
        return out
    }

    private fun licenseAllowed(license: String): Boolean {
        if (license.isBlank()) return true
        val l = license.lowercase()
        return "public domain" in l || "cc0" in l || l == "pd" || l.startsWith("pd ")
    }

    private fun rawUrl(
        repo: Repo,
        path: String,
        token: String,
        branchOverride: String? = null
    ): String {
        val branch = branchOverride ?: repo.branch ?: "main"
        val clean = path.trimStart('/')
        val url = when (repo.host) {
            Host.GITHUB ->
                "https://cdn.jsdelivr.net/gh/${repo.owner}/${repo.name}@$branch/" + encodePath(clean)
            Host.GITEE ->
                "https://gitee.com/${repo.owner}/${repo.name}/raw/$branch/" + encodePath(clean)
        }
        if (repo.host == Host.GITEE && token.isNotBlank()) {
            return url + (if ('?' in url) "&" else "?") + "access_token=" +
                URLEncoder.encode(token, "UTF-8")
        }
        return url
    }

    private fun getText(url: String, token: String): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 12000
        conn.readTimeout = 30000
        conn.instanceFollowRedirects = true
        conn.setRequestProperty("User-Agent", UA)
        if (token.isNotBlank() && url.contains("github.com")) {
            conn.setRequestProperty("Authorization", "Bearer " + token.trim())
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) throw NetworkException("HTTP $code")
            return conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } catch (e: NetworkException) {
            throw e
        } catch (e: IOException) {
            throw NetworkException(e.message ?: "网络异常", e)
        } finally {
            conn.disconnect()
        }
    }

    internal fun prettyTitle(path: String): String {
        val stem = path.substringAfterLast('/').substringBeforeLast('.')
        val cleaned = stem.replace('-', ' ').replace('_', ' ').replace('.', ' ').trim()
        if (cleaned.isBlank()) return path
        return cleaned.split(' ').filter { it.isNotBlank() }.joinToString(" ") { word ->
            if (word.all { it.isLetter() }) {
                word.lowercase().replaceFirstChar { it.uppercase() }
            } else word
        }
    }

    private fun normalize(path: String): String =
        path.trim().trimStart('/').replace('\\', '/')

    private fun encodePath(path: String): String =
        path.split('/').joinToString("/") { URLEncoder.encode(it, "UTF-8").replace("+", "%20") }

    internal fun clearCacheForTest() = cache.clear()
}
