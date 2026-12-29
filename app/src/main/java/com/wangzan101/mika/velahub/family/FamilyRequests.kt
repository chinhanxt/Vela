package com.wangzan101.mika.velahub.family

import com.wangzan101.mika.core.reflex.ReflexIntent
import java.text.Normalizer

/** What a son or daughter asks Vela, from far away, in a Zalo message or SMS that begins with "Vela ơi". */
sealed interface FamilyAsk {
    /** "Mẹ hôm nay thế nào?": a report on the day. */
    data object Status : FamilyAsk
    /** "Mẹ đang ở đâu?": a map link. */
    data object Where : FamilyAsk
    /** "Nói với mẹ là con về muộn": read aloud on the parent's phone. */
    data class Relay(val words: String) : FamilyAsk
    /** "Gọi video cho con": the parent's phone calls them back on Zalo. */
    data class CallBack(val video: Boolean) : FamilyAsk
    /** Something to do on the parent's phone, said as the parent would say it ("nhắc tôi uống thuốc lúc 8 giờ tối"). */
    data class Do(val sentence: String) : FamilyAsk
    /** "Vela ơi" alone, or "làm được gì": what can be asked. */
    data object Help : FamilyAsk
    /** The phone is lost somewhere in the house. */
    data object Ring : FamilyAsk
}

object FamilyRequests {
    /** How the children call their parents; replaced by "tôi" so the request reads as the parent's own. */
    private const val KIN = """(?:mẹ|má|mạ|u|bầm|bố|ba|tía|cha|thầy|ông|bà|ông bà|bố mẹ|ba mẹ|ba má|cha mẹ|ông nội|bà nội|ông ngoại|bà ngoại|nội|ngoại)"""
    private val CALL_VELA = Regex("""^\s*(?:nhờ\s+(?:vela|vê la|ve la)|(?:vela|vê la|ve la)(?:\s+ơi|\s+oi|\s*,))\s*[,:.!-]*\s*""", RegexOption.IGNORE_CASE)

    fun fold(s: String): String =
        Normalizer.normalize(s.lowercase().replace('đ', 'd'), Normalizer.Form.NFD)
            .replace(Regex("""\p{Mn}+"""), "")
            .replace(Regex("""[^a-z0-9 ]+"""), " ")
            .replace(Regex("""\s+"""), " ").trim()

    /**
     * The request after "Vela ơi", or null when the message is not for Vela. The name alone does not count: Vela's own
     * answers in the chat begin with it ("Vela đã đọc cho mẹ nghe") and must never be taken for a new request.
     */
    fun forVela(message: String): String? {
        val m = CALL_VELA.find(message) ?: return null
        return message.substring(m.range.last + 1).trim()
    }

    /**
     * Who wrote and what, from a notification: a chat shows the sender as the title, a group as "Name: text" lines.
     * Null when it cannot be told.
     */
    fun sender(title: String?, text: String?): Pair<String, String>? {
        val t = text?.trim().orEmpty()
        if (t.isEmpty()) return null
        Regex("""^([^:\n]{2,40}):\s+(.+)$""", RegexOption.DOT_MATCHES_ALL).find(t)?.let { m ->
            if (forVela(m.groupValues[2]) != null) return m.groupValues[1].trim() to m.groupValues[2].trim()
        }
        val who = title?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return who to t
    }

    /**
     * What came in at the bottom of a chat between two looks at it. The keyboard and scrolling change how many rows are
     * seen at the top; two looks with nothing in common tell nothing.
     */
    fun arrived(before: List<String>, now: List<String>): List<String> {
        if (before.isEmpty()) return emptyList()
        for (i in now.size - before.size downTo 0) if (now.subList(i, i + before.size) == before) return now.drop(i + before.size)
        for (k in minOf(before.size, now.size) downTo 1) if (before.takeLast(k) == now.take(k)) return now.drop(k)
        return emptyList()
    }

    /** All the words of the name, in any order ("Lan Nguyễn" = "Nguyễn Lan"): part of a name is a stranger. */
    fun samePerson(sender: String, known: String): Boolean {
        val a = fold(sender).split(' ').filter(String::isNotEmpty).sorted()
        return a.isNotEmpty() && a == fold(known).split(' ').filter(String::isNotEmpty).sorted()
    }

    fun parse(body: String): FamilyAsk {
        val f = fold(body)
        if (f.isEmpty() || Regex("""\b(?:lam duoc gi|giup duoc gi|biet lam gi|huong dan)\b""").containsMatchIn(f)) return FamilyAsk.Help
        Regex("""^(?:noi|bao|nhan|doc|nhac nho)\s+(?:voi|cho)\s+\S+(?:\s+(?:nghe|biet))?\s*(?:la|rang)?\s*[:,]?\s*(.+)$""").find(f)?.let {
            return FamilyAsk.Relay(tail(body, it.groupValues[1]))
        }
        if (Regex("""^(?:goi|goi lai|goi dien|goi video)\b(?:\s+(?:video|zalo|lai))*(?:\s+cho)?(?:\s+(?:con|minh|em|anh|chi|toi|chau|tui))?(?:\s+(?:voi|nhe|di|nha))?$""").matches(f)) {
            return FamilyAsk.CallBack(video = "video" in f)
        }
        if (Regex("""^(?:reo|keu)(?: chuong)?(?: len)?(?: (?:di|giup|gium|ho|nha|nhe|con|voi|may|dien thoai))*$|\btim (?:cai )?dien thoai\b|\bdien thoai (?:cua )?(?:\S+ )?(?:o |de )?dau(?: (?:roi|vay|a|nhi|the|ta|mat))*$""").containsMatchIn(f)) return FamilyAsk.Ring
        if (Regex("""\b(?:o dau|dang o dau|vi tri|cho nao)\b""").containsMatchIn(f)) return FamilyAsk.Where
        val action = Regex("""^(?:nhac|dat|hen|bat|tat|mo|tang|giam|chinh|phat|doc tin|xem thoi tiet|thoi tiet|choi)\b""").containsMatchIn(f)
        if (!action && Regex("""\b(?:the nao|ra sao|khoe khong|on khong|co sao khong|hom nay|tinh hinh|bao cao|dang lam gi|pin|co bi gi)\b""").containsMatchIn(f)) {
            return FamilyAsk.Status
        }
        return FamilyAsk.Do(firstPerson(body))
    }

