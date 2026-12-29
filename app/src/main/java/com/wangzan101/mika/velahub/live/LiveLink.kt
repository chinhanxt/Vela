package com.wangzan101.mika.velahub.live

import com.wangzan101.mika.core.reflex.live.LiveAccess
import com.wangzan101.mika.core.reflex.live.LiveCommands
import com.wangzan101.mika.core.reflex.live.LiveEvent
import com.wangzan101.mika.core.reflex.live.LiveProtocol
import com.wangzan101.mika.core.reflex.live.LiveVision
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString

/** Something from the server: a message or a packet of its voice. */
internal sealed interface LiveNews {
    data class Said(val event: LiveEvent) : LiveNews
    class Voice(val packet: ByteArray) : LiveNews
}

/** One open line to a voice server ([LiveProtocol]). [news] closes when the line does. */
internal class LiveLink private constructor() : WebSocketListener(), AutoCloseable {
    val news = Channel<LiveNews>(Channel.UNLIMITED)
    private val hello = CompletableDeferred<LiveEvent.Hello>()
    private lateinit var socket: WebSocket
    lateinit var session: String
        private set
    var rate = 24_000
        private set

    /** Where this server looks at pictures; null when it has no eye. */
    @Volatile var vision: LiveVision? = null
        private set

    fun send(message: String) = socket.send(message)

    /** Dropped rather than queued once the line is too slow to keep up: old sound is of no use. */
    fun sound(packet: ByteArray) { if (socket.queueSize() < MOST_WAITING) socket.send(packet.toByteString()) }

    override fun onMessage(webSocket: WebSocket, text: String) {
        val e = LiveProtocol.read(text) ?: return
        when (e) {
            is LiveEvent.Hello -> { session = e.session; rate = e.sampleRate; hello.complete(e) }
            // what this phone can do is told at once, also while nobody talks yet: the first sentence then finds everything ready
            is LiveEvent.Ask -> { e.vision?.let { vision = it }; if (::session.isInitialized) webSocket.send(LiveProtocol.answer(session, e, LiveCommands.tools)) }
            else -> news.trySend(LiveNews.Said(e))
        }
    }
    override fun onMessage(webSocket: WebSocket, bytes: ByteString) { news.trySend(LiveNews.Voice(bytes.toByteArray())) }
    override fun onClosing(webSocket: WebSocket, code: Int, reason: String) { webSocket.close(1000, null); over(null) }
    override fun onClosed(webSocket: WebSocket, code: Int, reason: String) = over(null)
    override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) = over(IOException("live line: ${t.javaClass.simpleName} ${response?.code ?: ""}".trim()))

    /** The line is gone; a spare one is then thrown away. */
    @Volatile var closed = false
        private set

    private fun over(why: IOException?) {
        closed = true
        hello.completeExceptionally(why ?: IOException("live line closed"))
        news.close(why)
    }

    override fun close() { closed = true; if (::socket.isInitialized) socket.close(1000, null); news.close() }

    companion object {
        private const val MOST_WAITING = 64_000L
        private const val OPEN_MS = 6_000L
        private const val SEE_S = 12L
        private val http by lazy {
            OkHttpClient.Builder().connectTimeout(4, TimeUnit.SECONDS).readTimeout(8, TimeUnit.SECONDS).pingInterval(15, TimeUnit.SECONDS).followRedirects(false).build()
        }
        private val JSON = "application/json".toMediaType()

        /** Asks [server] where this phone should connect. */
        suspend fun access(server: String, device: String, client: String, version: String): LiveAccess = withContext(Dispatchers.IO) {
            val r = Request.Builder().url(server).header("Device-Id", device).header("Client-Id", client).header("User-Agent", "vela-android/$version")
                .header("Accept-Language", "vi-VN").header("Activation-Version", "1").post(LiveAccess.question(device, client, version).toRequestBody(JSON)).build()
            http.newCall(r).execute().use { if (it.isSuccessful) LiveAccess.read(it.body?.string().orEmpty()) else throw IOException("live server ${it.code}") }
        }

        /** What the server sees on [jpeg]; null when it could not say. */
        suspend fun see(at: LiveVision, device: String, client: String, jpeg: ByteArray, question: String): String? = withContext(Dispatchers.IO) {
            val body = MultipartBody.Builder().setType(MultipartBody.FORM).addFormDataPart("question", question)
                .addFormDataPart("file", "camera.jpg", jpeg.toRequestBody("image/jpeg".toMediaType())).build()
            val r = Request.Builder().url(at.url).header("Device-Id", device).header("Client-Id", client)
                .apply { LiveAccess.header(at.token).takeIf { it.isNotBlank() }?.let { header("Authorization", it) } }.post(body).build()
            http.newBuilder().readTimeout(SEE_S, TimeUnit.SECONDS).build().newCall(r).execute().use { a ->
                val o = runCatching { Json.parseToJsonElement(a.body?.string().orEmpty()).jsonObject }.getOrNull()
                if (!a.isSuccessful || (o?.get("success") as? JsonPrimitive)?.booleanOrNull == false) throw IOException("the server's eye: ${a.code}")
                (o?.get("text") as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
            }
        }

        suspend fun open(to: LiveAccess.Ready, device: String, client: String): LiveLink {
            val link = LiveLink()
            val r = Request.Builder().url(to.url).header("Protocol-Version", "1").header("Device-Id", device).header("Client-Id", client)
                .apply { LiveAccess.header(to.token).takeIf { it.isNotBlank() }?.let { header("Authorization", it) } }.build()
            // sound is read for as long as the talk lasts, so silence on the line is no error; the pings watch it
            link.socket = http.newBuilder().readTimeout(0, TimeUnit.SECONDS).build().newWebSocket(r, link)
            try {
                link.socket.send(LiveProtocol.hello())
                withTimeout(OPEN_MS) { link.hello.await() }
                return link
            } catch (e: Throwable) {
                link.socket.cancel()
                throw e
            }
        }
    }
}
