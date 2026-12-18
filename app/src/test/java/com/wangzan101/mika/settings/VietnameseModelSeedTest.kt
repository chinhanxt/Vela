package com.wangzan101.mika.settings

import com.wangzan101.mika.core.model.ListedModel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VietnameseModelSeedTest {
    @Test fun theTunnelBrainIsTriedWithTheVoiceKey() {
        val c = VietnameseModelSeed.candidates(vnHost = "", tunnel = "https://t.example", key = "k")
        assertTrue(LlmCandidate("https://t.example/llm/v1", "k") in c)
    }

    @Test fun noTunnelMeansNoTunnelCandidate() {
        assertTrue(VietnameseModelSeed.candidates(vnHost = "", tunnel = "", key = "k").none { it.baseUrl.contains("/llm/") })
    }

    @Test fun localCandidatesCarryNoKeyAndTheTunnelComesBeforeLoopback() {
        val c = VietnameseModelSeed.candidates(vnHost = "192.168.1.5", tunnel = "https://t.example/", key = "k")
        assertEquals(
            listOf(
                LlmCandidate("http://10.0.2.2:11434/v1"),
                LlmCandidate("http://192.168.1.5:11434/v1"),
                LlmCandidate("https://t.example/llm/v1", "k"),
                LlmCandidate("http://127.0.0.1:11434/v1"),
            ),
            c,
        )
    }

    @Test fun aDeadCandidateDoesNotHoldUpTheRace() = runBlocking {
        val dead = LlmCandidate("http://dead:11434/v1")
        val live = LlmCandidate("https://t.example/llm/v1", "k")
        val started = System.currentTimeMillis()
        val winner = VietnameseModelSeed.race(listOf(dead, live)) { c ->
            // a blocking socket that never answers and cannot be cancelled
            if (c == dead) Thread.sleep(10_000)
            listOf(ListedModel("qwen3.5:9b"))
        }
        val elapsed = System.currentTimeMillis() - started
        assertEquals(live, winner?.first)
        assertTrue("took $elapsed ms", elapsed < VietnameseModelSeed.PROBE_TIMEOUT_MS + 200)
    }

    @Test fun nobodyAnsweringEndsWithinTheProbeLimit() = runBlocking {
        val started = System.currentTimeMillis()
        val winner = VietnameseModelSeed.race(listOf(LlmCandidate("http://dead:11434/v1")), timeoutMs = 300) {
            Thread.sleep(10_000)
            emptyList()
        }
        assertEquals(null, winner)
        assertTrue(System.currentTimeMillis() - started < 300 + 200)
    }
}
