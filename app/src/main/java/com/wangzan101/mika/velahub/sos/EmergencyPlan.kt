package com.wangzan101.mika.velahub.sos

import java.util.Locale

/** One person to alert. [zaloName] is how they appear in Zalo when it differs from [name] (blank = same). */
data class SosContact(val name: String, val phone: String, val zaloName: String = "")

/** Where the phone is, as far as it knows. */
data class SosPlace(val lat: Double, val lng: Double, val accuracyM: Float?)

/** The pure parts of an emergency alert: what the message says, who is called, what counts as answered. */
object EmergencyPlan {
    const val MAX_CONTACTS = 3
    const val COUNTDOWN_S = 5

    fun message(owner: String, reason: String, place: SosPlace?, batteryPct: Int?, clock: String): String = buildString {
        val who = owner.trim().ifEmpty { "Người nhà của bạn" }
        append("KHẨN CẤP từ Vela: ").append(who).append(" ").append(reason.trim().ifEmpty { "đang gặp chuyện khẩn" }).append(", cần giúp ngay!")
        if (place != null) {
            append("\nVị trí: ").append(mapLink(place))
            place.accuracyM?.let { append(" (sai số khoảng ").append(it.toInt().coerceAtLeast(1)).append(" m)") }
        } else {
            append("\nChưa lấy được vị trí.")
        }
        batteryPct?.let { append("\nPin điện thoại: ").append(it).append("%.") }
        append("\nLúc ").append(clock).append(". Hãy gọi lại ngay.")
    }

    fun allClear(owner: String, clock: String): String =
        "Vela: ${owner.trim().ifEmpty { "Người nhà của bạn" }} báo đã ổn lúc $clock, không cần lo nữa."

    fun mapLink(p: SosPlace): String = String.format(Locale.ROOT, "https://maps.google.com/?q=%.6f,%.6f", p.lat, p.lng)

    /** Contacts in the order they are called, without duplicates and without numbers that cannot be dialled. */
    fun callOrder(contacts: List<SosContact>): List<SosContact> =
        contacts.map { it.copy(name = it.name.trim(), phone = dialable(it.phone)) }
            // someone reached only on Zalo has no number: messages and Zalo calls still work for them
            .filter { it.phone.length >= 3 || it.zaloName.isNotBlank() }
            .distinctBy { if (it.phone.isBlank()) "zalo:" + it.zaloName.trim().lowercase() else digits(it.phone) }
            .take(MAX_CONTACTS)

    fun dialable(phone: String): String = phone.filter { it.isDigit() || it == '+' }

    /** Last 9 digits: "+84 912…" and "0912…" are the same number. */
    fun digits(phone: String): String = phone.filter(Char::isDigit).takeLast(9)

    /** An outgoing call that was picked up has a talk time; an unanswered or declined one has none. */
    fun answered(durationS: Long?): Boolean = (durationS ?: 0L) > 0L

    /** What a person answers to "bác có muốn Vela gọi con không?" or "bác có sao không?". */
    enum class Reply { Call, Fine, Unclear }

    private val SURELY_FINE = Regex("""\b(?:khong sao|co sao dau|sao dau|on roi|toi on|tui on|van on|on ma|binh thuong|khong co gi|khoe|khoe roi|khong can|dung goi|khoi goi|thoi khoi|thoi)\b""")
    private val CALL = Regex("""\b(?:co|goi|cuu|giup|dau|nga|met|u|vang|duoc|nhanh|kho tho)\b""")
    /** Without "thôi", "khoẻ", "không cần": folded they are also "thời", "khoe", and come up in any talk near the phone. */
    private val UNHURT = Regex("""\b(?:khong sao|khong bi sao|co sao dau|toi on|tui on|van on|on roi|on ma|binh thuong)\b""")
    private val NEEDS_HELP = Regex("""\b(?:co|goi|cuu|giup|dau|nga|met|nhanh|kho tho)\b""")
    private val BARE_NO = Regex("""\b(?:khong|on|khoi)\b""")

    /**
     * After a fall only a clear "không sao", "tôi ổn" calls it off: a stray "không", room noise or a piece of Vela's own
     * question must not leave someone on the floor.
     */
    /** The words that decided it (for the log: nothing else that was said near the phone). */
    fun decidedBy(said: String): String = fold(said).let { UNHURT.find(it)?.value ?: NEEDS_HELP.find(it)?.value ?: "-" }

    fun replyAfterFall(said: String): Reply = reply(said).let { r ->
        val t = fold(said)
        when {
            r == Reply.Fine && !UNHURT.containsMatchIn(t) -> Reply.Unclear
            // "vâng", "được" answer nothing here
            r == Reply.Call && !NEEDS_HELP.containsMatchIn(t) -> Reply.Unclear
            else -> r
        }
    }

    private fun fold(said: String): String =
        java.text.Normalizer.normalize(said.lowercase().replace('đ', 'd'), java.text.Normalizer.Form.NFD)
            .replace(Regex("""\p{Mn}+"""), "").replace(Regex("""[^a-z0-9 ]+"""), " ").replace(Regex("""\s+"""), " ").trim()

    fun reply(said: String): Reply {
        val t = fold(said)
        return when {
            // a cough is often written down as "ừ"
            t.length <= 1 -> Reply.Unclear
            SURELY_FINE.containsMatchIn(t) -> Reply.Fine
            CALL.containsMatchIn(t) -> Reply.Call
            BARE_NO.containsMatchIn(t) -> Reply.Fine
            else -> Reply.Unclear
        }
    }

    fun askLine(reason: String): String = "Bác ${reason.ifBlank { "không khoẻ" }} à? Bác có muốn Vela gọi con không?"
    const val ASK_AGAIN = "Bác ơi, bác có nghe Vela không? Nếu bác không trả lời, Vela sẽ gọi con ngay."
    const val FALL_LINE = "Bác ơi, bác có sao không? Điện thoại vừa rơi mạnh. Bác trả lời Vela nhé."
    const val FALL_AGAIN = "Bác ơi! Bác có sao không? Bác không trả lời thì Vela gọi con ngay."

    /** What Vela says before calling, while the person can still cancel. */
    fun countdownLine(first: SosContact?): String =
        if (first == null) "Bác chưa có người liên hệ khẩn cấp. Sau năm giây Vela sẽ mở sẵn số cấp cứu một trăm mười lăm. Nếu bác không sao, bấm nút xanh to."
        else "Bác có sao không? Vela sẽ nhắn tin và gọi cho ${first.name} sau năm giây. Nếu bác không sao, bấm nút xanh to."
}
