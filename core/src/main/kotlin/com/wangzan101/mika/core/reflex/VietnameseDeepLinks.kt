package com.wangzan101.mika.core.reflex

import com.wangzan101.mika.core.reflex.ReflexIntent.MediaAction

/**
 * Multi-part Vietnamese requests that one Android intent can finish (Skydive-like): "mở youtube tìm nhạc Sơn Tùng",
 * "chỉ đường đến chợ Bến Thành", "tra google giá vàng", "gọi zalo cho Lan", "dừng nhạc", "bài tiếp theo".
 *
 * Every pattern is anchored on the whole (normalized, diacritic-free) utterance, so anything with more to do than the one
 * intent (sharing, sending, a second action after "rồi"/"và", a question about the result) is not matched and goes to the
 * agent. Patterns run on [VietnameseNormalizer]'s ASCII projection; the query is cut from the accented text at the same
 * offsets (the projection keeps one character per character), so searches keep the user's diacritics.
 */
internal object VietnameseDeepLinks {
    private const val SEARCH_VERB = """(?:tim kiem|tim|kiem|tra cuu|tra|search)"""
    private const val PLAY_VERB = """(?:xem|coi|nghe|phat|bat|mo|choi)"""
    private const val LINK = """(?:\s+(?:roi|va|xong|sau do))?"""
    private const val YT = """(?:youtube|yt)"""
    private const val MAP = """(?:ban do|google maps|google map|gg maps|gg map|maps|map)"""
    private const val ON = """(?:tren|o|trong|bang)"""
    private const val APP_WORD = """(?:ung dung\s+|app\s+)?"""

    // --- Media keys ---------------------------------------------------------------------------------------------------
    private const val MEDIA_NOUN = """(?:nhac|bai hat|bai nhac|bai|video|clip)"""
    private val MEDIA_PAUSE = Regex(
        """^(?:dung|tam dung|ngung|ngat|tat)\s+(?:phat\s+)?(?:nhac|bai hat|bai nhac|video|clip)(?:\s+(?:nay|lai|di))*$|""" +
            """^(?:cho\s+)?(?:nhac|bai hat|video)\s+(?:dung|tam dung|ngung)(?:\s+lai)?$""",
    )
    private val MEDIA_PLAY = Regex(
        """^(?:tiep tuc|phat tiep|choi tiep|nghe tiep|mo tiep|bat tiep)(?:\s+(?:phat|nghe|choi|xem))?(?:\s+(?:nhac|bai hat|video))?(?:\s+di)?$|""" +
            """^(?:bat|mo|phat)\s+lai\s+(?:nhac|bai hat|video)$""",
    )
    private val MEDIA_NEXT = Regex(
        """^(?:(?:chuyen|qua|sang|nhay|doi|cho|mo|bat|phat|nghe)\s+)?$MEDIA_NOUN\s+(?:tiep theo|tiep|ke tiep|ke|sau|khac|moi)$|""" +
            """^(?:chuyen|qua|doi)\s+bai(?:\s+hat)?$|^bo qua bai(?:\s+hat)?(?:\s+nay)?$|^next$""",
    )
    private val MEDIA_PREVIOUS = Regex(
        """^(?:(?:quay lai|tro lai|quay ve|tro ve|ve|lui|chuyen|qua|sang|nghe lai|mo lai|phat lai|bat lai|mo|bat|phat)\s+)?""" +
            """$MEDIA_NOUN\s+(?:truoc|truoc do|vua roi|luc nay)$""",
    )

