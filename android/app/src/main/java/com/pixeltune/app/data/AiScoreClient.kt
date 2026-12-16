package com.pixeltune.app.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * 可选的大模型（视觉）识谱客户端。
 *
 * 走 OpenAI 兼容的 `chat/completions` 接口，把简谱图片发给支持视觉的模型，
 * 要求它**只输出简谱文本**（数字谱），再由本地解析器处理。
 *
 * 注意：
 * * 该功能会把图片上传到第三方服务，默认关闭，必须由用户显式开启并确认。
 * * 模型可能读错（尤其是八度点、时值线），结果一律进入“校对”编辑器，不直接转换。
 *
 * v1.4.4：
 * * 默认不再限制 `max_tokens`（与直接聊天一致，由服务端决定上限）；
 * * 流式读取 SSE，把模型思考实时回传给界面（跑马灯）；
 * * 支持“按用户指出的问题修正”：重新带上图片 + 当前文本 + 修正要求。
 */
object AiScoreClient {

    class AiException(message: String, cause: Throwable? = null) : Exception(message, cause)

    @Volatile
    private var activeConnection: HttpURLConnection? = null

    /** 用户取消时调用：断开正在读取的 socket，让阻塞中的流式请求立刻返回。 */
    fun cancelActive() {
        val c = activeConnection
        activeConnection = null
        runCatching { c?.disconnect() }
    }

    private const val READ_TIMEOUT_MS = 100_000
    private const val MAX_STREAM_MS = 30L * 60 * 1000

    private const val RETRY_HINT = """
注意：上一次回答把输出预算全花在思考上、最终被截断，没有留下简谱正文。
这一次请直接给出最终简谱文本，不要复述分析过程，也不要逐句解释。
"""

    private const val PROMPT = """
你是简谱识别助手。图片是一份多声部钢琴/弹唱简谱。请只提取“最上方的主旋律声部”，转成纯文本简谱。

规则：
1. 每个谱表系统只取最上方那一行旋律（有歌词时就是与歌词逐字对齐的那一行；没有歌词的前奏/间奏也只取最上方旋律行）。忽略下面所有伴奏行、低音行、分解和弦（如 1 5 1 3…）和歌词文字本身。
2. 如果主旋律行里出现竖排叠置的和弦，只取最上面的那个音，不要展开成多个音；同一时刻只输出一个音，不要输出和弦括号。
3. 记号格式：1-7 是音级，0 是休止；' 表示高八度，, 表示低八度（可重复）；#/b 为临时升降号（如 #4、b3）；
   _ 表示减时（一条 _ = 八分音符，两条 __ = 十六分音符），- 表示延长一拍，. 表示附点。
   每小节结尾用 | 分隔；每个记谱单位（数字+后缀）之间必须用一个空格分隔，例如 1_ 3_、0__ 5_. 2，绝不能写成 1_3_ 或 0__5_.2；小节太多时可以换行，但保持同一行旋律顺序，不要输出空行。
4. 图片里的弧线、连音线、延音线全部忽略：不要合并或删除音符，不要输出连线符号，按画面上的数字和减时线原样输出。
5. 如果有标题/调号/速度，在正文前写：title=曲名、key=A（把 1=A 写成 key=A）、bpm=xx、time=x/y（没有的项不写）。
6. 只输出简谱文本，不要解释、不要分点说明、不要 Markdown 代码块；看不清的小记号按最接近的写法输出，不要额外补音符。
"""

    private const val REVISE_PROMPT = """
你是简谱校对助手。图片是原始简谱（可能是多声部钢琴/弹唱谱），用户会给出当前识别结果和需要修正的地方。
请按用户指出的问题修正，只保留带歌词/最上方的主旋律声部，输出修正后的完整简谱：
- 忽略伴奏、低音、竖排和弦与歌词；同一时刻只输出一个音；竖排和弦只取最上面的音；
- 1-7 是音级，0 是休止；' 高八度，, 低八度；#/b 临时升降号；_ 减时，- 延长一拍，. 附点；| 小节线；
- 弧线/连音线/延音线一律忽略，不合并或删除音符，不输出连线符号；
- 每个记谱单位（数字+后缀）之间必须用一个空格分隔，例如 1_ 3_，不能写成 1_3_；
- 保留 title=/key=/bpm=/time= 行；以图片为准，不要凭感觉补旋律；用户没提到的地方保持原样；
- 只输出完整简谱文本，不要解释、不要分点说明、不要 Markdown。
"""

    /** 模型返回的正文与结束原因。 */
    internal data class Reply(
        val content: String,
        val finish: String,
        val reasoning: String,
        val reasoningTokens: Int = 0,
        val completionTokens: Int = 0
    ) {
        val truncated: Boolean get() = finish == "length"
        val reasoned: Boolean get() = reasoning.isNotBlank()
    }

    // ---------------- 识谱 / 修正 ----------------

    /**
     * 识别图片简谱。整张图一次请求（与直接贴图一致），只把长边压到 1600px。
     * [onProgress] 会带着累计的思考文本和正文文本回调，用于界面实时展示。
     */
    fun recognize(
        imageBytes: ByteArray,
        mime: String,
        cfg: AiConfig,
        onProgress: (reasoning: String, content: String, reasoningTokens: Int, completionTokens: Int) -> Unit =
        { _, _, _, _ -> }
    ): String {
        if (!cfg.enabled) throw AiException("未配置大模型密钥")
        val prepared = prepareImage(imageBytes, mime)
        val reply = executeSmart(
            cfg, PROMPT, null,
            "识别这张简谱图片，输出简谱文本。",
            prepared.bytes, prepared.mime, onProgress
        )
        return cleanWithFallback(reply.content)
    }

