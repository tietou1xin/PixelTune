package com.pixeltune.app.data

import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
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
 */
object AiScoreClient {

    class AiException(message: String, cause: Throwable? = null) : Exception(message, cause)

    private const val PROMPT = """
你是一个简谱（数字谱）识别器。请把图片中的简谱转换成纯文本简谱，规则：
- 音级用 1 2 3 4 5 6 7，休止用 0；
- 数字上方的点表示高八度，用 ' 表示；下方的点表示低八度，用 , 表示（可重复）；
- 数字下方的横线表示减时：一条 _ 表示八分音符，两条 __ 表示十六分音符；
- 数字后加 - 表示延长一拍，加 . 表示附点；
- 小节线用 |；反复记号请展开成实际演奏顺序，不要输出 :||；
- 不要输出歌词、歌名、作者、速度术语或任何解释；
- 如果图上有调性和速度（例如 1=#G、♩=88），在开头写成两行：key=G# 与 bpm=88；
- 只输出简谱文本本身，不要 Markdown 代码块；
- 看不清的音请按最接近的音输出，宁可留空也不要凭感觉补旋律。
"""

    fun recognize(imageBytes: ByteArray, mime: String, cfg: AiConfig): String {
        if (!cfg.enabled) throw AiException("未配置大模型密钥")
        val b64 = Base64.encodeToString(imageBytes, Base64.NO_WRAP)
        val payload = JSONObject().apply {
            put("model", cfg.model)
            put(
                "messages", JSONArray().apply {
                    put(JSONObject().apply {
                        put("role", "system")
                        put("content", PROMPT.trim())
                    })
                    put(JSONObject().apply {
                        put("role", "user")
                        put(
                            "content", JSONArray().apply {
                                put(JSONObject().apply {
                                    put("type", "text")
                                    put("text", "识别这张简谱图片，输出简谱文本。")
                                })
                                put(JSONObject().apply {
                                    put("type", "image_url")
                                    put("image_url", JSONObject().put("url", "data:$mime;base64,$b64"))
                                })
                            }
                        )
                    })
                }
            )
            put("temperature", 0)
            put("max_tokens", 4000)
        }

        val conn = URL(cfg.baseUrl).openConnection() as HttpURLConnection
        conn.requestMethod = "POST"
        conn.connectTimeout = 15000
        conn.readTimeout = 90000
        conn.doOutput = true
        conn.setRequestProperty("Content-Type", "application/json")
        if (cfg.apiKey.isNotBlank()) {
            conn.setRequestProperty("Authorization", "Bearer ${cfg.apiKey}")
        }

        try {
            conn.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            if (code !in 200..299) {
                val brief = runCatching {
                    JSONObject(body).optJSONObject("error")?.optString("message")
                }.getOrNull()
                throw AiException(brief?.takeIf { it.isNotBlank() } ?: "请求失败：HTTP $code")
            }
            val content = runCatching {
                JSONObject(body)
                    .getJSONArray("choices").getJSONObject(0)
                    .getJSONObject("message").getString("content")
            }.getOrElse { throw AiException("返回格式异常") }
            if (content.isBlank()) {
                throw AiException("模型没有返回内容：请确认该模型支持图片输入")
            }
            return clean(content)
        } catch (e: AiException) {
            throw e
        } catch (e: IOException) {
            throw AiException("无法连接大模型服务：${e.message}", e)
        } finally {
            conn.disconnect()
        }
    }

    /** 去掉代码块围栏与解释性文字，只保留简谱行。 */
    fun clean(raw: String): String {
        var t = raw.trim()
        t = t.removePrefix("```").let { if (it.endsWith("```")) it.dropLast(3) else it }
        val lines = t.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val jianpu = lines.filter { line ->
            val l = line.lowercase()
            val header = l.startsWith("key") || l.startsWith("bpm") || l.startsWith("time") || l.startsWith("1=")
            val hasDigit = line.any { it.isDigit() }
            val badRatio = line.count { it.isLetter() && it.lowercaseChar() !in "keybpms" } > 3
            (hasDigit || header) && !badRatio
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
        val payload = JSONObject().apply {
            put("model", cfg.model)
            put(
                "messages", JSONArray().apply {
                    put(JSONObject().put("role", "system").put("content", REFINE_PROMPT.trim()))
                    put(JSONObject().put("role", "user").put("content", text))
                }
            )
            put("temperature", 0)
            put("max_tokens", 4000)
        }
        val body = post(cfg, payload)
        val content = runCatching {
            JSONObject(body).getJSONArray("choices").getJSONObject(0)
                .getJSONObject("message").getString("content")
        }.getOrElse { throw AiException("返回格式异常") }
        return clean(content)
    }

    private fun post(cfg: AiConfig, payload: JSONObject): String {
        val conn = URL(cfg.baseUrl).openConnection() as HttpURLConnection
        conn.requestMethod = "POST"
        conn.connectTimeout = 15000
        conn.readTimeout = 90000
        conn.doOutput = true
        conn.setRequestProperty("Content-Type", "application/json")
        if (cfg.apiKey.isNotBlank()) {
            conn.setRequestProperty("Authorization", "Bearer " + cfg.apiKey)
        }
        try {
            conn.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            if (code !in 200..299) {
                val brief = runCatching {
                    JSONObject(body).optJSONObject("error")?.optString("message")
                }.getOrNull()
                throw AiException(brief?.takeIf { it.isNotBlank() } ?: "请求失败：HTTP " + code)
            }
            return body
        } catch (e: AiException) {
            throw e
        } catch (e: IOException) {
            throw AiException("无法连接大模型服务：" + (e.message ?: ""), e)
        } finally {
            conn.disconnect()
        }
    }

    fun mimeOf(bytes: ByteArray): String = when {
        bytes.size > 3 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() -> "image/jpeg"
        bytes.size > 8 && bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() -> "image/png"
        bytes.size > 12 && bytes[8] == 'W'.code.toByte() -> "image/webp"
        else -> "image/jpeg"
    }
}