    // --- YouTube ------------------------------------------------------------------------------------------------------
    private val YT_OPEN_THEN = Regex("""^(?:mo|vao|bat)\s+$APP_WORD$YT$LINK\s+(?:$SEARCH_VERB|$PLAY_VERB)\s+(.+)$""")
    private val YT_SEARCH_ON = Regex("""^$SEARCH_VERB\s+$ON\s+$YT\s+(.+)$""")
    private val YT_SUFFIX = Regex("""^(?:$SEARCH_VERB|$PLAY_VERB)\s+(.+?)\s+$ON\s+$YT$""")
    private val YT_HEAD = Regex("""^$YT\s+(?:$SEARCH_VERB|phat|bat|mo)\s+(.+)$""")
    /** "mở youtube nhạc Sơn Tùng": no search verb, the rest is what to look for. */
    /** "mở youtube tắt quảng cáo": what follows is something to do in YouTube, not something to look for. */
    private val ACTION_FIRST = Regex(
        """^(?:tat|bat|mo|dong|tang|giam|chinh|bo|xoa|dang|tai|chia se|like|binh luan|dang ky|huy|chuyen|doi|cai|go|them|luu|phat|nghe|xem|coi|tim|choi)(?![\p{L}\p{N}])""",
    )
    private val YT_OPEN_BARE = Regex("""^(?:mo|vao|bat|xem|coi)\s+$APP_WORD$YT\s+(.+)$""")

    // --- Music --------------------------------------------------------------------------------------------------------
    private val MUSIC = Regex("""^(?:mo cho nghe|cho nghe|bat|mo|phat|choi|nghe)\s+(nhac(?:\s+.+)?|(?:bai hat|bai nhac|ca khuc|lien khuc)\s+.+|(?:cai luong|vong co|tan co|dan ca|bolero|quan ho|hat cheo)(?:\s+.+)?)$""")
    private val MUSIC_BARE_BAI = Regex("""^(?:bat|mo|phat|nghe)\s+bai\s+(.+)$""")
    private val NOT_A_SONG_AFTER_BAI = Regex(
        """^(?:tap|hoc|giang|bao|viet|thi|van|kiem tra|thuoc|thuyet trinh|tho|doc|giai|toan)(?![\p{L}\p{N}])|""" +
            """^(?:khac|tiep|tiep theo|ke|ke tiep|sau|truoc|truoc do|nay|moi|cu)$""",
    )

    // --- Maps ---------------------------------------------------------------------------------------------------------
    private val NAV_TO = Regex(
        """^(?:chi duong|dan duong|tim duong|duong di|duong)\s+(?:cho\s+\S+\s+)?(?:di\s+)?(?:den|toi|ve|qua|sang)\s+(.+)$""",
    )
    private val NAV_BARE = Regex("""^(?:chi duong|dan duong)\s+(?!cho\s)(?:di\s+)?(.+)$""")
    private val MAP_OPEN_NAV = Regex(
        """^(?:mo|vao)\s+$APP_WORD$MAP$LINK\s+(?:chi duong|dan duong|tim duong|duong di|di)\s+(?:(?:den|toi|ve)\s+)?(.+)$""",
    )
    private val MAP_OPEN_SEARCH = Regex("""^(?:mo|vao)\s+$APP_WORD$MAP$LINK\s+(?:$SEARCH_VERB|xem|coi)\s+(.+)$""")
    private val MAP_SEARCH_ON = Regex("""^$SEARCH_VERB\s+$ON\s+$MAP\s+(.+)$""")
    private val MAP_SUFFIX = Regex("""^(?:$SEARCH_VERB|xem|coi)\s+(.+?)\s+$ON\s+$MAP$""")

    // --- Web search ---------------------------------------------------------------------------------------------------
    private const val WEB = """(?:google|mang|internet)"""
    private val WEB_ON = Regex("""^(?:$SEARCH_VERB|hoi)\s+$ON\s+$WEB\s+(.+)$""")
    private val WEB_GOOGLE = Regex("""^(?:$SEARCH_VERB|hoi)\s+google\s+(.+)$""")
    private val WEB_OPEN_THEN = Regex("""^(?:mo|vao)\s+google$LINK\s+$SEARCH_VERB\s+(.+)$""")
    private val WEB_SUFFIX = Regex("""^$SEARCH_VERB\s+(.+?)\s+$ON\s+$WEB$""")
    private val WEB_LEN_MANG = Regex("""^len mang\s+$SEARCH_VERB\s+(.+)$""")

