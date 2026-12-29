package com.wangzan101.mika.core.reflex.live

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import kotlinx.serialization.json.add

/** What the voice server tells the phone. Sound comes separately, as binary frames of Opus. */
sealed interface LiveEvent {
    data class Hello(val session: String, val sampleRate: Int) : LiveEvent
    /** What the server understood the person to say. */
    data class Heard(val text: String) : LiveEvent
    data object SpeakStart : LiveEvent
    data class Sentence(val text: String) : LiveEvent
    data object SpeakStop : LiveEvent
    /** The server asks what this phone can do ([method] "initialize" or "tools/list"). */
    data class Ask(val id: JsonElement, val method: String, val vision: LiveVision? = null) : LiveEvent
    data class Call(val id: JsonElement, val name: String, val args: JsonObject) : LiveEvent
    /** The server refuses or cannot go on; [why] is for the log. */
    data class Trouble(val why: String) : LiveEvent
    data object Goodbye : LiveEvent
}

/**
 * The open XiaoZhi voice protocol (WebSocket, protocol version 1) as Vela speaks it: the phone sends the microphone as Opus,
 * the server does the hearing, thinking and speaking and calls the phone's own commands ([LiveCommands]) on the way. Any
 * server that speaks it will do, the public one or one of our own: only the address differs ([LiveAccess]).
 */
object LiveProtocol {
    const val IN_RATE = 16_000
    const val FRAME_MS = 20
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun hello(): String = buildJsonObject {
        put("type", "hello"); put("version", 1); put("transport", "websocket")
        putJsonObject("features") { put("mcp", true) }
        putJsonObject("audio_params") { put("format", "opus"); put("sample_rate", IN_RATE); put("channels", 1); put("frame_duration", FRAME_MS) }
    }.toString()

    /**
     * From now on the phone sends sound, until [stopListening]. Only the phone ends a turn ([LiveTurn]): with the server deciding
     * as well ("auto") both did, and out of the silence in between it wrote a second sentence ("Được") and dropped its answer,
     * 5 times in 10.
     */
    fun listen(session: String): String = state(session, "start") { put("mode", "manual") }
    fun stopListening(session: String): String = state(session, "stop") {}
    fun abort(session: String): String = buildJsonObject { put("session_id", session); put("type", "abort") }.toString()

    private fun state(session: String, state: String, more: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit) =
        buildJsonObject { put("session_id", session); put("type", "listen"); put("state", state); more() }.toString()

    private fun reply(session: String, id: JsonElement, body: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit): String = buildJsonObject {
        put("session_id", session); put("type", "mcp")
        putJsonObject("payload") { put("jsonrpc", "2.0"); put("id", id); body() }
    }.toString()

    fun answer(session: String, ask: LiveEvent.Ask, tools: JsonArray): String = reply(session, ask.id) {
        when (ask.method) {
            "initialize" -> putJsonObject("result") {
                put("protocolVersion", "2024-11-05")
                putJsonObject("capabilities") { putJsonObject("tools") {} }
                putJsonObject("serverInfo") { put("name", "vela"); put("version", "1") }
            }
            "tools/list" -> putJsonObject("result") { put("tools", tools) }
            else -> putJsonObject("error") { put("code", -32601); put("message", "Method not found") }
        }
    }

    fun result(session: String, id: JsonElement, text: String, failed: Boolean): String = reply(session, id) {
        putJsonObject("result") {
            putJsonArray("content") { add(buildJsonObject { put("type", "text"); put("text", text.take(MAX_RESULT)) }) }
            put("isError", failed)
        }
    }

