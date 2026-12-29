package com.wangzan101.mika.core.reflex

import java.text.Normalizer
import java.util.Locale

/**
 * Fast (< 0.2ms) Vietnamese text normalizer handling:
 * - Unicode NFC composition and diacritic-free ASCII projection
 * - Whisper / PhoWhisper ASR phonetic homophones ("đèn bin" -> "đèn pin", "oai phai" -> "wifi", "gia lô" -> "zalo")
 * - Northern / Central / Southern dialect synonyms ("bữa ni", "bữa nay", "bây chừ", "giùm/dùm", "coi", "bi nhiêu")
 * - Elderly polite particles, kinship benefactives, and wake words ("dạ Vela ơi", "giúp bác", "cho mẹ với nhé")
 */
object VietnameseNormalizer {
    data class NormalizedUtterance(
        val original: String,
        val cleaned: String,
        val ascii: String,
    )

    private val WHITESPACE = Regex("""\s+""")
    private val EDGE_PUNCT = Regex("""^[\s,.;:!?'"“”‘’()\[\]\-–—…]+|[\s,.;:!?'"“”‘’()\[\]\-–—…]+$""")
    private val COMBINING_MARKS = Regex("""\p{M}+""")

    private val HOMOPHONE_RULES: List<Pair<Regex, String>> = listOf(
        // Wake-word phonetic variants
        wordRegex("vê la|vê-la|vê na|ve la") to "vela",
        // Flashlight / Torch
        wordRegex("đèn bin|đèn binh|đèn pinh") to "đèn pin",
        wordRegex("den bin|den binh|den pinh") to "den pin",
        // Wi-Fi
        wordRegex("oai phai|quai phai|goai phai|uây phai|uay phai|wai fai|wi-fi|wi fi") to "wifi",
        // Bluetooth
        wordRegex("bờ lu tút|bu lu tút|bờ lu tut|bu lu tut|blu tút|blu tut|blutooth|blue tooth") to "bluetooth",
        // Zalo
        wordRegex("gia lô|da lô|za lô|ra lô|già lô|gia lo|da lo|za lo|zal|zalô|dalo|zà lô|dà lô") to "zalo",
        // YouTube
        wordRegex("diu túp|du túp|iu túp|giu túp|yêu túp|diu tup|du tup|iu tup|you tube|youtue|youtub|you tub|yutube|du tu be|diu tu bi") to "youtube",
        // Facebook & Messenger & TikTok
        wordRegex("phây búc|phây bút|phê búc|phay buc|phay but|face book") to "facebook",
        wordRegex("mết sen giơ|mét sen giơ|méc sen giơ|met sen gio|mec sen gio") to "messenger",
        wordRegex("tích tốc|tíc tóc|tích tóc|tich toc|tic toc|tik tok") to "tiktok",
        // Vietnamese super-apps & ride-hailing
        wordRegex("gờ ráp|cờ ráp|gờ rap|go rap") to "grab",
        wordRegex("xanh ét em|xanh es em|xanh s m") to "xanh sm",
        wordRegex("mô mô") to "momo",
        wordRegex("vi en i đi|vê en ai đi|vi en ai đi|vne id") to "vneid",
        // Common Northern/Southern consonant confusions in device commands
        wordRegex("âm nượng|am nuong") to "âm lượng",
        wordRegex("độ xáng") to "độ sáng",
        wordRegex("báo thưc") to "báo thức",
    )

    private val DIALECT_RULES: List<Pair<Regex, String>> = listOf(
        wordRegex("bữa nay|bữa ni|hôm ni") to "hôm nay",
        wordRegex("bua nay|bua ni|hom ni") to "hom nay",
        wordRegex("bây chừ|giờ chừ") to "bây giờ",
        wordRegex("bay chu|gio chu") to "bay gio",
        wordRegex("bi nhiêu") to "bao nhiêu",
        wordRegex("bi nhieu") to "bao nhieu",
        wordRegex("giùm|dùm") to "giúp",
        wordRegex("gium|dum") to "giup",
    )

    // Southern/Central "coi" used as "xem" before device status targets
    private val COI_STATUS = Regex(
        """^(coi)\s+(mấy giờ|may gio|giờ|gio|ngày|ngay|thứ|thu|pin|mạng|mang|wifi|tin nhắn|tin nhan|thông báo|thong bao|báo thức|bao thuc)(?![\p{L}\p{N}])""",
    )

    private const val KINSHIP =
        "bác|cô|chú|ông|bà|mẹ|bố|ba|má|anh|chị|em|con|cháu|mình|tôi|tui|bac|co|chu|ong|ba|me|bo|ma|anh|chi|chau|minh|toi"

