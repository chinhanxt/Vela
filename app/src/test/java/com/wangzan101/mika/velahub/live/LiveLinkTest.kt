package com.wangzan101.mika.velahub.live

import com.wangzan101.mika.core.reflex.live.LiveAccess
import com.wangzan101.mika.core.reflex.live.LiveEvent
import java.io.IOException
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.ByteString
import okio.ByteString.Companion.toByteString
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveLinkTest {
    private val server = MockWebServer()
    private val got = LinkedBlockingQueue<Any>()
    @After fun stop() = server.shutdown()

    private fun voiceServer(onHello: (WebSocket) -> Unit) = MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
        override fun onMessage(webSocket: WebSocket, text: String) { got += text; if ("\"hello\"" in text) onHello(webSocket) }
        override fun onMessage(webSocket: WebSocket, bytes: ByteString) { got += bytes.toByteArray() }
        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) { webSocket.close(1000, null) }
        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) = Unit
    })
    private val address get() = LiveAccess.Ready(server.url("/v1/").toString().replace("http", "ws"), "secret")

    @Test fun saysHelloAndBringsMessagesAndSound() = runBlocking {
        server.enqueue(voiceServer { it.send("""{"type":"hello","transport":"websocket","session_id":"s9","audio_params":{"sample_rate":16000}}"""); it.send("""{"type":"stt","text":"gọi con"}"""); it.send(byteArrayOf(1, 2, 3).toByteString()) })
        val link = LiveLink.open(address, "02:00:00:00:00:01", "client")
        assertEquals("s9" to 16_000, link.session to link.rate)
        assertEquals(LiveEvent.Heard("gọi con"), (link.news.receive() as LiveNews.Said).event)
        assertArrayEquals(byteArrayOf(1, 2, 3), (link.news.receive() as LiveNews.Voice).packet)
        link.sound(byteArrayOf(9))
        assertTrue("hello" in got.poll(2, TimeUnit.SECONDS) as String)
        assertArrayEquals(byteArrayOf(9), got.poll(2, TimeUnit.SECONDS) as ByteArray)
        val asked = server.takeRequest()
        assertEquals("Bearer secret", asked.getHeader("Authorization"))
        assertEquals("02:00:00:00:00:01", asked.getHeader("Device-Id"))
        link.close()
    }

    @Test fun aRefusedLineFailsInsteadOfWaiting() {
        server.enqueue(MockResponse().setResponseCode(401))
        assertThrows(IOException::class.java) { runBlocking { LiveLink.open(address, "d", "c") } }
    }

    @Test fun aServerThatHangsUpEndsTheNews() = runBlocking {
        server.enqueue(voiceServer { it.send("""{"type":"hello","session_id":"s"}"""); it.close(1000, null) })
        val link = LiveLink.open(address, "d", "c")
        var n = 0
        for (x in link.news) n++
        assertEquals(0, n)
    }

    @Test fun theAccountIsAskedAsThisPhone() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"activation":{"code":"654321"},"websocket":{"url":"wss://x/","token":"t"}}"""))
        assertEquals(LiveAccess.NeedsCode("654321"), LiveLink.access(server.url("/ota/").toString(), "02:aa", "client-1", "1.0"))
        val asked = server.takeRequest()
        assertEquals("client-1", asked.getHeader("Client-Id"))
        assertTrue("02:aa" in asked.body.readUtf8())
        server.enqueue(MockResponse().setResponseCode(503))
        assertThrows(IOException::class.java) { runBlocking { LiveLink.access(server.url("/ota/").toString(), "d", "c", "1") } }
        Unit
    }

    @Test fun aSilentLineTellsWhatThePhoneCanDoByItself() = runBlocking {
        server.enqueue(voiceServer {
            it.send("""{"type":"hello","session_id":"s"}""")
            it.send("""{"type":"mcp","session_id":"s","payload":{"jsonrpc":"2.0","id":1,"method":"initialize","params":{}}}""")
            it.send("""{"type":"mcp","session_id":"s","payload":{"jsonrpc":"2.0","id":2,"method":"tools/list","params":{"cursor":""}}}""")
        })
        val link = LiveLink.open(address, "d", "c")
        got.poll(2, TimeUnit.SECONDS)
        assertTrue("serverInfo" in got.poll(2, TimeUnit.SECONDS) as String)
        val told = got.poll(2, TimeUnit.SECONDS) as String
        assertTrue("goi_nguoi_than" in told && "thao_tac" in told)
        // nobody has said anything yet
        assertTrue(link.news.tryReceive().isFailure)
        assertTrue(!link.closed)
        link.close()
        assertTrue(link.closed)
    }
}
