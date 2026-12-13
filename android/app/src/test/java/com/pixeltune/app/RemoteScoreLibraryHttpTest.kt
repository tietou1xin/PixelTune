package com.pixeltune.app

import com.pixeltune.app.data.RemoteScoreLibraryClient
import com.pixeltune.app.data.ScoreLibraryConfig
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.BufferedOutputStream
import java.net.ServerSocket
import kotlin.concurrent.thread

/** 用本地 HTTP 服务器模拟 Gitee raw：验证目录下载、JSON 解析、URL 拼接与 MIDI 下载。 */
class RemoteScoreLibraryHttpTest {

    private lateinit var server: ServerSocket
    private var base = ""
    @Volatile private var running = true
    private var worker: Thread? = null

    private val catalog = """
        [{"title":"Frère Jacques","composer":"Traditional French","categories":["nursery rhyme"],
          "description":"round","file":"frere-jacques.mid",
          "provenance":{"license":"CC0-1.0"}}]
    """.trimIndent()

    private val midi = byteArrayOf(0x4D, 0x54, 0x68, 0x64, 0x00, 0x00, 0x00, 0x06)

    @Before
    fun setUp() {
        RemoteScoreLibraryClient.clearCacheForTest()
        server = ServerSocket(0, 20, java.net.InetAddress.getByName("127.0.0.1"))
        base = "http://127.0.0.1:${server.localPort}/raw/main/"
        worker = thread(isDaemon = true) {
            while (running) {
                val socket = runCatching { server.accept() }.getOrNull() ?: break
                runCatching {
                    val reader = socket.getInputStream().bufferedReader()
                    val request = reader.readLine() ?: return@runCatching
                    val path = request.split(' ').getOrNull(1) ?: ""
                    val body = when {
                        path.contains("/catalog.json") -> catalog.toByteArray()
                        path.contains("/midi/frere-jacques.mid") -> midi
                        else -> ByteArray(0)
                    }
                    val status = if (body.isEmpty()) "404 Not Found" else "200 OK"
                    val out = BufferedOutputStream(socket.getOutputStream())
                    out.write("HTTP/1.1 $status\r\n".toByteArray())
                    out.write("Content-Type: application/octet-stream\r\n".toByteArray())
                    out.write("Content-Length: ${body.size}\r\n".toByteArray())
                    out.write("Connection: close\r\n\r\n".toByteArray())
                    out.write(body)
                    out.flush()
                }
                runCatching { socket.close() }
            }
        }
    }

    @After
    fun tearDown() {
        running = false
        runCatching { server.close() }
        worker?.join(1000)
        RemoteScoreLibraryClient.clearCacheForTest()
    }

    private fun config(token: String = "") = ScoreLibraryConfig(
        enabled = true,
        catalogUrl = base + "catalog.json",
        midiBaseUrl = base + "midi/",
        token = token
    )

    @Test
    fun downloadsCatalogThenMidi() {
        val hits = RemoteScoreLibraryClient.search("jacques", config())
        assertEquals(1, hits.size)
        assertEquals("Gitee 乐谱库", hits[0].source)
        assertTrue(hits[0].midiUrl.endsWith("/raw/main/midi/frere-jacques.mid"))
        assertArrayEquals(midi, RemoteScoreLibraryClient.downloadMidi(hits[0], config()))
    }

    @Test
    fun tokenIsAddedAsAccessToken() {
        val withToken = config(token = "abc 123")
        val h = RemoteScoreLibraryClient.search("jacques", withToken)
        assertEquals(1, h.size)
        assertTrue(h[0].midiUrl, h[0].midiUrl.contains("access_token=abc+123"))
    }
}
