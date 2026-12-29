package com.wangzan101.mika.core.reflex

import java.text.Normalizer

/**
 * Commands that work over any app on the screen ("bấm vào Gửi", "gõ chữ xin chào", "đọc màn hình") and small things
 * done on the phone itself (lịch âm, chuông/rung, bộ nhớ, khoá và chụp màn hình).
 */
internal object VietnameseToolCommands {
    private fun lower(raw: String) = Normalizer.normalize(raw.lowercase().trim(), Normalizer.Form.NFC)
        .replace(Regex("""[.!?,;]+$"""), "").replace(Regex("""\s+"""), " ").trim()

    private const val CALL = """(?:vela\s+(?:ơi\s+)?)?"""
    private const val POLITE = """(?:\s+(?:đi|giúp|giùm|dùm|hộ|với|nhé|nha|cho tôi|giúp tôi|giùm tôi|cái))*"""

    // Accented on purpose: without accents "nhấn" is "nhắn" and "ấn" is "ăn".
    private val TAP = Regex("""^$CALL(?:bấm|nhấn|chạm|ấn|chọn)(?:\s+vào)?(?:\s+(?:nút|chữ|mục|ô|dòng|biểu tượng|nút chữ))?\s+(.{1,40}?)$POLITE$""")
    private val TYPE = Regex("""^$CALL(?:gõ|nhập|điền|viết chữ|gõ chữ|nhập chữ|viết vào)(?:\s+(?:chữ|vào|câu|dòng chữ|vào ô))?\s+(.{1,200})$""")
    private val NOT_TAP_TARGETS = setOf("đi", "giúp", "vào", "gọi", "nhắn", "tin nhắn")
    /** "bấm giờ 2 phút": a timer. */
    private val NOT_TAP_START = Regex("""^(?:giờ|đồng hồ)(?:\s|$)""")

    private val READ_SCREEN = Regex(
        """^(?:doc|doc to|doc giup|doc dum|doc ho|doc cho (?:toi|tui|bac|me|ba|bo|ong|ba) nghe)(?:\s+(?:toi|tui|bac))?(?:\s+(?:noi dung|chu|het))?(?:\s+(?:tren|o|trong))?\s+man hinh(?:\s+(?:nay|nhe|di|voi))*$|""" +
            """^(?:tren\s+)?man hinh(?:\s+nay)?\s+(?:dang\s+)?(?:co gi|hien gi|ghi gi|viet gi|noi gi)(?:\s+(?:vay|the|do|a))*$|^(?:trang nay|cai nay|o day)\s+(?:ghi|viet|noi)\s+gi(?:\s+(?:vay|the|do))*$"""
    )
    private val LOCK = Regex("""^(?:khoa|tat)\s+man hinh(?:\s+(?:di|lai|nhe|giup))*$""")
    private val SCREENSHOT = Regex("""^chup\s+(?:lai\s+)?man hinh(?:\s+(?:di|nay|lai|nhe|giup))*$""")
    private val STORAGE = Regex("""(?:bo nho|dung luong)(?:\s+(?:may|dien thoai|trong))?\s+(?:con\s+)?(?:bao nhieu|nhieu khong|het chua|day chua|con trong|con lai bao nhieu)|\bcon (?:lai |trong )?(?:bao nhieu|may) (?:bo nho|dung luong|gb|giga)\b""")
    private val LAST_PHOTO = Regex("""^(?:mo|xem|coi)\s+(?:lai\s+)?(?:anh|hinh|tam anh|buc anh|tam hinh)\s+(?:vua|moi)\s+(?:chup|chup xong)(?:\s+(?:luc nay|di|nhe))*$""")
    private val RINGER = listOf(
        Ringer.Vibrate to Regex("""^(?:chuyen|de|bat|cho)\s+(?:may\s+)?(?:sang\s+)?(?:che do\s+)?rung(?:\s+(?:thoi|di|nhe))*$"""),
        Ringer.Silent to Regex("""^(?:chuyen|de|bat|cho)\s+(?:may\s+)?(?:sang\s+)?(?:che do\s+)?im lang(?:\s+(?:di|nhe))*$|^tat\s+(?:tieng\s+)?chuong(?:\s+(?:di|nhe))*$"""),
        Ringer.Normal to Regex("""^(?:bat|mo)\s+(?:lai\s+)?(?:tieng\s+)?chuong(?:\s+lai)?(?:\s+(?:di|nhe))*$|^(?:tat|bo)\s+(?:che do\s+)?(?:rung|im lang)(?:\s+(?:di|nhe))*$"""),
    )
    private val LUNAR = Regex("""\bam lich\b|\bngay may am\b|\bmung may\b|\bthang may am\b|\bngay am\b""")

    fun match(raw: String, ascii: String): ReflexIntent? {
        val text = lower(raw)
        val f = VietnameseCareCommands.foldRaw(raw)
        if (READ_SCREEN.matches(f)) return ReflexIntent.ReadScreen
        if (LOCK.matches(f)) return ReflexIntent.LockScreen
        if (SCREENSHOT.matches(f)) return ReflexIntent.TakeScreenshot
        if (LAST_PHOTO.matches(f)) return ReflexIntent.OpenLastPhoto
        if (f.length < 60 && STORAGE.containsMatchIn(f)) return ReflexIntent.StorageLeft
        RINGER.firstOrNull { it.second.matches(f) }?.let { return ReflexIntent.RingerMode(it.first) }
        if (f.length < 60 && LUNAR.containsMatchIn(f)) return ReflexIntent.LunarDate(if (Regex("""\b(?:ngay mai|mai)\b""").containsMatchIn(f)) 1 else 0)
        TAP.matchEntire(text)?.let { m ->
            val label = m.groupValues[1].trim()
            if (label.isNotEmpty() && label !in NOT_TAP_TARGETS && !NOT_TAP_START.containsMatchIn(label) && label.split(' ').size <= 6) return ReflexIntent.ScreenTap(label)
        }
        TYPE.matchEntire(text)?.let { m -> return ReflexIntent.TypeText(raw.trim().takeLast(m.groupValues[1].length).trim()) }
        return null
    }
}