    // --- Zalo ---------------------------------------------------------------------------------------------------------
    private const val ZALO_VERB = """(goi dien|goi video|goi|nhan tin|nhan|gui tin nhan|gui tin)"""
    private val ZALO_VERB_FIRST = Regex("""^$ZALO_VERB\s+(?:(?:qua|bang)\s+)?zalo\s+(?:cho|toi|den|voi)\s+(.+)$""")
    private val ZALO_VERB_LAST = Regex("""^$ZALO_VERB\s+(?:cho|toi|voi)\s+(.+?)\s+(?:qua|bang|tren)\s+zalo$""")
    private val ZALO_OPEN_THEN = Regex("""^(?:mo|vao)\s+zalo$LINK\s+$ZALO_VERB\s+(?:cho|toi|voi)\s+(.+)$""")
    /** "gọi video cho X" with no app named: video calls between Vietnamese families go through Zalo. */
    private val ZALO_VIDEO_BARE = Regex("""^(goi video)\s+(?:cho|toi|voi)\s+(.+)$""")
    private val ZALO_MESSAGE_CONTENT = Regex("""(?<![\p{L}\p{N}])(?:la|rang|noi|bao|hoi)(?![\p{L}\p{N}])""")

    // --- Query hygiene ------------------------------------------------------------------------------------------------
    /** "… cho mẹ nghe", "… lên", "… đi": the request, not the thing to look for. Cut from the whole utterance first. */
    /** Matched on the accented text: in ASCII "thu"/"ngay" would also eat "mùa thu"/"một ngày". */
    private val UTTERANCE_TAIL = Regex(
        """(?:\s+cho\s+\S+)?\s+(?:nghe|xem|coi)(?:\s+(?:với|nhé|nào|đi|thử|ngay))?$|\s+(?:lên|đi|nào|ngay|thử)$""",
    )

    /** The same for input typed without diacritics, minus the words that collide. */
    private val UTTERANCE_TAIL_ASCII = Regex(
        """(?:\s+cho\s+\S+)?\s+(?:nghe|xem|coi)(?:\s+(?:voi|nhe|nao|di))?$|\s+(?:len|di|nao)$""",
    )

    /** "mở youtube bật một bài nhạc": nothing concrete to search, the agent picks something and plays it. */
    private val NOTHING_CONCRETE = Regex(
        """^(?:mot\s+)?(?:it\s+|chut\s+)?(?:bai|bai hat|bai nhac|ca khuc|nhac|video|clip|phim)?(?:\s+(?:nao do|gi do|bat ky|nao|gi|hay|nhe nhang))?$""",
    )

    /** "bật một bài nhạc", "mở bài hát nào đó": play anything. */
    private val MUSIC_ANYTHING = Regex(
        """^(?:mo cho nghe|cho nghe|bat|mo|phat|choi|nghe)\s+(?:mot\s+)?(?:it\s+|chut\s+)?(?:nhac|bai hat|bai nhac|ca khuc|(?:mot\s+)bai)(?:\s+(?:nao do|gi do|bat ky|nao))?$""",
    )
    private val LEADING_MEDIA_WORD = Regex("""^(?:video|clip|bai hat|bai nhac|ca khuc|bai)\s+""")

    /** A second action, sharing/sending, or a hand-off to someone: real UI work for the agent. */
    private val MORE_TO_DO = Regex(
        """(?<![\p{L}\p{N}])(?:roi|xong|sau do|sau khi|tiep theo|chia se|share|gui cho|gui qua|gui len|chuyen cho|luu lai|tai ve|download|dang ky|binh luan|like|tha tim)(?![\p{L}\p{N}])|""" +
            """(?<![\p{L}\p{N}])(?:va|de)\s+(?:nhan|gui|goi|tim|kiem|tra|mua|dat|chup|quay|bat|tat|mo|dong|vao|doc|viet|hoi|bao|noi|chuyen|chia|luu|tai|thanh toan|chi duong|phat|nghe|xem|coi)(?![\p{L}\p{N}])""",
    )

