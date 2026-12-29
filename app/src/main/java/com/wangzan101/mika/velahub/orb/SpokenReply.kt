package com.wangzan101.mika.velahub.orb

import com.wangzan101.mika.core.screen.skydive.SkydiveSafetyMonitor
import com.wangzan101.mika.voice.turn.EchoGuard
import java.text.Normalizer
import java.util.Locale

/** What a spoken answer to a yes/no question means. */
internal enum class Consent {
    Yes, No,
    /** "Ừ", "được", "ok": sounds like yes but is easily misheard, so it is asked back once. */
    Likely,
    Unclear,
}

/** What a short spoken phrase means to the Vela screen itself, before it is handed to the agent. */
internal enum class ScreenCommand { Close, OpenSettings }

/**
 * Reads short Vietnamese answers.
 *
 * Consent is deliberately lopsided: only a whole, unmistakable phrase counts as yes (a bare "có" or "ừ" is too easy to
 * mishear), while any refusal word anywhere wins. Anything else is [Consent.Unclear] and the question is asked again.
 */
internal object SpokenReply {
    private val yes = setOf(
        "dong y", "toi dong y", "minh dong y", "dong y lam di", "dong y di", "toi xac nhan", "xac nhan",
        "co toi dong y", "co dong y", "vang dong y", "vang toi dong y", "da dong y", "ok dong y", "duoc toi dong y",
    )
    private val likely = setOf(
        "u", "co", "duoc", "duoc roi", "duoc do", "ok", "oke", "okay", "vang", "da", "da vang", "da duoc", "phai", "dung", "dung roi",
        "lam di", "u lam di", "cu lam di", "dat di", "gui di", "goi di", "mua di", "lam giup toi", "nhat tri", "co chu", "duoc chu", "tiep tuc", "lam tiep",
    )
    private val grunts = setOf("응", "嗯", "うん", "ờ", "ừa", "ừ ừ")
    private val yesSounds = yes.map(::sounds).toSet()
    private fun sounds(folded: String) = folded.replace(" ", "").replace('y', 'i')
    private val polite = setOf("a", "nhe", "nha", "roi", "vela", "oi", "em", "con", "chau")
    private val refusals = listOf(
        "khong", "dung lai", "dung lam", "dung co", "thoi", "huy", "khoan", "tu choi", "chua", "cho da", "bo di", "bo qua", "ngung",
    )
    private val refusal = Regex("(^|[^\\p{L}])(không|đừng|dừng|ngừng|ngưng|thôi|hủy|huỷ|khoan|từ chối|chưa|chờ đã|bỏ đi|bỏ qua|khỏi)([^\\p{L}]|$)")
    private const val VOWELS = "aeiouy"
    private const val LONGEST_ANSWER = 9
    private val close = setOf(
        "tam biet", "cam on tam biet", "dong lai", "tat di", "nghi di", "thoat", "thoat ra", "thoi khong can nua",
    )
    private val goOn = setOf("xong roi", "lam xong roi", "toi lam xong roi", "xong", "tiep tuc", "lam tiep", "tiep di", "lam tiep di")
    private val settings = setOf("mo cai dat vela", "vao cai dat vela", "mo phan cai dat vela")

    fun consent(text: String): Consent {
        // talk that happens to contain "không" or "đồng ý" is not an answer
        if (text.trim().split(Regex("\\s+")).size > LONGEST_ANSWER) return Consent.Unclear
        // "đừng"/"đúng" and "thôi"/"thời" fold to the same letters, so accented words are read with their accents
        val accented = Normalizer.normalize(readable(text).lowercase(Locale.ROOT), Normalizer.Form.NFC)
        if (refusal.containsMatchIn(accented)) return Consent.No
        // a recogniser for many languages may write a short "ừ" the way another language spells that same sound
        if (text.trim(' ', '.', '。', '!', '?', ',') in grunts) return Consent.Likely
        val words = fold(text)
        if (words.isEmpty()) return Consent.Unclear
        val padded = " $words "
        if (accented.all { it.code < 128 } && refusals.any { " $it " in padded }) return Consent.No
        // a lone consonant is background noise written down
        val core = words.split(' ').filter { it.length > 1 || it in VOWELS }.dropLastWhile { it in polite }.joinToString(" ")
        return when {
            // "đồngí", "đòng ý": the same sounds with the space or the y/i spelling lost
            sounds(core) in yesSounds -> Consent.Yes
            core in likely -> Consent.Likely
            else -> Consent.Unclear
        }
    }

    /** "Xong rồi", "làm tiếp": carries on a paused step that has nothing to do with money. */
    fun goesOn(text: String): Boolean = fold(text).split(' ').dropLastWhile { it in polite && it != "roi" }.joinToString(" ") in goOn

