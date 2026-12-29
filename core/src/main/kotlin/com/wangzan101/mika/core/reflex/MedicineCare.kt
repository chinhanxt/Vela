package com.wangzan101.mika.core.reflex

/** What the person said when asked whether they took their medicine. */
enum class MedReply { Taken, NotYet, Later, Unclear }

/** A time of day a medicine is taken. */
data class MedSlot(val hour: Int, val minute: Int) : Comparable<MedSlot> {
    override fun compareTo(other: MedSlot) = compareValuesBy(this, other, { it.hour }, { it.minute })
    val clock get() = "%02d:%02d".format(hour, minute)
}

/**
 * The rules of "Nhắc thuốc biết hỏi lại": what an answer means, which times a dose written on a box stands for, how a
 * time is said aloud, and what family is told. No Android here, so all of it is tested on the computer.
 */
object MedicineCare {
    /** Asked again this many minutes after "chưa", "lát nữa" or no answer. */
    const val ASK_AGAIN_MIN = 10
    /** On time, then twice more; after that family is told the dose was not confirmed. */
    const val ROUNDS = 3
    /** More times a day than this, read off a box, is a misreading: Vela asks the times instead. */
    const val MAX_DOSES = 4

    private fun fold(s: String) = VietnameseCareCommands.foldRaw(s)

    private val LATER = Regex("""(?:^| )(?:lat nua|lat|chut nua|ti nua|ty nua|xiu nua|de sau|doi chut|doi ti|cho chut|cho ti|an com xong|an xong|an com da|an da|sau nhe|sau di|nhac lai sau|nhac sau|it phut nua|mot lat|chut xiu)(?: |$)""")
    private val NOT_YET = Regex("""(?:^| )(?:chua|quen|quen mat|chua uong|khong uong|ko uong|het thuoc|khong co thuoc)(?: |$)|^(?:khong|ko|hong|hok)(?: (?:co|a|ha|nha|nhe))?$""")
    private val TAKEN = Regex(
        """(?:^| )(?:uong roi|roi|da uong|uong xong|xong roi|xong|vua uong|moi uong|uong luon roi|da xong|rui|uong rui|co roi|co uong|uong do|nuot roi|uong doi|uong zoi|uong dzoi|zoi|dzoi|uong gioi)(?: |$)|""" +
            """^(?:co|da|vang|u|um|uh|ok|oke|okay|dung roi|phai)(?: (?:roi|a|nha|nhe|do|day|ma))*$""",
    )

    /** "uống rồi" → taken; "chưa" → not yet; "lát nữa" → later. A "chưa" with "lát nữa" is later. */
    fun reply(said: String): MedReply {
        val f = fold(said)
        if (f.isEmpty()) return MedReply.Unclear
        // "uống rồi chưa" is the question coming back from the loudspeaker, not an answer
        if (Regex("""roi chua$""").containsMatchIn(f)) return MedReply.Unclear
        return when {
            LATER.containsMatchIn(f) -> MedReply.Later
            NOT_YET.containsMatchIn(f) -> MedReply.NotYet
            TAKEN.containsMatchIn(f) -> MedReply.Taken
            else -> MedReply.Unclear
        }
    }

    private val NO = Regex("""^(?:khong|ko|hong|hok|thoi|khoi|dung(?! roi| vay)|chua can|de sau|de khi khac)(?: |$)|khong can|khoi can""")
    private val YES = Regex("""^(?:co|u|uh|um|ua|vang|da|duoc|dong y|ok|oke|okay|dung roi|dung vay|phai|nhat tri)(?: |$)|(?:^| )nhac (?:toi|tui|minh|di|giup|nhe)(?: |$)""")

    /** To "Vela nhắc bác … nhé?": "có, nhắc tôi nhé" → yes, "thôi khỏi" → no, anything else → null. */
    fun agrees(said: String): Boolean? {
        val f = fold(said)
        return when { NO.containsMatchIn(f) -> false; YES.containsMatchIn(f) -> true; else -> null }
    }

    /** "uống thuốc huyết áp" → "thuốc huyết áp"; anything without "thuốc" gets it in front. */
    fun name(label: String?): String {
        val l = label.orEmpty().trim().replace(Regex("""\s+"""), " ")
        val cut = Regex("""^(?:đi\s+|phải\s+)?(?:uống|dùng|xịt|nhỏ|bôi|tiêm|chích)\s+""", RegexOption.IGNORE_CASE).replace(l, "").trim()
        val n = cut.removeSuffix(" này").removeSuffix(" nay").trim()
        return when {
            n.isEmpty() -> "thuốc"
            fold(n).startsWith("thuoc") -> n
            else -> "thuốc $n"
        }
    }

    fun isMedicine(label: String?): Boolean = label != null && Regex("""(?:^| )thuoc(?: |$)""").containsMatchIn(fold(label))

