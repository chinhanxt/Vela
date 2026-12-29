package com.wangzan101.mika.core.reflex

/**
 * "Nhìn giúp tôi" (photograph something and explain it) and "cứu tôi" (emergency call + message).
 * Both are usually worded as questions or exclamations, so the classifier runs them before its question guard.
 * Patterns work on the ASCII projection (no diacritics, lower case, single spaces).
 */
internal object VietnameseCareCommands {

    /** The whole utterance folded to ASCII: the normalizer drops "giúp tôi", "với", which these commands may consist of. */
    fun foldRaw(raw: String): String =
        java.text.Normalizer.normalize(raw.lowercase().replace('đ', 'd'), java.text.Normalizer.Form.NFD)
            .replace(Regex("""\p{M}+"""), "")
            .replace(Regex("""[^a-z0-9 ]+"""), " ")
            .replace(Regex("""\s+"""), " ").trim()

    // ---------------------------------------------------------------------------------------------- emergency
    private const val ME = """(?:toi|tui|tao|em|con|me|bo|ba|ong|minh|chau)"""
    private val EMERGENCY = listOf(
        Regex("""^(?:vela\s+)?(?:oi\s+)?cuu(?:\s+(?:cuu|$ME|voi|giup|toi voi|tui voi|me voi|em voi|con voi))*(?:\s+(?:voi|oi|nhanh|nhanh len))*$"""),
        Regex("""\b(?:sos|khan cap|bao dong|goi nguoi than gap|goi con gap|goi nguoi nha gap)\b"""),
        Regex("""\b$ME\s+(?:vua\s+|da\s+|bi\s+)*(?:nga|te|te nga|nga xe|te xe|bi nga|bi te|ngat|choang|hoa mat)\b"""),
        Regex("""\b(?:$ME\s+)?(?:dang\s+|bi\s+|thay\s+)*(?:kho tho|tuc nguc|dau nguc|dau tim|dot quy|lien mat|tai bien|met lam khong dung|met qua|met lam|chong mat|choang vang|kho chiu qua|dau qua|dau lam|dau bung qua|tuc qua|khong dung day duoc|khong dung len duoc|khong dung noi)\b"""),
        Regex("""^(?:giup|tro giup|giup do)\s+(?:$ME\s+)?(?:voi|gap|nhanh)(?:\s+(?:voi|di|nhanh))*$"""),
        Regex("""\bco\s+(?:trom|cuop|ke gian|chay|hoa hoan)\b"""),
    )
    private val NOT_EMERGENCY = Regex(
        """\b(?:neu|cach|tai sao|vi sao|khong phai|dung goi|huy|thu nghiem|hoc|bai hat|phim|truyen|so cuu|lua dao|tin nhan|cuoc goi|dat bao|nghien cuu|lien he|cai dat|hom qua|hom truoc|hom no|nam ngoai|hoi truoc)\b"""
    )
    /** "nhắn cho Hoa là tôi bị ngã", "gọi cho bà Nga": a request about someone, carried out as asked. */
    private val OTHER_REQUEST = Regex("""^(?:vela\s+)?(?:oi\s+)?(?:nhan|gui|nhac|dat|tim|mo|doc|tra|bat|tat|goi\s+(?:dien\s+|video\s+|zalo\s+)*cho)\b""")
    private val ACCENT = Regex("""[àáảãạăằắẳẵặâầấẩẫậèéẻẽẹêềếểễệìíỉĩịòóỏõọôồốổỗộơờớởỡợùúủũụưừứửữựỳýỷỹỵđ]""")
    /**
     * Without diacritics "bà ngã" is "bà Nga" and "có cháy" is "có chạy". When the words came with diacritics (speech
     * recognition always writes them) one of these has to be there as spelled; without any, the ambiguous ones need "bị".
     */
    private val TRUE_WORDS = Regex(
        """(?<!\p{L})(?:cứu|sos|khẩn cấp|báo động|gấp|giúp|ngã|té|ngất|choáng|hoa mắt|khó thở|tức ngực|đau ngực|đau tim|đột quỵ|đột quị|liệt|tai biến|mệt lả|mệt|chóng mặt|choáng váng|khó chịu|đau|tức|không đứng|trộm|cướp|kẻ gian|cháy|hoả hoạn|hỏa hoạn)(?!\p{L})"""
    )
    private val AMBIGUOUS_ASCII = Regex("""\b(?:nga|te|chay)\b""")

