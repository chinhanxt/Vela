package com.wangzan101.mika.core.frontdesk

import com.wangzan101.mika.core.reflex.VietnameseNormalizer

/**
 * Is a short Vietnamese utterance, said while exactly one task is running, plainly a correction or continuation of that
 * task ("không, cái kia", "cuộn xuống nữa", "chọn bài thứ hai", "nhanh lên", "thôi tìm cái khác")? Then it can be handed
 * to the task as a steer without a desk model turn.
 *
 * Conservative by construction: the whole utterance (after the polite wrappers, the name "Vela ơi" and trailing particles
 * are taken off) must match one of a few shapes that only make sense about something already on the screen — a reference
 * to an item ("cái kia", "bài thứ hai", "cái khác"), a scroll or back gesture, a pace change, or a plain "that's wrong".
 * Anything with new content ("tìm bài Bolero", "mở Zalo"), any question, and anything long goes to the desk model.
 */
object TaskContinuation {
    /** Longer than this (in words, after cleaning) is never treated as a quick correction. */
    private const val MAX_WORDS = 9

    private val PUNCT = Regex("""[,.;:!…"“”'‘’()\[\]\-–—]+""")
    private val SPACES = Regex("""\s+""")

    /** Any of these means the user is asking something, not steering. */
    private val QUESTION = Regex(
        """\b(?:gi|sao|bao nhieu|bao gio|may gio|the nao|nhu the nao|tai sao|vi sao|lam sao|o dau|cho nao|la gi|duoc khong|co phai|co the|nen|hay khong|ai)\b""",
    )
    private val QUESTION_END = Regex("""\b(?:khong|chua|ha|hả|nhi|chu|a)$""")

    /** Leading fillers / pronouns that carry nothing ("thì", "vậy", "con", "ừ"). */
    private val LEADING = Regex("""^(?:u|um|o|a|e|vay|the|thi|ok|oke|okay|con|em|chau|ban|vela|mika|vela oi|oi)\s+""")

    /** Trailing particles that carry nothing ("đi", "nào", "luôn", "giúp", "thử", "xem", "với"). */
    private val TRAILING = Regex("""\s+(?:di|nao|luon|nhe|nha|voi|giup|ho|thu|xem|coi|ngay|di con|di em|di chau|con|em|chau|ban|vela|mika)$""")

    private const val NUM = """(?:nhat|mot|hai|ba|bon|tu|nam|sau|bay|tam|chin|muoi|\d{1,2})"""

    /** Things on a screen a task is working through. */
    private const val NOUN =
        """(?:cai|bai|bai hat|video|clip|phim|muc|dong|nut|ket qua|tin|tin nhan|link|duong link|kenh|trang|anh|hinh|hinh anh|san pham|mon|quan|lua chon|tap|ban|phien ban|so|loai|kieu|mau)"""

    /** Which one of them: an ordinal, a position, "the other one", "that one". */
    private const val WHICH =
        """(?:thu\s+$NUM|so\s+$NUM|dau|dau tien|cuoi|cuoi cung|tiep|tiep theo|ke|ke tiep|ke ben|ben canh|truoc|truoc do|sau|sau do|o tren|o duoi|ben tren|ben duoi|phia tren|phia duoi|ben trai|ben phai|kia|khac|do|nay|vua roi)"""

    /** Verbs that act on the item referred to ("chọn", "bấm vào", "mở", "đổi sang", "tìm"). */
    private const val VERB =
        """(?:chon|chon lai|bam|bam vao|nhan|nhan vao|cham|cham vao|an|an vao|click|click vao|bat|mo|xem|coi|nghe|vao|lay|phat|choi|doc|tim|tim kiem|kiem|tim lai|doi|doi sang|doi qua|chuyen|chuyen sang|chuyen qua|sang|qua|dat|mua|tai|gui)"""

    /**
     * Verbs after which the normalizer drops a spoken "cái" ("mở cái khác" → "mở khác", see
     * [VietnameseNormalizer.analyze]): there the reference follows the verb directly.
     */
    private const val CAI_VERB = """(?:bat|tat|mo|vao|xem|coi|chinh|tang|giam)"""

