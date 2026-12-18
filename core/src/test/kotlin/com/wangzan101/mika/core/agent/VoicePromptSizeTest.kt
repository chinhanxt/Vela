package com.wangzan101.mika.core.agent

import com.wangzan101.mika.core.assembly.toolDispatcher
import com.wangzan101.mika.core.cap.phonedata.PhoneDataPort
import com.wangzan101.mika.core.cap.sandbox.FakeSandbox
import com.wangzan101.mika.core.cap.web.FakeWebPort
import com.wangzan101.mika.core.learn.knowledge.GuideCatalog
import com.wangzan101.mika.core.learn.knowledge.KnowledgeStore
import com.wangzan101.mika.core.learn.memory.MemoryItem
import com.wangzan101.mika.core.learn.memory.MemoryPersistence
import com.wangzan101.mika.core.learn.memory.MemoryStore
import com.wangzan101.mika.core.learn.memory.UserUtterances
import com.wangzan101.mika.core.model.TokenEstimate
import com.wangzan101.mika.core.run.RunId
import com.wangzan101.mika.core.run.RunSpec
import com.wangzan101.mika.core.run.ToolProfile
import com.wangzan101.mika.core.testing.FakeRequest
import com.wangzan101.mika.core.testing.Screen
import com.wangzan101.mika.core.testing.ScriptedScreen
import com.wangzan101.mika.core.testing.button
import com.wangzan101.mika.core.testing.fakeModel
import com.wangzan101.mika.core.testing.label
import com.wangzan101.mika.core.tool.ToolDispatcher
import com.wangzan101.mika.core.trigger.Scheduled
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What a typical voice phone task actually sends, built from the real registry with the capabilities a phone UI run
 * usually has (phone, phone data, web, sandbox, memory, skills, schedule). Compares the default tool set with the
 * lean voice profile ([ToolProfile.Voice]). Prints a table; run with
 * `./gradlew :core:test --tests '*VoicePromptSizeTest' --info`.
 */
class VoicePromptSizeTest {

    private object NoPhoneData : PhoneDataPort {
        override suspend fun read(kind: String, args: JsonObject) = JsonObject(emptyMap())
        override suspend fun write(kind: String, args: JsonObject) = JsonObject(emptyMap())
        override suspend fun sendSms(to: String, text: String, sim: String?) = JsonObject(emptyMap())
    }

    private val catalog by lazy { GuideCatalog.loadBundled() }

    private val memory = MemoryStore(object : MemoryPersistence {
        override fun load(): List<MemoryItem> = emptyList()
        override fun save(items: List<MemoryItem>) {}
    }, clock = { 1L }, ids = { "m" })

    /** The speed switches the app turns on by default (FeatureFlags "speed_defaults_applied_v2"). */
    private val appFlags = SpeedFlags(inlineScreen = true, batchSteps = true, adaptiveVision = true, deepLinks = true)

    private fun dispatcher(profile: ToolProfile, screen: com.wangzan101.mika.core.screen.uistate.ScreenPort): ToolDispatcher {
        return toolDispatcher(
            screen, skills = catalog, web = FakeWebPort(), sandbox = FakeSandbox(), workspace = { "w" },
            memory = memory, utterances = UserUtterances(), phoneData = NoPhoneData,
            scheduleTrigger = { Scheduled(onTime = true) }, deepLinks = true, stableRefs = true, inlineScreen = true, adaptiveVision = true,
            runSpec = RunSpec(RunId("r"), "đặt báo thức 6 giờ sáng", "t", toolProfile = profile),
        )
    }

    data class Size(val systemChars: Int, val toolChars: Int, val systemTokens: Int, val toolTokens: Int, val tools: Int) {
        val chars get() = systemChars + toolChars
        val tokens get() = systemTokens + toolTokens
    }

    private fun size(req: FakeRequest) = Size(
        req.system.length,
        req.tools.sumOf { it.name.length + it.description.length + it.parametersJsonSchema.length },
        TokenEstimate.of(req.system),
        req.tools.sumOf { TokenEstimate.of(it.name + it.description + it.parametersJsonSchema) },
        req.tools.size,
    )

