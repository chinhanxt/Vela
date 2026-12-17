package com.wangzan101.mika.core.reflex

/**
 * Deterministic parser for spoken and typed Vietnamese clock times and timer durations.
 * Supports:
 * - Digital formats: "6:30", "06:30", "18h05", "7h", "7g15"
 * - Half-hour ("rưỡi"): "6 rưỡi sáng", "sáu giờ rưỡi tối", "12 rưỡi trưa"
 * - Quarter / to-the-hour ("kém"): "7 giờ kém 15", "bảy giờ kém mười lăm sáng", "1 giờ kém 10 chiều"
 * - Spoken Vietnamese numerals (accented & unaccented) and day periods (sáng, trưa, chiều, tối, đêm, khuya)
 * - Timer durations: "5 phút", "mười lăm phút", "1 tiếng rưỡi", "2 phút 30 giây", "nửa tiếng", "45 giây"
 */
object VietnameseTimeParser {
    data class ParsedClockTime(val hour24: Int, val minute: Int)
    data class ParsedDuration(val totalSeconds: Int)

    private enum class DayPeriod { MORNING, NOON, AFTERNOON, EVENING, NIGHT, AM, PM }

    private val COLON_TIME = Regex(
        """(?<![\p{L}\p{N}])(\d{1,2})\s*[:hg]\s*(\d{1,2})?(?:\s*(?:phút|phut|p))?(?:\s+(?:buổi\s+|buoi\s+)?(sáng|sang|sớm|som|trưa|trua|chiều|chieu|tối|toi|đêm|dem|khuya|am|pm))?(?![\p{L}\p{N}])""",
    )

    private const val NON_NUM_STOP = "phut|buoi|sang|som|trua|chieu|toi|dem|khuya|am|pm|nhan|ten|ghi"
    private const val NUM_TOKEN = """(?!(?:$NON_NUM_STOP)\b)[a-z0-9]+"""
    private const val MINUTE_PHRASE = """$NUM_TOKEN(?:\s+$NUM_TOKEN){0,2}"""

    // Matches "<hour> [giờ] kém <minute> [phút] [period]"
    private val KEM_TIME = Regex(
        """(?<![\p{L}\p{N}])([a-z0-9\s]{1,24}?)\s*(?:gio\s+)?kem\s+($MINUTE_PHRASE)(?:\s+phut)?(?:\s+(?:buoi\s+)?(sang|som|trua|chieu|toi|dem|khuya|am|pm))?(?![\p{L}\p{N}])""",
    )

    // Matches "<hour> [giờ] rưỡi [period]"
    private val RUOI_TIME = Regex(
        """(?<![\p{L}\p{N}])([a-z0-9\s]{1,24}?)\s+(?:gio\s+)?ruoi(?:\s+(?:buoi\s+)?(sang|som|trua|chieu|toi|dem|khuya|am|pm))?(?![\p{L}\p{N}])""",
    )

    // Matches "<hour> giờ [<minute> [phút]] [period]"
    private val GIO_TIME = Regex(
        """(?<![\p{L}\p{N}])([a-z0-9\s]{1,24}?)\s+gio(?:\s+($MINUTE_PHRASE))?(?:\s+phut)?(?:\s+(?:buoi\s+)?(sang|som|trua|chieu|toi|dem|khuya|am|pm))?(?![\p{L}\p{N}])""",
    )

    private val NUA_TIENG = Regex("""\bnua\s+(?:tieng|gio)\b""")
    private val NUA_PHUT = Regex("""\bnua\s+phut\b""")
    private val HOUR_RUOI_DURATION = Regex("""(?<![\p{L}\p{N}])([a-z0-9\s]{1,16}?)\s+(?:tieng|gio)\s+ruoi\b""")
    private val MIN_RUOI_DURATION = Regex("""(?<![\p{L}\p{N}])([a-z0-9\s]{1,16}?)\s+phut\s+ruoi\b""")
    private val HOUR_UNIT = Regex("""(?<![\p{L}\p{N}])([a-z0-9\s]{1,16}?)\s+(?:tieng|gio)(?!\s+ruoi)\b""")
    private val MIN_UNIT = Regex("""(?<![\p{L}\p{N}])([a-z0-9\s]{1,16}?)\s+phut(?!\s+ruoi)\b""")
    private val SEC_UNIT = Regex("""(?<![\p{L}\p{N}])([a-z0-9\s]{1,16}?)\s+giay\b""")

