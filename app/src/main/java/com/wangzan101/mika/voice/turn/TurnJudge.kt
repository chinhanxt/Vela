package com.wangzan101.mika.voice.turn

import kotlin.math.max

/**
 * How long this person stays silent in the middle of a sentence, learned from every pause they spoke on after.
 * A quick talker is answered sooner, a slow one is never cut off.
 */
internal class SpeakingPace(pauseMs: Float = START_MS, loudness: Float = 0f, private val save: (pauseMs: Float, loudness: Float) -> Unit = { _, _ -> }) {
    var pauseMs = pauseMs.coerceIn(MIN_MS, MAX_MS)
        private set

    fun pausedFor(ms: Long) {
        if (ms < SHORTEST_MS) return
        // longer pauses count at once, shorter ones slowly: cutting someone off is worse than waiting a moment
        val keep = if (ms > pauseMs) .7f else .9f
        pauseMs = (pauseMs * keep + ms.coerceAtMost(LONGEST_MS) * (1f - keep)).coerceIn(MIN_MS, MAX_MS)
        save(pauseMs, loudness)
    }

    /** How loud this person usually is at this microphone (0 unknown): what is far quieter is a television or another room. */
    var loudness = loudness.coerceIn(0f, 1f)
        private set

    fun spokeAt(level: Float) {
        if (level <= 0f) return
        loudness = if (loudness == 0f) level else loudness * .75f + level * .25f
        save(pauseMs, loudness)
    }

    /** A voice was there and was taken for a distant one. If it was the person after all, they are let in soon. */
    fun missedVoice() {
        loudness *= .5f
        save(pauseMs, loudness)
    }

    fun isFar(level: Float) = level < loudness * FAR_SHARE

    /** Silence after which an ordinary sentence counts as finished. */
    val waitMs: Long get() = (pauseMs * 1.4f + 350f).toLong()

    companion object {
        const val START_MS = 520f
        private const val MIN_MS = 300f
        private const val MAX_MS = 1_100f
        private const val SHORTEST_MS = 220L
        private const val LONGEST_MS = 2_200L
        private const val FAR_SHARE = .10f
    }
}

/**
 * Decides when a person has finished a turn, from three things together: is there a human voice ([sound]), does the
 * sentence so far sound complete ([words], when the recogniser writes along), and how long does this person usually pause.
 *
 * Feed it in order from one thread and ask [check] regularly, also when nothing arrives: a muted microphone sends nothing.
 */