    /** Runs observe → tap → observe → answer through the real loop and returns what each model request carried. */
    private suspend fun run(profile: ToolProfile): List<FakeRequest> {
        val screen = ScriptedScreen(listOf(
            Screen(CLOCK, listOf(label("@e1", "Báo thức", 80), button("@e2", "Thêm", 300))),
            Screen(CLOCK, listOf(label("@e1", "06:00", 80), button("@e2", "Lưu", 300))),
            Screen(CLOCK, listOf(label("@e1", "06:00 đã bật", 80))),
        ))
        val main = fakeModel("main") {
            call("phone_observe")
            call("phone_tap", "ref" to "@e2", "snapshotId" to "s1")
            call("phone_observe")
            answer("Đã đặt báo thức 6 giờ sáng.")
        }
        val loop = AgentLoop(main, dispatcher(profile, screen), SystemPrompt.identity(), maxSteps = 20,
            knowledge = KnowledgeStore(KnowledgeStore.loadBundled()), skills = catalog, memory = memory, flags = appFlags)
        val end = loop.run("đặt báo thức 6 giờ sáng")
        assertTrue("$end", end is TaskState.Succeeded)
        return main.requests
    }

    @Test fun voiceProfileIsMuchSmaller() = runTest {
        val full = run(ToolProfile.Full).map(::size)
        val voice = run(ToolProfile.Voice).map(::size)
        val sb = StringBuilder("=== Voice phone task: system + tools per request ===\n")
        sb.append("%-4s %-6s %7s %7s %7s %7s %6s %6s\n".format("step", "prof", "sysCh", "toolCh", "sysTok", "toolTok", "tools", "total"))
        full.forEachIndexed { i, s -> sb.append("%-4d %-6s %7d %7d %7d %7d %6d %6d\n".format(i + 1, "full", s.systemChars, s.toolChars, s.systemTokens, s.toolTokens, s.tools, s.tokens)) }
        voice.forEachIndexed { i, s -> sb.append("%-4d %-6s %7d %7d %7d %7d %6d %6d\n".format(i + 1, "voice", s.systemChars, s.toolChars, s.systemTokens, s.toolTokens, s.tools, s.tokens)) }
        println(sb)
        // after the phone group is open (step 2+) the voice profile must be clearly leaner
        assertTrue("voice ${voice.last().tokens} vs full ${full.last().tokens}", voice.last().tokens * 10 < full.last().tokens * 8)
    }

    /** The voice set keeps the phone tools a spoken task needs and drops web, sandbox, memory, skills and schedules. */
    @Test fun voiceToolSet() = runTest {
        val voice = run(ToolProfile.Voice).last().toolNames.toSet()
        val full = run(ToolProfile.Full).last().toolNames.toSet()
        for (kept in listOf("phone_observe", "phone_tap", "phone_type_text", "phone_scroll", "phone_back", "phone_launch_app",
            "phone_set_alarm", "phone_run", "do_steps", "do_each", "ask_user", "end_not_done", "request_confirmation", "wait")) {
            assertTrue("$kept kept", kept in voice)
        }
        for (dropped in listOf("schedule_task", "web_navigate", "run_command", "memory_save", "knowledge_search", "skill_read",
            "phone_share_text", "phone_calendar_bulk_insert", "phone_system_command")) {
            assertTrue("$dropped offered in full", dropped in full)
            assertTrue("$dropped dropped in voice", dropped !in voice)
        }
        assertTrue(voice.all { it in full })
        assertEquals(setOf(com.wangzan101.mika.core.cap.phone.PHONE, com.wangzan101.mika.core.cap.phonedata.PHONE_DATA, "calls"),
            com.wangzan101.mika.core.run.VOICE_CAPABILITIES)
    }

    /** Every tool the voice system prompt names is one the run offers: no instructions for tools the model cannot call. */
    @Test fun voicePromptNamesOnlyOfferedTools() = runTest {
        val req = run(ToolProfile.Voice).last()
        val known = com.wangzan101.mika.core.assembly.knownToolNames()
        val named = Regex("[a-z]+(?:_[a-z]+)+").findAll(req.system).map { it.value }.filter { it in known }.toSet()
        assertEquals(emptySet<String>(), named - req.toolNames.toSet())
        assertTrue("<!-- needs:" !in req.system)
    }

    private companion object { const val CLOCK = "com.google.android.deskclock" }
}