    /** Asking about the result rather than for it ("… không", "… bao lâu", "… gì hay"). */
    private val QUESTION = Regex(
        """(?<![\p{L}\p{N}])(?:gi|bao xa|bao lau|mat bao|bao nhieu|o dau|the nao|co phai)(?![\p{L}\p{N}])|(?<![\p{L}\p{N}])(?:khong|chua|sao)$""",
    )

    /** "mở youtube rồi bật wifi": the "query" is a device control or an app, not something to search. */
    private val DEVICE_THING = Regex(
        """^(?:wifi|bluetooth|den pin|den flash|flash|am luong|do sang|du lieu di dong|4g|5g|che do may bay|dinh vi|gps|cai dat|zalo|facebook|messenger|tiktok|grab|ban do|camera|may anh)(?![\p{L}\p{N}])""",
    )

    /** Music in another named app or ringtones: the generic player is the wrong place. */
    private val OTHER_PLACE = Regex(
        """(?<![\p{L}\p{N}])(?:tren|trong|bang|qua)(?![\p{L}\p{N}])|^chuong(?![\p{L}\p{N}])|^bao thuc""",
    )
    private val LOUDNESS = Regex("""^(?:to|nho|be|lon)(?:\s+(?:hon|len|lai|xuong|qua))?$""")

    private const val MAX_QUERY_WORDS = 12

    fun matchMediaControl(ascii: String): ReflexIntent.MediaControl? {
        val action = when {
            MEDIA_PAUSE.matches(ascii) -> MediaAction.PAUSE
            MEDIA_PLAY.matches(ascii) -> MediaAction.PLAY
            MEDIA_NEXT.matches(ascii) -> MediaAction.NEXT
            MEDIA_PREVIOUS.matches(ascii) -> MediaAction.PREVIOUS
            else -> return null
        }
        return ReflexIntent.MediaControl(action)
    }

    /** Explicit web searches. Runs before the how/why guard: "tra google tại sao trời mưa" asks for a search, not an answer. */
    fun matchWebSearch(cleaned: String, ascii: String): ReflexIntent.WebSearch? {
        val u = Utterance.of(cleaned, ascii)
        for (re in listOf(WEB_ON, WEB_GOOGLE, WEB_OPEN_THEN, WEB_SUFFIX, WEB_LEN_MANG)) {
            val q = u.group(re) ?: continue
            if (q.ascii.startsWith("maps") || q.ascii.startsWith("map ") || q.ascii == "map") return null
            if (!q.plainQuery(allowQuestion = true)) return null
            return ReflexIntent.WebSearch(q.text)
        }
        return null
    }

    fun match(cleaned: String, ascii: String): ReflexIntent? {
        val u = Utterance.of(cleaned, ascii).withoutTail()
        return matchYouTube(u) ?: matchMaps(u) ?: matchMusic(u) ?: matchZalo(u)
    }

    private fun matchYouTube(u: Utterance): ReflexIntent? {
        for (re in listOf(YT_OPEN_THEN, YT_SEARCH_ON, YT_SUFFIX, YT_HEAD, YT_OPEN_BARE)) {
            val raw = u.group(re) ?: continue
            if (re === YT_OPEN_BARE && !raw.ascii.startsWith("cai luong") && ACTION_FIRST.containsMatchIn(raw.ascii)) return null
            if (DEVICE_THING.containsMatchIn(raw.ascii)) return null
            val q = raw.cutLeading(LEADING_MEDIA_WORD)
            if (q.text.isEmpty()) return ReflexIntent.OpenApp(rawTarget = "youtube", normalizedTarget = "youtube")
            if (NOTHING_CONCRETE.matches(raw.ascii)) return null
            if (!q.plainQuery(allowQuestion = false)) return null
            return ReflexIntent.YouTubeSearch(q.text)
        }
        return null
    }

