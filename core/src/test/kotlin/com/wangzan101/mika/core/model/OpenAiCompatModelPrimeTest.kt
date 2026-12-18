package com.wangzan101.mika.core.model

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class OpenAiCompatModelPrimeTest {
    private lateinit var server: MockWebServer

    @Before fun setUp() { server = MockWebServer().also { it.start() } }
    @After fun tearDown() { server.shutdown() }

    private val user = listOf(Message(Role.User, listOf(Part.Text("hi")), Author.Mika))
    private val tools = listOf(ToolSpec("phone_tap", "d", """{"type":"object"}"""))
    private fun model(maxOutput: Int? = null): OpenAiCompatModel = OpenAiCompatModel(
        server.url("/v1").toString().trimEnd('/'), "sk-x", "m",
        Capabilities(true, false, 32000, false, maxOutputTokens = maxOutput), OkHttpClient(),
    )
    private fun ok() = MockResponse().setHeader("Content-Type", "application/json")
        .setBody("""{"choices":[{"message":{"content":"x"}}]}""")
    private fun body(): JsonObject = Json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject

    @Test fun primeSendsTheSameBodyAsCompleteButOneTokenAndNoStream() = runTest {
        for (maxOutput in listOf(null, 4096)) {
            server.enqueue(ok()); server.enqueue(ok())
            val m = model(maxOutput)
            m.complete("sys", user, tools)
            val real = body()
            (m as PrimableChatModel).prime("sys", user, tools)
            val primed = body()
            assertEquals(JsonPrimitive(1), primed["max_tokens"])
            assertEquals(JsonPrimitive(false), primed["stream"])
            assertEquals(real - "max_tokens" - "stream", primed - "max_tokens" - "stream")
        }
    }

    @Test fun primeSendsTheKey() = runTest {
        server.enqueue(ok())
        model().prime("sys", user, tools)
        assertEquals("Bearer sk-x", server.takeRequest().getHeader("Authorization"))
    }

    @Test fun primeSwallowsNetworkAndHttpErrors() = runTest {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START))
        server.enqueue(MockResponse().setResponseCode(500).setBody("boom"))
        model().prime("sys", user, tools)
        model().prime("sys", user, tools)
        assertEquals(2, server.requestCount)
        assertTrue(true)
    }
}

private operator fun JsonObject.minus(key: String): JsonObject = JsonObject(this.filterKeys { it != key })
