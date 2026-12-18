package com.wangzan101.mika.velahub.orb

/**
 * How long one spoken turn took at each step, counted from the moment the person stopped talking. Gives one log line per
 * turn (tag [TAG]) that `tools/voice/vela-latency.sh` turns into medians. Only the first mark of a stage counts.
 */
internal class TurnClock(private val now: () -> Long) {
    enum class Stage(val key: String) {
        SpeechEnd("end"), Words("words"), Sent("sent"), FirstText("text"), FirstSound("sound"), Acted("acted"),
    }

    private val at = LongArray(Stage.entries.size) { -1L }

    fun mark(stage: Stage, time: Long = now()) {
        if (at[stage.ordinal] < 0) at[stage.ordinal] = time
    }

    fun has(stage: Stage) = at[stage.ordinal] >= 0

    /** `VelaLatency words=420 sent=430 text=- sound=1310 acted=-`; null without the end of speech to count from. */
    fun line(): String? {
        val end = at[Stage.SpeechEnd.ordinal].takeIf { it >= 0 } ?: return null
        return TAG + Stage.entries.drop(1).joinToString("") { s ->
            " ${s.key}=" + at[s.ordinal].let { if (it < 0) "-" else (it - end).toString() }
        }
    }

    companion object {
        const val TAG = "VelaLatency"
    }
}
