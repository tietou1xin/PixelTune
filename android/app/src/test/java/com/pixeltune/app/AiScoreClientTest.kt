package com.pixeltune.app

import com.pixeltune.app.data.AiConfig
import com.pixeltune.app.data.AiScoreClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 大模型识谱：响应清洗逻辑（纯函数，不依赖网络与密钥）。 */
class AiScoreClientTest {

    @Test
    fun `strips code fences and explanation`() {
        val raw = """
            好的，图片中的简谱如下：

            ```text
            key=Bb
            bpm=130
            1- 7,__ 7,__ | 5,__ 5,__ 1_ |
            ```

            希望有帮助！
        """.trimIndent()
        val got = AiScoreClient.clean(raw)
        val lines = got.lines()
        assertTrue(lines.contains("key=Bb"))
        assertTrue(lines.contains("bpm=130"))
        assertTrue(lines.any { it.startsWith("1-") })
        assertTrue("不应包含解释性中文", lines.none { "希望" in it })
        assertTrue("不应残留围栏", !got.contains("```"))
    }

    @Test
    fun `keeps plain jianpu unchanged`() {
        val raw = "key=C\nbpm=100\n1 2 3 4 | 5 6 7 1' |"
        assertEquals(raw, AiScoreClient.clean(raw))
    }

