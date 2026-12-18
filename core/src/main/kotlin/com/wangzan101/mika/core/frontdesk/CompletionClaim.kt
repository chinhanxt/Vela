package com.wangzan101.mika.core.frontdesk

import java.text.Normalizer
import java.util.Locale

/**
 * Whether a reply asserts that a phone action has been carried out ("Đã mở YouTube…", "Tôi đã bật nhạc rồi",
 * "Gọi cho Lan rồi ạ", "I've opened YouTube"). A model that can only talk must never say that: the action is real only
 * when a reflex or a task reported it. Questions ("Bác đã gọi cho Lan chưa?"), conditions ("Khi bác đã bật Trợ năng…"),
 * negations ("Tôi chưa mở được"), and what the user did ("Bác đã mở rồi") are not claims.
 */
object CompletionClaim {
    private const val VERBS = "mở|bật|tắt|gọi|gọi điện|nhắn|nhắn tin|gửi|đặt|hẹn|chụp|quay|phát|chơi|tìm|tìm thấy|chuyển|tải|cài|xóa|xoá|" +
        "lưu|ghi|nhắc|tăng|giảm|chỉnh|vào|mua|thanh toán|chia sẻ|đăng|bấm|nhấn|kết nối|ngắt|khóa|khoá|thêm|làm xong|hoàn thành|xong"

    /** "đã <verb>" with up to two words between ("đã giúp bác mở", "đã được bật"). */
    private val DONE = Regex("""(?<![\p{L}\p{N}])đã\s+(?:[\p{L}\p{N}]+\s+){0,2}?(?:$VERBS)(?![\p{L}\p{N}])""")

    /** "<verb> … rồi" claims ("mở YouTube rồi", "gọi cho Lan rồi ạ"), and plain "xong rồi". */
    private val VERB_THEN_DONE = Regex(
        """(?<![\p{L}\p{N}])(?:$VERBS)(?:\s+[\p{L}\p{N}%]+){0,5}\s+rồi(?=\s*$|\s+(?:ạ|nhé|nha|nhá|đó|đấy|đây|nè|bác|bà|ông|cô|chú|anh|chị|con|cháu|em|mà)(?![\p{L}\p{N}]))""",
    )
    private val FINISHED = Regex("""(?<![\p{L}\p{N}])(?:xong rồi|hoàn tất rồi|đã hoàn tất|đã xong|đang phát)(?![\p{L}\p{N}])""")

    private val ENGLISH = Regex(
        """\b(?:i've|i have|i just|i already)\s+(?:\w+\s+)?(?:opened|turned on|turned off|called|sent|set|played|started|launched|booked|messaged|searched|found)\b|\b(?:done|all set)[.!]""",
        RegexOption.IGNORE_CASE,
    )

    /** Words that make the clause not a statement of something done (by the assistant). */
    private val NOT_DONE = Regex(
        """(?<![\p{L}\p{N}])(?:chưa|không|chẳng|chả|đâu có|nếu|khi|sau khi|lúc|giả sử|hãy|cần|phải|nên|sẽ|có thể|được không|thử|muốn|định|để|sắp|chuẩn bị)(?![\p{L}\p{N}])""",
    )

    /** The listener (the user) as the one who did it: "bác đã mở", "bà đã bật rồi". */
    private val USER_DID = Regex(
        """(?<![\p{L}\p{N}])(?:bác|bà|ông|cô|chú|anh|chị|bạn|mẹ|bố|má|người dùng|họ)\s+(?:cũng\s+|vừa\s+|mới\s+)?(?:đã\s+)""",
    )

    /** A clause ending like a question ("bác thấy chưa", "nghe được không"). */
    private val QUESTION_END = Regex("""(?<![\p{L}\p{N}])(?:chưa|không|hả|à|nhỉ|chứ|sao)\s*$""")
    private val CLAUSES = Regex("""[,;:.!?…\n]+|(?<![\p{L}\p{N}])(?:nhưng|và|rồi sau đó)(?![\p{L}\p{N}])""")

