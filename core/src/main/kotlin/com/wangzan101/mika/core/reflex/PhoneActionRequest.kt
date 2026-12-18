package com.wangzan101.mika.core.reflex

/**
 * Whether a Vietnamese utterance asks Vela to *do* something on the phone (open, turn on, call, send, play, set, search…),
 * as opposed to chatting or asking how something works. Such a request must reach a path that can actually act
 * (a System 1 reflex, or a dispatched task with phone tools) and never be answered by a model that can only talk.
 *
 * Deliberately narrow: the utterance must *start* with an action verb (after politeness, wake words and "bạn có thể /
 * hãy / tôi muốn") followed by an object, and must not be a how/why question. Compound commands
 * ("mở youtube và bật một bài nhạc") count as one request. "tôi vẫn chưa thấy mở youtube" is not a fresh command but
 * a [isRetry] complaint that an earlier request was not done.
 */
object PhoneActionRequest {
    private const val MAX_CHARS = 220

    /** How-to, why, conditional or definition questions: the user wants an explanation, not an action. */
    private val EXPLAIN = Regex(
        """(?<![\p{L}\p{N}])(?:như thế nào|thế nào|làm sao|làm thế nào|bằng cách nào|cách nào|cách để|hướng dẫn|tại sao|vì sao|sao lại|là gì|nghĩa là|có nên|nếu|giả sử)(?![\p{L}\p{N}])""",
    )

    /** Openers that keep the request a request: "bạn có thể mở…", "hãy bật…", "tôi muốn nghe…", "con mở … cho bà". */
    private val OPENER = Regex(
        """^(?:(?:bạn|con|em|cháu|vela|mika|anh|chị)\s+)?(?:(?:có thể|có|làm ơn|vui lòng|hãy|thử|giúp|hộ|nhanh)\s+)*(?:(?:giúp|hộ)\s+(?:tôi|bà|ông|bác|cô|chú|mẹ|bố|ba|má|mình|em|con|cháu|anh|chị)\s+)?""",
    )
    private val WANT = Regex(
        """^(?:tôi|bà|ông|bác|cô|chú|mẹ|bố|ba|má|mình|em|con|cháu|anh|chị)\s+(?:muốn|cần|định)\s+""",
    )

    /** Verbs that, at the head of the utterance and followed by an object, ask for an action on the phone. */
    private val ACTION_HEAD = Regex(
        """^(?:mở|bật|tắt|gọi|nhắn|gửi|đặt|hẹn|chụp|quay|phát|chơi|tìm|kiếm|tra|vào|tăng|giảm|chỉnh|cài|tải|xóa|xoá|đọc|chuyển|mua|bấm|nhấn|ấn|chia sẻ|đăng|lưu|ghi|nhắc|nghe|xem|coi|kết nối|ngắt|khóa|khoá|thêm)(?![\p{L}\p{N}])\s*(.*)$""",
    )

    /** Head verb + object combinations that are idioms, not phone actions ("bật mí", "gọi tôi là…", "mở lòng"). */
    private val IDIOM = Regex(
        """^(?:bật mí|bật cười|bật khóc|mở lòng|mở miệng|mở mắt|mở lời|gọi là|gọi (?:tôi|mình|em|bà|ông|bác|cô|chú|con|cháu)\s+(?:là|bằng)|nghe (?:nói|kể|đồn|này|đây|rõ|không|chưa|thấy|được)|xem (?:nào|này|thử xem|ra|chừng|như|bộ)|coi (?:chừng|bộ|như|nào)|đọc (?:là|thế nào)|tra (?:tấn|hỏi)|chơi (?:với|cùng)|tìm hiểu)(?![\p{L}\p{N}])""",
    )

    /** "nghe" / "xem" / "coi" / "đọc" only count with something to play or show; "xem giúp tôi thời tiết" is a lookup, still fine. */
    private val MEDIA_HEAD = Regex("""^(?:nghe|xem|coi|đọc)$""")
    private val MEDIA_OBJECT = Regex(
        """(?<![\p{L}\p{N}])(?:nhạc|bài|bài hát|ca nhạc|bolero|cải lương|đài|radio|tin tức|thời sự|youtube|tiktok|video|clip|phim|tivi|ti vi|kênh|chương trình|truyện|sách nói|podcast|ảnh|hình|tin nhắn|thông báo|báo|email|thư|zalo|facebook|lịch|thời tiết|bản đồ|đường)(?![\p{L}\p{N}])""",
    )

    /** "chưa thấy mở", "vẫn chưa bật", "sao không gọi được": an earlier request was not done. */
    private val RETRY = Regex(
        """(?<![\p{L}\p{N}])(?:vẫn\s+)?(?:chưa|không|chẳng)\s+(?:thấy\s+|có\s+)?(?:(?:ai|gì)\s+)?(?:mở|bật|tắt|gọi|nhắn|gửi|đặt|phát|chơi|chạy|hiện|lên|tìm|chụp|vào)(?![\p{L}\p{N}])""",
    )
    private val RETRY_STANDALONE = Regex(
        """^(?:sao\s+)?(?:vẫn\s+)?(?:chưa|không)\s+thấy\s+(?:gì|đâu|nó|lên)(?:\s+(?:cả|hết|đâu))?$""",
    )

    /** The utterance asks for an action on the phone (a compound command counts once). */
    fun isRequest(text: String): Boolean {
        val cleaned = cleaned(text) ?: return false
        if (EXPLAIN.containsMatchIn(cleaned)) return false
        val head = stripOpeners(cleaned)
        if (IDIOM.containsMatchIn(head)) return false
        val m = ACTION_HEAD.matchEntire(head) ?: return false
        val verb = head.substring(0, head.length - m.groupValues[1].length).trim()
        val rest = m.groupValues[1].trim()
        // the object: a bare "mở đi", "tắt" (what?) stays with the conversation, which can ask back
        val obj = " $rest".replace(TAIL, "").trim()
        if (obj.isEmpty()) return false
        if (MEDIA_HEAD.matches(verb) && !MEDIA_OBJECT.containsMatchIn(obj)) return false
        return true
    }

    /** The user says something asked for earlier did not happen ("tôi vẫn chưa thấy mở youtube"). */
    fun isRetry(text: String): Boolean {
        val cleaned = cleaned(text) ?: return false
        if (EXPLAIN.containsMatchIn(cleaned)) return false
        return RETRY.containsMatchIn(cleaned) || RETRY_STANDALONE.matches(cleaned)
    }

    /** A request or a retry: either way it needs the acting path, not words. */
    fun needsAction(text: String): Boolean = isRequest(text) || isRetry(text)

    private val TAIL = Regex("""(?:\s+(?:đi|nào|lên|với|nhé|nha|ạ|được không|được chứ|giúp|hộ|cho tôi|cho bà|cho ông|cho bác|cho mẹ|cho bố|cho con))+$""")

    private fun cleaned(text: String): String? {
        if (text.isBlank() || text.length > MAX_CHARS) return null
        val norm = VietnameseNormalizer.analyze(text).cleaned
        // a question mark ending a request ("mở youtube được không?") was already dropped by the normalizer
        return norm.ifBlank { null }
    }

    private fun stripOpeners(cleaned: String): String {
        var cur = cleaned
        repeat(3) {
            val next = WANT.replaceFirst(OPENER.replaceFirst(cur, ""), "").trim()
            if (next == cur || next.isEmpty()) return cur
            cur = next
        }
        return cur
    }
}