    /** Dialling a public emergency number is its own command ("gọi cấp cứu", "gọi 115"), handled elsewhere. */
    private val PUBLIC_NUMBER = Regex("""\bgoi\s+(?:xe\s+)?(?:cap cuu|cuu hoa|cong an|11[345])\b""")

    fun matchEmergency(raw: String, ascii: String): ReflexIntent? {
        val text = java.text.Normalizer.normalize(raw.lowercase(), java.text.Normalizer.Form.NFC)
        val folded = foldRaw(raw)
        if (ACCENT.containsMatchIn(text)) {
            if (!TRUE_WORDS.containsMatchIn(text)) return null
        } else if (AMBIGUOUS_ASCII.containsMatchIn(folded) && !folded.contains("bi nga") && !folded.contains("bi te")) return null
        return matchEmergency(folded) ?: matchEmergency(ascii)
    }

    private fun matchEmergency(ascii: String): ReflexIntent? {
        if (ascii.length > 80 || OTHER_REQUEST.containsMatchIn(ascii) || NOT_EMERGENCY.containsMatchIn(ascii) || PUBLIC_NUMBER.containsMatchIn(ascii)) return null
        if (EMERGENCY.none { it.containsMatchIn(ascii) }) return null
        return ReflexIntent.Emergency(reasonOf(ascii), explicit = EXPLICIT.containsMatchIn(ascii))
    }

    /** Words that ask for help outright; the rest only say that something is wrong with the person. */
    private val EXPLICIT = Regex("""\b(?:cuu|sos|khan cap|bao dong|giup|tro giup|trom|cuop|ke gian|chay|hoa hoan|gap)\b""")

    // ---------------------------------------------------------------------------------------------- family call
    private const val URGENT = """(?:gap|ngay|ngay di|ngay lap tuc|nhanh|nhanh len|lien|khan)"""
    private const val KIN = """(?:con|con cai|con chau|chau|nguoi nha|nguoi than|nha|dua nao|ai do|ai cung duoc|dua nao cung duoc|tui nho|bon nho)"""
    private const val KIN_TAIL = """(?:\s+(?:trai|gai|ut|ca|lon|ba|hai|be|dau|re|dau))?"""
    private const val FOR_ME = """(?:giup|gium|dum|ho)(?:\s+(?:toi|tui|minh|bac|me|ma|ba|bo|ong|co|chu))?"""
    private val FAMILY = Regex("""^(?:vela\s+)?(?:oi\s+)?(?:nho\s+(?:vela\s+)?)?(?:goi|goi dien|goi dien thoai|alo|bao)\s+(?:$FOR_ME\s+)?(?:cho\s+|ve cho\s+|ngay cho\s+)?($KIN$KIN_TAIL)(?:\s+(?:cua\s+)?(?:toi|tui|em|minh|me|ba|bo))?((?:\s+(?:$URGENT|$FOR_ME|di|voi|nhe|nha|nghe|a|toi|cai|mot cai|cai nao|vela|oi))*)$""")
    private val NAMED_URGENT = Regex("""^(?:vela\s+)?(?:oi\s+)?(?:goi|goi dien|goi dien thoai)\s+(?:cho\s+)?(.{2,30}?)((?:\s+(?:$URGENT|di|voi|nhe|giup))*\s+$URGENT(?:\s+(?:di|voi|nhe|len))*)$""")

    fun matchFamilyCall(raw: String, ascii: String): ReflexIntent? {
        val t = foldRaw(raw).ifEmpty { ascii }
        FAMILY.matchEntire(t)?.let { m ->
            val who = m.groupValues[1].trim()
            val anyone = who in setOf("nguoi nha", "nguoi than", "nha", "dua nao", "ai do", "ai cung duoc", "dua nao cung duoc", "con cai", "con chau")
            return ReflexIntent.CallFamily(if (anyone || who == "con") null else spoken(raw, who), Regex("""\b$URGENT\b""").containsMatchIn(m.groupValues[2]))
        }
        NAMED_URGENT.matchEntire(t)?.let { m ->
            val who = m.groupValues[1].trim()
            // "gọi cấp cứu ngay", "gọi zalo cho…": other commands
            if (Regex("""\b(?:cap cuu|cuu hoa|cong an|11[345]|zalo|video|taxi|grab|xe)\b""").containsMatchIn(who) || who.any(Char::isDigit)) return null
            return ReflexIntent.CallFamily(spoken(raw, who), urgent = true)
        }
        return null
    }