    private val UNIT_DIGITS = mapOf(
        "khong" to 0,
        "mot" to 1,
        "hai" to 2,
        "ba" to 3,
        "bon" to 4,
        "tu" to 4,
        "nam" to 5,
        "lam" to 5,
        "nham" to 5,
        "sau" to 6,
        "bay" to 7,
        "tam" to 8,
        "chin" to 9,
        "muoi" to 10,
    )

    private val FILLER_PREFIX_WORDS = setOf(
        "luc", "vao", "khoang", "dung", "hen", "dat", "bao", "thuc", "gio", "cho", "trong", "vong",
    )

    fun parseClockTime(text: String): ParsedClockTime? {
        val norm = VietnameseNormalizer.analyze(text)
        val ascii = norm.ascii
        if (ascii.isBlank()) return null

        // 1. Check "kém" expression first ("7 giờ kém 15 sáng", "7 kem 15")
        for (m in KEM_TIME.findAll(ascii)) {
            val rawHour = parseLeadingNumberTail(m.groupValues[1]) ?: continue
            if (rawHour !in 0..24) continue
            val kemMin = parseExactNumber(m.groupValues[2]) ?: continue
            if (kemMin !in 1..59) continue
            val period = parsePeriod(m.groupValues[3]) ?: findTrailingPeriod(ascii, m.range.last + 1)
            val resolvedHour = applyPeriod(rawHour % 24, period)
            val totalMinutes = (resolvedHour * 60 - kemMin).mod(24 * 60)
            return ParsedClockTime(totalMinutes / 60, totalMinutes % 60)
        }

        // 2. Check "rưỡi" expression ("6 rưỡi sáng", "sáu giờ rưỡi tối")
        // Make sure it's not a timer duration like "1 tiếng rưỡi"
        if (!ascii.contains("tieng ruoi")) {
            for (m in RUOI_TIME.findAll(ascii)) {
                val rawHour = parseLeadingNumberTail(m.groupValues[1]) ?: continue
                if (rawHour !in 0..23) continue
                val period = parsePeriod(m.groupValues[2]) ?: findTrailingPeriod(ascii, m.range.last + 1)
                val resolvedHour = applyPeriod(rawHour, period)
                return ParsedClockTime(resolvedHour, 30)
            }
        }

        // 3. Check digital colon / 'h' / 'g' format ("6:30", "6h30 sáng", "18:05")
        COLON_TIME.find(norm.cleaned)?.let { m ->
            // Must include ':', 'h', or 'g'
            val full = m.value
            if (full.contains(':') || full.contains('h') || full.contains('g')) {
                val h = m.groupValues[1].toIntOrNull()
                val minStr = m.groupValues[2]
                val min = if (minStr.isEmpty()) 0 else minStr.toIntOrNull()
                if (h != null && min != null && h in 0..23 && min in 0..59) {
                    val period = parsePeriod(VietnameseNormalizer.stripDiacritics(m.groupValues[3]))
                        ?: findTrailingPeriod(ascii, 0)
                    return ParsedClockTime(applyPeriod(h, period), min)
                }
            }
        }

        // 4. Standard "<hour> giờ [<minute> [phút]] [period]"
        for (m in GIO_TIME.findAll(ascii)) {
            val rawHour = parseLeadingNumberTail(m.groupValues[1]) ?: continue
            if (rawHour !in 0..23) continue
            val tailTokens = m.groupValues[2].trim()
            var period = parsePeriod(m.groupValues[3])
            val minute = if (tailTokens.isEmpty()) {
                0
            } else {
                // Sometimes period lands inside group 2 when no "phút" word is present, e.g. "6 gio sang"
                val possiblePeriod = parsePeriod(tailTokens)
                if (possiblePeriod != null) {
                    if (period == null) period = possiblePeriod
                    0
                } else {
                    val split = splitNumberAndPeriod(tailTokens)
                    if (split != null) {
                        if (period == null && split.second != null) period = split.second
                        split.first
                    } else {
                        0
                    }
                }
            }
            if (minute !in 0..59) continue
            if (period == null) {
                period = findTrailingPeriod(ascii, m.range.last + 1)
            }
            return ParsedClockTime(applyPeriod(rawHour, period), minute)
        }

        return null
    }