    /**
     * A recogniser for many languages sometimes ends a Vietnamese word in another script ("dừngลาย"). What is left of the
     * Vietnamese still has to count, above all when it says stop.
     */
    fun readable(text: String): String =
        text.map { if (it.isLetter() && Character.UnicodeScript.of(it.code) != Character.UnicodeScript.LATIN) ' ' else it }
            .joinToString("").replace(Regex("[\\p{Mn}&&[^\\u0300-\\u036f]]+"), " ").replace(Regex("\\s+"), " ").trim()

    /**
     * "Dừng lại", "thôi", "hủy": the work must stop. "Thôi" only counts at the start ("thôi, khỏi"): after other words it
     * means "only" ("xem pin thôi nhé"). Anything else that says stop counts wherever it is.
     */
    fun stops(text: String): Boolean {
        val clean = readable(text)
        val words = clean.split(Regex("[\\s,.:!?]+")).filter { it.isNotEmpty() }
        if (words.isEmpty()) return false
        val lead = words.dropWhile { fold(it) in beforeStop && it.lowercase(Locale.ROOT) != "thôi" }.firstOrNull()?.lowercase(Locale.ROOT)
        // a sentence that begins by saying stop may go on a little: "dừng lại đi Vela ơi"
        if (words.size > if (lead in stopFirst) STOP_FIRST_WORDS else STOP_WORDS) return false
        if (words.any { it.lowercase(Locale.ROOT) in alsoStop }) return true
        if (!SkydiveSafetyMonitor.isVoiceBargeInStop(clean)) return false
        val at = words.indexOfFirst { it.lowercase(Locale.ROOT) == "thôi" }
        if (at < 0 || words.take(at).all { fold(it) in beforeStop }) return true
        val rest = words.filterIndexed { i, _ -> i != at }.joinToString(" ")
        return rest.isNotBlank() && SkydiveSafetyMonitor.isVoiceBargeInStop(rest)
    }

    private const val STOP_WORDS = 4
    private const val STOP_FIRST_WORDS = 7
    private val stopFirst = setOf("dừng", "ngừng", "ngưng", "hủy", "huỷ", "khoan", "thôi")
    private val alsoStop = setOf("ngừng", "ngưng")
    private val beforeStop = setOf("a", "u", "o", "ua", "vela", "oi", "nay", "e", "vang", "da", "thoi", "ve", "la")

    /**
     * "À không, gọi cho Hoa cơ", "khoan", "nhầm rồi", "không, cái ở trên kia": the person takes back what they asked for.
     * Only the beginning tells, and a bare "không" there is not enough ("không khí lạnh", "không biết nữa").
     */
    fun corrects(text: String): Boolean {
        val clean = Normalizer.normalize(readable(text).lowercase(Locale.ROOT), Normalizer.Form.NFC).trimStart(' ', ',', '.')
        return CORRECTION.containsMatchIn(clean)
    }

    private val CORRECTION = Regex(
        "^(?:(?:à|á|ờ|ơ|ủa|ý|ấy|này|vela|ơi|con)[\\s,.]+)*(?:" +
            "(?:à|á|ờ|ơ|ý)[\\s,.]+không(?![\\p{L}])|không[\\s,.]+phải(?![\\p{L}])|không\\s*[,.]|khoan(?![\\p{L}])|nhầm(?![\\p{L}])|sai rồi|lộn rồi|đổi lại|" +
            "ý (?:tôi|tui|mẹ|bà|ông|bác|cô|chú|là)(?![\\p{L}])|" +
            "(?:không|thôi)[\\s,.]+(?:cái|mở|gọi|nhắn|bấm|tìm|đổi|qua|để|làm|vào|chọn|xem|cho)(?![\\p{L}]))",
    )

    /** Words said while Vela works that are meant for Vela: they start by calling it. Gives what follows the name. */
    fun addressed(text: String): String? {
        val clean = readable(text)
        Regex("^\\s*(?:này\\s+|ê\\s+|alo\\s+)?(?:vela|vê la|ve la|vê-la|bê la)(?:\\s+ơi)?[\\s,.:!]*(.*)$", RegexOption.IGNORE_CASE)
            .find(clean)?.let { return it.groupValues[1].trim() }
        // the name misheard as two words ("về lạ", "bê là"): only with "ơi" after it, so "về là…" stays ordinary talk
        val words = clean.split(Regex("[\\s,.:!]+")).filter { it.isNotEmpty() }
        val skip = if (words.firstOrNull()?.let(::fold) in setOf("nay", "e", "alo")) 1 else 0
        val name = words.drop(skip).take(3).map(::fold)
        if (name.size < 3 || name[0] !in nameStarts || name[1] !in nameEnds) return null
        // "hơi" for "ơi" only after a start that is no Vietnamese word ("vez la hơi"): "về là hơi xa" is ordinary talk
        val calls = name[2] == "oi" || name[2] == "hoi" && name[0] in strangeStarts
        return if (calls) words.drop(skip + 3).joinToString(" ") else null
    }

    /** After asking something, a near voice may go on without calling Vela for this long. */
    const val FOLLOW_MS = 20_000L