    /** The name as it was said (with its accents), found by its folded form; the folded form when it cannot be found. */
    private fun spoken(raw: String, folded: String): String {
        val words = raw.trim().split(Regex("""\s+"""))
        val n = folded.split(' ').size
        for (i in 0..words.size - n) {
            val cand = words.subList(i, i + n).joinToString(" ")
            if (foldRaw(cand) == folded) return cand.lowercase()
        }
        return folded
    }

    private fun reasonOf(ascii: String): String = when {
        Regex("""\b(?:nga|te)\b""").containsMatchIn(ascii) -> "bị ngã"
        Regex("""\b(?:kho tho|tuc nguc|dau nguc|dau tim)\b""").containsMatchIn(ascii) -> "khó thở, đau ngực"
        Regex("""\b(?:dot quy|tai bien|lien mat)\b""").containsMatchIn(ascii) -> "có dấu hiệu đột quỵ"
        Regex("""\b(?:ngat|choang|hoa mat)\b""").containsMatchIn(ascii) -> "choáng, sắp ngất"
        Regex("""\b(?:trom|cuop|ke gian)\b""").containsMatchIn(ascii) -> "có trộm hoặc kẻ gian"
        Regex("""\b(?:chay|hoa hoan)\b""").containsMatchIn(ascii) -> "có cháy"
        Regex("""\b(?:khong dung|met lam)\b""").containsMatchIn(ascii) -> "mệt, không tự đứng dậy được"
        else -> "đang gặp chuyện khẩn"
    }

    // ---------------------------------------------------------------------------------------------- look help
    private const val HELP = """(?:giup|ho|dum|gium|voi|cho\s+$ME(?:\s+nghe|\s+voi)?|$ME)"""
    private val LOOK_VERB = Regex("""^(?:vela\s+)?(?:oi\s+)?(?:nhin|xem|coi|doc|soi|kiem tra|chup|nhin xem|xem thu|coi thu|doc thu|chup roi doc|chup va doc|chup roi xem|chup xem)\s+$HELP\b""")
    private val LOOK_BARE = Regex("""^(?:vela\s+)?(?:nhin giup|nhin ho|nhin dum|xem giup|xem ho|xem dum|coi giup|coi dum|coi ho|doc giup|doc ho|doc dum|soi giup|chup giup)(?:\s+$ME)?(?:\s+(?:cai nay|cai nay voi|voi|nhe|di|nao))?$""")
    /** A physical thing pointed at: "thuốc này", "tờ giấy này", "cái này là gì", "đây là gì". */
    private val DEICTIC = Regex(
        """\b(?:cai|to|giay|hop|vi|chai|lo|goi|mon|trai|thu|con|chiec|tam|bien|ma qr|ma|la|cay|ao|quan|vet|tien|thuoc|hoa don|hop dong|chu|den|nut|phong bi|bao bi|nhan|tem)\s+(?:\S+\s+)?(?:nay|kia)\b""" +
            """|\b(?:bao loi|ma loi|den bao|nhap nhay)\b""" +
            """|\b(?:day|nay)\s+la\s+(?:cai\s+|thu\s+|con\s+|thuoc\s+|giay\s+|mon\s+|qua\s+|cay\s+|chu\s+)?gi\b"""
    )
    /** Things that live on the phone, not in front of the camera. */
    private val ON_PHONE = Regex(
        """\b(?:zalo|tin nhan|sms|man hinh dien thoai|youtube|facebook|tiktok|email|mail|thoi tiet|tin tuc|bao thuc|cuoc goi|danh ba|video|bai hat|truyen|ung dung|dien thoai|wifi|mang|pin)\b"""
    )

