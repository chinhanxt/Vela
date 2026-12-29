package com.wangzan101.mika.core.reflex

/**
 * Everyday requests an older person says most, done without the agent: reminders ("nhắc tôi uống thuốc lúc 8 giờ tối"),
 * alarms without the word "báo thức" ("đặt bảy giờ sáng mai"), the camera, weather and news read aloud, SMS, and the Zalo
 * family actions (read the newest messages, send a message, call / video call).
 *
 * Every pattern is anchored on the whole ASCII utterance; anything with more to do falls through to the agent.
 * Free text (reminder label, message body, contact) is cut from the accented text at the same offsets.
 */
internal object VietnameseEverydayCommands {
    private const val WHO = """(?:toi|minh|tui|tao|em|anh|chi|ba|ong|me|bo|con|chau|co|chu|bac|di|cau|mo|thim)"""
    private const val POLITE_TAIL = """(?:\s+(?:nhe|nha|nhen|di|giup|dum|ho|voi|giup toi|giup minh|giup tui|dum toi|ho toi|cai|ngay))*"""

    // --- Alarms said without "báo thức" ---------------------------------------------------------------------------------
    private val BARE_ALARM = Regex(
        """^(?:dat|hen|dat gio|danh thuc $WHO|goi $WHO day|keu $WHO day|bao $WHO day)\s+(?:luc\s+|vao luc\s+|vao\s+)?(.+?)$POLITE_TAIL$""",
    )
    private val TIME_WORDS = setOf(
        "luc", "vao", "dung", "khoang", "gio", "g", "h", "phut", "ruoi", "kem", "le", "linh", "sang", "trua", "chieu", "toi",
        "dem", "khuya", "som", "mai", "ngay", "hom", "nay", "mot", "hai", "ba", "bon", "tu", "nam", "lam", "sau", "bay", "tam",
        "chin", "muoi", "moi", "buoi", "nua",
    )
    private val HAS_CLOCK = Regex("""(?<![\p{L}])gio(?![\p{L}])|\d\s*(?:h|g|:)\s*\d*""")

    // --- Reminders ------------------------------------------------------------------------------------------------------
    private const val REMIND = """(?:hay\s+)?(?:nhac|nho nhac|dat nhac nho|nhac nho|dat loi nhac)(?:\s+$WHO)?"""
    private val REMIND_AT = Regex("""^$REMIND\s+(?:(?:la|ve viec|viec|de)\s+)?(.+?)\s+(?:luc|vao luc|vao)\s+(.+?)$POLITE_TAIL$""")
    private val REMIND_AT_FIRST = Regex("""^(?:luc\s+|vao luc\s+|den\s+)?(.+?)\s+$REMIND\s+(?:(?:la|de)\s+)?(.+?)$POLITE_TAIL$""")
    private val REMIND_AFTER = Regex("""^$REMIND\s+(?:(?:la|de)\s+)?(.+?)\s+(?:sau|trong)\s+(.+?)(?:\s+nua)?$POLITE_TAIL$""")
    private val REMIND_AFTER_FIRST = Regex("""^(?:sau\s+)?(.+?)\s+nua\s+$REMIND\s+(?:(?:la|de)\s+)?(.+?)$POLITE_TAIL$""")

    // --- Camera ---------------------------------------------------------------------------------------------------------
    private val CAMERA = Regex(
        """^(?:(?:mo|bat|vao)\s+(?:may anh|camera|may chup hinh)\s+(?:(?:de|ma|roi)\s+)?)?""" +
            """(chup anh|chup hinh|chup tam anh|chup tam hinh|chup mot tam|chup|quay video|quay phim|quay clip|chup selfie|selfie|tu suong|chup tu suong)""" +
            """(?:\s+(?:cho\s+\S+|di|nhe|nha|giup|giup\s+\S+|ngay|mot tam|cai))*$""",
    )