    /**
     * Words meant for Vela while it works: what follows "Vela ơi" whenever the name is said; without the name, the whole
     * of it when a near voice speaks soon after the last request ([sinceAskMs] ≤ [FOLLOW_MS]) and it is not Vela's own
     * voice ([own]) caught by the microphone. Otherwise null: a television or another room does not steer the phone.
     */
    fun forVela(words: String, near: Boolean, sinceAskMs: Long, own: String): String? {
        addressed(words)?.let { return it }
        if (!near || sinceAskMs !in 0..FOLLOW_MS || EchoGuard.isEcho(words, own)) return null
        return words.trim().ifEmpty { null }
    }

    /**
     * Words that carry no request: a backchannel ("ừ", "vâng", "dạ", "ok"), a hesitation ("ờ", "ừm", "à", "hả"), a vague
     * pointer ("cái đó", "cái này"), or noise written down as lone letters. Microphones pick these up from the room and the
     * recogniser writes them down; answering them in full is wrong. After Vela asked a yes/no question ([afterQuestion],
     * see [asksYesNo]) "vâng", "ừ", "không", "có" are the answer, and are kept.
     */
    fun isFiller(text: String, afterQuestion: Boolean): Boolean {
        val words = fold(readable(text))
        if (words.isEmpty()) return true
        if (afterQuestion && consent(text) != Consent.Unclear) return false
        // a short "ừ" written in another script by a recogniser for many languages
        if (text.trim(' ', '.', '。', '!', '?', ',', '…') in grunts) return true
        var rest = " $words "
        for (pointer in pointers) rest = rest.replace(" $pointer ", " ")
        val left = rest.trim().split(' ').filter { it.isNotEmpty() }
        // a lone consonant is background noise written down
        return left.all { it in fillers || it.length == 1 && it !in VOWELS }
    }

    /** Folded words that alone are no request; "không", "có", "được" alone only count after a question. */
    private val fillers = setOf(
        "u", "o", "a", "e", "ua", "uh", "uhm", "um", "hm", "hmm", "mm", "ha", "hu", "ho", "he", "hi", "oi", "ui", "ay", "ah", "eh", "oh",
        "vang", "da", "ok", "oke", "okay", "uk", "roi", "duoc", "khong", "co", "the", "vay", "nhi", "nhe", "nha", "thi", "ma",
    )
    private val pointers = listOf("cai do", "cai nay", "cai kia", "cai ay", "dieu do", "chuyen do")

    /**
     * What Vela just said ends by asking something that is answered yes or no ("…không?", "…nhé?", "…phải không?"),
     * not an open question ("…gì nào?", "…ở đâu?").
     */
    fun asksYesNo(said: String): Boolean {
        val last = said.trim().split(Regex("(?<=[.!…])\\s+|\n+")).lastOrNull { it.isNotBlank() }?.trim() ?: return false
        val words = fold(last).split(' ').filter { it.isNotEmpty() }
        if (words.isEmpty()) return false
        // "…không?", "…chưa?", "…phải không?": a yes or a no is the answer, whatever came before
        val surely = words.last() in yesNoEnds || words.takeLast(2).joinToString(" ") in yesNoPairs
        if (surely || !last.endsWith("?")) return surely
        // "…nhé?", "…à?" ask for a yes too; "…gì nào?", "…ở đâu?" do not. Read with accents: "đâu" is not "đầu"
        val accented = Normalizer.normalize(last.lowercase(Locale.ROOT), Normalizer.Form.NFC).split(Regex("[^\\p{L}]+")).filter { it.isNotEmpty() }
        return accented.none { it in openWords } && accented.windowed(2).none { it.joinToString(" ") in openPairs }
    }

    private val yesNoEnds = setOf("khong", "chua")
    private val yesNoPairs = setOf("phai khong", "duoc khong", "dung khong", "co khong", "phai chua", "duoc chua", "xong chua")
    private val openWords = setOf("gì", "nào", "đâu", "ai", "mấy", "sao")
    private val openPairs = setOf("bao nhiêu", "bao giờ")

    /** Starts of the name that no Vietnamese word has: how Whisper writes "Vê" ("V la ơi", "vez la hơi"). */
    private val strangeStarts = setOf("v", "vez", "ves")
    private val nameStarts = setOf("ve", "be", "de", "vi", "we") + strangeStarts
    private val nameEnds = setOf("la", "lan", "lam", "na", "ra")

    fun command(text: String): ScreenCommand? {
        val words = fold(text)
        // a lone consonant is background noise written down
        val core = words.split(' ').filter { it.length > 1 || it in VOWELS }.dropLastWhile { it in polite }.joinToString(" ")
        return when {
            core in close || words in close -> ScreenCommand.Close
            words.removeSuffix(" nhe").removeSuffix(" di") in settings -> ScreenCommand.OpenSettings
            else -> null
        }
    }

    fun fold(text: String): String =
        Normalizer.normalize(text.lowercase(Locale.ROOT).replace('đ', 'd'), Normalizer.Form.NFD)
            .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
            .replace(Regex("[^a-z0-9]+"), " ")
            .trim()
}