internal class TurnJudge(
    private val startedAt: Long,
    private val pace: SpeakingPace,
    /** Nobody spoke for this long: give up. */
    private val noSpeechMs: Long,
    /** True when the words so far already settle the question that was asked ("đồng ý", "không"). */
    private val settles: (String) -> Boolean = { false },
    /** The turn began before listening did (its beginning is replayed from memory). */
    midSentence: Boolean = false,
) {
    enum class Verdict { Listen, Finished, Nobody }

    var heard = midSentence
        private set
    private var lastVoiceAt = startedAt
    private var lastSoundAt = startedAt
    private var run = 0L
    private var voiced = if (midSentence) ENOUGH_MS else 0L
    var loudness = 0f
        private set
    private var farMs = 0L
    /** Somebody did talk, only too quietly to be the person holding the phone. */
    val ignoredSomeone get() = !heard && farMs >= ENOUGH_MS
    private var floor = FLOOR_START
    private var text = ""
    /** The pause (by the [lastVoiceAt] it began after) that Smart Turn was asked about, and what it said. */
    private var askedFor = -1L
    private var chanceFor = -1L
    private var chance = -1f

    /** One reading of the microphone: [level] 0..1, [voice] the chance of human speech 0..1, negative when unknown. */
    fun sound(level: Float, voice: Float, now: Long) {
        val step = (now - lastSoundAt).coerceIn(0, MAX_STEP_MS)
        lastSoundAt = now
        if (voice >= VOICE_START && pace.isFar(level)) farMs += step
        if (!isVoice(level, voice)) {
            run = 0
            return
        }
        run += step
        // a cough, a door or a click is shorter than this; a syllable is not
        if (run < if (heard) KEEP_MS else START_MS) return
        loudness = if (level > loudness) loudness * .6f + level * .4f else loudness * .995f
        voiced += step
        if (heard) spokeOn(now - run) else heard = true
        lastVoiceAt = now
    }

    /** The recording began with words that had been spoken just before it ran. */
    fun broughtVoice(now: Long) {
        if (!heard) lastVoiceAt = now
        heard = true
    }

    /**
     * What the recogniser has written down so far. New words prove speech even where the level says nothing,
     * unless they are [late]: written down from a pause, about sound the level already counted.
     */
    fun words(now: Long, soFar: String, late: Boolean = false) {
        if (soFar.length <= text.length && soFar == text) return
        text = soFar
        if (soFar.isBlank()) return
        heard = true
        voiced = max(voiced, ENOUGH_MS)
        if (!late) lastVoiceAt = max(lastVoiceAt, now - WORDS_LAG_MS)
    }

    /**
     * True once per pause, when it has lasted [END_CHECK_MS]: the moment to ask Smart Turn ([endChance]) whether the
     * turn is over. Never before anyone spoke.
     */
    fun wantsEndCheck(now: Long): Boolean {
        if (!heard || now - lastVoiceAt < END_CHECK_MS || askedFor == lastVoiceAt) return false
        askedFor = lastVoiceAt
        return true
    }

    /**
     * What Smart Turn said about the pause [wantsEndCheck] last asked for: [chance] 0..1 that the turn is over. A voice
     * heard since then makes it stale, and it is forgotten; [now] is when the answer came.
     */
    fun endChance(now: Long, chance: Float) {
        if (askedFor != lastVoiceAt || now < lastVoiceAt + END_CHECK_MS) return
        chanceFor = lastVoiceAt
        this.chance = chance.coerceIn(0f, 1f)
    }

    /** Smart Turn's answer for the pause going on now, or null (not asked, not answered yet, or voice since). */
    private val smart: Float? get() = chance.takeIf { chanceFor == lastVoiceAt && it >= 0f }

    fun check(now: Long): Verdict {
        if (!heard) return if (now - startedAt >= noSpeechMs) Verdict.Nobody else Verdict.Listen
        return if (now - lastVoiceAt >= patience()) Verdict.Finished else Verdict.Listen
    }

    internal fun patience(): Long {
        val settled = text.isNotBlank() && settles(text)
        val usual = rules(settled)
        val smart = smart ?: return usual
        return when {
            settled -> usual
            // it heard a finished turn; words that plainly want more ("gọi cho") still get the old wait
            smart >= SMART_DONE -> if (text.isNotBlank() && SentenceEnd.of(text) == Ending.Open) usual else minOf(usual, SMART_DONE_MS)
            // it heard someone in the middle of a thought: an old person's pause is waited out
            smart <= SMART_NOT_DONE -> maxOf(usual, OPEN_MIN_MS)
            else -> usual
        }
    }

    /** The wait from the words and this person's pace alone, as before Smart Turn. */
    private fun rules(settled: Boolean): Long {
        val usual = pace.waitMs
        return when {
            settled -> SETTLED_MS
            // no words to go by: a single short sound is more often a start than a whole request
            text.isBlank() -> if (voiced < ENOUGH_MS) usual * 13 / 10 else usual
            else -> when (SentenceEnd.of(text)) {
                Ending.Closed -> (usual * 6 / 10).coerceAtLeast(CLOSED_MIN_MS)
                Ending.Plain -> usual
                Ending.Open -> (usual * 2).coerceIn(OPEN_MIN_MS, OPEN_MAX_MS)
            }
        }
    }

    private fun spokeOn(resumedAt: Long) {
        val gap = resumedAt - lastVoiceAt
        if (gap > 0) pace.pausedFor(gap)
    }

    private fun isVoice(level: Float, voice: Float): Boolean {
        if (voice >= 0f) {
            // far quieter than the person holding the phone: a television or someone else in the room
            if (pace.isFar(level) || heard && loudness > 0f && level < loudness * FAR_SHARE) return false
            return voice >= if (heard) VOICE_KEEP else VOICE_START
        }
        val loud = level > max(LEVEL_MIN, floor * if (heard) 1.9f else 2.6f)
        if (!loud) floor = if (level < floor) floor * .8f + level * .2f else floor * .97f + level * .03f
        return loud
    }

    companion object {
        /** Silence after which Smart Turn is asked whether the turn is over. */
        const val END_CHECK_MS = 200L
        /** Silence after which a turn Smart Turn calls finished is over. */
        const val SMART_DONE_MS = 250L
        /** At or above: finished. */
        const val SMART_DONE = .5f
        /** At or below: in the middle of a thought, waited out like an open sentence. */
        const val SMART_NOT_DONE = .2f
        const val START_MS = 110L
        private const val KEEP_MS = 60L
        private const val ENOUGH_MS = 700L
        private const val MAX_STEP_MS = 120L
        private const val WORDS_LAG_MS = 250L
        const val SETTLED_MS = 450L
        private const val CLOSED_MIN_MS = 650L
        const val OPEN_MIN_MS = 1_900L
        private const val OPEN_MAX_MS = 3_000L
        private const val VOICE_START = .55f
        private const val VOICE_KEEP = .35f
        private const val FAR_SHARE = .10f
        private const val FLOOR_START = .015f
        private const val LEVEL_MIN = .04f
    }
}
