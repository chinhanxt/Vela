package com.wangzan101.mika.core.frontdesk

import com.wangzan101.mika.core.agent.DeskTurn
import com.wangzan101.mika.core.agent.Turn
import com.wangzan101.mika.core.assembly.DeskToolIndex
import com.wangzan101.mika.core.model.Capabilities
import com.wangzan101.mika.core.model.ChatModel
import com.wangzan101.mika.core.model.Message
import com.wangzan101.mika.core.model.ModelReply
import com.wangzan101.mika.core.model.Part
import com.wangzan101.mika.core.model.PrimableChatModel
import com.wangzan101.mika.core.model.StopReason
import com.wangzan101.mika.core.model.StreamingChatModel
import com.wangzan101.mika.core.model.ToolSpec
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Priming the desk warms exactly the start of the request the desk sends next, and answers nothing. */
class DeskPrimeTest {
    private class Request(val system: String, val messages: List<Message>, val tools: List<ToolSpec>)

    private class Server : StreamingChatModel, PrimableChatModel {
        override val capabilities = Capabilities(toolCalls = true, vision = false, contextTokens = 32_000, reasoning = false)
        val primed = mutableListOf<Request>()
        val asked = mutableListOf<Request>()
        override suspend fun complete(system: String, messages: List<Message>, tools: List<ToolSpec>) = error("the desk streams")
        override suspend fun completeStreaming(system: String, messages: List<Message>, tools: List<ToolSpec>, onText: (String) -> Unit): ModelReply {
            asked += Request(system, messages, tools)
            return ModelReply(listOf(Part.Text("Dạ.")), StopReason.EndTurn, null)
        }
        override suspend fun prime(system: String, messages: List<Message>, tools: List<ToolSpec>) {
            primed += Request(system, messages, tools)
        }
    }

    private val system = DeskPrompt.user(spoken = false, toolIndex = DeskToolIndex.text)
    private val tools = DeskTools.specs(DeskToolSet.User).map(LlmBrain::toolSpec)
    private val background = DeskBackground { _ -> "Clock 09:41, battery 80%" }

    private fun brain(model: ChatModel, withBackground: Boolean = true) =
        LlmBrain(model, system, tools, background = background.takeIf { withBackground }, trimStep = 4)

    private fun assertPrefix(primed: Request, next: Request) {
        assertEquals(next.system, primed.system)
        assertEquals(next.tools, primed.tools)
        assertEquals(primed.messages, next.messages.take(primed.messages.size))
        assertFalse("the probe is never sent", primed.messages.any { m -> m.parts.any { it is Part.Text && PrimingModel.PROBE in it.text } })
    }

    @Test fun primesTheStablePrefixOfTheNextDeskRequest() = runBlocking {
        val server = Server()
        val prior = listOf(Turn("mấy giờ rồi", "Dạ, 9 giờ.", DeskTurn.STATUS), Turn("cảm ơn", "Dạ không có gì.", DeskTurn.STATUS))
        // the primer is built like the desk, but without the background note (it trails the history and is cut anyway)
        primeDesk(brain(PrimingModel(server), withBackground = false), prior)
        brain(server).also { it.seed(prior) }.reply("nhắn cho con gái", PrimingModel.Silent)

        val primed = server.primed.single()
        val next = server.asked.single()
        assertPrefix(primed, next)
        assertEquals(4, primed.messages.size)
        // what the real request adds: the words, then the uncached note
        val added = next.messages.drop(primed.messages.size)
        assertEquals("nhắn cho con gái", (added.first().parts.single() as Part.Text).text)
        assertTrue(added.drop(1).all { it.uncached })
    }

    @Test fun anUnansweredLastLineIsKeptWithoutTheProbe() = runBlocking {
        val server = Server()
        // the last stored turn got no answer: the desk joins the next words to it
        val prior = listOf(Turn("mấy giờ rồi", "Dạ, 9 giờ.", DeskTurn.STATUS), Turn("mở", "", DeskTurn.STATUS))
        primeDesk(brain(PrimingModel(server), withBackground = false), prior)
        brain(server).also { it.seed(prior) }.reply("mở Zalo", PrimingModel.Silent)
        val primed = server.primed.single()
        val next = server.asked.single()
        assertEquals(next.system, primed.system)
        assertEquals(primed.messages.dropLast(1), next.messages.take(primed.messages.size - 1))
        val lastPrimed = (primed.messages.last().parts.single() as Part.Text).text
        val lastSent = (next.messages[primed.messages.size - 1].parts.single() as Part.Text).text
        assertEquals("mở", lastPrimed)
        assertTrue("the real line starts with what was primed", lastSent.startsWith(lastPrimed + "\n"))
    }

    @Test fun anEmptyConversationStillWarmsSystemAndTools() = runBlocking {
        val server = Server()
        primeDesk(brain(PrimingModel(server), withBackground = false), emptyList())
        val primed = server.primed.single()
        assertEquals(system, primed.system)
        assertEquals(tools, primed.tools)
        assertTrue(primed.messages.isEmpty())
        assertTrue("nothing was answered", server.asked.isEmpty())
    }

    @Test fun aModelThatCannotBePrimedDoesNothing() = runBlocking {
        var calls = 0
        val plain = object : ChatModel {
            override val capabilities = Capabilities(toolCalls = true, vision = false, contextTokens = 32_000, reasoning = false)
            override suspend fun complete(system: String, messages: List<Message>, tools: List<ToolSpec>): ModelReply { calls++; error("never asked") }
        }
        primeDesk(brain(PrimingModel(plain), withBackground = false), emptyList())
        assertEquals(0, calls)
    }
}
