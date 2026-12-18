package com.wangzan101.mika.core.agent

import com.wangzan101.mika.core.assembly.toolDispatcher
import com.wangzan101.mika.core.model.Author
import com.wangzan101.mika.core.model.Capabilities
import com.wangzan101.mika.core.model.ChatModel
import com.wangzan101.mika.core.model.Message
import com.wangzan101.mika.core.model.ModelReply
import com.wangzan101.mika.core.model.Part
import com.wangzan101.mika.core.model.PrimableChatModel
import com.wangzan101.mika.core.model.Role
import com.wangzan101.mika.core.model.ToolSpec
import com.wangzan101.mika.core.testing.answerReply
import com.wangzan101.mika.core.tool.FakeScreen
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** What [ModelCaller.primeNext] warms is exactly the start of the next real request. */
class ModelCallerPrimeTest {
    private class Request(val system: String, val messages: List<Message>, val tools: List<ToolSpec>)

    private class Recording : ChatModel, PrimableChatModel {
        override val capabilities = Capabilities(toolCalls = true, vision = false, contextTokens = 32_000, reasoning = false)
        override val name = "local"
        val primed = ArrayList<Request>()
        val asked = ArrayList<Request>()
        override suspend fun complete(system: String, messages: List<Message>, tools: List<ToolSpec>): ModelReply {
            asked += Request(system, messages, tools)
            return answerReply("ok")
        }
        override suspend fun prime(system: String, messages: List<Message>, tools: List<ToolSpec>) {
            primed += Request(system, messages, tools)
        }
    }

    private fun user(text: String) = Message(Role.User, listOf(Part.Text(text)), Author.User)
    private fun mika(text: String) = Message(Role.Assistant, listOf(Part.Text(text)), Author.Mika)
    private val specs = listOf(ToolSpec("tap", "Tap an element", """{"type":"object"}"""))

    @Test fun primedPromptIsAPrefixOfTheNextRequest() = runTest {
        val model = Recording()
        val caller = ModelCaller(model, toolDispatcher(FakeScreen()), null, SpeedFlags.OFF, RetryPolicy.NONE, {}, { 0 })
        caller.reset("You are Vela.")
        caller.promptTransform = { "$it\nplugin" }
        val history = listOf(user("mở Zalo"), mika("Đã mở Zalo."))
        caller.ask(history, specs, step = 1)

        caller.primeNext(history, specs)
        caller.ask(history + user("nhắn cho con gái"), specs, step = 2)

        val primed = model.primed.single()
        val next = model.asked.last()
        assertEquals(next.system, primed.system)
        assertEquals(next.tools, primed.tools)
        assertTrue(primed.messages.isNotEmpty())
        assertEquals(primed.messages, next.messages.take(primed.messages.size))
        assertEquals(listOf(user("nhắn cho con gái")), next.messages.drop(primed.messages.size))
    }

    @Test fun aModelThatCannotBePrimedIsLeftAlone() = runTest {
        var calls = 0
        val plain = object : ChatModel {
            override val capabilities = Capabilities(toolCalls = true, vision = false, contextTokens = 32_000, reasoning = false)
            override suspend fun complete(system: String, messages: List<Message>, tools: List<ToolSpec>): ModelReply { calls++; return answerReply("ok") }
        }
        val caller = ModelCaller(plain, toolDispatcher(FakeScreen()), null, SpeedFlags.OFF, RetryPolicy.NONE, {}, { 0 }).also { it.reset("") }
        caller.primeNext(listOf(user("xin chào")), specs)
        assertEquals(0, calls)
    }
}