    /** "cái kia", "bài thứ hai", "chọn bài khác", "bấm vào cái thứ ba nữa", "chọn thứ hai". */
    private const val PICK = """(?:(?:$VERB\s+)?$NOUN\s+$WHICH|$VERB\s+(?:thu|so)\s+$NUM|$CAI_VERB\s+$WHICH)(?:\s+nua)?"""

    private val SELECT = Regex("""^(?:thoi\s+)?$PICK$""")

    /** "không, cái kia", "không phải cái đó, chọn bài thứ hai", "sai rồi", "nhầm rồi". */
    private val CORRECT_BARE = Regex(
        """^(?:sai roi|nham roi|khong phai|khong dung|khong phai roi|khong dung roi|sai|nham|khong phai $NOUN (?:do|nay))$""",
    )
    private val CORRECT = Regex(
        """^(?:khong|khong phai|khong dung|sai|sai roi|nham|nham roi)(?:\s+(?:$NOUN\s+(?:do|nay)))?\s+$PICK$""",
    )

    /** "cuộn xuống nữa", "kéo lên chút", "xuống nữa", "lướt sang phải", "quay lại", "sang trang sau". */
    private const val MORE = """(?:\s+(?:nua|tiep|them|chut|ti|xiu|mot chut|mot ti|chut nua|them chut|them nua|tiep di))"""
    private val SCROLL = Regex(
        """^(?:(?:cuon|keo|luot|vuot|di chuyen)\s+(?:xuong|len|xuong duoi|len tren|sang trai|sang phai|qua trai|qua phai)$MORE*|(?:xuong|len)$MORE+)$""",
    )
    private val BACK = Regex("""^(?:quay lai|tro lai|lui lai|quay ve)(?:\s+(?:trang truoc|man hinh truoc|buoc truoc|cai truoc|bai truoc))?$""")
    private val PAGE = Regex("""^(?:sang|qua|toi|den|xem|mo)\s+trang\s+(?:sau|tiep|tiep theo|ke|ke tiep|truoc)$""")

    /** "nhanh lên", "nhanh nhanh", "lẹ lên", "chậm lại", "từ từ thôi". */
    private const val BIT = """(?:\s+(?:len|chut|ti|xiu|mot chut|mot ti|nua|them|giup|ho))"""
    private val PACE = Regex(
        """^(?:(?:nhanh|le|mau|khan truong)$BIT+|nhanh nhanh|nhanh tay|mau mau|le le|(?:cham lai|cham thoi|tu tu|tu tu thoi)$BIT*)$""",
    )

    private val SHAPES = listOf(SELECT, CORRECT_BARE, CORRECT, SCROLL, BACK, PAGE, PACE)

    /** True only when [text] is plainly about the task that is running; false for questions, new requests and anything unclear. */
    fun matches(text: String): Boolean {
        if (text.isBlank() || '?' in text || '\n' in text.trim()) return false
        val ascii = clean(text) ?: return false
        if (ascii.isEmpty() || ascii.split(' ').size > MAX_WORDS) return false
        if (QUESTION.containsMatchIn(ascii) || QUESTION_END.containsMatchIn(ascii)) return false
        return SHAPES.any { it.matches(ascii) }
    }

    /** Diacritic-free, lower-case words without the polite wrappers, leading fillers and trailing particles. */
    internal fun clean(text: String): String? {
        val norm = VietnameseNormalizer.analyze(text)
        var cur = norm.ascii.replace(PUNCT, " ").replace(SPACES, " ").trim()
        if (cur.isEmpty()) return null
        repeat(4) {
            val before = cur
            cur = LEADING.replaceFirst(cur, "").trim().ifEmpty { cur }
            cur = TRAILING.replaceFirst(cur, "").trim().ifEmpty { cur }
            if (cur == before) return cur
        }
        return cur
    }
}
