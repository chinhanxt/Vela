package com.wangzan101.mika.core.reflex.live

/**
 * Lets only a voice through to the server and gives it silence for everything else: out of the hum of a room a speech
 * server makes whole sentences nobody said. What came just before the voice goes with it, so no first syllable is lost.
 * One thread.
 */
class LiveGate(private val blockMs: Int = LiveProtocol.FRAME_MS) {
    private val before = ArrayDeque<ShortArray>()
    private var run = 0
    private var left = 0

    /** What to send for [block]. [voice]: how sure the voice detector is, below 0 when there is none (then all of it goes). */
    fun pass(block: ShortArray, voice: Float): List<ShortArray> {
        if (voice < 0) return listOf(block)
        run = if (voice >= VOICE) run + blockMs else 0
        if (run >= START_MS) left = AFTER_MS else if (left > 0) left -= blockMs
        if (left > 0) return if (before.isEmpty()) listOf(block) else (before + block).also { before.clear() }
        before.addLast(block)
        if (before.size > BEFORE_MS / blockMs) before.removeFirst()
        return listOf(ShortArray(block.size))
    }

    private companion object {
        const val VOICE = .45f
        const val START_MS = 60
        const val BEFORE_MS = 400
        const val AFTER_MS = 900
    }
}

/** Sentences speech recognisers are known to write down when there was nothing to hear: the ends of the videos they learnt from. */
object LivePhantom {
    /** [spokenMs]: how much voice this phone heard for it, or null when it cannot tell. */
    fun isOne(text: String, spokenMs: Int?): Boolean {
        val said = LiveSteps.fold(text)
        if (said.isEmpty()) return true
        if (KNOWN.containsMatchIn(said)) return true
        // more words than anybody could have said in that time
        if (spokenMs != null && (spokenMs < LEAST_MS || said.split(' ').size * FASTEST_WORD_MS > spokenMs + SLACK_MS)) return true
        val words = said.split(' ')
        // the same two or three words over and over
        return words.size >= 6 && (1..3).any { n -> words.size % n == 0 && words.chunked(n).toSet().size == 1 }
    }

    private const val LEAST_MS = 160
    private const val FASTEST_WORD_MS = 90
    private const val SLACK_MS = 500
    private val KNOWN = Regex(
        "subscribe|la la school|ghien mi go|(dang ky|theo doi|ung ho) (cho )?kenh|cam on (cac )?ban da (theo doi|xem|lang nghe)|hen gap lai (cac )?ban|video (tiep theo|hap dan)|" +
            "like va (share|chia se)|bam (vao )?(nut )?(chuong|dang ky)|phu de (boi|thuc hien)|amara org",
    )
}