    fun parseDuration(text: String): ParsedDuration? =
        parseDurationSeconds(text)?.let(::ParsedDuration)

    fun parseDurationSeconds(text: String): Int? {
        val ascii = VietnameseNormalizer.analyze(text).ascii
        if (ascii.isBlank()) return null

        // Guard against clock times like "lúc 6 giờ 30 phút sáng" being misread as durations
        if (Regex("""\b(?:luc|vao luc)\b""").containsMatchIn(ascii) && !Regex("""\b(?:sau|hen gio|dem nguoc|bam gio)\b""").containsMatchIn(ascii)) {
            if (!ascii.contains("tieng") && !ascii.contains("giay")) return null
        }
        if (Regex("""\b(?:sang|trua|chieu|toi|dem|khuya)\b""").containsMatchIn(ascii) && !ascii.contains("tieng") && !ascii.contains("giay")) {
            return null
        }

        var totalSeconds = 0
        var matched = false

        if (NUA_TIENG.containsMatchIn(ascii)) {
            totalSeconds += 1800
            matched = true
        }
        if (NUA_PHUT.containsMatchIn(ascii)) {
            totalSeconds += 30
            matched = true
        }

        val hourRuoi = HOUR_RUOI_DURATION.find(ascii)
        if (hourRuoi != null) {
            val h = parseLeadingNumberTail(hourRuoi.groupValues[1])
            if (h != null && h in 1..48) {
                totalSeconds += h * 3600 + 1800
                matched = true
            }
        } else if (!NUA_TIENG.containsMatchIn(ascii)) {
            HOUR_UNIT.find(ascii)?.let { m ->
                val h = parseLeadingNumberTail(m.groupValues[1])
                if (h != null && h in 1..48) {
                    totalSeconds += h * 3600
                    matched = true
                }
            }
        }

        val minRuoi = MIN_RUOI_DURATION.find(ascii)
        if (minRuoi != null) {
            val mins = parseLeadingNumberTail(minRuoi.groupValues[1])
            if (mins != null && mins in 1..720) {
                totalSeconds += mins * 60 + 30
                matched = true
            }
        } else if (!NUA_PHUT.containsMatchIn(ascii)) {
            MIN_UNIT.find(ascii)?.let { m ->
                val mins = parseLeadingNumberTail(m.groupValues[1])
                if (mins != null && mins in 1..1440) {
                    totalSeconds += mins * 60
                    matched = true
                }
            }
        }

        SEC_UNIT.find(ascii)?.let { m ->
            val secs = parseLeadingNumberTail(m.groupValues[1])
            if (secs != null && secs in 1..3600) {
                totalSeconds += secs
                matched = true
            }
        }

        return totalSeconds.takeIf { matched && it > 0 }
    }

    private fun applyPeriod(hour: Int, period: DayPeriod?): Int {
        if (hour >= 13) return hour
        return when (period) {
            DayPeriod.MORNING, DayPeriod.AM -> if (hour == 12) 0 else hour
            DayPeriod.NOON -> when {
                hour == 12 -> 12
                hour in 1..3 -> hour + 12
                else -> hour
            }
            DayPeriod.AFTERNOON, DayPeriod.PM -> if (hour in 1..11) hour + 12 else hour
            DayPeriod.EVENING -> when {
                hour == 12 -> 0
                hour in 1..11 -> hour + 12
                else -> hour
            }
            DayPeriod.NIGHT -> when {
                hour == 12 -> 0
                hour in 6..11 -> hour + 12
                else -> hour
            }
            null -> hour
        }
    }

    private fun parsePeriod(raw: String): DayPeriod? = when (raw.trim().removePrefix("buoi ")) {
        "sang", "som" -> DayPeriod.MORNING
        "trua" -> DayPeriod.NOON
        "chieu" -> DayPeriod.AFTERNOON
        "toi" -> DayPeriod.EVENING
        "dem", "khuya" -> DayPeriod.NIGHT
        "am" -> DayPeriod.AM
        "pm" -> DayPeriod.PM
        else -> null
    }