    // --- Weather & news ---------------------------------------------------------------------------------------------------
    private val WEATHER = Regex(
        """(?<![\p{L}])(?:thoi tiet|du bao thoi tiet|nhiet do ngoai troi)(?![\p{L}])|""" +
            """^(?:hom nay|ngay mai|mai|bay gio|chieu nay|toi nay|sang nay)?\s*(?:troi|o\s+\S+(?:\s+\S+)?\s+troi)\s+(?:co\s+)?(?:mua|nang|lanh|nong|ret|dep)|""" +
            """^(?:hom nay|ngay mai|mai|chieu nay|toi nay|sang nay|sang mai|chieu mai)\s+(?:co\s+)?(?:mua|nang|lanh|nong|ret)(?:\s+(?:to|lon|nhieu|khong|ko|chu|a|ha|vay|gio|nua))*$""",
    )
    private val WEATHER_NOT = Regex("""(?<![\p{L}])(?:tai sao|vi sao|la gi|nghia la|giai thich|anh huong|nen (?:mac|an|uong|lam|tap|di|dung|tranh)|phai lam|lam sao|bi benh|cach)(?![\p{L}])""")
    private val WEATHER_TOMORROW = Regex("""(?<![\p{L}])(?:ngay mai|mai)(?![\p{L}])""")
    private val WEATHER_PLACE = Regex(
        """(?:thoi tiet|troi|nhiet do)\s+(?:(?:hom nay|ngay mai|mai|bay gio|chieu nay|toi nay)\s+)?(?:o|tai|cua)\s+(.+?)""" +
            """(?:\s+(?:hom nay|ngay mai|mai|bay gio|the nao|ra sao|sao|co mua khong|co lanh khong|co nong khong|khong|nhu the nao))*$""",
    )
    /** "ngày mai ở Đà Lạt trời có mưa không": the place comes before "trời". */
    private val WEATHER_PLACE_BEFORE = Regex("""(?:^|\s)(?:o|tai)\s+(.+?)\s+(?:troi|thoi tiet|nhiet do)(?:\s|$)""")
    private val NEWS = Regex(
        """^(?:(?:doc|xem|coi|nghe|mo|bat|cap nhat)\s+)?(?:(?:cho\s+$WHO\s+)?(?:nghe|xem)\s+)?(?:tin tuc|thoi su|ban tin|tin moi|bao moi|tin nong|tin hot)""" +
            """(?:\s+(?:hom nay|moi nhat|moi|sang nay|toi nay|trong ngay|nong|di|nhe|nha|co gi|gi))*$""",
    )

    // --- SMS ------------------------------------------------------------------------------------------------------------
    private val SMS = Regex(
        """^(?:nhan tin|gui tin nhan|gui tin|nhan|soan tin|soan tin nhan)\s+(?:sms\s+)?(?:cho|toi|den)\s+(.+?)(?:\s+(?:la|rang|noi|bao|voi noi dung|noi dung)\s+(.+))?$""",
    )