    @Test
    fun `mime detection`() {
        assertEquals("image/png", AiScoreClient.mimeOf(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0, 0, 0, 0, 0, 0, 0, 0)))
        assertEquals("image/jpeg", AiScoreClient.mimeOf(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0, 0)))
        assertEquals("image/jpeg", AiScoreClient.mimeOf(byteArrayOf(1, 2, 3)))
    }

    @Test
    fun `detects reasoning-only truncated reply`() {
        // Magpie 网关在推理吃掉全部预算时的真实形状
        val body = """
            {"choices":[{"finish_reason":"length","message":{
              "content":"","reasoning_content":"先看第一小节……再数下划线……"}}],
             "usage":{"completion_tokens":4000}}
        """.trimIndent()
        val r = AiScoreClient.parseReply(body)
        assertEquals("", r.content)
        assertTrue(r.truncated)
        assertTrue(r.reasoned)
    }

    @Test
    fun `reads normal content and finish reason`() {
        val body = """
            {"choices":[{"finish_reason":"stop","message":{"content":"key=C\n1 2 3 |"}}]}
        """.trimIndent()
        val r = AiScoreClient.parseReply(body)
        assertEquals("key=C\n1 2 3 |", r.content)
        assertTrue(!r.truncated)
        assertTrue(!r.reasoned)
    }

    @Test
    fun `surfaces gateway error inside http 200`() {
        val body = """{"error":{"message":"no API key was sent"}}"""
        val ex = runCatching { AiScoreClient.parseReply(body) }.exceptionOrNull()
        assertTrue(ex is AiScoreClient.AiException)
        assertTrue(ex?.message.orEmpty().contains("no API key"))
    }

    @Test
    fun `payload carries model max tokens and image part`() {
        val cfg = AiConfig(model = "acme/vision-model", apiKey = "k",
            maxTokens = 12000, reasoningEffort = "")
        val user = org.json.JSONArray().put(
            org.json.JSONObject().put("type", "text").put("text", "识别这张简谱图片")
        )
        val p = AiScoreClient.buildPayload(cfg, "sys", user, cfg.maxTokens)
        assertEquals("acme/vision-model", p.getString("model"))
        assertEquals(12000, p.getInt("max_tokens"))
        assertTrue(!p.has("reasoning"))
        assertEquals(2, p.getJSONArray("messages").length())
        assertEquals("system", p.getJSONArray("messages").getJSONObject(0).getString("role"))
    }

    @Test
    fun `payload includes reasoning effort when configured`() {
        val cfg = AiConfig(apiKey = "k", reasoningEffort = "low")
        val p = AiScoreClient.buildPayload(cfg, "sys", "1 2 3", 8000)
        assertEquals("low", p.getJSONObject("reasoning").getString("effort"))
    }

    @Test
    fun `payload omits reasoning when effort is blank`() {
        val cfg = AiConfig(apiKey = "k", reasoningEffort = "")
        val p = AiScoreClient.buildPayload(cfg, "sys", "1 2 3", 8000)
        assertTrue(!p.has("reasoning"))
    }

    @Test
    fun `models url derivation`() {
        assertEquals(
            "http://h:1/v1/models",
            AiScoreClient.modelsUrl("http://h:1/v1/chat/completions")
        )
        assertEquals("http://h:1/v1/models", AiScoreClient.modelsUrl("http://h:1/v1/"))
        assertEquals("http://h:1/v1/models", AiScoreClient.modelsUrl("http://h:1/v1/models"))
        assertEquals("http://h:1/models", AiScoreClient.modelsUrl("http://h:1"))
    }

    @Test
    fun `parses vision and reasoning metadata from model list`() {
        val body = """
            {"data":[
              {"id":"acme/vision-model","display_name":"Acme Vision",
               "modalities":{"input":["text","image"],"output":["text"]},"reasoning":true,
               "max_output_tokens":384000,
               "supported_reasoning_levels":[{"effort":"low"},{"effort":"high"},{"effort":"max"}]},
              {"id":"text-only","modalities":{"input":["text"]},"reasoning":false}
            ]}
        """.trimIndent()
        val models = AiScoreClient.parseModels(body)
        assertEquals(2, models.size)
        assertEquals(true, models[0].image)
        assertEquals(true, models[0].reasoning)
        assertEquals(listOf("low", "high", "max"), models[0].reasoningLevels)
        assertEquals(384000, models[0].maxOutputTokens)
        assertEquals(false, models[1].image)
        assertEquals("text-only", models[1].displayName)
    }

    @Test
    fun `parses ollama style models array`() {
        val models = AiScoreClient.parseModels("""{"models":[{"name":"qwen2.5vl:7b"}]}""")
        assertEquals(1, models.size)
        assertEquals("qwen2.5vl:7b", models[0].id)
    }

    @Test
    fun `payload omits max tokens when unlimited`() {
        val cfg = AiConfig(apiKey = "k")
        val p = AiScoreClient.buildPayload(cfg, "sys", "1 2 3", cfg.maxTokens)
        assertTrue(!p.has("max_tokens"))
    }

    @Test
    fun `responses url derivation`() {
        assertEquals(
            "http://h:1/v1/responses",
            AiScoreClient.responsesUrl("http://h:1/v1/chat/completions")
        )
        assertEquals("http://h:1/v1/responses", AiScoreClient.responsesUrl("http://h:1/v1"))
        assertEquals("http://h:1/v1/responses", AiScoreClient.responsesUrl("http://h:1/v1/responses"))
    }

    @Test
    fun `builds responses payload with instructions and input image`() {
        val cfg = AiConfig(apiKey = "k", reasoningEffort = "low", maxTokens = 0)
        val p = AiScoreClient.buildResponsesPayload(
            cfg, "sys", "识别", "data:image/jpeg;base64,AAAA", 0
        )
        assertEquals("sys", p.getString("instructions"))
        assertEquals("low", p.getJSONObject("reasoning").getString("effort"))
        assertTrue(p.getBoolean("stream"))
        assertTrue(!p.has("max_output_tokens"))
        val content = p.getJSONArray("input").getJSONObject(0).getJSONArray("content")
        assertEquals("input_text", content.getJSONObject(0).getString("type"))
        assertEquals("input_image", content.getJSONObject(1).getString("type"))
    }

    @Test
    fun `parses responses output and usage`() {
        val body = """ 
            {"status":"completed","output":[
              {"type":"reasoning","summary":[{"text":"先看谱面"}]},
              {"type":"message","content":[{"type":"output_text","text":"1 2 3"}]}
            ],"usage":{"output_tokens":10,"output_tokens_details":{"reasoning_tokens":4}}}
        """.trimIndent()
        val r = AiScoreClient.parseResponsesReply(body)
        assertEquals("1 2 3", r.content)
        assertEquals("先看谱面", r.reasoning)
        assertEquals(4, r.reasoningTokens)
        assertEquals(10, r.completionTokens)
    }

    @Test
    fun `default is unlimited to match normal chat`() {
        assertEquals(0, AiConfig.DEFAULT_MAX_TOKENS)
    }

    @Test
    fun `default reasoning is low`() {
        assertEquals("low", AiConfig.DEFAULT_REASONING)
    }

    @Test
    fun `estimates tokens for chinese and latin text`() {
        assertEquals(0, AiScoreClient.estimateTokens(""))
        assertEquals(4, AiScoreClient.estimateTokens("简谱识别"))
        assertTrue(AiScoreClient.estimateTokens("hello world") in 2..4)
    }

    @Test
    fun `cleartext is allowed for local and LAN hosts`() {
        listOf(
            "http://127.0.0.1:11434/v1/chat/completions",
            "http://localhost:1234/v1",
            "http://192.168.50.123:3425/v1/chat/completions",
            "http://10.0.0.8/v1",
            "http://172.16.3.4/v1",
            "http://[::1]:8080/v1",
            "http://studio.local/v1"
        ).forEach { AiScoreClient.requireSafeUrl(it) }
        // https 一律放行
        AiScoreClient.requireSafeUrl("https://api.openai.com/v1/chat/completions")
        AiScoreClient.requireSafeUrl("https://gitee.com/x/y/raw/main/catalog.json")
    }

    @Test
    fun `cleartext to public host is rejected`() {
        listOf(
            "http://api.example.com/v1/chat/completions",
            "http://8.8.8.8/v1",
            "http://192.169.1.1/v1",
            "http://172.32.0.1/v1"
        ).forEach { url ->
            var thrown = false
            try {
                AiScoreClient.requireSafeUrl(url)
            } catch (e: AiScoreClient.AiException) {
                thrown = true
            }
            assertTrue("应拒绝明文公网地址: $url", thrown)
        }
    }
}
