package com.wangzan101.mika.core.frontdesk

import com.wangzan101.mika.core.agent.DeskTurn
import com.wangzan101.mika.core.agent.Turn
import com.wangzan101.mika.core.assembly.DeskToolIndex
import com.wangzan101.mika.core.model.Capabilities
import com.wangzan101.mika.core.model.Message
import com.wangzan101.mika.core.model.ModelReply
import com.wangzan101.mika.core.model.Part
import com.wangzan101.mika.core.model.StopReason
import com.wangzan101.mika.core.model.StreamingChatModel
import com.wangzan101.mika.core.model.ToolSpec
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Ollama / llama.cpp reuse their KV cache only for a byte-identical prompt prefix. Everything that changes per turn
 * (clock, battery, task board, memories) must stay out of the system prompt and the tool list and trail the history,
 * or every turn re-reads the ~4k-token prompt.
 */
class DeskPromptPrefixTest {
    private class Recording : StreamingChatModel {
        override val capabilities = Capabilities(toolCalls = true, vision = false, contextTokens = 32_000, reasoning = false)
        val systems = mutableListOf<String>()
        val sent = mutableListOf<List<Message>>()
        val tools = mutableListOf<List<ToolSpec>>()
        override suspend fun complete(system: String, messages: List<Message>, tools: List<ToolSpec>) = error("unused")
        override suspend fun completeStreaming(system: String, messages: List<Message>, tools: List<ToolSpec>, onText: (String) -> Unit): ModelReply {
            systems += system; sent += messages; this.tools += tools
            return ModelReply(listOf(Part.Text("Dạ.")), StopReason.EndTurn, null)
        }
    }

    private object Quiet : ReplyContext {
        override suspend fun say(delta: String) {}
        override suspend fun callTool(name: String, arguments: JsonObject): JsonObject? = null
    }

    private val system = DeskPrompt.user(spoken = false, toolIndex = DeskToolIndex.text)
    private val tools = DeskTools.specs(DeskToolSet.User).map(LlmBrain::toolSpec)

    /** What the app hands the desk before every call: a live clock and battery line, then the task board. */
    private fun liveBackground(lines: Iterator<String>) = DeskBackground { _ -> lines.next() + "\n\nTasks: none" }

    private fun Message.text() = parts.filterIsInstance<Part.Text>().joinToString("") { it.text }

    /** Like the chat page: a fresh brain every turn, seeded with the stored turns. */
    private fun turn(model: Recording, prior: List<Turn>, said: String, live: Iterator<String>, trimStep: Int = 1, maxMessages: Int = 40) = runBlocking {
        val brain = LlmBrain(model, system, tools, maxMessages = maxMessages, background = liveBackground(live), trimStep = trimStep)
        brain.seed(prior)
        brain.reply(said, Quiet)
    }

    @Test fun systemPromptAndToolsAreByteIdenticalAcrossTurnsWithDifferentTimeAndBattery() {
        val model = Recording()
        val live = listOf(
            "Live device context: 2026-12-18 09:05 Asia/Ho_Chi_Minh, Friday / Thứ sáu, battery 81%",
            "Live device context: 2026-12-18 09:06 Asia/Ho_Chi_Minh, Friday / Thứ sáu, battery 80% (charging)",
        ).iterator()
        turn(model, emptyList(), "bây giờ là mấy giờ rồi con", live)
        turn(model, listOf(Turn("bây giờ là mấy giờ rồi con", "Dạ.", DeskTurn.STATUS)), "hôm nay trời có lạnh không", live)

        assertEquals(model.systems[0], model.systems[1])
        assertEquals(model.tools[0], model.tools[1])
        assertFalse(model.systems[0].contains("09:0"))
        assertFalse(model.systems[0].contains("battery"))
        // the second request starts with exactly what the first sent before its trailing note
        val first = model.sent[0]
        val stable = first.dropLastWhile { it.uncached }
        assertEquals(stable, model.sent[1].take(stable.size))
        // the volatile part is one trailing uncached note, never in the stable part
        for (request in model.sent) {
            assertTrue(request.last().uncached)
            assertTrue(request.last().text().contains("Live device context"))
            assertTrue(request.dropLast(1).none { it.text().contains("Live device context") })
        }
    }

    /**
     * A long result is shortened in the history from the moment it is seeded, the same way it will be once it is no
     * longer the latest; its full text only trails. So the turn after it starts with exactly the same bytes.
     */
    @Test fun aLongResultThatStopsBeingTheLatestLeavesThePrefixUnchanged() {
        val model = Recording()
        val live = generateSequence { "Live device context: now" }.iterator()
        val long = (1..400).joinToString(" ") { "mục $it: một dòng kết quả dài" } + " HẾT"
        assertTrue(long.length > DESK_SEED_LATEST_MAX_CHARS / 2 && long.length <= DESK_SEED_LATEST_MAX_CHARS)
        val first = listOf(Turn("liệt kê các cuộc gọi tuần trước", long, DeskTurn.STATUS))
        turn(model, first, "mục thứ 8 là gì", live)
        turn(model, first + Turn("mục thứ 8 là gì", "Dạ.", DeskTurn.STATUS), "cảm ơn con", live)

        val stable = model.sent[0].dropLastWhile { it.uncached }
        assertEquals(stable, model.sent[1].take(stable.size))
        assertTrue(stable.none { long in it.text() })
        // while it is the latest, the model still reads it whole, in a trailing uncached note
        assertTrue(model.sent[0].any { it.uncached && it.text().endsWith(long) })
        // once it is not, only the shortened copy in the history is left
        assertTrue(model.sent[1].none { long in it.text() })
        assertTrue(model.sent[1].any { !it.uncached && it.text().startsWith(long.take(DESK_RESULT_MAX_CHARS / 2)) })
    }

    @Test fun deskSystemPromptIsTheSameTextEveryTimeItIsBuilt() {
        assertEquals(system, DeskPrompt.user(spoken = false, toolIndex = DeskToolIndex.text))
        assertEquals(DeskTools.specs(DeskToolSet.User), DeskTools.specs(DeskToolSet.User))
    }

    @Test fun aTrimStepKeepsTheStartOfALongHistoryStillForSeveralTurns() {
        fun firstMessages(step: Int): List<String> {
            val model = Recording()
            val live = generateSequence { "Live device context: now" }.iterator()
            val prior = mutableListOf<Turn>()
            repeat(14) { i ->
                turn(model, prior.toList(), "câu $i", live, trimStep = step, maxMessages = 10)
                prior += Turn("câu $i", "Dạ $i.", DeskTurn.STATUS)
            }
            return model.sent.map { it.first().text() }
        }
        // sliding by one turn at a time: the message after the system prompt changes on almost every request
        val sliding = firstMessages(1).zipWithNext().count { (a, b) -> a != b }
        val stepped = firstMessages(6).zipWithNext().count { (a, b) -> a != b }
        assertTrue("sliding=$sliding", sliding >= 8)
        assertTrue("stepped=$stepped", stepped <= 3)
    }
}
