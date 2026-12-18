package com.wangzan101.mika.core.reflex

/**
 * Spoken scam checks and the call guard switch, matched on the normalised ASCII text. These are questions ("… có lừa đảo
 * không?"), so they are matched before the question guard; anything asking how scams work, or about a phone number,
 * goes on to the model.
 */
internal object VietnameseScamCommands {
    private const val SCAM = """(lua dao|lua gat|gia mao|scam)"""
    private val ABOUT_SCAMS = Regex("""\b(la gi|the nao|nhu the nao|cach|lam sao|tai sao|vi sao|phong chong|nhan biet|bao nhieu)\b""")
    private val CHECK = Regex("""\b(kiem tra|xem|xem giup|xem thu|co phai|phai khong|co .*khong|co an toan|an toan khong|dang tin|tin duoc)\b""")
    private val SCAM_WORD = Regex("""\b$SCAM\b""")
    private val SAFE_WORD = Regex("""\b(an toan|dang tin|tin duoc)\b""")
    private val MESSAGE = Regex("""\b(tin nhan|sms|tin vua|tin moi)\b""")
    private val NOTIFICATION = Regex("""\bthong bao\b""")
    private val CLIPBOARD = Regex("""\b(link|duong link|duong dan|vua copy|vua chep|sao chep|da chep|da copy|copy|clipboard)\b""")
    private val NUMBER = Regex("""\b(so nay|so vua goi|so dien thoai|so la|cuoc goi)\b""")

    private val GUARD = """(che do |tinh nang )?(chong|canh bao|bao ve khoi) $SCAM( khi goi| cuoc goi)?"""
    private val GUARD_ON = Regex("^(bat|mo|kich hoat|bat lai) " + GUARD + "$")
    private val GUARD_OFF = Regex("^(tat|ngung|dung|huy) " + GUARD + "$")
    private val GUARD_ASK = Regex("^" + GUARD + " (co |da |dang )*(bat|mo)( chua| khong)?$")

    fun match(ascii: String): ReflexIntent? {
        val t = ascii.trim().trimEnd('?', '.', '!', ' ')
        if (GUARD_ON.matches(t)) return ReflexIntent.ScamGuard(true)
        if (GUARD_OFF.matches(t)) return ReflexIntent.ScamGuard(false)
        if (GUARD_ASK.matches(t)) return ReflexIntent.ScamGuard(null)
        if (!SCAM_WORD.containsMatchIn(t) && !(SAFE_WORD.containsMatchIn(t) && CLIPBOARD.containsMatchIn(t))) return null
        if (ABOUT_SCAMS.containsMatchIn(t) || NUMBER.containsMatchIn(t) || !CHECK.containsMatchIn(t)) return null
        return when {
            CLIPBOARD.containsMatchIn(t) -> ReflexIntent.CheckScam(ScamSource.Clipboard)
            NOTIFICATION.containsMatchIn(t) -> ReflexIntent.CheckScam(ScamSource.LastNotification)
            MESSAGE.containsMatchIn(t) -> ReflexIntent.CheckScam(ScamSource.LastMessage)
            else -> null
        }
    }
}
