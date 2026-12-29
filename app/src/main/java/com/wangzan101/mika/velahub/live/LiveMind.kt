package com.wangzan101.mika.velahub.live

import com.wangzan101.mika.velahub.orb.SpokenReply

/**
 * What a voice in the room means for the work in hand. The first sound only holds the next step back; words that are for
 * Vela ("dừng lại", "à không…", "Vela ơi…") end the work, and anything else lets it go on. Pure, so that it can be tested.
 */
internal class LiveMind(private val now: () -> Long) {
    enum class Do { Go, Hold, Drop }

    private var since = -1L
    private var goodUntil = 0L

    private var voicedAt = -QUIET_MS
    private var beganAt = Long.MIN_VALUE / 2

    /** Every block of sound: whether there is voice in it. A sentence begins after a moment of quiet. */
    fun heard(voice: Boolean) {
        if (!voice) return
        if (now() - voicedAt >= QUIET_MS) beganAt = now()
        voicedAt = now()
    }

    /** Taking something back is short and begins the sentence; a television says "không phải…" all day long. */
    private fun takesBack(text: String) = now() - beganAt <= BEGIN_MS && short(text)
    private fun short(text: String) = text.trim().split(BLANKS).size <= MOST_WORDS && SpokenReply.corrects(text)

    /** The same words while Vela itself is speaking: where a sentence began is lost in its own voice then. */
    fun over(text: String): Do =
        if (SpokenReply.stops(text) || short(text) || SpokenReply.addressed(text) != null) { since = -1; Do.Drop } else Do.Go

    /** Somebody began to speak. Not listened to again for a while after a voice that was not for Vela: a television talks on. */
    fun voice() { if (since < 0 && now() >= goodUntil) since = now() }

    /** What the quick ear has written down of it so far. */
    fun words(text: String): Do =
        if (SpokenReply.stops(text) || takesBack(text) || SpokenReply.addressed(text) != null) { since = -1; Do.Drop } else tick()

    fun tick(): Do = when {
        since < 0 -> Do.Go
        now() - since < HOLD_MS -> Do.Hold
        else -> { since = -1; goodUntil = now() + 2 * HOLD_MS; Do.Go }
    }

    fun reset() { since = -1; goodUntil = 0 }

    companion object {
        const val HOLD_MS = 1_500L
        private const val QUIET_MS = 500L
        private const val BEGIN_MS = 3_500L
        private const val MOST_WORDS = 8
        private val BLANKS = Regex("\\s+")
    }
}
