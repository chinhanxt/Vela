package com.wangzan101.mika.voice.turn

import android.media.MediaRecorder
import android.os.SystemClock
import com.wangzan101.mika.voice.PcmRecorder
import com.wangzan101.mika.voice.Wav
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * A microphone that goes on recording until the next one is really running. Closing one and opening another takes a few
 * tenths of a second, enough to lose the middle of "dừng lại".
 */
internal class StillOpen(private val ear: PcmRecorder, sofar: Collection<ShortArray>) {
    private val parts = ArrayList(sofar)
    private val job = scope.launch {
        withTimeoutOrNull(LONGEST_MS) { for (chunk in ear.chunks) synchronized(parts) { parts += chunk } }
        ear.cancel()
    }

    /** Closes it and gives everything it heard. */
    fun end(): ShortArray {
        job.cancel()
        ear.cancel()
        return synchronized(parts) { joined(parts) }
    }

    companion object {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        private const val LONGEST_MS = 4_000L

        fun joined(parts: Collection<ShortArray>): ShortArray {
            val all = ShortArray(parts.sumOf { it.size })
            var i = 0
            parts.forEach { it.copyInto(all, i); i += it.size }
            return all
        }
    }
}

/** What was heard before a recording began and belongs in front of it, so that no word is lost at the join. */
internal object VoiceMemory {
    private var said: ShortArray? = null
    private var open: StillOpen? = null
    private var whole: ShortArray? = null
    private var at = 0L

    @Synchronized fun keep(ear: StillOpen) { open?.end(); open = ear; at = SystemClock.uptimeMillis() }

    /** For the recording that is now running; [overlap] is how much of the same moment it has recorded itself already. */
    @Synchronized fun take(overlap: Int): Kept? {
        val late = open?.end()?.let { it.copyOf((it.size - overlap).coerceAtLeast(0)) }
        val early = said
        val fresh = SystemClock.uptimeMillis() - at < FRESH_MS
        open = null
        said = null
        if (!fresh || early == null && late == null) return null
        return Kept((early ?: ShortArray(0)) + (late ?: ShortArray(0)), early?.size ?: 0)
    }

    /** [newFrom]: up to there it had been taken down before; what follows was said since. */
    class Kept(val sound: ShortArray, val newFrom: Int)

    private var spoken = false

    /** The sound handed over held somebody speaking after the words already known. */
    @Synchronized fun heldVoice() { spoken = true }
    @Synchronized fun takeHeldVoice(): Boolean = spoken.also { spoken = false }

    /** The sound of the turn that has just been taken down, as it was recorded. */
    @Synchronized fun finished(sound: ShortArray) { whole = sound }

    /**
     * The turn was not over: the next recording begins with everything said so far, so the sentence is recognised as one
     * piece. A fragment of two words is too short for a recogniser to get right by itself.
     */
    @Synchronized fun goOnFromLast() {
        said = whole
        whole = null
        at = SystemClock.uptimeMillis()
    }

    @Synchronized fun forget() { open?.end(); open = null; said = null; whole = null; spoken = false }

    private const val FRESH_MS = 4_500L
}

/**
 * Waits with an open microphone until somebody speaks. Nothing is recorded, recognised or sent before that: only the last
 * [MEMORY_MS] are kept in memory.
 */
internal object OpenEar {
    /** When a voice was last heard by a waiting ear: nobody should be talked over. */
    @Volatile var voiceAt = 0L
        private set

    fun someoneTalking(now: Long = SystemClock.uptimeMillis()) = now - voiceAt < TALKING_MS