    fun asserts(reply: String): Boolean {
        if (reply.isBlank()) return false
        val text = Normalizer.normalize(reply, Normalizer.Form.NFC).lowercase(Locale.ROOT)
        if (ENGLISH.containsMatchIn(text)) return true
        for (sentence in sentences(text)) {
            val clauses = sentence.split(CLAUSES).map { it.trim() }.filter { it.isNotEmpty() }
            val asked = sentence.trimEnd().endsWith('?')
            for ((i, c) in clauses.withIndex()) {
                if (QUESTION_END.containsMatchIn(c) || (asked && i == clauses.lastIndex)) continue
                if (!DONE.containsMatchIn(c) && !VERB_THEN_DONE.containsMatchIn(c) && !FINISHED.containsMatchIn(c)) continue
                if (NOT_DONE.containsMatchIn(c) || USER_DID.containsMatchIn(c)) continue
                return true
            }
        }
        return false
    }

    private fun sentences(text: String): List<String> =
        text.split(Regex("""(?<=[.!?…\n])\s+""")).map { it.trim() }.filter { it.isNotEmpty() }
}

/**
 * Holds a streamed reply back one clause at a time and lets through only clauses that do not claim a phone action
 * as done ([CompletionClaim]), unless [verified] says an action really did succeed (a reflex acted, a task finished).
 * The first claiming clause and everything after it are dropped and [blocked] turns true: the caller then says
 * something honest instead (and may start the action itself). Text is released at clause and sentence ends, where
 * speech that reads the reply aloud cuts anyway, so the first words are heard as early as before. Text without any
 * Latin letter (claims are only recognised in Vietnamese and English) is not held at all.
 */
class ClaimGate(private val verified: () -> Boolean = { false }) {
    private val pending = StringBuilder()

    /** A claim was cut out of the reply. */
    var blocked = false
        private set

    /** Takes the next streamed [delta]; returns what may be shown and spoken now (possibly empty). */
    fun feed(delta: String): String {
        if (blocked) return ""
        pending.append(delta)
        if (pending.none(::latin)) {
            val all = pending.toString()
            pending.setLength(0)
            return all
        }
        val end = releasableEnd(pending)
        if (end <= 0) return ""
        val ready = pending.substring(0, end)
        pending.delete(0, end)
        return pass(ready)
    }

    /** The reply is complete: checks and returns what is still held back. */
    fun finish(): String {
        if (blocked) return ""
        val rest = pending.toString()
        pending.setLength(0)
        return pass(rest)
    }

    private fun pass(text: String): String {
        if (text.isEmpty()) return ""
        // each sentence on its own: the honest ones before a claim still go out
        val out = StringBuilder()
        var start = 0
        for (cut in sentenceEnds(text) + text.length) {
            if (cut <= start) continue
            val sentence = text.substring(start, cut)
            if (CompletionClaim.asserts(sentence) && !verified()) {
                blocked = true
                pending.setLength(0)
                return out.toString()
            }
            out.append(sentence)
            start = cut
        }
        return out.toString()
    }

    private fun sentenceEnds(text: String): List<Int> {
        val ends = mutableListOf<Int>()
        for (i in text.indices) {
            if (text[i] in BOUNDARIES && (i + 1 == text.length || text[i + 1].isWhitespace())) ends += i + 1
        }
        return ends
    }

    /** Up to the last clause or sentence end that is surely one (followed by white space); a long run without one goes as is. */
    private fun releasableEnd(buf: CharSequence): Int {
        for (i in buf.length - 2 downTo 0) {
            if (buf[i] in BOUNDARIES && buf[i + 1].isWhitespace()) return i + 1
        }
        if (buf.length > MAX_HELD && buf.last().isWhitespace()) return buf.length
        return 0
    }

    private fun latin(c: Char) = c in 'a'..'z' || c in 'A'..'Z' || c in '\u00C0'..'\u024F' || c in '\u1E00'..'\u1EFF'

    private companion object {
        val BOUNDARIES = setOf('.', '!', '?', '…', '\n', ',', ';', ':', '。', '！', '？', '，')
        const val MAX_HELD = 240
    }
}