    // --- Zalo ------------------------------------------------------------------------------------------------------------
    private const val ZALO = """(?:zalo|da lo|za lo)"""
    private val ZALO_SEND = Regex(
        """^(?:(?:mo|vao)\s+$ZALO\s+(?:(?:roi|va)\s+)?)?(?:nhan tin|nhan|gui tin nhan|gui tin|gui loi nhan|gui)\s+(?:(?:qua|bang|tren)\s+)?$ZALO\s+(?:cho|toi|den|voi)\s+(.+?)\s+(?:la|rang|noi|bao|voi noi dung|noi dung)\s+(.+)$|""" +
            """^(?:(?:mo|vao)\s+$ZALO\s+(?:(?:roi|va)\s+)?)(?:nhan tin|nhan|gui tin nhan|gui tin|gui loi nhan)\s+(?:cho|toi|den|voi)\s+(.+?)\s+(?:la|rang|noi|bao|voi noi dung|noi dung)\s+(.+)$|""" +
            """^(?:nhan tin|nhan|gui tin nhan|gui tin|gui loi nhan)\s+(?:cho|toi|den|voi)\s+(.+?)\s+(?:qua|bang|tren)\s+$ZALO\s+(?:la|rang|noi|bao|voi noi dung|noi dung)\s+(.+)$""",
    )
    private const val READ_VERB = """(?:xem|doc|coi|nghe|kiem tra|mo)"""
    private const val NEW_MSG = """(?:tin nhan|tin|loi nhan)(?:\s+(?:moi nhat|moi|vua toi|vua den|vua gui|chua doc|gan nhat|cuoi cung|cuoi))?"""
    private val ZALO_READ = Regex(
        """^(?:(?:mo|vao)\s+$ZALO\s+(?:(?:roi|va|de)\s+)?)?(?:doc cho\s+$WHO\s+nghe\s+|$READ_VERB\s+(?:giup\s+)?(?:$WHO\s+)?)?$NEW_MSG\s+(?:(?:tren|trong|cua|o)\s+)?$ZALO""" +
            """(?:\s+(?:moi nhat|moi|vua toi|chua doc|gan nhat))?(?:\s+(?:cua|tu)\s+(.+?))?$POLITE_TAIL$|""" +
            """^(?:(?:mo|vao)\s+$ZALO\s+(?:(?:roi|va|de)\s+)?)$READ_VERB\s+(?:giup\s+)?$NEW_MSG(?:\s+(?:cua|tu)\s+(.+?))?$POLITE_TAIL$|""" +
            """^$READ_VERB\s+$NEW_MSG\s+(?:cua|tu)\s+(.+?)\s+(?:tren|trong|o)\s+$ZALO$POLITE_TAIL$|""" +
            """^(.+?)\s+(?:nhan|gui|nhan tin)\s+(?:gi|cai gi)\s+(?:tren|trong|qua)\s+$ZALO(?:\s+(?:vay|the|do|khong))*$""",
    )
    private val NOT_A_PERSON = Regex(
        """(?<![\p{L}])(?:nhom|group|tat ca|moi nguoi|ai|cai gi|gi|nao|minh|toi|tui)(?![\p{L}])""",
    )

    private val SEND_DRAFT = Regex("""^(?:(?:ok|oke|okay|duoc|dong y|u|uh|vang|da|roi)\s+)*(?:gui|gui di|gui luon|gui ngay|gui tin di|gui nhe|gui di nhe|gui luon di|bam gui)(?:\s+(?:di|nhe|nha|luon|giup|giup toi))*$""")

    fun match(cleaned: String, ascii: String): ReflexIntent? {
        if (SEND_DRAFT.matches(ascii)) return ReflexIntent.SendDraft
        val u = Cut(cleaned, ascii)
        return zaloRead(u) ?: zaloSend(u) ?: reminder(u) ?: bareAlarm(u) ?: camera(ascii) ?: news(ascii) ?: sms(u)
    }

    /** Weather questions are worded as questions ("… thế nào", "… có mưa không"), so they run before the question guard. */
    fun matchWeather(cleaned: String, ascii: String): ReflexIntent.Weather? {
        if (!WEATHER.containsMatchIn(ascii) || WEATHER_NOT.containsMatchIn(ascii)) return null
        if (ascii.split(' ').size > 14) return null
        val u = Cut(cleaned, ascii)
        val place = (WEATHER_PLACE.find(ascii) ?: WEATHER_PLACE_BEFORE.find(ascii))?.groups?.get(1)?.let { u.text(it.range) }
            ?.takeIf { it.split(' ').size in 1..4 && !WEATHER_TOMORROW.matches(VietnameseNormalizer.stripDiacritics(it)) }
        val day = if (WEATHER_TOMORROW.containsMatchIn(ascii)) 1 else 0
        return ReflexIntent.Weather(place, day)
    }

    private fun bareAlarm(u: Cut): ReflexIntent.SetAlarm? {
        val m = BARE_ALARM.matchEntire(u.ascii) ?: return null
        val tail = m.groups[1]!!
        if (!HAS_CLOCK.containsMatchIn(tail.value)) return null
        val words = tail.value.split(' ').filter { it.isNotBlank() }
        if (words.any { w -> w !in TIME_WORDS && !w.any(Char::isDigit) }) return null
        val t = VietnameseTimeParser.parseClockTime(u.text(tail.range)) ?: return null
        return ReflexIntent.SetAlarm(t.hour24, t.minute)
    }