    private val PARTS = listOf(
        Regex("""(?:^| )sang(?: |$)""") to MedSlot(7, 0),
        Regex("""(?:^| )trua(?: |$)""") to MedSlot(11, 30),
        Regex("""(?:^| )chieu(?: |$)""") to MedSlot(17, 0),
        Regex("""(?:^| )toi(?: |$)""") to MedSlot(20, 0),
        Regex("""truoc khi (?:di )?ngu|di ngu""") to MedSlot(21, 0),
    )
    private val CLOCK = Regex("""(?<!\d)([01]?\d|2[0-3])\s*[:h]\s*([0-5]\d)(?!\d)""")
    private val TIMES_A_DAY = Regex("""(?:ngay|moi ngay)\s+(\d|mot|hai|ba|bon)\s+lan""")

    /**
     * The times written on a box or prescription, or given by the model as "07:00": clock times first, then the parts of
     * the day ("sáng", "tối"), then "ngày 2 lần". Empty when none of them is there.
     */
    fun slots(text: String): List<MedSlot> {
        val clocks = CLOCK.findAll(text).map { MedSlot(it.groupValues[1].toInt(), it.groupValues[2].toInt()) }.toSortedSet()
        if (clocks.isNotEmpty()) return clocks.toList()
        // "8 giờ tối và 7 giờ sáng": each piece said as a time
        val said = text.split(Regex("""\s*(?:,|;|\bvà\b|\bva\b|\bvới\b|\bvoi\b)\s*"""))
            .filter { Regex("""(?:giờ|gio|\d\s*h)""").containsMatchIn(it.lowercase()) }
            .mapNotNull { VietnameseTimeParser.parseClockTime(it) }.map { MedSlot(it.hour24, it.minute) }.toSortedSet()
        if (said.isNotEmpty()) return said.toList()
        val f = fold(text)
        val parts = PARTS.filter { (re, _) -> re.containsMatchIn(f) }.map { it.second }.toSortedSet()
        if (parts.isNotEmpty()) return parts.toList()
        val n = TIMES_A_DAY.find(f)?.groupValues?.get(1)?.let { mapOf("mot" to 1, "hai" to 2, "ba" to 3, "bon" to 4)[it] ?: it.toIntOrNull() }
        return when (n) {
            1 -> listOf(MedSlot(8, 0))
            2 -> listOf(MedSlot(7, 0), MedSlot(19, 0))
            3 -> listOf(MedSlot(7, 0), MedSlot(12, 0), MedSlot(19, 0))
            4 -> listOf(MedSlot(7, 0), MedSlot(11, 0), MedSlot(16, 0), MedSlot(21, 0))
            else -> emptyList()
        }
    }

    /** "8 giờ tối", "7 giờ rưỡi sáng", "12 giờ trưa": how a time is said to an older person. */
    fun spoken(hour: Int, minute: Int): String {
        val (h, part) = when (hour) {
            0 -> 12 to "đêm"
            in 1..10 -> hour to "sáng"
            11, 12 -> hour to "trưa"
            in 13..17 -> hour - 12 to "chiều"
            else -> hour - 12 to "tối"
        }
        val m = when (minute) { 0 -> ""; 30 -> " rưỡi"; else -> " $minute" }
        return "$h giờ$m $part"
    }

    fun spokenList(slots: List<MedSlot>): String {
        val said = slots.sorted().map { spoken(it.hour, it.minute) }
        return if (said.size <= 1) said.joinToString() else said.dropLast(1).joinToString(", ") + " và " + said.last()
    }

    /** The question at the reminder, a little firmer each round. */
    fun question(name: String, round: Int): String = when (round) {
        0 -> "Bác ơi, tới giờ uống $name rồi. Bác uống chưa?"
        1 -> "Bác ơi, Vela nhắc lại: bác uống $name chưa?"
        else -> "Bác ơi, lần cuối Vela nhắc: bác nhớ uống $name nhé. Bác uống rồi chưa?"
    }

    const val ASK_AGAIN_LINE = "Bác nói «uống rồi», hoặc «chưa», hoặc «lát nữa» nhé."
    fun takenLine(name: String) = "Vâng, Vela ghi lại là bác đã uống $name. Bác giỏi quá."
    fun laterLine() = "Vâng, $ASK_AGAIN_MIN phút nữa Vela nhắc lại bác nhé."
    fun notYetLine(name: String) = "Bác uống $name luôn nhé. Uống xong bác nói «uống rồi» cho Vela biết. $ASK_AGAIN_MIN phút nữa Vela hỏi lại."
    fun lastLine(name: String) = "Bác nhớ uống $name nhé. Vela báo cho con cháu biết để gọi hỏi thăm bác."

    fun familyTaken(owner: String, name: String, clock: String) = "Vela báo: $owner đã uống $name lúc $clock ✅"
    fun familyMissed(owner: String, name: String, clock: String) =
        "Vela báo: tới giờ uống $name ($clock), Vela đã nhắc $ROUNDS lần nhưng $owner chưa xác nhận đã uống. Con gọi hỏi thăm $owner nhé."
}