    /**
     * Returns when a voice has been there for long enough, after handing the last moments to [VoiceMemory]. [strict] is
     * asked for every reading: true while Vela itself is talking, when its own voice must not count. Voices that [far]
     * finds too quiet (0..1, as [PcmRecorder.level]) are not for Vela.
     *
     * With [sure], a voice heard while [strict] is only a suspicion: Vela goes on speaking while [sure] looks at the words
     * so far, again and again for [SUSPECT_MS]. True ends the wait, otherwise it was Vela's echo or a noise and the ear
     * goes on waiting.
     */
    suspend fun untilSomeoneSpeaks(far: (Float) -> Boolean = { false }, sure: (suspend (ShortArray) -> Boolean)? = null, strict: () -> Boolean) {
        val sense = VoiceSense.open() ?: awaitCancellation()
        val ear = PcmRecorder(streaming = true, unbounded = true, inputSource = MediaRecorder.AudioSource.VOICE_COMMUNICATION, chunkMs = 32, sensesVoice = false)
        var handed = false
        try {
            withContext(Dispatchers.Default) {
                if (!ear.start()) awaitCancellation()
                val memory = ArrayDeque<ShortArray>()
                var kept = 0
                var run = 0
                var misses = 0
                // samples since a voice was first suspected; -1 while there is no suspicion
                var suspect = -1
                var looked = 0
                for (chunk in ear.chunks) {
                    memory.addLast(chunk)
                    kept += chunk.size
                    if (suspect >= 0) {
                        suspect += chunk.size
                        sense.chance(chunk)
                        if (suspect - looked < Wav.RATE * LOOK_MS / 1000) continue
                        looked = suspect
                        if (sure!!(StillOpen.joined(memory).let { it.copyOfRange((it.size - suspect - Wav.RATE * (STRICT_MS + BEFORE_MS) / 1000).coerceAtLeast(0), it.size) })) {
                            handed = true
                            VoiceMemory.keep(StillOpen(ear, memory))
                            return@withContext
                        }
                        if (suspect >= Wav.RATE * SUSPECT_MS / 1000) { suspect = -1; run = 0 }
                        continue
                    }
                    while (kept - memory.first().size > Wav.RATE * MEMORY_MS / 1000) kept -= memory.removeFirst().size
                    val hard = strict()
                    val chance = sense.chance(chunk)
                    if (chance >= .6f && !far(loudness(chunk))) voiceAt = SystemClock.uptimeMillis()
                    if (chance >= (if (hard) .85f else .6f) && !far(loudness(chunk))) { run += chunk.size; misses = 0 }
                    else if (++misses > 2) run = 0
                    if (run >= Wav.RATE * (if (hard) STRICT_MS else EASY_MS) / 1000) {
                        if (hard && sure != null) { suspect = 0; looked = 0; continue }
                        handed = true
                        VoiceMemory.keep(StillOpen(ear, memory))
                        return@withContext
                    }
                }
                // the microphone was taken away
                awaitCancellation()
            }
        } finally {
            if (!handed) ear.cancel()
            sense.close()
        }
    }

    private fun loudness(chunk: ShortArray): Float {
        var sum = 0.0
        for (s in chunk) sum += s.toDouble() * s
        return (kotlin.math.sqrt(sum / chunk.size.coerceAtLeast(1)) / 8000.0).coerceIn(0.0, 1.0).toFloat()
    }

    private const val MEMORY_MS = 1_400
    private const val TALKING_MS = 700L
    private const val EASY_MS = 220
    private const val STRICT_MS = 320
    /** Sound from before the suspicion that is looked at too: the beginning of the first word. */
    private const val BEFORE_MS = 250
    private const val LOOK_MS = 256
    private const val SUSPECT_MS = 1_500
}

/**
 * Keeps listening while a turn is being written down, which takes up to a second or two: people who only paused go on
 * talking just then. [spoke] tells that they did, and [VoiceMemory] gets the sound.
 */
internal class Meanwhile {
    @Volatile var spoke = false
        private set

    /** Runs until cancelled. */
    suspend fun listen() {
        val ear = PcmRecorder(streaming = true, unbounded = true, inputSource = MediaRecorder.AudioSource.VOICE_RECOGNITION, chunkMs = 32, sensesVoice = false)
        val sense = VoiceSense.open()
        val parts = ArrayList<ShortArray>()
        try {
            withContext(Dispatchers.Default) {
                if (!ear.start()) awaitCancellation()
                var run = 0
                for (chunk in ear.chunks) {
                    parts += chunk
                    run = if ((sense?.chance(chunk) ?: 0f) >= .6f) run + chunk.size else 0
                    if (run >= Wav.RATE * SPOKE_MS / 1000) spoke = true
                }
                awaitCancellation()
            }
        } finally {
            VoiceMemory.keep(StillOpen(ear, parts))
            sense?.close()
        }
    }

    private companion object { const val SPOKE_MS = 190 }
}
