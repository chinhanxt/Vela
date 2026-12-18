package com.wangzan101.mika.voice

import com.wangzan101.mika.core.model.ModelError
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProviderSpeechTest {
    private class FakeRecorder(private val ms: Int, private val starts: Boolean = true) : Recorder {
        override val level: StateFlow<Float> = MutableStateFlow(0f)
        var cancelled = 0
        override fun start() = starts
        override fun stop() = ShortArray(Wav.RATE * ms / 1000)
        override fun cancel() { cancelled++ }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private fun events(s: SpeechSession) = runBlocking {
        withTimeout(5_000) { s.events.filter { it !is SpeechEvent.Level }.toList() }
    }

    @Test
    fun releaseConvertsThenGivesFinal() {
        var got: ByteArray? = null
        val s = ProviderSpeech(FakeRecorder(1_000), { wav -> got = wav; "你好" }, scope)
        assertFalse(s.live)
        s.release()
        assertEquals(listOf(SpeechEvent.Converting, SpeechEvent.Final("你好")), events(s))
        assertEquals(44 + Wav.RATE * 2, got!!.size)
    }

    @Test
    fun modelErrorBecomesProviderFailure() {
        val err = ModelError.Network()
        val s = ProviderSpeech(FakeRecorder(1_000), { throw err }, scope)
        s.release()
        val out = events(s)
        assertEquals(SpeechEvent.Converting, out[0])
        assertEquals(SpeechEvent.Failed(SpeechFailure.Provider(err)), out[1])
        assertEquals(2, out.size)
    }

    @Test
    fun stalledTranscriptionTimesOutAsNetwork() {
        val s = ProviderSpeech(FakeRecorder(1_000), { awaitCancellation() }, scope, timeoutMs = 100)
        s.release()
        assertEquals(listOf(SpeechEvent.Converting, SpeechEvent.Failed(SpeechFailure.Network)), events(s))
    }

    @Test
    fun tooShortRecordingIsEmptyFinalWithoutCalling() {
        var called = false
        val s = ProviderSpeech(FakeRecorder(300), { called = true; "x" }, scope)
        s.release()
        assertEquals(listOf(SpeechEvent.Final("")), events(s))
        assertFalse(called)
    }

    @Test
    fun micThatWontStartFails() {
        val s = ProviderSpeech(FakeRecorder(1_000, starts = false), { "x" }, scope)
        assertEquals(listOf(SpeechEvent.Failed(SpeechFailure.MicUnavailable)), events(s))
    }

    @Test
    fun cancelTwiceIsSafeAndSilencesEvents() {
        val gate = CompletableDeferred<Unit>()
        val rec = FakeRecorder(1_000)
        val s = ProviderSpeech(rec, { gate.await(); "迟到的" }, scope)
        s.release()
        s.cancel()
        s.cancel()
        gate.complete(Unit)
        val out = events(s)
        assertTrue("got $out", out.none { it is SpeechEvent.Final || it is SpeechEvent.Failed })
        assertEquals(1, rec.cancelled)
    }

    /** A microphone whose voice and level the test sets, with what [peek] and [stop] hand back. */
    private class TalkingRecorder : Recorder {
        private val lvl = MutableStateFlow(0f)
        override val level: StateFlow<Float> = lvl
        @Volatile override var voice = -1f
        @Volatile var sound = ShortArray(Wav.RATE)
        var peeks = 0
        override fun start() = true
        override fun stop() = sound.copyOf()
        override fun cancel() {}
        override fun peek(): ShortArray { peeks++; return sound.copyOf() }
        fun hear(chance: Float) { voice = chance; lvl.value = lvl.value + .001f; Thread.sleep(60) }
    }

    private fun waitFor(what: () -> Boolean) = runBlocking { withTimeout(3_000) { while (!what()) kotlinx.coroutines.delay(10) } }

    @Test
    fun aPauseIsWrittenDownEarlyAndTheEndNeedsNoSecondPass() {
        val rec = TalkingRecorder()
        val calls = java.util.concurrent.atomic.AtomicInteger()
        val write: suspend (ByteArray) -> String = { calls.incrementAndGet(); "đồng ý" }
        val s = ProviderSpeech(rec, write, scope, peekWith = write)
        val seen = java.util.concurrent.CopyOnWriteArrayList<SpeechEvent>()
        scope.launch { s.events.collect { if (it !is SpeechEvent.Level) seen += it } }
        rec.hear(.9f)
        rec.hear(.05f)
        waitFor { seen.any { it is SpeechEvent.Partial } }
        assertEquals(SpeechEvent.Partial("đồng ý", "", late = true), seen.first { it is SpeechEvent.Partial })
        s.release()
        waitFor { seen.any { it is SpeechEvent.Final } }
        assertEquals(SpeechEvent.Final("đồng ý"), seen.last())
        assertTrue("no converting wait: $seen", seen.none { it == SpeechEvent.Converting })
        assertEquals(1, calls.get())
    }

    @Test
    fun speakingOnAfterThePauseIsHeardAgainInFull() {
        val rec = TalkingRecorder()
        val calls = java.util.concurrent.atomic.AtomicInteger()
        val write: suspend (ByteArray) -> String = { if (calls.incrementAndGet() == 1) "gọi cho" else "gọi cho con gái tôi" }
        val s = ProviderSpeech(rec, write, scope, peekWith = write)
        val seen = java.util.concurrent.CopyOnWriteArrayList<SpeechEvent>()
        scope.launch { s.events.collect { if (it !is SpeechEvent.Level) seen += it } }
        rec.hear(.9f)
        rec.hear(.05f)
        waitFor { seen.any { it is SpeechEvent.Partial } }
        rec.sound = ShortArray(Wav.RATE * 2) { 1 }
        rec.hear(.9f)
        s.release()
        waitFor { seen.any { it is SpeechEvent.Final } }
        assertEquals(SpeechEvent.Final("gọi cho con gái tôi"), seen.last())
        assertEquals(2, calls.get())
    }

    @Test
    fun withoutPeekingNothingIsWrittenBeforeTheEnd() {
        val rec = TalkingRecorder()
        val s = ProviderSpeech(rec, { "x" }, scope)
        rec.hear(.9f)
        rec.hear(.05f)
        Thread.sleep(600)
        assertEquals(0, rec.peeks)
        s.cancel()
    }

    @Test
    fun voiceModelErrorPassesThroughUnwrapped() {
        val err = com.wangzan101.mika.voice.model.VoiceModelError.PackMissing("pack")
        val s = ProviderSpeech(FakeRecorder(1_000), { throw err }, scope)
        s.release()
        assertEquals(listOf(SpeechEvent.Converting, SpeechEvent.Failed(SpeechFailure.Provider(err))), events(s))
    }
}