    private fun matchMaps(u: Utterance): ReflexIntent? {
        val directions = listOf(NAV_TO, MAP_OPEN_NAV, NAV_BARE)
        val search = listOf(MAP_OPEN_SEARCH, MAP_SEARCH_ON, MAP_SUFFIX)
        for ((patterns, navigate) in listOf(directions to true, search to false)) {
            for (re in patterns) {
                val q = u.group(re) ?: continue
                if (!q.plainQuery(allowQuestion = false)) return null
                return ReflexIntent.MapsQuery(q.text, directions = navigate)
            }
        }
        return null
    }

    private fun matchMusic(u: Utterance): ReflexIntent? {
        if (MUSIC_ANYTHING.matches(u.ascii)) return ReflexIntent.PlayMusic("")
        val q = u.group(MUSIC)?.cutLeading(LEADING_MEDIA_WORD)
            ?: u.group(MUSIC_BARE_BAI)?.takeUnless { NOT_A_SONG_AFTER_BAI.containsMatchIn(it.ascii) }
            ?: return null
        if (q.ascii == "nhac") return ReflexIntent.PlayMusic("")
        val song = q.ascii.removePrefix("nhac ").trim()
        if (OTHER_PLACE.containsMatchIn(song) || LOUDNESS.matches(song)) return null
        if (!q.plainQuery(allowQuestion = false)) return null
        return ReflexIntent.PlayMusic(q.text)
    }

    private fun matchZalo(u: Utterance): ReflexIntent? {
        for (re in listOf(ZALO_VERB_FIRST, ZALO_VERB_LAST, ZALO_OPEN_THEN, ZALO_VIDEO_BARE)) {
            val m = re.matchEntire(u.ascii) ?: continue
            val call = m.groupValues[1].startsWith("goi")
            val target = u.slice(m.groups[2] ?: return null)
            val words = target.ascii.split(' ').filter { it.isNotBlank() }
            if (words.isEmpty() || words.size > 3) return null
            if (ZALO_MESSAGE_CONTENT.containsMatchIn(target.ascii) || !target.plainQuery(allowQuestion = false)) return null
            return ReflexIntent.ZaloChat(target.text, call, video = m.groupValues[1] == "goi video")
        }
        return null
    }

    /** Accented text and its ASCII projection, kept the same length so a match on one cuts the other. */
    private class Utterance private constructor(val text: String, val ascii: String) {
        private val aligned = text.length == ascii.length

        fun slice(g: MatchGroup): Utterance =
            of(if (aligned) text.substring(g.range) else g.value, g.value)

        fun group(re: Regex): Utterance? {
            val m = re.matchEntire(ascii) ?: return null
            val g = m.groups[1] ?: return null
            return slice(g)
        }

        fun withoutTail(): Utterance {
            val m = (if (aligned && text != ascii) UTTERANCE_TAIL.find(text) else UTTERANCE_TAIL_ASCII.find(ascii)) ?: return this
            if (m.range.first == 0) return this
            return of(cut(m.range), ascii.removeRange(m.range))
        }

        fun cutLeading(re: Regex): Utterance {
            val m = re.find(ascii) ?: return this
            if (m.range.first != 0) return this
            return of(cut(m.range), ascii.removeRange(m.range))
        }

        private fun cut(range: IntRange): String = if (aligned) text.removeRange(range) else ascii.removeRange(range)

        fun plainQuery(allowQuestion: Boolean): Boolean {
            if (text.isEmpty()) return false
            if (ascii.split(' ').count { it.isNotBlank() } > MAX_QUERY_WORDS) return false
            if (MORE_TO_DO.containsMatchIn(ascii)) return false
            if (!allowQuestion && QUESTION.containsMatchIn(ascii)) return false
            return true
        }

        companion object {
            fun of(text: String, ascii: String): Utterance = Utterance(text.trim(), ascii.trim())
        }
    }
}
