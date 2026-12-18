package com.wangzan101.mika.core.agent

import com.wangzan101.mika.core.assembly.toolDispatcher
import com.wangzan101.mika.core.learn.knowledge.GuideCatalog
import com.wangzan101.mika.core.learn.knowledge.KnowledgeStore
import com.wangzan101.mika.core.run.RunId
import com.wangzan101.mika.core.run.RunSpec
import com.wangzan101.mika.core.run.ToolProfile
import com.wangzan101.mika.core.testing.FakeRequest
import com.wangzan101.mika.core.testing.Screen
import com.wangzan101.mika.core.testing.ScriptedScreen
import com.wangzan101.mika.core.testing.button
import com.wangzan101.mika.core.testing.fakeModel
import com.wangzan101.mika.core.testing.label
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Ollama / llama.cpp reuse their KV cache only for a byte-identical prompt prefix (the OpenAI-compatible path has no
 * cache marks for them). For the agent loop that means: the system prompt and the tool list stay byte-identical from
 * step to step once the phone group is open (opening a group may change them once), the tool order is deterministic,
 * and the history only grows: what one step sent is the start of what the next step sends, with the volatile runtime
 * state (step, clock, place) appended to the newest message instead of rewriting older ones.
 */
class AgentPromptPrefixTest {
    private val catalog by lazy { GuideCatalog.loadBundled() }
    private val appFlags = SpeedFlags(inlineScreen = true, batchSteps = true, adaptiveVision = true, deepLinks = true)

    private suspend fun run(profile: ToolProfile, clockStart: Long): List<FakeRequest> {
        val screen = ScriptedScreen(listOf(
            Screen(CLOCK, listOf(label("@e1", "Báo thức", 80), button("@e2", "Thêm", 300))),
            Screen(CLOCK, listOf(label("@e1", "06:00", 80), button("@e2", "Lưu", 300))),
            Screen(CLOCK, listOf(label("@e1", "06:00 đã bật", 80), button("@e2", "Xong", 300))),
            Screen(CLOCK, listOf(label("@e1", "Báo thức 06:00", 80))),
        ))
        val main = fakeModel("main") {
            call("phone_observe")
            call("phone_tap", "ref" to "@e2", "snapshotId" to "s1")
            call("phone_observe")
            call("phone_tap", "ref" to "@e2", "snapshotId" to "s2")
            call("phone_observe")
            answer("Đã đặt báo thức 6 giờ sáng.")
        }
        var t = clockStart
        val tools = toolDispatcher(screen, skills = catalog, deepLinks = true, stableRefs = true, inlineScreen = true, adaptiveVision = true,
            runSpec = RunSpec(RunId("r"), "đặt báo thức 6 giờ sáng", "t", toolProfile = profile))
        val loop = AgentLoop(main, tools, SystemPrompt.identity(), maxSteps = 20,
            knowledge = KnowledgeStore(KnowledgeStore.loadBundled()), skills = catalog, flags = appFlags, clock = { t += 1_000; t })
        val end = loop.run("đặt báo thức 6 giờ sáng")
        assertTrue("$end", end is TaskState.Succeeded)
        return main.requests
    }

    private fun assertStablePrefix(requests: List<FakeRequest>) {
        // once the phone group is open (after the first call) nothing in system or tools changes any more
        val open = requests.drop(1)
        assertTrue(open.size >= 3)
        open.forEach { assertEquals(open.first().system, it.system) }
        open.forEach { assertEquals(open.first().tools, it.tools) }
        // the history only grows: every request starts with exactly what the one before it sent
        requests.zipWithNext().forEachIndexed { i, (a, b) ->
            assertTrue("step ${i + 2} rewrote an earlier message", b.messages.size > a.messages.size)
            assertEquals("step ${i + 2}", a.messages, b.messages.take(a.messages.size))
        }
    }

    @Test fun agentRequestPrefixGrowsOnly() = runTest { assertStablePrefix(run(ToolProfile.Full, 0)) }

    @Test fun voiceRequestPrefixGrowsOnly() = runTest { assertStablePrefix(run(ToolProfile.Voice, 0)) }

    /** Same task at another time of day: identical system prompt and tools in the same order, so the cache carries over between tasks. */
    @Test fun systemAndToolsDoNotDependOnTheClock() = runTest {
        val a = run(ToolProfile.Voice, 0)
        val b = run(ToolProfile.Voice, 7_777_000)
        assertEquals(a.map { it.system }, b.map { it.system })
        assertEquals(a.map { it.toolNames }, b.map { it.toolNames })
        assertEquals(a.map { it.tools }, b.map { it.tools })
    }

    private companion object { const val CLOCK = "com.google.android.deskclock" }
}