    /** Begins like an order to Vela ("mở…", "nhắc…"): then not being able to do it is said, instead of reading it out. */
    fun soundsLikeWork(ask: String): Boolean =
        Regex("""^(?:nhac|dat|hen|bat|tat|mo|tang|giam|chinh|phat|doc|xem|choi|goi|gui|nhan|chuyen|tim|tra|xoa|cai|chup|quay|ghi|dem|bao|noi)\b""").containsMatchIn(fold(ask))

    /** The words after the match, with their accents, cut out of the original message. */
    private fun tail(original: String, foldedTail: String): String {
        val words = original.trim().split(Regex("""\s+"""))
        val n = foldedTail.split(' ').size
        return words.takeLast(n).joinToString(" ").trim(' ', ':', ',', '"', '“', '”').ifEmpty { foldedTail }
    }

    /** "Nhắc mẹ uống thuốc", "bật wifi cho mẹ" → "nhắc tôi uống thuốc", "bật wifi": the parent's own request. */
    fun firstPerson(body: String): String {
        var t = body.trim().trimEnd('.', '!', '?')
        t = Regex("""\s+(?:giúp|hộ|cho)\s+$KIN(?:\s+(?:với|nhé|nha|nhá|đi))*$""", RegexOption.IGNORE_CASE).replace(t, "")
        t = Regex("""(?<=^|\s)(nhắc|gọi cho|đánh thức)\s+$KIN(?=\s|$)""", RegexOption.IGNORE_CASE).replace(t) { "${it.groupValues[1]} tôi" }
        t = Regex("""\s+(?:với|nhé|nha|nhá|đi)$""", RegexOption.IGNORE_CASE).replace(t, "")
        return t.trim()
    }

    /** Only what is safe from afar: no money, no messages to others, no calls to strangers, nothing that cannot be undone. */
    fun allowed(i: ReflexIntent): Boolean = when (i) {
        is ReflexIntent.SetAlarm, is ReflexIntent.SetTimer, is ReflexIntent.AdjustVolume, is ReflexIntent.AdjustBrightness,
        is ReflexIntent.ToggleSetting, is ReflexIntent.OpenApp, is ReflexIntent.PlayMusic, is ReflexIntent.YouTubeSearch,
        is ReflexIntent.MediaControl, is ReflexIntent.Weather, ReflexIntent.ReadNews, ReflexIntent.QueryBattery,
        ReflexIntent.QueryNetwork, ReflexIntent.QueryTime, ReflexIntent.QueryDate,
        is ReflexIntent.MedicineRemind, ReflexIntent.MedicineList -> true
        is ReflexIntent.ScamGuard -> i.on != false
        else -> false
    }

    const val HELP = "Vela có thể: báo mẹ hôm nay thế nào (\"Vela ơi mẹ thế nào\"), mẹ đang ở đâu, nhắc việc (\"Vela ơi nhắc mẹ uống thuốc lúc 8 giờ tối\"), " +
        "nói lại lời con (\"Vela ơi nói với mẹ là con về muộn\"), gọi video lại cho con, reo lên để tìm điện thoại (\"Vela ơi reo lên\"), mở nhạc, chỉnh âm lượng, bật wifi."
}

/** One thing worth telling the family about, kept for the day's report. */
data class FamilyEvent(val atMs: Long, val kind: String, val text: String)

/** The day's report sent back when the family asks "mẹ thế nào". */
object FamilyReport {
    fun text(owner: String, lastActiveMin: Long?, battery: Int?, charging: Boolean, events: List<FamilyEvent>, clock: (Long) -> String): String = buildString {
        val who = owner.trim().ifEmpty { "Bố/mẹ" }
        append("Vela báo về $who:\n")
        append(when {
            lastActiveMin == null -> "• Vela chưa ghi nhận được lần dùng điện thoại nào."
            lastActiveMin < 2 -> "• Đang dùng điện thoại."
            lastActiveMin < 60 -> "• Dùng điện thoại lần cuối $lastActiveMin phút trước."
            else -> "• Dùng điện thoại lần cuối ${lastActiveMin / 60} giờ ${lastActiveMin % 60} phút trước."
        })
        battery?.let { append("\n• Pin $it%").append(if (charging) ", đang sạc." else if (it <= 20) " — sắp hết, nhắc ${who.lowercase()} sạc nhé." else ".") }
        val by = events.groupBy { it.kind }
        fun line(kind: String, label: String) = by[kind]?.let { l -> append("\n• $label: ").append(l.takeLast(3).joinToString("; ") { "${it.text} (${clock(it.atMs)})" }) }
        if (by["fall"] == null && by["sos"] == null) append("\n• Không có cú ngã hay báo động nào.")
        line("fall", "Điện thoại cảm nhận cú ngã")
        line("sos", "Báo động / gọi người nhà")
        line("med", "Uống thuốc")
        line("bp", "Huyết áp")
        line("scam", "Vela đã cảnh báo lừa đảo")
        line("look", "Nhờ Vela nhìn giúp")
        line("family", "Việc con cháu nhờ")
    }
}
