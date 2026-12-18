package com.wangzan101.mika.voice

import java.text.Normalizer
import java.util.Locale

/**
 * How much Vela says on its own. [Brief] ("Nói ít") acts quietly: no running commentary, no filler unless a wait gets long,
 * a short line when a task is done. [Full] ("Đầy đủ") tells each step and reads results out in full. The wire name is stored.
 */
enum class VoiceStyle(val wire: String) {
    Full("full"),
    Brief("brief");

    companion object {
        /** New and existing users alike: only commentary and filler are dropped, nothing a person needs to hear. */
        val DEFAULT = Brief

        fun of(wire: String?): VoiceStyle = entries.firstOrNull { it.wire == wire } ?: DEFAULT
    }
}

/** What a line Vela is about to say is for; [VoiceManners.shouldSpeak] decides by it. */
enum class SpeechKind {
    /** "Đang mở Zalo…": what is being done right now. */
    Narration,
    /** "Để tôi xem nhé": something to break a silence while Vela thinks. */
    Filler,
    /** How a task ended, when it succeeded. */
    TaskResult,
    /** The answer to what was asked. */
    Answer,
    /** A question to the person. */
    Question,
    /** "Đồng ý để tôi làm?": consent before acting. */
    Confirmation,
    Failure,
    /** Something only the person can do now. */
    NeedsYou,
}

/** The decisions of [VoiceStyle], kept apart from the speaking so they can be tested on their own. */
object VoiceManners {
    /** In [VoiceStyle.Brief], filler only after the person has waited longer than this. */
    const val BRIEF_FILLER_WAIT_MS = 4_000L
    const val FULL_FILLER_WAIT_MS = 1_800L
    const val DONE_LINE = "Xong rồi ạ."
    const val WAIT_WORD = "Vâng."
    /** A task result at most this many words long is short enough to say as it is. */
    const val SHORT_WORDS = 8

    private val FULL_FILLERS = listOf("Để tôi xem nhé.", "Chờ tôi một chút.", "Tôi đang nghĩ đây.")

    /** Whether a line of [kind] is said aloud; [waitedMs] is how long the person has been waiting (for [SpeechKind.Filler]). */
    fun shouldSpeak(kind: SpeechKind, style: VoiceStyle, waitedMs: Long = 0L): Boolean = when {
        style == VoiceStyle.Full -> true
        kind == SpeechKind.Narration -> false
        kind == SpeechKind.Filler -> waitedMs > BRIEF_FILLER_WAIT_MS
        else -> true
    }

    /** How long to wait in silence before a filler is considered. */
    fun fillerAfterMs(style: VoiceStyle): Long =
        if (style == VoiceStyle.Full) FULL_FILLER_WAIT_MS else BRIEF_FILLER_WAIT_MS + 300L

    fun fillers(style: VoiceStyle): List<String> = if (style == VoiceStyle.Full) FULL_FILLERS else listOf(WAIT_WORD)

    /** Every filler either style may say, so that hearing one back is recognised as Vela's own voice. */
    val allFillers: List<String> get() = FULL_FILLERS + WAIT_WORD

    /**
     * What to say for a task that succeeded with [text]. In [VoiceStyle.Brief] a long result becomes [DONE_LINE], unless
     * [askedQuestion]: then the result is the answer and is said in full. The screen keeps showing the whole text.
     */
    fun spokenOutcome(text: String, style: VoiceStyle, askedQuestion: Boolean): String {
        val clean = text.trim()
        if (style == VoiceStyle.Full) return clean
        if (clean.isEmpty()) return DONE_LINE
        if (askedQuestion || words(clean).size <= SHORT_WORDS) return clean
        return DONE_LINE
    }

    /** The request asks for something to be found out or told, rather than for something to be done. */
    fun isQuestion(request: String): Boolean {
        val text = Normalizer.normalize(request.lowercase(Locale.ROOT), Normalizer.Form.NFC).trim()
        if (text.isEmpty()) return false
        if (text.endsWith("?")) return true
        val w = words(text)
        if (w.isEmpty()) return false
        val joined = " " + w.joinToString(" ") + " "
        if (QUESTION_WORDS.any { it in w }) return true
        if (QUESTION_PHRASES.any { " $it " in joined }) return true
        if (w.last() in QUESTION_ENDINGS) return true
        return INFO_STARTS.any { joined.startsWith(" $it ") }
    }

    private fun words(text: String) = text.split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }

    private val QUESTION_WORDS = setOf("gì", "nào", "ai", "đâu", "sao", "mấy", "hả", "nhỉ")
    private val QUESTION_PHRASES = listOf("bao nhiêu", "bao giờ", "khi nào", "thế nào", "như nào", "ra sao", "có phải", "cho biết", "cho tôi biết")
    private val QUESTION_ENDINGS = setOf("không", "chưa", "à", "chứ")
    private val INFO_STARTS = listOf("kiểm tra", "đọc", "tra", "tra cứu", "tìm hiểu", "xem giúp", "xem hộ", "xem thử", "hỏi")
}