    private val MODES: List<Pair<LookMode, Regex>> = listOf(
        LookMode.Expiry to Regex("""\b(?:han su dung|het han|con han|hsd|ngay san xuat|nsx|date)\b"""),
        LookMode.Medicine to Regex("""\b(?:thuoc|toa thuoc|don thuoc|lieu dung|uong may vien|si ro|siro|thuoc bo|thuc pham chuc nang)\b"""),
        LookMode.Bill to Regex("""\b(?:hoa don|tien dien|tien nuoc|tien mang|tien internet|tien cuoc|bien lai|phai tra bao nhieu|phai dong bao nhieu|so tien phai)\b"""),
        LookMode.QrCode to Regex("""\b(?:ma qr|qr|ma vach|quet ma|ma nay)\b"""),
        LookMode.Money to Regex("""\b(?:to tien|dem tien|tien gia|tien that|menh gia|may tram|bao nhieu tien|tien nay)\b"""),
        LookMode.Document to Regex(
            """\b(?:giay|giay to|chung tu|hop dong|van ban|phong bi|thu tu|la thu|giay bao|giay moi|giay trieu tap|trieu tap|quyet dinh|so do|so hong|""" +
                """bao hiem|can cuoc|cccd|khai sinh|bien ban|thong bao nop|ket qua xet nghiem|ket qua kham|giay phat|bien ban phat|cong van|don tu|so ho khau|hop dong vay|the ngan hang|sao ke)\b"""
        ),
        LookMode.Appliance to Regex("""\b(?:may giat|tivi|ti vi|dieu hoa|may lanh|tu lanh|lo vi song|noi com|dieu khien|remote|bao loi|ma loi|den bao|cuc nong|binh nong lanh|may loc nuoc|bep tu|bep ga)\b"""),
        LookMode.Food to Regex("""\b(?:do an|mon an|thuc an|an duoc khong|an duoc chua|con an duoc|thiu|hu chua|chin chua|nau the nao|mon nay|thuc pham)\b"""),
        LookMode.Clothes to Regex("""\b(?:ao|quan|chan vay|dam vay|mac|mau gi|hop mau|phoi do|giay dep|deo)\b"""),
        LookMode.Plant to Regex("""\b(?:cay|la cay|hoa gi|cay gi|sau benh|cay bi)\b"""),
        LookMode.Skin to Regex("""\b(?:vet|noi man|man do|ngua|sung|vet thuong|bi bong|da bi|muoi dot|kien can|ong dot)\b"""),
        LookMode.Sign to Regex("""\b(?:bien bao|bien so|bang ten|ten duong|duong nao|dang o dau|cho nay la dau|bien hieu|so nha)\b"""),
        LookMode.ReadText to Regex("""\b(?:doc|chu|viet gi|ghi gi|chu gi|noi dung)\b"""),
        LookMode.Scene to Regex("""\b(?:xung quanh|truoc mat|phia truoc|o day co gi|co gi day|co nguoi)\b"""),
    )

    private val PAYMENTS = setOf(LookMode.Bill, LookMode.QrCode)
    private val HELD = setOf(LookMode.Expiry, LookMode.Medicine, LookMode.Bill, LookMode.QrCode, LookMode.Document, LookMode.Money, LookMode.Appliance, LookMode.Food)
    private val EYES = Regex("""^(?:vela\s+)?(?:oi\s+)?(?:nhin|soi|chup)\b""")
    private val PHONE_REQUEST = Regex("""^(?:vela\s+)?(?:oi\s+)?(?:nhac|dat|mo|goi|nhan|gui|tim|mua|bat|tat|lam)\b""")

    fun matchLook(raw: String, cleaned: String, ascii: String): ReflexIntent? =
        matchLook(raw.trim(), foldRaw(raw)) ?: matchLook(cleaned, ascii)

    private fun matchLook(cleaned: String, ascii: String): ReflexIntent? {
        if (ascii.length > 120) return null
        val verb = LOOK_BARE.containsMatchIn(ascii) || LOOK_VERB.containsMatchIn(ascii)
        val deictic = DEICTIC.containsMatchIn(ascii)
        if (!verb && !deictic) return null
        val mode = MODES.firstOrNull { (_, re) -> re.containsMatchIn(ascii) }?.first ?: LookMode.General
        // "xem giúp tin nhắn zalo", "zalo báo lỗi gì": something on the phone, not in front of the camera
        if (ON_PHONE.containsMatchIn(ascii) && mode !in PAYMENTS) return null
        if (PHONE_REQUEST.containsMatchIn(ascii)) return null
        // "đọc cho tôi nghe một câu chuyện", "xem giúp tôi quán ăn gần đây": reading and looking things up is not a photo
        // unless a thing is pointed at or it is something that only exists on paper or in a box
        if (!deictic && !LOOK_BARE.containsMatchIn(ascii) && !EYES.containsMatchIn(ascii) && mode !in HELD) return null
        // a pointed-at thing alone ("cái này") needs a question or a look verb
        if (!verb && !Regex("""\b(?:gi|sao|khong|chua|bao nhieu|may|nao|the nao|ra sao|o dau)\b""").containsMatchIn(ascii)) return null
        return ReflexIntent.LookHelp(mode, cleaned)
    }
}
