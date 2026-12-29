package com.wangzan101.mika.core.reflex.live

/**
 * When somebody has finished speaking to the server. This phone hears the melody of the sentence (Smart Turn)
 * and knows how long this person usually pauses. Unsure, it gives them longer, so nobody is cut off for thinking in the
 * middle of a sentence; but it always ends the turn, as nobody else does. One thread.
 */
class LiveTurn(
    /** Silence that is longer than this person's usual pause between two parts of a sentence. */
    private val waitMs: () -> Int,
    /** They paused this long and then spoke on. */
    private val paused: (Int) -> Unit = {},
    private val blockMs: Int = LiveProtocol.FRAME_MS,
) {
    enum class Next { Go, /** Ask whether the sentence sounds finished, then tell [judged]. */ Ask, /** It is over. */ Over }

    /** Which pause is being talked about: an answer about an earlier one is worthless. */
    var pause = 0
        private set
    private var run = 0
    /** How much of a voice there was since [begin], in milliseconds. */
    @Volatile var spoken = 0
        private set
    private var silent = 0
    private var asked = false
    private var sure = false
    private var over = false

    /** [heard]: milliseconds of this sentence that were spoken before anybody listened to it as one. */
    fun begin(heard: Int = 0) { pause++; run = 0; spoken = heard; silent = 0; asked = false; sure = false; over = false }

    fun block(voiced: Boolean): Next {
        if (over) return Next.Go
        if (voiced) {
            run += blockMs
            // a click is shorter than a syllable
            if (run >= SYLLABLE_MS) {
                spoken += if (run == SYLLABLE_MS) run else blockMs
                if (silent > 0) { if (spoken > run) paused(silent - SYLLABLE_MS + blockMs); pause++; silent = 0; asked = false; sure = false }
                return Next.Go
            }
        } else run = 0
        if (spoken < SYLLABLE_MS) return Next.Go
        silent += blockMs
        // "ừ", "có": too little for a melody
        if (spoken < ENOUGH_MS) return if (silent >= SHORT_MS) { over = true; Next.Over } else Next.Go
        return when {
            !asked && silent >= ASK_MS -> { asked = true; Next.Ask }
            // not while somebody may just be drawing breath to go on
            run == 0 && silent >= (if (sure) waitMs() else LATEST_MS) -> { over = true; Next.Over }
            else -> Next.Go
        }
    }

    /** [chance] that the sentence before pause [of] was complete. */
    fun judged(of: Int, chance: Float) { if (of == pause && asked) sure = chance >= SURE }

    private companion object {
        const val SYLLABLE_MS = 60
        const val ENOUGH_MS = 300
        const val ASK_MS = 160
        const val SURE = .8f
        const val SHORT_MS = 900
        const val LATEST_MS = 1_200
    }
}