    private val LEADING_POLITE = listOf(
        Regex("""^(?:dạ|da|vâng|vang|ơi|oi|à|ê|này|nè|ne|alo|a lô|a lo)(?![\p{L}\p{N}])[\s,.:!?]*"""),
        Regex("""^(?:(?:em|con|cháu|chau|bạn|ban|trợ lý|tro ly)\s+)?(?:vela|mika)(?:\s+(?:ơi|oi|à|nhé|nhe|nha))?(?![\p{L}\p{N}])[\s,.:!?]*"""),
        Regex("""^(?:em|con|cháu|chau|bạn|ban|trợ lý|tro ly)\s+(?:ơi|oi)(?![\p{L}\p{N}])[\s,.:!?]*"""),
        Regex("""^(?:xin\s+)?(?:làm ơn|lam on|vui lòng|vui long)(?![\p{L}\p{N}])[\s,.:!?]*"""),
        Regex("""^(?:phiền|phien|nhờ|nho)\s+(?:vela|mika|em|con|cháu|chau|bạn|ban)(?![\p{L}\p{N}])[\s,.:!?]*"""),
        Regex("""^cho\s+(?:$KINSHIP)\s+(?:xin\s+)?(?:hỏi|hoi|xem|coi|biết|biet)\s+(?:là\s+|la\s+)?"""),
        Regex("""^cho\s+(?:hỏi|hoi|xem|coi|biết|biet)\s+(?:là\s+|la\s+)?"""),
        Regex("""^(?:giúp|giup|hộ|ho)\s+(?:$KINSHIP)(?![\p{L}\p{N}])[\s,.:!?]*"""),
    )

    private val TRAILING_BENEFACTIVE_GIUP = Regex(
        """[\s,]+(?:giúp|giup|hộ|ho)\s+(?:$KINSHIP)(?:\s+(?:với|voi|nhé|nhe|nha|nhá|nghen|hen|hén|ạ|đi|di|cái|cai|tí|ti|chút|chut))*$""",
    )

    private val TRAILING_BENEFACTIVE_CHO = Regex(
        """[\s,]+cho\s+(?:$KINSHIP)(?:\s+(?:với|voi|nhé|nhe|nha|nhá|nghen|hen|hén|ạ|đi|di|cái|cai))*$""",
    )

    // Verbs where "cho <person>" is an essential recipient argument ("gọi cho mẹ", "nhắn cho Lan") and must stay
    private val RECIPIENT_VERB_HEAD = Regex(
        """^(?:gọi|goi|quay số|quay so|bấm số|bam so|nhắn|nhan|gửi|gui|báo|bao|nói|noi|chuyển|chuyen|điện|dien)(?![\p{L}\p{N}])""",
    )
    private val CONTAINS_COMMS_CLAUSE = Regex(
        """(?<![\p{L}\p{N}])(?:nhắn|nhan|gửi|gui|chuyển tiền|chuyen tien)\s+cho(?![\p{L}\p{N}])""",
    )

    private val TRAILING_VOCATIVE = Regex(
        """[\s,]+(?:(?:em|con|cháu|chau|bạn|ban)\s+)?(?:vela|mika|$KINSHIP)\s+(?:ơi|oi|à|ạ)$""",
    )

    private val TRAILING_QUESTION_KINSHIP = Regex(
        """((?:^|\s)(?:rồi|roi|vậy|vay|không|khong|chưa|chua))[\s,]+(?:con|cháu|chau|em|vela|mika)$""",
    )

    private val TRAILING_PARTICLES = Regex(
        """[\s,]+(?:ạ|nhé|nhe|nha|nhá|nghen|hen|hén|với|voi|giúp|giup|hộ|ho|đi em|di em|đi con|di con|đi cháu|di chau|cái nhé|cai nhe|tí nhé|ti nhe|chút nhé|chut nhe)$""",
    )

    // Mid-sentence benefactive right after an imperative device verb: "mở giúp chú ứng dụng Bản đồ" -> "mở ứng dụng Bản đồ"
    private val MID_VERB_BENEFACTIVE = Regex(
        """^(bật|bat|tắt|tat|mở|mo|vào|vao|xem|coi|kiểm tra|kiem tra|đọc|doc|đặt|dat|hẹn|hen|bấm|bam|đếm|dem|tăng|tang|giảm|giam|chỉnh|chinh)\s+(?:giúp|giup|hộ|ho|cho)\s+(?:$KINSHIP)\s+""",
    )
    private val CALL_VERB_GIUP_BENEFACTIVE = Regex(
        """^(gọi điện thoại|gọi điện|gọi|goi dien thoai|goi dien|goi)\s+(?:giúp|giup|hộ|ho)\s+(?:$KINSHIP)\s+""",
    )