    private fun reminder(u: Cut): ReflexIntent? {
        fun label(range: IntRange): String? = u.text(range).trim().takeIf { it.isNotEmpty() && it.split(' ').size <= 10 }

        REMIND_AT.matchEntire(u.ascii)?.let { m ->
            val t = VietnameseTimeParser.parseClockTime(u.text(m.groups[2]!!.range)) ?: return@let
            return ReflexIntent.SetAlarm(t.hour24, t.minute, label(m.groups[1]!!.range) ?: return@let)
        }
        REMIND_AFTER.matchEntire(u.ascii)?.let { m ->
            val secs = VietnameseTimeParser.parseDurationSeconds(u.text(m.groups[2]!!.range)) ?: return@let
            return ReflexIntent.SetTimer(secs, label(m.groups[1]!!.range) ?: return@let)
        }
        REMIND_AFTER_FIRST.matchEntire(u.ascii)?.let { m ->
            val secs = VietnameseTimeParser.parseDurationSeconds(u.text(m.groups[1]!!.range)) ?: return@let
            return ReflexIntent.SetTimer(secs, label(m.groups[2]!!.range) ?: return@let)
        }
        REMIND_AT_FIRST.matchEntire(u.ascii)?.let { m ->
            if (!HAS_CLOCK.containsMatchIn(m.groups[1]!!.value)) return@let
            val t = VietnameseTimeParser.parseClockTime(u.text(m.groups[1]!!.range)) ?: return@let
            return ReflexIntent.SetAlarm(t.hour24, t.minute, label(m.groups[2]!!.range) ?: return@let)
        }
        return null
    }

    private fun camera(ascii: String): ReflexIntent.OpenCamera? {
        val m = CAMERA.matchEntire(ascii) ?: return null
        val what = m.groupValues[1]
        return ReflexIntent.OpenCamera(
            video = what.startsWith("quay"),
            selfie = what.contains("selfie") || what.contains("tu suong"),
        )
    }

    private fun news(ascii: String): ReflexIntent? = if (NEWS.matches(ascii)) ReflexIntent.ReadNews else null

    private fun sms(u: Cut): ReflexIntent.ComposeSms? {
        if (u.ascii.contains("zalo")) return null
        val m = SMS.matchEntire(u.ascii) ?: return null
        val target = u.text(m.groups[1]!!.range).trim()
        if (!person(target)) return null
        val body = m.groups[2]?.let { u.text(it.range).trim() }.orEmpty()
        return ReflexIntent.ComposeSms(target, body)
    }

    private fun zaloSend(u: Cut): ReflexIntent.ZaloSend? {
        val m = ZALO_SEND.matchEntire(u.ascii) ?: return null
        val groups = m.groups.drop(1).filterNotNull()
        if (groups.size < 2) return null
        val target = u.text(groups[0].range).trim()
        val body = u.text(groups[1].range).trim()
        if (!person(target) || body.isEmpty()) return null
        return ReflexIntent.ZaloSend(target, body)
    }

    private fun zaloRead(u: Cut): ReflexIntent.ZaloRead? {
        val m = ZALO_READ.matchEntire(u.ascii) ?: return null
        val who = m.groups.drop(1).firstOrNull { it != null }?.let { u.text(it.range).trim() }
        if (who != null && !person(who)) return null
        return ReflexIntent.ZaloRead(who)
    }

    private fun person(raw: String): Boolean {
        val a = VietnameseNormalizer.stripDiacritics(raw).trim()
        val words = a.split(' ').filter { it.isNotBlank() }
        return words.size in 1..4 && !NOT_A_PERSON.containsMatchIn(a)
    }

    /** Accented text and its ASCII projection; a match on the ASCII cuts the same span of the accented text. */
    private class Cut(val cleaned: String, val ascii: String) {
        private val aligned = cleaned.length == ascii.length
        fun text(range: IntRange): String = if (aligned) cleaned.substring(range) else ascii.substring(range)
    }
}