    private fun findTrailingPeriod(ascii: String, startIndex: Int): DayPeriod? {
        if (startIndex >= ascii.length) return null
        val tail = ascii.substring(startIndex).trim()
        val firstWords = tail.split(' ').filter { it.isNotBlank() }.take(2)
        if (firstWords.isEmpty()) return null
        if (firstWords[0] == "buoi" && firstWords.size >= 2) {
            return parsePeriod(firstWords[1])
        }
        return parsePeriod(firstWords[0])
    }

    private fun splitNumberAndPeriod(raw: String): Pair<Int, DayPeriod?>? {
        val tokens = raw.trim().split(' ').filter { it.isNotBlank() }
        if (tokens.isEmpty()) return null
        val lastPeriod = parsePeriod(tokens.last())
        if (lastPeriod != null && tokens.size >= 2) {
            val numTokens = if (tokens.size >= 3 && tokens[tokens.size - 2] == "buoi") {
                tokens.dropLast(2)
            } else {
                tokens.dropLast(1)
            }
            val n = parseVietnameseTokens(numTokens) ?: return null
            return n to lastPeriod
        }
        val n = parseVietnameseTokens(tokens) ?: return null
        return n to null
    }

    /**
     * Parses the trailing number tokens of a captured prefix phrase (e.g. "dat bao thuc luc sau" -> 6).
     */
    private fun parseLeadingNumberTail(raw: String): Int? {
        val tokens = raw.trim().split(' ').filter { it.isNotBlank() }.dropLastWhile { it == "gio" }
        if (tokens.isEmpty()) return null
        for (len in minOf(3, tokens.size) downTo 1) {
            val slice = tokens.subList(tokens.size - len, tokens.size)
            if (slice.first() in FILLER_PREFIX_WORDS) continue
            parseVietnameseTokens(slice)?.let { return it }
        }
        return null
    }

    private fun parseExactNumber(raw: String): Int? {
        val tokens = raw.trim().split(' ').filter { it.isNotBlank() }
        return parseVietnameseTokens(tokens)
    }

    /**
     * Parses Vietnamese cardinal number tokens (ASCII diacritic-stripped) or digits (0..999).
     */
    internal fun parseVietnameseTokens(tokens: List<String>): Int? {
        if (tokens.isEmpty()) return null
        if (tokens.size == 1) {
            tokens[0].toIntOrNull()?.let { return it }
            if (tokens[0] == "chuc") return 10
            return UNIT_DIGITS[tokens[0]]
        }
        if (tokens.size == 2) {
            val a = tokens[0]
            val b = tokens[1]
            // "muoi lam" -> 15, "muoi mot" -> 11, "hai chuc" -> 20, "hai muoi" -> 20, "hai lam" -> 25, "ba tu" -> 34
            if (a == "muoi") {
                val u = UNIT_DIGITS[b] ?: b.toIntOrNull() ?: return null
                return if (u in 0..9) 10 + u else null
            }
            val tens = UNIT_DIGITS[a] ?: a.toIntOrNull() ?: return null
            if (tens !in 1..9) return null
            if (b == "muoi" || b == "chuc") return tens * 10
            if (b == "ruoi") return null
            val unit = UNIT_DIGITS[b] ?: b.toIntOrNull() ?: return null
            if (tens >= 2 && unit in 0..9) return tens * 10 + unit
            return null
        }
        if (tokens.size == 3) {
            val a = tokens[0]
            val b = tokens[1]
            val c = tokens[2]
            // "hai muoi lam" -> 25, "ba muoi mot" -> 31, "mot tram ruoi" -> 150
            val lead = UNIT_DIGITS[a] ?: a.toIntOrNull() ?: return null
            if ((b == "muoi" || b == "chuc") && lead in 2..9) {
                val unit = UNIT_DIGITS[c] ?: c.toIntOrNull() ?: return null
                return if (unit in 0..9) lead * 10 + unit else null
            }
            if (b == "tram" && lead in 1..9) {
                if (c == "ruoi") return lead * 100 + 50
                val tens = UNIT_DIGITS[c] ?: c.toIntOrNull() ?: return null
                return if (tens in 1..9) lead * 100 + tens * 10 else null
            }
        }
        return null
    }
}
