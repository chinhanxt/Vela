package com.wangzan101.mika.core.reflex

/**
 * Things done without looking for a button: answering or opening the message that just came (through its notification),
 * clearing notifications, and searching inside the apps people here use ("tìm nồi cơm trên shopee") by the app's own link.
 */
internal object VietnameseAppCommands {
    private const val MSG = """(?:tin nhan|tin|cuoc tro chuyen|doan chat)"""
    private const val SAY = """(?:la|rang|noi la|noi rang|bao la|bao)"""

    private val REPLY_TO = Regex("""^(?:tra loi|nhan lai|rep|hoi am)\s+(?:$MSG\s+)?(?:(?:cho|cua|voi)\s+)?(.+?)\s+$SAY\s+(.+)$""")
    private val REPLY_LAST = Regex("""^(?:tra loi|nhan lai|rep|hoi am)\s+(?:$MSG\s+)?(?:(?:do|nay|vua roi|moi nhat)\s+)?$SAY\s+(.+)$""")
    private val OPEN_OF = Regex("""^(?:mo|vao|xem)\s+(?:$MSG|thong bao)\s+(?:moi\s+)?(?:cua|tu)\s+(.+?)$""")
    private val OPEN_LAST = Regex("""^(?:mo|vao)\s+(?:cai\s+)?(?:$MSG|thong bao)\s+(?:do|nay|vua roi|moi nhat|vua toi|moi toi|cuoi cung)$""")
    private val WHO_WROTE = Regex(
        """^(?:ai\s+(?:vua\s+|moi\s+)?nhan(?:\s+tin)?(?:\s+cho\s+(?:toi|tui|minh|me|ba|bo|ong))?|(?:co\s+)?ai\s+nhan(?:\s+tin)?(?:\s+cho\s+(?:toi|tui|minh|me|ba|bo|ong))?\s+(?:khong|chua))(?:\s+(?:vay|the|do|a))?$"""
    )
    private val CLEAR = Regex("""^(?:xoa|don|don dep|tat|dep)\s+(?:het\s+|tat ca\s+|sach\s+|cac\s+)*thong bao(?:\s+(?:di|het|cu))*$""")

    private val APPS: List<Pair<SearchApp, String>> = listOf(
        SearchApp.Shopee to "(?:shopee|sop pi|shop pi|sho pi)", SearchApp.Lazada to "(?:lazada|la za da)", SearchApp.Tiki to "(?:tiki|ti ki)",
        SearchApp.TikTok to "(?:tiktok|tik tok)", SearchApp.Facebook to "(?:facebook|phay buc|fb)", SearchApp.ZingMp3 to "(?:zing mp3|zing|zinh mp3)",
        SearchApp.PlayStore to "(?:ch play|google play|cua hang play|play store|cua hang ung dung)",
    )
    private val SEARCHES = APPS.map { (app, name) ->
        app to listOf(
            Regex("""^(?:mo|vao|len)\s+$name\s+(?:(?:roi|va|de)\s+)?(?:tim kiem|tim|kiem|mua|xem|nghe)\s+(.+)$"""),
            Regex("""^(?:tim kiem|tim|kiem|mua|xem gia|tra gia|xem|nghe)\s+(.+?)\s+(?:tren|o|trong|ben)\s+$name$"""),
        )
    }
    private val GET_APP = Regex("""^(?:tai|cai|cai dat|tai ve)\s+(?:cho\s+\S+\s+)?(?:ung dung|app|phan mem|tro choi|game)\s+(.+)$""")

    /** More than one thing asked at once belongs to the agent. */
    private val AND_THEN = Regex("""\s(?:roi|sau do|xong)\s+(?:gui|dat|mua|goi|thanh toan|nhan|mo|chup)(?:\s|$)""")

    fun match(cleaned: String, ascii: String): ReflexIntent? {
        if (ascii.length > 200) return null
        fun cut(r: IntRange) = (if (cleaned.length == ascii.length) cleaned else ascii).substring(r).trim()
        REPLY_LAST.matchEntire(ascii)?.let { return ReflexIntent.ReplyMessage(null, cut(it.groups[1]!!.range)) }
        REPLY_TO.matchEntire(ascii)?.let { m ->
            val who = m.groupValues[1]
            if (who.split(' ').size <= 5 && !who.startsWith("cau hoi") && !who.startsWith("email")) {
                return ReflexIntent.ReplyMessage(cut(m.groups[1]!!.range), cut(m.groups[2]!!.range))
            }
        }
        if (OPEN_LAST.matches(ascii)) return ReflexIntent.OpenMessage(null)
        OPEN_OF.matchEntire(ascii)?.let { m ->
            if (m.groupValues[1].split(' ').size <= 5 && "zalo" !in m.groupValues[1]) return ReflexIntent.OpenMessage(cut(m.groups[1]!!.range))
        }
        if (WHO_WROTE.matches(ascii)) return ReflexIntent.WhoWrote
        if (CLEAR.matches(ascii)) return ReflexIntent.ClearNotifications
        if (AND_THEN.containsMatchIn(ascii)) return null
        for ((app, forms) in SEARCHES) for (re in forms) re.matchEntire(ascii)?.let { return ReflexIntent.AppSearch(app, cut(it.groups[1]!!.range)) }
        GET_APP.matchEntire(ascii)?.let { return ReflexIntent.AppSearch(SearchApp.PlayStore, cut(it.groups[1]!!.range)) }
        return null
    }
}
