package com.wangzan101.mika.voice.turn

import java.util.Locale

/** Does a Vietnamese sentence sound finished where it stops? */
internal enum class Ending {
    /** Stops on a word that needs another one: "gọi cho…", "tôi muốn…", "ừm…". */
    Open,
    /** Could end here or go on. */
    Plain,
    /** Ends the way requests and questions end: "… nhé", "… giúp tôi", "… không?". */
    Closed,
}

internal object SentenceEnd {
    private val open = setOf(
        // thinking aloud
        "ừm", "ờm", "ờ", "ơ", "ừmm", "hừm", "ưm", "ậm", "um", "uhm",
        // joins two parts
        "và", "với", "thì", "là", "mà", "nhưng", "vì", "nên", "để", "cho", "của", "bằng", "từ", "đến", "tới", "ở", "trong", "trên", "hoặc", "hay", "nếu", "khi", "lúc", "về", "tại", "bởi", "như", "rằng", "xong",
        // asks for its object
        "gọi", "nhắn", "gửi", "mở", "tìm", "nhắc", "bật", "muốn", "cần", "đang", "sẽ", "hãy", "bảo", "hỏi", "kiếm",
        // counts or names what comes next
        "cái", "con", "số", "những", "các", "một", "mỗi", "tên", "ngày", "thứ", "người", "anh", "chị", "cô", "chú", "ông",
    )
    private val openPairs = setOf("tên là", "số là", "giúp tôi", "giúp mình", "giùm tôi", "hộ tôi", "cho tôi")
    private val closed = setOf(
        "nhé", "nha", "nhá", "nghen", "đi", "ạ", "không", "chưa", "gì", "nào", "đâu", "sao", "thế", "vậy", "à", "hả", "hở", "giùm", "hộ", "giúp", "luôn", "ngay", "được", "thôi", "ơn", "nhiêu",
    )
    /**
     * "dừng lại", "tăng âm lượng lên": a short command that has said where things go. Only short ones: in a long
     * sentence "… phản lại xuống" is often followed by more after a breath.
     */
    private val direction = setOf("lên", "xuống", "lại")
    /** A whole turn of one answer word. */
    private val answers = setOf("có", "vâng", "dạ", "ừ", "ok", "okay", "oke", "đúng", "phải", "đồng ý")
    private val done = setOf("xong", "được", "đủ", "đúng", "thôi", "hết", "ổn")
    /** "mấy giờ rồi", "con ăn gì rồi": a question, where a bare "… rồi" announces the next step. */
    private val asks = setOf("mấy", "gì", "nào", "sao", "đâu", "ai", "nhiêu", "chưa")
    private val self = setOf("tôi", "mình", "bác", "cháu", "em", "bà", "cụ", "tui", "tớ")

    fun of(text: String): Ending {
        val raw = text.trim()
        if (raw.isEmpty()) return Ending.Open
        if (raw.endsWith("?") || raw.endsWith("!")) return Ending.Closed
        if (raw.endsWith(",") || raw.endsWith("…") || raw.endsWith("...") || raw.endsWith("-")) return Ending.Open
        // a sum that is still being told: "mua ba ký cam, mỗi ký 45 nghìn …"
        if (com.wangzan101.mika.core.reflex.EverydaySums.unfinished(raw)) return Ending.Open
        val words = raw.lowercase(Locale.ROOT).split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }
        val last = words.lastOrNull() ?: return Ending.Open
        val before = words.getOrNull(words.size - 2)
        if (words.joinToString(" ") in answers) return Ending.Closed
        if (last in direction && words.size in 2..SHORT_COMMAND) return Ending.Closed
        // "số 0 9 1 2 …": a number being read out, not yet as long as a phone number
        if (last.all(Char::isDigit) && "số" in words) {
            return if (words.filter { it.all(Char::isDigit) }.sumOf { it.length } < PHONE_DIGITS) Ending.Open else Ending.Plain
        }
        if (last == "rồi") return if (before == null || before in done || words.any { it in asks }) Ending.Closed else Ending.Open
        if (last == "xong") return if (words.size <= 3) Ending.Closed else Ending.Open
        // "… giúp tôi" ends a request, unless it opens one
        if (before != null && "$before $last" in openPairs) return if (words.size > 3 && last in self) Ending.Closed else Ending.Open
        // "gọi cho mẹ", "gọi con": family words name a person when a verb of calling stands before them
        if (last in open) return if (last in family && before in reach) Ending.Plain else Ending.Open
        if (last in closed) return Ending.Closed
        return Ending.Plain
    }

    private val family = setOf("con", "anh", "chị", "cô", "chú", "ông")
    private val reach = setOf("cho", "gọi", "nhắn", "với", "của")
    private const val PHONE_DIGITS = 9
    private const val SHORT_COMMAND = 5
}