    // Spoken classifier "cái" right after device verbs: "bật cái đèn pin" -> "bật đèn pin"
    private val VERB_CLASSIFIER_CAI = Regex(
        """^(bật|bat|tắt|tat|mở|mo|vào|vao|xem|coi|chỉnh|chinh|tăng|tang|giảm|giam)\s+(?:cái|cai)\s+""",
    )

    fun analyze(raw: String): NormalizedUtterance {
        val nfc = Normalizer.normalize(raw, Normalizer.Form.NFC)
        var text = nfc.lowercase(Locale.ROOT)
            .replace('\u00A0', ' ')
            .replace(EDGE_PUNCT, "")
            .replace(WHITESPACE, " ")
            .trim()

        for ((pattern, replacement) in HOMOPHONE_RULES) {
            text = pattern.replace(text, replacement)
        }
        for ((pattern, replacement) in DIALECT_RULES) {
            text = pattern.replace(text, replacement)
        }

        text = stripPoliteWrappers(text)
        text = MID_VERB_BENEFACTIVE.replaceFirst(text, "$1 ")
        text = CALL_VERB_GIUP_BENEFACTIVE.replaceFirst(text, "$1 ")
        text = COI_STATUS.replace(text) { "xem ${it.groupValues[2]}" }
        text = VERB_CLASSIFIER_CAI.replace(text) { "${it.groupValues[1]} " }
        text = text.replace(EDGE_PUNCT, "").replace(WHITESPACE, " ").trim()

        return NormalizedUtterance(
            original = raw,
            cleaned = text,
            ascii = stripDiacritics(text).replace(WHITESPACE, " ").trim(),
        )
    }

    fun normalize(raw: String): String = analyze(raw).cleaned

    fun stripPoliteWrappers(input: String): String {
        var cur = input.replace(EDGE_PUNCT, "").trim()
        repeat(8) {
            val before = cur
            for (prefix in LEADING_POLITE) {
                val next = prefix.replaceFirst(cur, "").replace(EDGE_PUNCT, "").trim()
                if (next.isNotEmpty() && next != cur) {
                    cur = next
                }
            }
            val afterVocative = TRAILING_VOCATIVE.replaceFirst(cur, "").replace(EDGE_PUNCT, "").trim()
            if (afterVocative.isNotEmpty() && afterVocative != cur) {
                cur = afterVocative
            }
            val afterKinshipQ = TRAILING_QUESTION_KINSHIP.replaceFirst(cur, "$1").replace(EDGE_PUNCT, "").trim()
            if (afterKinshipQ.isNotEmpty() && afterKinshipQ != cur) {
                cur = afterKinshipQ
            }
            val afterGiup = TRAILING_BENEFACTIVE_GIUP.replaceFirst(cur, "").replace(EDGE_PUNCT, "").trim()
            if (afterGiup.isNotEmpty() && afterGiup != cur) {
                cur = afterGiup
            }
            if (!RECIPIENT_VERB_HEAD.containsMatchIn(cur) && !CONTAINS_COMMS_CLAUSE.containsMatchIn(cur)) {
                val afterCho = TRAILING_BENEFACTIVE_CHO.replaceFirst(cur, "").replace(EDGE_PUNCT, "").trim()
                if (afterCho.isNotEmpty() && afterCho != cur) {
                    cur = afterCho
                }
            }
            val afterParticle = TRAILING_PARTICLES.replaceFirst(cur, "").replace(EDGE_PUNCT, "").trim()
            if (afterParticle.isNotEmpty() && afterParticle != cur) {
                cur = afterParticle
            }
            if (cur == before) return cur
        }
        return cur
    }

    fun stripDiacritics(input: String): String {
        if (input.isEmpty()) return ""
        val decomposed = Normalizer.normalize(input, Normalizer.Form.NFD)
        val noMarks = COMBINING_MARKS.replace(decomposed, "")
        val sb = StringBuilder(noMarks.length)
        for (ch in noMarks) {
            when (ch) {
                'đ' -> sb.append('d')
                'Đ' -> sb.append('D')
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    private fun wordRegex(alternation: String): Regex =
        Regex("""(?<![\p{L}\p{N}])(?:$alternation)(?![\p{L}\p{N}])""")
}