    /** Null for anything Vela has no use for (emotions, notifications, broken messages). */
    fun read(text: String): LiveEvent? {
        val o = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return null
        return when (o.str("type")) {
            "hello" -> LiveEvent.Hello(o.str("session_id").orEmpty(), (o["audio_params"] as? JsonObject)?.get("sample_rate")?.let { (it as? JsonPrimitive)?.intOrNull } ?: 24_000)
            "stt" -> LiveEvent.Heard(o.str("text").orEmpty().trim())
            "tts" -> when (o.str("state")) {
                "start" -> LiveEvent.SpeakStart
                "stop" -> LiveEvent.SpeakStop
                "sentence_start" -> spoken(o.str("text").orEmpty())?.let(LiveEvent::Sentence)
                else -> null
            }
            "goodbye" -> LiveEvent.Goodbye
            "alert" -> LiveEvent.Trouble(o.str("message").orEmpty().take(200))
            "mcp" -> (o["payload"] as? JsonObject)?.let(::request)
            else -> null
        }
    }

    private fun request(p: JsonObject): LiveEvent? {
        val id = p["id"]?.takeIf { it is JsonPrimitive && it.contentOrNull != null } ?: return null
        val method = p.str("method") ?: return null
        if (method != "tools/call") return LiveEvent.Ask(id, method, vision(p["params"] as? JsonObject))
        val params = p["params"] as? JsonObject ?: return null
        return LiveEvent.Call(id, params.str("name") ?: return null, params["arguments"] as? JsonObject ?: JsonObject(emptyMap()))
    }

    /** The server's eye. A photo of somebody's papers never goes over an open line, even where the server gives such an address. */
    private fun vision(params: JsonObject?): LiveVision? {
        val v = (params?.get("capabilities") as? JsonObject)?.get("vision") as? JsonObject ?: return null
        val url = v.str("url")?.trim().orEmpty()
        val safe = if (url.startsWith("http://") && !LiveAccess.isHome(url)) "https://" + url.removePrefix("http://") else url
        return if (safe.startsWith("https://") || safe.startsWith("http://")) LiveVision(safe, v.str("token").orEmpty()) else null
    }

    /** "% goi_nguoi_than..." only announces a command, and a smiley is for a screen with a face: neither is speech. */
    private fun spoken(text: String): String? =
        text.trim().takeUnless { it.startsWith("%") }?.replace(FACES, "")?.trim()?.takeIf { it.isNotEmpty() }

    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

    private val FACES = Regex("[\\x{1F000}-\\x{1FAFF}\\x{2600}-\\x{27BF}\\x{FE0F}]")
    private const val MAX_RESULT = 2_200
}

/** Where to connect and as whom, as the server's "OTA" address answers it. */
sealed interface LiveAccess {
    data class Ready(val url: String, val token: String) : LiveAccess
    /** This phone is not known to the account yet: someone has to enter [code] in the server's console once. */
    data class NeedsCode(val code: String) : LiveAccess
    data object Unusable : LiveAccess

    companion object {
        const val PUBLIC_SERVER = "https://api.tenclass.net/xiaozhi/ota/"

        fun question(device: String, client: String, version: String): String = buildJsonObject {
            put("version", 2); put("language", "vi-VN"); put("mac_address", device); put("uuid", client)
            putJsonObject("application") { put("name", "vela"); put("version", version) }
            putJsonObject("board") { put("type", "vela-android"); put("name", "vela-android"); put("mac", device) }
        }.toString()

        fun read(text: String): LiveAccess {
            val o = runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return Unusable
            fun at(a: String, b: String) = ((o[a] as? JsonObject)?.get(b) as? JsonPrimitive)?.contentOrNull.orEmpty()
            at("activation", "code").takeIf { it.isNotBlank() }?.let { return NeedsCode(it) }
            val url = at("websocket", "url")
            // the microphone never goes over an open line; a server on the same machine or home network is the exception
            if (!url.startsWith("wss://") && !(url.startsWith("ws://") && isHome(url))) return Unusable
            return Ready(url, at("websocket", "token"))
        }

        internal fun isHome(url: String) = Regex("^(?:ws|http)://(localhost|(127\\.\\d+|10\\.\\d+|192\\.168|172\\.(1[6-9]|2\\d|3[01]))\\.\\d+\\.\\d+)(:\\d+)?(/|$)").containsMatchIn(url)

        /** How the token goes into the Authorization header. */
        fun header(token: String): String = if (token.isBlank() || ' ' in token) token else "Bearer $token"
    }
}