    /**
     * 按用户补充的要求修正当前简谱（图片 + 当前文本 + 修正说明一起发送）。
     */
    fun revise(
        imageBytes: ByteArray,
        mime: String,
        current: String,
        instruction: String,
        cfg: AiConfig,
        onProgress: (reasoning: String, content: String, reasoningTokens: Int, completionTokens: Int) -> Unit =
        { _, _, _, _ -> }
    ): String {
        if (!cfg.enabled) throw AiException("未配置大模型密钥")
        if (instruction.isBlank()) throw AiException("请先说明哪里不对")
        val prepared = prepareImage(imageBytes, mime)
        val text = buildString {
            if (current.isNotBlank()) {
                append("当前识别结果：\n").append(current.trim()).append("\n\n")
            }
            append("用户指出的问题：\n").append(instruction.trim())
        }
        val reply = executeSmart(cfg, REVISE_PROMPT, null, text, prepared.bytes, prepared.mime, onProgress)
        return cleanWithFallback(reply.content)
    }

    private data class PreparedImage(val bytes: ByteArray, val mime: String)

    /**
     * 长边 ≤ 2400 且 ≤3MB 的不透明图片直接原样上传（与直接贴图一致），不再无谓压缩；
     * 超大图片才缩放。带透明通道的 PNG/WebP 必须先铺白底：
     * 透明底+黑字的简谱图如果原样上传，部分视觉网关会合成到黑底，整张图看起来全黑无法识别。
     */
    private fun prepareImage(imageBytes: ByteArray, mime: String): PreparedImage {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        runCatching { BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.size, bounds) }
        val w = bounds.outWidth
        val h = bounds.outHeight
        if (w <= 0 || h <= 0) return PreparedImage(imageBytes, mime)
        val maxSide = maxOf(w, h)
        val src = runCatching {
            BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.size)
        }.getOrNull() ?: return PreparedImage(imageBytes, mime)
        if (!src.hasAlpha() && maxSide <= 2400 && imageBytes.size <= 3_000_000) {
            src.recycle()
            return PreparedImage(imageBytes, mime)
        }
        val resized = normalizeSize(src, 2400)
        val hadAlpha = resized.hasAlpha()
        val work = if (hadAlpha) flattenOnWhite(resized) else resized
        if (work !== resized) resized.recycle()
        try {
            val isPng = hadAlpha || mime == "image/png"
            val out = ByteArrayOutputStream()
            if (isPng) {
                work.compress(Bitmap.CompressFormat.PNG, 100, out)
                return PreparedImage(out.toByteArray(), "image/png")
            }
            work.compress(Bitmap.CompressFormat.JPEG, 92, out)
            return PreparedImage(out.toByteArray(), "image/jpeg")
        } finally {
            if (!work.isRecycled) work.recycle()
        }
    }

    /** 把带透明通道的位图铺到白底上（透明+黑字的谱图在深色渲染下会整张变黑）。 */
    private fun flattenOnWhite(src: Bitmap): Bitmap {
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(out)
        canvas.drawColor(android.graphics.Color.WHITE)
        canvas.drawBitmap(src, 0f, 0f, null)
        return out
    }

    private fun normalizeSize(src: Bitmap, maxSide: Int = 2400): Bitmap {
        val side = maxOf(src.width, src.height)
        if (side <= maxSide) return src
        val scale = maxSide.toFloat() / side
        val w = (src.width * scale).toInt().coerceAtLeast(1)
        val h = (src.height * scale).toInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(src, w, h, true)
        if (scaled !== src) src.recycle()
        return scaled
    }

    private fun imageContent(bytes: ByteArray, mime: String, text: String): JSONArray {
        val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
        return JSONArray().apply {
            put(JSONObject().apply {
                put("type", "text")
                put("text", text)
            })
            put(JSONObject().apply {
                put("type", "image_url")
                put("image_url", JSONObject().put("url", "data:$mime;base64,$b64"))
            })
        }
    }

    // ---------------- 协议选择 ----------------

    private fun executeSmart(
        cfg: AiConfig,
        systemBase: String,
        hint: String?,
        text: String,
        image: ByteArray?,
        mime: String?,
        onProgress: (reasoning: String, content: String, reasoningTokens: Int, completionTokens: Int) -> Unit
    ): Reply {
        val mode = cfg.protocol.lowercase()
        if (mode == "chat") return executeChat(cfg, systemBase, hint, text, image, mime, onProgress)
        if (mode == "responses") return executeResponses(cfg, systemBase, hint, text, image, mime, onProgress)
        return if (looksLikeLocalChat(cfg.baseUrl)) {
            executeChat(cfg, systemBase, hint, text, image, mime, onProgress)
        } else {
            try {
                executeResponses(cfg, systemBase, hint, text, image, mime, onProgress)
            } catch (e: AiException) {
                if (isProtocolUnsupported(e.message)) {
                    executeChat(cfg, systemBase, hint, text, image, mime, onProgress)
                } else throw e
            }
        }
    }

    private fun executeChat(
        cfg: AiConfig,
        systemBase: String,
        hint: String?,
        text: String,
        image: ByteArray?,
        mime: String?,
        onProgress: (reasoning: String, content: String, reasoningTokens: Int, completionTokens: Int) -> Unit
    ): Reply {
        val content: Any = if (image == null) text else imageContent(image, mime ?: "image/jpeg", text)
        return execute(cfg, systemBase, hint, content, onProgress)
    }

    private fun executeResponses(
        cfg: AiConfig,
        systemBase: String,
        hint: String?,
        text: String,
        image: ByteArray?,
        mime: String?,
        onProgress: (reasoning: String, content: String, reasoningTokens: Int, completionTokens: Int) -> Unit
    ): Reply {
        var first: Reply? = null
        for (attempt in 0..1) {
            val imageUrl = image?.let {
                "data:${mime ?: "image/jpeg"};base64," +
                    Base64.encodeToString(it, Base64.NO_WRAP)
            }
            val payload = buildResponsesPayload(
                cfg,
                systemPrompt(attempt > 0, systemBase, hint),
                text,
                imageUrl,
                cfg.maxTokens
            )
            if (attempt > 0) onProgress("", "", 0, 0)
            val reply = try {
                // 重试也继续回传流式进度，避免网络恢复/自动重试时界面看起来“卡住不动”。
                streamResponsesCompat(cfg, payload, onProgress)
            } catch (e: AiException) {
                if (attempt == 0 && isReasoningOverflow(e.message)) continue
                if (attempt == 0 && isTransient(e.message) && !isTimeout(e.message)) continue
                throw e
            }
            if (reply.content.isNotBlank()) return reply
            if (attempt == 0) {
                first = reply
                continue
            }
            throw AiException(describeEmpty(first ?: reply, reply))
        }
        throw AiException("模型没有输出简谱，请重试或换用其它视觉模型。")
    }

    private fun looksLikeLocalChat(baseUrl: String): Boolean {
        val b = baseUrl.lowercase()
        return "11434" in b || "1234" in b || "lmstudio" in b || "ollama" in b ||
            "localhost" in b || "127.0.0.1" in b
    }

    /**
     * 明文 HTTP 只允许本机 / 局域网地址。
     *
     * `android:usesCleartextTraffic="true"` 是为了支持局域网 Ollama / LM Studio；
     * 但 API Key 不能因此被发往任意公网 HTTP 服务，所以公网地址必须使用 https。
     */
    fun requireSafeUrl(url: String) {
        val parsed = try {
            URL(url.trim())
        } catch (e: Exception) {
            throw AiException("接口地址无效：$url", e)
        }
        if (!parsed.protocol.equals("http", ignoreCase = true)) return
        val host = parsed.host?.lowercase().orEmpty()
        if (host.isBlank()) throw AiException("接口地址缺少主机名：$url")
        if (!isLocalHttpHost(host)) {
            throw AiException("为保护 API Key，明文 HTTP 只能用于 localhost 或局域网地址；公网接口请改用 https。")
        }
    }

    /** localhost / 回环 / 私有网段 / mDNS 才算局域网主机。 */
    fun isLocalHttpHost(host: String): Boolean {
        val h = host.trim().removePrefix("[").removeSuffix("]").lowercase()
        if (h == "localhost" || h.endsWith(".local") || h == "::1") return true
        val parts = h.split(".")
        if (parts.size != 4) return false
        val octets = parts.map { it.toIntOrNull() ?: return false }
        if (octets.any { it !in 0..255 }) return false
        val a = octets[0]
        val b = octets[1]
        return a == 127 ||                     // 回环
            a == 10 ||                          // 10.0.0.0/8
            (a == 192 && b == 168) ||           // 192.168.0.0/16
            (a == 172 && b in 16..31) ||        // 172.16.0.0/12
            (a == 169 && b == 254) ||           // 链路本地
            (a == 100 && b in 64..127)          // 运营商 NAT（部分家庭网关）
    }

    private fun isProtocolUnsupported(message: String?): Boolean {
        val m = message?.lowercase().orEmpty()
        return "404" in m || "405" in m || "not found" in m || "unknown" in m ||
            "unsupported" in m || "no such" in m
    }

    fun responsesUrl(baseUrl: String): String {
        val b = baseUrl.trim().trimEnd('/')
        return when {
            b.endsWith("/responses") -> b
            b.endsWith("/chat/completions") -> b.removeSuffix("/chat/completions") + "/responses"
            b.endsWith("/completions") -> b.removeSuffix("/completions") + "/responses"
            else -> "$b/responses"
        }
    }

    internal fun buildResponsesPayload(
        cfg: AiConfig,
        system: String,
        text: String,
        imageDataUrl: String?,
        maxTokens: Int
    ): JSONObject {
        val content = JSONArray().apply {
            put(JSONObject().put("type", "input_text").put("text", text))
            if (imageDataUrl != null) {
                put(
                    JSONObject()
                        .put("type", "input_image")
                        .put("image_url", imageDataUrl)
                )
            }
        }
        return JSONObject().apply {
            put("model", cfg.model)
            put("instructions", system)
            put(
                "input", JSONArray().put(
                    JSONObject().put("role", "user").put("content", content)
                )
            )
            put("temperature", 0)
            put("stream", true)
            if (maxTokens > 0) put("max_output_tokens", maxTokens)
            if (cfg.reasoningEffort.isNotBlank()) {
                put("reasoning", JSONObject().put("effort", cfg.reasoningEffort))
            }
        }
    }

    private fun streamResponsesCompat(
        cfg: AiConfig,
        payload: JSONObject,
        onProgress: (reasoning: String, content: String, reasoningTokens: Int, completionTokens: Int) -> Unit
    ): Reply {
        var attempts = 0
        while (true) {
            try {
                return streamResponsesCall(cfg, payload, onProgress)
            } catch (e: AiException) {
                attempts++
                val m = e.message?.lowercase().orEmpty()
                if (attempts > 2 || payload.has("reasoning") && "reasoning" !in m) throw e
                if (payload.has("reasoning") && ("reasoning" in m || "unknown" in m || "unsupported" in m)) {
                    payload.remove("reasoning")
                    continue
                }
                throw e
            }
        }
    }

    private fun streamResponsesCall(
        cfg: AiConfig,
        payload: JSONObject,
        onProgress: (reasoning: String, content: String, reasoningTokens: Int, completionTokens: Int) -> Unit
    ): Reply {
        val conn = openAt(responsesUrl(cfg.baseUrl), cfg)
        activeConnection = conn
        conn.setRequestProperty("Accept", "text/event-stream")
        val startedAt = System.currentTimeMillis()
        try {
            conn.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            if (code !in 200..299) {
                val err = conn.errorStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
                throw httpError(code, err)
            }
            val reader = conn.inputStream.bufferedReader(Charsets.UTF_8)
            val firstLine = reader.readLine() ?: throw AiException("模型没有返回任何数据")
            if (!firstLine.trimStart().startsWith("data:") && firstLine.trimStart().startsWith("{")) {
                return parseResponsesReply(firstLine + reader.readText())
            }
            val content = StringBuilder()
            val reasoning = StringBuilder()
            var finish = ""
            var gotData = false
            var lastEmit = 0L
            var lastActivity = System.currentTimeMillis()
            var lastType = ""
            var reasoningTokens = 0
            var completionTokens = 0
            var line: String? = firstLine
            while (line != null) {
                if (System.currentTimeMillis() - startedAt > MAX_STREAM_MS) {
                    throw AiException("模型响应超过 ${MAX_STREAM_MS / 60000} 分钟，已停止。")
                }
                val l = line.trim()
                if (l.startsWith("data:")) {
                    val data = l.removePrefix("data:").trim()
                    if (data == "[DONE]") break
                    if (data.isNotEmpty()) {
                        val obj = runCatching { JSONObject(data) }.getOrNull()
                        if (obj != null) {
                            val type = obj.optString("type")
                            if (type.isNotBlank() && type != lastType) {
                                android.util.Log.d("PixelTuneAI", "responses event=$type")
                                lastType = type
                            }
                            if (type == "response.failed" || type == "error") {
                                val msg = obj.optJSONObject("response")?.optJSONObject("error")
                                    ?.optString("message")
                                    ?: obj.optJSONObject("error")?.optString("message")
                                    ?: "模型请求失败"
                                throw AiException(msg)
                            }
                            if (type.contains("reasoning") && type.endsWith(".delta")) {
                                val d = obj.optString("delta")
                                if (d.isNotEmpty()) {
                                    reasoning.append(d)
                                    lastActivity = System.currentTimeMillis()
                                }
                            } else if (type == "response.output_text.delta") {
                                val d = obj.optString("delta")
                                if (d.isNotEmpty()) {
                                    content.append(d)
                                    lastActivity = System.currentTimeMillis()
                                }
                            } else if (type == "response.output_text.done") {
                                // 正文完整帧：部分网关之后不再发 completed/[DONE]，直接结束。
                                if (content.isEmpty()) content.append(obj.optString("text"))
                                finish = "stop"
                                gotData = true
                                break
                            } else if (type == "response.reasoning_summary_text.done") {
                                if (reasoning.isEmpty()) reasoning.append(obj.optString("text"))
                            } else if (type == "response.completed") {
                                val resp = obj.optJSONObject("response")
                                if (content.isEmpty()) {
                                    val (c, r) = extractResponsesOutput(resp?.optJSONArray("output"))
                                    content.append(c)
                                    reasoning.append(r)
                                }
                                parseUsage(resp?.optJSONObject("usage")) { r, c ->
                                    reasoningTokens = r
                                    completionTokens = c
                                }
                                finish = "stop"
                                gotData = true
                                break
                            }
                            gotData = true
                            val now = System.currentTimeMillis()
                            if (now - lastEmit >= 120) {
                                lastEmit = now
                                onProgress(
                                    reasoning.toString(), content.toString(),
                                    if (reasoningTokens > 0) reasoningTokens else estimateTokens(reasoning),
                                    if (completionTokens > 0) completionTokens else estimateTokens(content)
                                )
                            }
                        }
                    }
                }
                line = reader.readLine()
            }
            if (!gotData) throw AiException("模型没有返回内容")
            if (reasoningTokens <= 0) reasoningTokens = estimateTokens(reasoning)
            if (completionTokens <= 0) completionTokens = estimateTokens(content)
            onProgress(reasoning.toString(), content.toString(), reasoningTokens, completionTokens)
            return Reply(
                content.toString().trim(),
                finish,
                reasoning.toString().trim(),
                reasoningTokens,
                completionTokens
            )
        } catch (e: AiException) {
            throw e
        } catch (e: IOException) {
            throw AiException(ioMessage(e), e)
        } finally {
            if (activeConnection === conn) activeConnection = null
            conn.disconnect()
        }
    }

    internal fun parseResponsesReply(body: String): Reply {
        val root = runCatching { JSONObject(body) }.getOrElse { throw AiException("返回格式异常") }
        root.optJSONObject("error")?.optString("message")?.takeIf { it.isNotBlank() }?.let {
            throw AiException(it)
        }
        val (contentText, reasoningText) = extractResponsesOutput(root.optJSONArray("output"))
        val content = StringBuilder(contentText)
        val reasoning = StringBuilder(reasoningText)
        var rt = 0
        var ct = 0
        parseUsage(root.optJSONObject("usage")) { r, c -> rt = r; ct = c }
        if (rt <= 0) rt = estimateTokens(reasoning)
        if (ct <= 0) ct = estimateTokens(content)
        val incomplete = root.optString("status") == "incomplete"
        return Reply(
            content.toString().trim(),
            if (incomplete) "length" else "stop",
            reasoning.toString().trim(),
            rt,
            ct
        )
    }

    private fun extractResponsesOutput(output: JSONArray?): Pair<String, String> {
        val content = StringBuilder()
        val reasoning = StringBuilder()
        if (output != null) {
            for (i in 0 until output.length()) {
                val item = output.optJSONObject(i) ?: continue
                if (item.optString("type") == "reasoning") {
                    val summary = item.optJSONArray("summary")
                    if (summary != null) {
                        for (j in 0 until summary.length()) {
                            reasoning.append(summary.optJSONObject(j)?.optString("text").orEmpty())
                        }
                    }
                } else if (item.optString("type") == "message") {
                    val arr = item.optJSONArray("content") ?: continue
                    for (j in 0 until arr.length()) {
                        content.append(arr.optJSONObject(j)?.optString("text").orEmpty())
                    }
                }
            }
        }
        return content.toString() to reasoning.toString()
    }

    private fun parseUsage(
        usage: JSONObject?,
        out: (reasoning: Int, completion: Int) -> Unit
    ) {
        if (usage == null) {
            out(0, 0)
            return
        }
        val completion = usage.optInt("output_tokens", usage.optInt("completion_tokens", 0))
        val details = usage.optJSONObject("output_tokens_details")
            ?: usage.optJSONObject("completion_tokens_details")
        val reasoning = details?.optInt("reasoning_tokens", 0)
            ?: usage.optInt("reasoning_tokens", 0)
        out(reasoning, completion)
    }

    /**
     * 带一次自动重试的请求：推理溢出或网络中断时重试。
     * `maxTokens = 0` 表示不发送 `max_tokens`，让服务端按默认上限处理。
     */
    private fun execute(
        cfg: AiConfig,
        systemBase: String,
        hint: String?,
        userContent: Any,
        onProgress: (reasoning: String, content: String, reasoningTokens: Int, completionTokens: Int) -> Unit
    ): Reply {
        var first: Reply? = null
        for (attempt in 0..1) {
            val payload = buildPayload(
                cfg,
                systemPrompt(attempt > 0, systemBase, hint),
                userContent,
                cfg.maxTokens
            )
            payload.put("stream", true)
            payload.put("stream_options", JSONObject().put("include_usage", true))
            if (attempt > 0) onProgress("", "", 0, 0)
            val reply = try {
                streamCallCompat(cfg, payload, onProgress)
            } catch (e: AiException) {
                if (attempt == 0 && isReasoningOverflow(e.message)) continue
                // 超时不再自动重试：避免用户又等两分钟；交给「取消/重试」。
                if (attempt == 0 && isTransient(e.message) && !isTimeout(e.message)) continue
                throw e
            }
            if (reply.content.isNotBlank()) return reply
            if (attempt == 0) {
                first = reply
                continue
            }
            throw AiException(describeEmpty(first ?: reply, reply))
        }
        throw AiException("模型没有输出简谱，请重试或换用其它视觉模型。")
    }

    private fun isReasoningOverflow(message: String?): Boolean {
        val m = message?.lowercase().orEmpty()
        return "reasoning" in m || "empty reply" in m || "spent on" in m || "思考" in m
    }

    private fun isTimeout(message: String?): Boolean {
        val m = message?.lowercase().orEmpty()
        return "timeout" in m || "超时" in m || "没有返回任何数据" in m
    }

    /** 网关/网络临时故障：超时、连接被中断、连接重置。 */
    private fun isTransient(message: String?): Boolean {
        val m = message?.lowercase().orEmpty()
        return "timeout" in m || "超时" in m || "abort" in m || "reset" in m ||
            "broken pipe" in m || "eof" in m || "closed" in m || "unable to connect" in m ||
            "end of stream" in m || "unexpected end" in m || "connection" in m ||
            "socket" in m || "network" in m || "refused" in m || "无法连接" in m
    }

    private fun describeEmpty(first: Reply, second: Reply): String {
        val last = second
        val tail = last.reasoning.takeLast(400)
        val detail = when {
            last.truncated -> "输出被长度上限截断（finish_reason=length）。"
            last.reasoned -> "模型只思考、没有给出简谱正文。"
            else -> "模型返回了空正文（finish_reason=${last.finish.ifBlank { "未知" }}）。"
        }
        val hint = if (tail.isNotBlank()) "\n模型最后的思考：…${tail.takeLast(120)}" else ""
        return "$detail\n可以在「视觉模型设置」里调高输出上限，或让模型换一种推理档位后重试。$hint"
    }

    // ---------------- 文本清洗 ----------------

    private fun cleanWithFallback(raw: String): String {
        val cleaned = clean(raw)
        return if (cleaned.isBlank() && raw.isNotBlank()) raw.trim() else cleaned
    }

    /** 去掉代码块围栏与解释性文字，只保留简谱行。 */
    fun clean(raw: String): String {
        var t = raw.trim()
        t = t.removePrefix("```").let { if (it.endsWith("```")) it.dropLast(3) else it }
        val lines = t.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val jianpu = lines.filter { line ->
            val l = line.lowercase()
            val header = l.startsWith("key") || l.startsWith("bpm") || l.startsWith("time") ||
                l.startsWith("1=") || l.startsWith("title") || l.startsWith("曲名") ||
                l.startsWith("歌名") || l.startsWith("标题")
            val hasDigit = line.any { it.isDigit() }
            val badRatio = line.count { it.isLetter() && it.lowercaseChar() !in "keybpms" } > 3
            if (header) true else hasDigit && !badRatio
        }
        val out = (if (jianpu.isEmpty()) lines else jianpu).joinToString("\n")
            .replace(Regex("```[a-zA-Z]*"), "")
            .trim()
        return out
    }

    private const val REFINE_PROMPT = """
你是简谱整理助手。输入是一段可能有格式问题的简谱文本，请整理成规范、可直接解析的简谱：
- 音级 1-7、休止 0；八度用 ' 与 ,；时值用 _（减半）、-（延长一拍）、.（附点）；
- 每个音之间用一个空格分隔，小节线用 |；
- 保留原有的 key= 与 bpm= 行；
- **绝对不要增删音符、不要改音高、不要凭感觉补旋律**；只做格式修正（空格、粘连数字拆分、全角转半角）。
只输出整理后的简谱文本，不要任何解释或代码块。
"""

    /** 让大模型整理/纠错简谱文本（不上传图片）。 */
    fun refine(text: String, cfg: AiConfig): String {
        if (!cfg.enabled) throw AiException("未配置大模型密钥")
        val reply = executeSmart(cfg, REFINE_PROMPT, null, text, null, null) { _, _, _, _ -> }
        return cleanWithFallback(reply.content)
    }

    private fun systemPrompt(
        retry: Boolean,
        base: String = PROMPT,
        hint: String? = null
    ): String {
        var text = base.trim()
        if (!hint.isNullOrBlank()) text += "\n" + hint.trim()
        if (retry) text += "\n" + RETRY_HINT.trim()
        return text
    }

    internal fun buildPayload(
        cfg: AiConfig,
        system: String,
        userContent: Any,
        maxTokens: Int
    ): JSONObject = JSONObject().apply {
        put("model", cfg.model)
        put(
            "messages", JSONArray().apply {
                put(JSONObject().apply {
                    put("role", "system")
                    put("content", system)
                })
                put(JSONObject().apply {
                    put("role", "user")
                    put("content", userContent)
                })
            }
        )
        put("temperature", 0)
        // 0 表示不限制：交给服务端默认上限，和直接聊天一致。
        if (maxTokens > 0) put("max_tokens", maxTokens)
        if (cfg.reasoningEffort.isNotBlank()) {
            put("reasoning", JSONObject().put("effort", cfg.reasoningEffort))
        }
    }

    /** 解析非流式响应体。 */
    internal fun parseReply(body: String): Reply {
        val root = runCatching { JSONObject(body) }.getOrElse { throw AiException("返回格式异常") }
        root.optJSONObject("error")?.optString("message")?.takeIf { it.isNotBlank() }?.let {
            throw AiException(it)
        }
        val choice = root.optJSONArray("choices")?.optJSONObject(0)
            ?: throw AiException("返回格式异常：缺少 choices")
        val message = choice.optJSONObject("message")
            ?: throw AiException("返回格式异常：缺少 message")
        val content = messageText(message).trim()
        val reasoning = messageText(message, "reasoning_content")
            .ifBlank { messageText(message, "reasoning") }
            .trim()
        val usage = root.optJSONObject("usage")
        val completion = usage?.optInt("completion_tokens") ?: 0
        val reasonTokens = usage?.optJSONObject("completion_tokens_details")
            ?.optInt("reasoning_tokens")
            ?: usage?.optInt("reasoning_tokens")
            ?: 0
        return Reply(
            content = content,
            finish = choice.optString("finish_reason"),
            reasoning = reasoning,
            reasoningTokens = if (reasonTokens > 0) reasonTokens else estimateTokens(reasoning),
            completionTokens = if (completion > 0) completion else estimateTokens(content)
        )
    }

    /**
     * 粗略 token 估算：CJK 字符约 1 token/字，其余按 4 字符 1 token。
     * 仅用于流式过程中 `usage` 还没到达时的显示。
     */
    internal fun estimateTokens(text: CharSequence): Int {
        if (text.isEmpty()) return 0
        var cjk = 0
        var other = 0
        for (ch in text) {
            if (ch.code in 0x4E00..0x9FFF || ch.code in 0x3400..0x4DBF ||
                ch.code in 0x3000..0x303F || ch.code in 0xFF00..0xFFEF
            ) {
                cjk++
            } else {
                other++
            }
        }
        return cjk + (other + 3) / 4
    }

    private fun messageText(obj: JSONObject?, key: String = "content"): String {
        if (obj == null) return ""
        return when (val v = obj.opt(key)) {
            is String -> v
            is JSONArray -> buildString {
                for (i in 0 until v.length()) {
                    v.optJSONObject(i)?.optString("text")?.let(::append)
                }
            }
            else -> ""
        }
    }

    // ---------------- 模型清单 ----------------

    data class AiModel(
        val id: String,
        val displayName: String = id,
        val image: Boolean = false,
        val reasoning: Boolean = false,
        val reasoningLevels: List<String> = emptyList(),
        val maxOutputTokens: Int? = null
    )

    fun modelsUrl(baseUrl: String): String {
        val b = baseUrl.trim().trimEnd('/')
        return when {
            b.endsWith("/models") -> b
            b.endsWith("/chat/completions") -> b.removeSuffix("/chat/completions") + "/models"
            b.endsWith("/completions") -> b.removeSuffix("/completions") + "/models"
            else -> "$b/models"
        }
    }

    fun listModels(cfg: AiConfig): List<AiModel> {
        if (!cfg.enabled) throw AiException("未配置大模型密钥")
        val (code, body) = get(modelsUrl(cfg.baseUrl), cfg)
        if (code !in 200..299) throw httpError(code, body)
        return parseModels(body)
    }

    internal fun parseModels(body: String): List<AiModel> {
        val root = runCatching { JSONObject(body) }.getOrElse { throw AiException("模型列表格式异常") }
        root.optJSONObject("error")?.optString("message")?.takeIf { it.isNotBlank() }?.let {
            throw AiException(it)
        }
        val arr = root.optJSONArray("data") ?: root.optJSONArray("models")
            ?: throw AiException("模型列表格式异常：缺少 data")
        val out = ArrayList<AiModel>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id").ifBlank { o.optString("name") }
            if (id.isBlank()) continue
            val inputs = o.optJSONObject("modalities")?.optJSONArray("input")
            val image = inputs != null && (0 until inputs.length()).any { inputs.optString(it) == "image" }
            val levels = o.optJSONArray("supported_reasoning_levels")?.let { a ->
                (0 until a.length()).mapNotNull {
                    a.optJSONObject(it)?.optString("effort")?.takeIf(String::isNotBlank)
                }
            } ?: emptyList()
            out.add(
                AiModel(
                    id = id,
                    displayName = o.optString("display_name").ifBlank { id },
                    image = image,
                    reasoning = o.optBoolean("reasoning"),
                    reasoningLevels = levels,
                    maxOutputTokens = o.optInt("max_output_tokens").takeIf { it > 0 }
                )
            )
        }
        return out
    }

    // ---------------- HTTP ----------------

    private fun call(cfg: AiConfig, payload: JSONObject): Reply {
        var res = postRaw(cfg, payload, stream = false)
        if (res.first == 400 && payload.has("reasoning") && looksLikeUnsupportedParam(res.second)) {
            payload.remove("reasoning")
            res = postRaw(cfg, payload, stream = false)
        }
        if (res.first !in 200..299) throw httpError(res.first, res.second)
        return parseReply(res.second)
    }

    /**
     * 流式请求：逐行读 SSE，实时回传 `reasoning_content` 与 `content`。
     * 服务端若不支持流式而直接返回 JSON，则退回普通解析。
     */
    /**
     * 兼容不支持 `reasoning` / `stream_options` / `stream` 的 OpenAI 兼容服务：
     * 遇到“未知参数”类 400 时依次去掉可选字段重试。
     */
    private fun streamCallCompat(
        cfg: AiConfig,
        payload: JSONObject,
        onProgress: (reasoning: String, content: String, reasoningTokens: Int, completionTokens: Int) -> Unit
    ): Reply {
        var attempts = 0
        while (true) {
            try {
                return streamCall(cfg, payload, onProgress)
            } catch (e: AiException) {
                attempts++
                val m = e.message?.lowercase().orEmpty()
                val optionalError = "unknown" in m || "unrecognized" in m ||
                    "unsupported" in m || "extra" in m ||
                    "stream_options" in m || "reasoning" in m
                if (attempts > 3 || !optionalError) throw e
                when {
                    payload.has("reasoning") -> payload.remove("reasoning")
                    payload.has("stream_options") -> payload.remove("stream_options")
                    payload.has("stream") -> {
                        payload.remove("stream")
                        payload.remove("stream_options")
                        return call(cfg, payload)
                    }
                    else -> throw e
                }
            }
        }
    }

    private fun streamCall(
        cfg: AiConfig,
        payload: JSONObject,
        onProgress: (reasoning: String, content: String, reasoningTokens: Int, completionTokens: Int) -> Unit
    ): Reply {
        val conn = open(cfg, payload)
        activeConnection = conn
        conn.setRequestProperty("Accept", "text/event-stream")
        val startedAt = System.currentTimeMillis()
        try {
            conn.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            if (code !in 200..299) {
                val err = conn.errorStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
                throw httpError(code, err)
            }
            val reader = conn.inputStream.bufferedReader(Charsets.UTF_8)
            val firstLine = reader.readLine() ?: throw AiException("模型没有返回任何数据")
            if (!firstLine.trimStart().startsWith("data:") && firstLine.trimStart().startsWith("{")) {
                return parseReply(firstLine + reader.readText())
            }

            val content = StringBuilder()
            val reasoning = StringBuilder()
            var finish = ""
            var gotData = false
            var lastEmit = 0L
            var lastActivity = System.currentTimeMillis()
            var lastType = ""
            var reasoningTokens = 0
            var completionTokens = 0
            var line: String? = firstLine
            while (line != null) {
                if (System.currentTimeMillis() - startedAt > MAX_STREAM_MS) {
                    throw AiException("模型响应超过 ${MAX_STREAM_MS / 60000} 分钟，已停止。")
                }
                val l = line.trim()
                if (l.startsWith("data:")) {
                    val data = l.removePrefix("data:").trim()
                    if (data == "[DONE]") break
                    if (data.isNotEmpty()) {
                        val obj = runCatching { JSONObject(data) }.getOrNull()
                        if (obj != null) {
                            obj.optJSONObject("error")?.optString("message")
                                ?.takeIf { it.isNotBlank() }?.let { throw AiException(it) }
                            obj.optJSONObject("usage")?.let { usage ->
                                completionTokens = usage.optInt("completion_tokens", completionTokens)
                                val details = usage.optJSONObject("completion_tokens_details")
                                reasoningTokens = details?.optInt("reasoning_tokens", reasoningTokens)
                                    ?: usage.optInt("reasoning_tokens", reasoningTokens)
                            }
                            val choice = obj.optJSONArray("choices")?.optJSONObject(0)
                            val delta = choice?.optJSONObject("delta")
                            val r = messageText(delta, "reasoning_content")
                                .ifBlank { messageText(delta, "reasoning") }
                            val c = messageText(delta, "content")
                            if (r.isNotEmpty()) reasoning.append(r)
                            if (c.isNotEmpty()) content.append(c)
                            if (r.isNotEmpty() || c.isNotEmpty()) lastActivity = System.currentTimeMillis()
                            choice?.optString("finish_reason")?.takeIf { it.isNotBlank() }
                                ?.let { finish = it }
                            gotData = true
                            val now = System.currentTimeMillis()
                            if (now - lastEmit >= 120 && (r.isNotEmpty() || c.isNotEmpty())) {
                                lastEmit = now
                                onProgress(
                                    reasoning.toString(),
                                    content.toString(),
                                    if (reasoningTokens > 0) reasoningTokens else estimateTokens(reasoning),
                                    if (completionTokens > 0) completionTokens else estimateTokens(content)
                                )
                            }
                            // 有些网关在 finish_reason 后不再发 [DONE] 也不关连接；
                            // 继续读会一直阻塞，必须在 finish 后立即结束。
                            if (finish.isNotBlank()) break
                        }
                    }
                }
                line = reader.readLine()
            }
            if (!gotData) throw AiException("模型没有返回内容")
            if (reasoningTokens <= 0) reasoningTokens = estimateTokens(reasoning)
            if (completionTokens <= 0) completionTokens = estimateTokens(content)
            onProgress(reasoning.toString(), content.toString(), reasoningTokens, completionTokens)
            return Reply(
                content.toString().trim(),
                finish,
                reasoning.toString().trim(),
                reasoningTokens,
                completionTokens
            )
        } catch (e: AiException) {
            throw e
        } catch (e: IOException) {
            throw AiException(ioMessage(e), e)
        } finally {
            if (activeConnection === conn) activeConnection = null
            conn.disconnect()
        }
    }

    private fun open(cfg: AiConfig, payload: JSONObject): HttpURLConnection =
        openAt(cfg.baseUrl, cfg)

    private fun openAt(url: String, cfg: AiConfig): HttpURLConnection {
        requireSafeUrl(url)
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.requestMethod = "POST"
        conn.connectTimeout = 15000
        conn.readTimeout = READ_TIMEOUT_MS
        conn.doOutput = true
        conn.setRequestProperty("Content-Type", "application/json")
        if (cfg.apiKey.isNotBlank()) {
            conn.setRequestProperty("Authorization", "Bearer ${cfg.apiKey}")
        }
        return conn
    }

    private fun postRaw(
        cfg: AiConfig,
        payload: JSONObject,
        stream: Boolean
    ): Pair<Int, String> {
        val conn = open(cfg, payload)
        activeConnection = conn
        return try {
            conn.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            code to body
        } catch (e: IOException) {
            throw AiException(ioMessage(e), e)
        } finally {
            if (activeConnection === conn) activeConnection = null
            conn.disconnect()
        }
    }

    private fun get(url: String, cfg: AiConfig): Pair<Int, String> {
        requireSafeUrl(url)
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.requestMethod = "GET"
        conn.connectTimeout = 10000
        conn.readTimeout = 25000
        if (cfg.apiKey.isNotBlank()) {
            conn.setRequestProperty("Authorization", "Bearer ${cfg.apiKey}")
        }
        return try {
            val code = conn.responseCode
            val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            code to body
        } catch (e: IOException) {
            throw AiException(ioMessage(e), e)
        } finally {
            conn.disconnect()
        }
    }

    private fun looksLikeUnsupportedParam(body: String): Boolean {
        val l = body.lowercase()
        return "reasoning" in l || "unrecognized" in l || "unknown" in l || "extra" in l
    }

    private fun httpError(code: Int, body: String): AiException {
        val brief = runCatching {
            JSONObject(body).optJSONObject("error")?.optString("message")
        }.getOrNull()
        return AiException(brief?.takeIf { it.isNotBlank() } ?: "请求失败：HTTP $code")
    }

    private fun ioMessage(e: IOException): String = when (e) {
        is java.net.SocketTimeoutException ->
            "模型 ${READ_TIMEOUT_MS / 1000} 秒没有返回任何数据，可能卡住了。可点「取消」后重试或换模型。"
        else -> "无法连接大模型服务：${e.message}"
    }

    fun mimeOf(bytes: ByteArray): String = when {
        bytes.size > 3 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() -> "image/jpeg"
        bytes.size > 8 && bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() -> "image/png"
        bytes.size > 12 && bytes[8] == 'W'.code.toByte() -> "image/webp"
        else -> "image/jpeg"
    }
}
