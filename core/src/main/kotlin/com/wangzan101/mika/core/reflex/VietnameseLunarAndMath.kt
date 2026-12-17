package com.wangzan101.mika.core.reflex

import java.math.BigDecimal
import java.math.RoundingMode
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.sin

/**
 * Deterministic (< 0.5ms) Vietnamese System 1.5 engine providing:
 * 1. Ho Ngoc Duc astronomical Vietnamese Lunar Calendar conversion (`solarToLunar`, `formatTodayLunarVi`)
 * 2. Solar relative date & day-of-week math ("ngày mai thứ mấy", "10 ngày nữa là ngày mấy")
 * 3. Vietnamese spoken money & arithmetic ("150 nghìn cộng 85 nghìn bằng mấy", "25% của 800 nghìn")
 * 4. Traditional Vietnamese gold/weight/temperature/length/volume unit conversions
 */
object VietnameseLunarAndMath {
    val VIETNAM_ZONE: ZoneId = ZoneId.of("Asia/Ho_Chi_Minh")

    data class LunarDate(
        val day: Int,
        val month: Int,
        val year: Int,
        val isLeapMonth: Boolean,
    )

    private val CAN = arrayOf("Giáp", "Ất", "Bính", "Đinh", "Mậu", "Kỷ", "Canh", "Tân", "Nhâm", "Quý")
    private val CHI = arrayOf("Tý", "Sửu", "Dần", "Mão", "Thìn", "Tỵ", "Ngọ", "Mùi", "Thân", "Dậu", "Tuất", "Hợi")

    fun solarToLunar(year: Int, month: Int, day: Int, timeZoneOffsetHours: Double = 7.0): LunarDate {
        val dayNumber = jdFromDate(day, month, year)
        val k = floor((dayNumber - 2415021.076998695) / 29.530588853).toInt()
        var monthStart = getNewMoonDay(k + 1, timeZoneOffsetHours)
        if (monthStart > dayNumber) {
            monthStart = getNewMoonDay(k, timeZoneOffsetHours)
        }
        var a11 = getLunarMonth11(year, timeZoneOffsetHours)
        var b11 = a11
        var lunarYear: Int
        if (a11 >= monthStart) {
            lunarYear = year
            a11 = getLunarMonth11(year - 1, timeZoneOffsetHours)
        } else {
            lunarYear = year + 1
            b11 = getLunarMonth11(year + 1, timeZoneOffsetHours)
        }
        val lunarDay = dayNumber - monthStart + 1
        val diff = floor((monthStart - a11) / 29.0).toInt()
        var lunarLeap = false
        var lunarMonth = diff + 11
        if (b11 - a11 > 365) {
            val leapMonthDiff = getLeapMonthOffset(a11, timeZoneOffsetHours)
            if (diff >= leapMonthDiff) {
                lunarMonth = diff + 10
                if (diff == leapMonthDiff) {
                    lunarLeap = true
                }
            }
        }
        if (lunarMonth > 12) {
            lunarMonth -= 12
        }
        if (lunarMonth >= 11 && diff < 4) {
            lunarYear -= 1
        }
        return LunarDate(lunarDay, lunarMonth, lunarYear, lunarLeap)
    }

    fun formatLunarVi(date: LocalDate): String {
        val lunar = solarToLunar(date.year, date.monthValue, date.dayOfMonth)
        val dayPart = if (lunar.day <= 10) "mùng ${lunar.day}" else "ngày ${lunar.day}"
        val monthPart = if (lunar.isLeapMonth) "tháng ${lunar.month} nhuận" else "tháng ${lunar.month}"
        val can = CAN[(lunar.year + 6).mod(10)]
        val chi = CHI[(lunar.year + 8).mod(12)]
        return "$dayPart $monthPart năm ${lunar.year} ($can $chi) Âm lịch"
    }

    fun formatTodayLunarVi(zoneId: ZoneId = VIETNAM_ZONE): String =
        formatLunarVi(LocalDate.now(zoneId))

    fun classify(
        userText: String,
        today: LocalDate = LocalDate.now(VIETNAM_ZONE),
    ): ReflexIntent.DirectAnswer? {
        if (userText.isBlank()) return null
        val norm = VietnameseNormalizer.analyze(userText)
        return tryClassify(norm.cleaned, norm.ascii, today, norm.original)
    }

    internal fun tryClassify(
        cleaned: String,
        ascii: String,
        today: LocalDate = LocalDate.now(VIETNAM_ZONE),
        original: String = cleaned,
    ): ReflexIntent.DirectAnswer? {
        if (ascii.isBlank()) return null
        tryRelativeDate(ascii, today)?.let { return it }
        tryUnitConversion(ascii)?.let { return it }
        tryMathOrMoney(ascii, original)?.let { return it }
        return null
    }

    // -------------------------------------------------------------------------
    // Solar Relative Date & Day-of-Week Math
    // -------------------------------------------------------------------------

    private val DATE_Q_PREFIX = Regex("""^(?:xem|cho biet|tinh|hoi)\s+""")
    private val DATE_Q_SUFFIX = Regex(
        """(?:\s+(?:la|se))?\s+(?:thu may|ngay may|ngay bao nhieu|thu may ngay may|mung may|ngay nao)(?:\s+roi|\s+vay|\s+nhi)?$""",
    )
    private val DAYS_OFFSET_FWD = Regex("""^([a-z0-9]+(?:\s+[a-z0-9]+)?)\s+ngay\s+(?:nua|toi|sau)$""")
    private val DAYS_AFTER_FWD = Regex("""^sau\s+([a-z0-9]+(?:\s+[a-z0-9]+)?)\s+ngay(?:\s+nua)?$""")
    private val DAYS_OFFSET_BACK = Regex("""^([a-z0-9]+(?:\s+[a-z0-9]+)?)\s+ngay\s+truoc$""")
    private val DAYS_AGO_BACK = Regex("""^cach day\s+([a-z0-9]+(?:\s+[a-z0-9]+)?)\s+ngay$""")
    private val WEEKS_OFFSET_FWD = Regex("""^([a-z0-9]+(?:\s+[a-z0-9]+)?)\s+tuan\s+(?:nua|toi|sau)$""")
    private val WEEKS_OFFSET_BACK = Regex("""^([a-z0-9]+(?:\s+[a-z0-9]+)?)\s+tuan\s+truoc$""")
    private val WEEKDAY_WEEK_1 = Regex(
        """^(thu hai|thu 2|thu ba|thu 3|thu tu|thu 4|thu nam|thu 5|thu sau|thu 6|thu bay|thu 7|chu nhat|cn)\s+(tuan sau|tuan toi|tuan truoc|tuan nay)$""",
    )
    private val WEEKDAY_WEEK_2 = Regex(
        """^(tuan sau|tuan toi|tuan truoc|tuan nay)\s+(thu hai|thu 2|thu ba|thu 3|thu tu|thu 4|thu nam|thu 5|thu sau|thu 6|thu bay|thu 7|chu nhat|cn)$""",
    )

    private fun tryRelativeDate(ascii: String, today: LocalDate): ReflexIntent.DirectAnswer? {
        if (ascii.contains("am lich") || ascii.contains("lich am")) return null
        if (ascii.contains("hom nay") || ascii.startsWith("nay ")) return null
        val trimmed = DATE_Q_PREFIX.replaceFirst(ascii, "").trim()
        val hasQuestionSuffix = DATE_Q_SUFFIX.containsMatchIn(trimmed)
        if (!hasQuestionSuffix) return null
        val subject = DATE_Q_SUFFIX.replaceFirst(trimmed, "").trim()
        if (subject.isEmpty()) return null

        val named: Pair<Long, String>? = when (subject) {
            "ngay mai", "mai" -> 1L to "Ngày mai"
            "ngay kia" -> 2L to "Ngày kia"
            "ngay mot", "mot" -> 2L to "Ngày mốt"
            "hom qua" -> -1L to "Hôm qua"
            "hom kia" -> -2L to "Hôm kia"
            else -> null
        }
        if (named != null) {
            return formatRelativeDateAnswer(named.second, today.plusDays(named.first))
        }

        DAYS_OFFSET_FWD.matchEntire(subject)?.let { m ->
            parsePositiveInt(m.groupValues[1], 36500)?.let { n ->
                return formatRelativeDateAnswer("$n ngày nữa", today.plusDays(n.toLong()))
            }
        }
        DAYS_AFTER_FWD.matchEntire(subject)?.let { m ->
            parsePositiveInt(m.groupValues[1], 36500)?.let { n ->
                return formatRelativeDateAnswer("$n ngày nữa", today.plusDays(n.toLong()))
            }
        }
        DAYS_OFFSET_BACK.matchEntire(subject)?.let { m ->
            parsePositiveInt(m.groupValues[1], 36500)?.let { n ->
                return formatRelativeDateAnswer("$n ngày trước", today.minusDays(n.toLong()))
            }
        }
        DAYS_AGO_BACK.matchEntire(subject)?.let { m ->
            parsePositiveInt(m.groupValues[1], 36500)?.let { n ->
                return formatRelativeDateAnswer("Cách đây $n ngày", today.minusDays(n.toLong()))
            }
        }
        WEEKS_OFFSET_FWD.matchEntire(subject)?.let { m ->
            parsePositiveInt(m.groupValues[1], 5200)?.let { n ->
                return formatRelativeDateAnswer("$n tuần nữa", today.plusWeeks(n.toLong()))
            }
        }
        WEEKS_OFFSET_BACK.matchEntire(subject)?.let { m ->
            parsePositiveInt(m.groupValues[1], 5200)?.let { n ->
                return formatRelativeDateAnswer("$n tuần trước", today.minusWeeks(n.toLong()))
            }
        }

        val (dowToken, weekToken) = WEEKDAY_WEEK_1.matchEntire(subject)?.let {
            it.groupValues[1] to it.groupValues[2]
        } ?: WEEKDAY_WEEK_2.matchEntire(subject)?.let {
            it.groupValues[2] to it.groupValues[1]
        } ?: return null

        val dow = parseDayOfWeek(dowToken) ?: return null
        val weekOffset = when (weekToken) {
            "tuan sau", "tuan toi" -> 1L
            "tuan truoc" -> -1L
            "tuan nay" -> 0L
            else -> return null
        }
        val monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val target = monday.plusWeeks(weekOffset).plusDays((dow.value - 1).toLong())
        val weekLabel = when (weekToken) {
            "tuan sau" -> "tuần sau"
            "tuan toi" -> "tuần tới"
            "tuan truoc" -> "tuần trước"
            else -> "tuần này"
        }
        val answer = "${vietnameseDayOfWeek(dow)} $weekLabel là ngày ${target.dayOfMonth} tháng ${target.monthValue} năm ${target.year}."
        return ReflexIntent.DirectAnswer(answer, category = "relative_date")
    }

    private fun formatRelativeDateAnswer(label: String, target: LocalDate): ReflexIntent.DirectAnswer {
        val dow = vietnameseDayOfWeek(target.dayOfWeek)
        val answer = "$label là $dow, ngày ${target.dayOfMonth} tháng ${target.monthValue} năm ${target.year}."
        return ReflexIntent.DirectAnswer(answer, category = "relative_date")
    }

    private fun vietnameseDayOfWeek(dow: DayOfWeek): String = when (dow) {
        DayOfWeek.MONDAY -> "Thứ Hai"
        DayOfWeek.TUESDAY -> "Thứ Ba"
        DayOfWeek.WEDNESDAY -> "Thứ Tư"
        DayOfWeek.THURSDAY -> "Thứ Năm"
        DayOfWeek.FRIDAY -> "Thứ Sáu"
        DayOfWeek.SATURDAY -> "Thứ Bảy"
        DayOfWeek.SUNDAY -> "Chủ Nhật"
    }

    private fun parseDayOfWeek(token: String): DayOfWeek? = when (token) {
        "thu hai", "thu 2" -> DayOfWeek.MONDAY
        "thu ba", "thu 3" -> DayOfWeek.TUESDAY
        "thu tu", "thu 4" -> DayOfWeek.WEDNESDAY
        "thu nam", "thu 5" -> DayOfWeek.THURSDAY
        "thu sau", "thu 6" -> DayOfWeek.FRIDAY
        "thu bay", "thu 7" -> DayOfWeek.SATURDAY
        "chu nhat", "cn" -> DayOfWeek.SUNDAY
        else -> null
    }

    // -------------------------------------------------------------------------
    // Traditional Vietnamese Gold, Weight, Temperature & Metric Conversions
    // -------------------------------------------------------------------------

    private enum class UnitCategory { MASS, LENGTH, VOLUME }

    private data class UnitSpec(
        val id: String,
        val category: UnitCategory,
        val factorToBase: Double,
        val labelVi: String,
        val isGoldUnit: Boolean = false,
        val needsMassContext: Boolean = false,
    )

    private val TEMP_QUERY = Regex(
        """^(?:doi|chuyen|tinh)?\s*(-?\d+(?:[.,]\d+)?)\s*(?:do\s+)?([cf])\s+(?:(?:la|bang)\s+(?:bao\s+nhieu|may)|(?:doi\s+|chuyen\s+)?(?:ra|sang|thanh)(?:\s+bao\s+nhieu|\s+may)?)\s+(?:do\s+)?([cf])$""",
    )

    private val UNIT_CONVERSION_PREFIXED = Regex(
        """^(?:doi|chuyen)\s+(.+?)\s+(?:ra|sang|thanh|la|bang)\s+(?:bao\s+nhieu\s+|may\s+)?(.+)$""",
    )
    private val UNIT_CONVERSION_DIRECT = Regex(
        """^(?:tinh\s+)?(.+?)\s+(?:(?:la|bang)\s+(?:bao\s+nhieu|may)|(?:doi\s+|chuyen\s+)?(?:ra|sang|thanh))\s+(?:bao\s+nhieu\s+|may\s+)?(.+)$""",
    )

    private val LEADING_NUMBER_AND_REST = Regex("""^(-?\d+(?:[.,]\d+)?)\s*(.+)$""")
    private val RUOI_WORD = Regex("""\bruoi\b""")

    private fun tryUnitConversion(ascii: String): ReflexIntent.DirectAnswer? {
        val normalized = ascii.replace("°", " do ").replace(Regex("""\s+"""), " ").trim()

        // 1. Temperature (°F <-> °C)
        TEMP_QUERY.matchEntire(normalized)?.let { m ->
            val rawVal = parseNumberLiteral(m.groupValues[1]) ?: return null
            val src = m.groupValues[2]
            val dst = m.groupValues[3]
            if (src == dst) return null
            val converted = if (src == "f" && dst == "c") {
                (rawVal - 32.0) * 5.0 / 9.0
            } else {
                rawVal * 9.0 / 5.0 + 32.0
            }
            val unitLabel = if (dst == "c") "độ C" else "độ F"
            return ReflexIntent.DirectAnswer(
                answerVi = "${formatVietnameseNumber(converted, maxDecimals = 1)} $unitLabel",
                category = "unit_conversion",
            )
        }

        // 2. Mass / Gold / Length / Volume conversions
        val m = UNIT_CONVERSION_PREFIXED.matchEntire(normalized)
            ?: UNIT_CONVERSION_DIRECT.matchEntire(normalized)
            ?: return null

        val lhs = m.groupValues[1].trim()
        val dstRaw = m.groupValues[2].trim()
        if (lhs.isEmpty() || dstRaw.isEmpty()) return null

        val (amount, srcRaw) = extractAmountAndUnit(lhs) ?: return null
        val goldContext = srcRaw.contains("vang") || dstRaw.contains("vang") ||
            isGoldKeyword(srcRaw) && isGoldOrMassKeyword(dstRaw) ||
            isGoldKeyword(dstRaw) && isGoldOrMassKeyword(srcRaw)

        val srcSpec = resolveUnit(srcRaw, goldContext, otherRaw = dstRaw) ?: return null
        val dstSpec = resolveUnit(dstRaw, goldContext, otherRaw = srcRaw) ?: return null
        if (srcSpec.category != dstSpec.category || srcSpec.id == dstSpec.id) return null

        val result = amount * srcSpec.factorToBase / dstSpec.factorToBase
        val maxDecimals = if (abs(result) < 1.0) 4 else 2
        val formatted = formatVietnameseNumber(result, maxDecimals = maxDecimals)
        val label = if (dstSpec.isGoldUnit && dstRaw.contains("vang")) "${dstSpec.labelVi} vàng" else dstSpec.labelVi
        return ReflexIntent.DirectAnswer(
            answerVi = "$formatted $label",
            category = "unit_conversion",
        )
    }

    private fun extractAmountAndUnit(lhs: String): Pair<Double, String>? {
        if (lhs.startsWith("nua ")) {
            val unit = lhs.removePrefix("nua ").trim()
            return if (unit.isNotEmpty()) 0.5 to unit else null
        }
        val m = LEADING_NUMBER_AND_REST.matchEntire(lhs) ?: return null
        var num = parseNumberLiteral(m.groupValues[1]) ?: return null
        var rest = m.groupValues[2].trim()
        if (RUOI_WORD.containsMatchIn(rest)) {
            num += 0.5
            rest = RUOI_WORD.replace(rest, " ").replace(Regex("""\s+"""), " ").trim()
        }
        return if (rest.isNotEmpty()) num to rest else null
    }

    private fun isGoldKeyword(u: String): Boolean {
        val t = u.replace("vang", "").trim()
        return t == "cay" || t == "luong" || t == "chi" || t == "phan"
    }

    private fun isGoldOrMassKeyword(u: String): Boolean {
        val t = u.replace("vang", "").trim()
        return t in setOf("cay", "luong", "chi", "phan", "gam", "gram", "g", "kg", "ky", "can", "lang")
    }

    private fun resolveUnit(raw: String, goldContext: Boolean, otherRaw: String): UnitSpec? {
        val clean = raw.trim()
        // Check gold units first when gold context or explicit "vang"
        val strippedGold = clean.replace(Regex("""\bvang\b"""), "").replace(Regex("""\s+"""), " ").trim()
        when (clean) {
            "cay vang", "luong vang" -> return UnitSpec("gold_luong", UnitCategory.MASS, 37.5, "cây", isGoldUnit = true)
            "chi vang" -> return UnitSpec("gold_chi", UnitCategory.MASS, 3.75, "chỉ", isGoldUnit = true)
            "phan vang" -> return UnitSpec("gold_phan", UnitCategory.MASS, 0.375, "phân", isGoldUnit = true)
            "cay so" -> return UnitSpec("km", UnitCategory.LENGTH, 100_000.0, "km")
        }
        if (goldContext) {
            when (strippedGold) {
                "cay" -> return UnitSpec("gold_luong", UnitCategory.MASS, 37.5, "cây", isGoldUnit = true)
                "luong" -> return UnitSpec("gold_luong", UnitCategory.MASS, 37.5, "lượng", isGoldUnit = true)
                "chi" -> return UnitSpec("gold_chi", UnitCategory.MASS, 3.75, "chỉ", isGoldUnit = true)
                "phan" -> return UnitSpec("gold_phan", UnitCategory.MASS, 0.375, "phân", isGoldUnit = true)
            }
        }
        val otherIsMass = isMassToken(otherRaw)
        val otherIsLength = isLengthToken(otherRaw)

        return when (strippedGold) {
            "kg", "ky", "can", "kilogam", "ki lo gam" -> UnitSpec("kg", UnitCategory.MASS, 1_000.0, "ký")
            "lang" -> UnitSpec("lang", UnitCategory.MASS, 100.0, "lạng")
            "gam", "gram", "g" -> UnitSpec("gam", UnitCategory.MASS, 1.0, "gam")
            "mg", "miligam", "mi li gam" -> UnitSpec("mg", UnitCategory.MASS, 0.001, "mg")
            "tan" -> if (otherIsMass) UnitSpec("tan", UnitCategory.MASS, 1_000_000.0, "tấn", needsMassContext = true) else null
            "ta" -> if (otherIsMass) UnitSpec("ta", UnitCategory.MASS, 100_000.0, "tạ", needsMassContext = true) else null
            "yen" -> if (otherIsMass) UnitSpec("yen", UnitCategory.MASS, 10_000.0, "yến", needsMassContext = true) else null
            "pound", "lb", "lbs" -> UnitSpec("lb", UnitCategory.MASS, 453.59237, "pound")
            "ounce", "oz" -> UnitSpec("oz", UnitCategory.MASS, 28.349523125, "oz")

            "km", "kilomet", "ki lo met", "cay so" -> UnitSpec("km", UnitCategory.LENGTH, 100_000.0, "km")
            "m", "met" -> UnitSpec("m", UnitCategory.LENGTH, 100.0, "m")
            "dm", "deximet", "de xi met" -> UnitSpec("dm", UnitCategory.LENGTH, 10.0, "dm")
            "cm", "xangtimet", "xang ti met", "xen ti met" -> UnitSpec("cm", UnitCategory.LENGTH, 1.0, "cm")
            "phan" -> if (otherIsLength) UnitSpec("cm", UnitCategory.LENGTH, 1.0, "cm") else null
            "mm", "milimet", "mi li met" -> UnitSpec("mm", UnitCategory.LENGTH, 0.1, "mm")
            "li", "ly" -> if (otherIsLength) UnitSpec("mm", UnitCategory.LENGTH, 0.1, "mm") else null
            "inch", "in" -> UnitSpec("inch", UnitCategory.LENGTH, 2.54, "inch")
            "ft", "foot", "feet" -> UnitSpec("ft", UnitCategory.LENGTH, 30.48, "feet")
            "dam", "mile", "miles" -> UnitSpec("mile", UnitCategory.LENGTH, 160_934.4, "dặm")

            "lit", "l" -> UnitSpec("lit", UnitCategory.VOLUME, 1_000.0, "lít")
            "ml", "mililit", "mi li lit" -> UnitSpec("ml", UnitCategory.VOLUME, 1.0, "ml")
            else -> null
        }
    }

    private fun isMassToken(raw: String): Boolean {
        val t = raw.replace(Regex("""\bvang\b"""), "").trim()
        return t in setOf("kg", "ky", "can", "kilogam", "ki lo gam", "lang", "gam", "gram", "g", "mg", "tan", "ta", "yen", "lb", "lbs", "pound", "oz", "ounce", "cay", "luong", "chi", "phan")
    }

    private fun isLengthToken(raw: String): Boolean =
        raw.trim() in setOf("km", "kilomet", "ki lo met", "cay so", "m", "met", "dm", "cm", "mm", "inch", "in", "ft", "foot", "feet", "dam", "mile", "miles")

    // -------------------------------------------------------------------------
    // Vietnamese Spoken Money & Quick Arithmetic
    // -------------------------------------------------------------------------

    private val PERCENT_OF_QUERY = Regex(
        """^(?:tinh\s+)?(\d+(?:[.,]\d+)?)\s*(?:%|phan tram)\s+cua\s+(.+?)(?:\s+(?:la|bang|ra|con)\s+(?:bao nhieu|may))?$""",
    )
    private val MATH_LEAD_VERB = Regex(
        """^(?:tinh\s+toan|tinh)(?:\s+(?:giup|ho|dum|cho)(?:\s+(?:bac|co|chu|ong|ba|me|bo|ma|anh|chi|em|con|chau|minh|toi))?)?\s+""",
    )
    private val MATH_TRAIL_Q = Regex(
        """(?:\s+(?:la|bang|ra|con))?\s+(?:bao nhieu|may)(?:\s+(?:tien|dong|nhe|vay))?$|\s*(?:=|bang)\s*\??$""",
    )
    private val DATE_LIKE = Regex("""^\d{1,2}/\d{1,2}(?:/\d{2,4})?$""")
    private val TIME_LIKE = Regex("""\b\d{1,2}\s*[:hg]\s*\d{0,2}\b""")
    private val PHONE_LIKE = Regex("""^\+?\d[\d\s.\-]{6,}\d$""")

    private sealed interface ExprToken {
        data class Num(val value: Double, val isMoney: Boolean) : ExprToken
        data class Op(val ch: Char) : ExprToken
        data object LParen : ExprToken
        data object RParen : ExprToken
    }

    private sealed interface EvalResult {
        data class Ok(val value: Double, val isMoney: Boolean) : EvalResult
        data object DivByZero : EvalResult
    }

    private fun tryMathOrMoney(ascii: String, original: String): ReflexIntent.DirectAnswer? {
        // 1. Percentage of value ("25% của 800 nghìn")
        PERCENT_OF_QUERY.matchEntire(ascii)?.let { m ->
            val pct = parseNumberLiteral(m.groupValues[1]) ?: return null
            val rhsTokens = tokenizeMath(m.groupValues[2].trim()) ?: return null
            val res = evalTokens(rhsTokens) as? EvalResult.Ok ?: return null
            val ans = res.value * (pct / 100.0)
            return formatMathAnswer(ans, res.isMoney)
        }

        // 2. General arithmetic / spoken money expression
        var expr = ascii
        val hadMathCue = MATH_LEAD_VERB.containsMatchIn(expr) ||
            MATH_TRAIL_Q.containsMatchIn(expr) ||
            expr.contains("cong") || expr.contains("tru") || expr.contains("nhan") || expr.contains("chia") ||
            expr.contains('+') || expr.contains(" - ") || expr.contains('*') || expr.contains('×') || expr.contains('÷')

        expr = MATH_LEAD_VERB.replaceFirst(expr, "").trim()
        expr = MATH_TRAIL_Q.replaceFirst(expr, "").trim()
        if (expr.isEmpty()) return null
        if (DATE_LIKE.matches(expr) || PHONE_LIKE.matches(expr)) return null
        if (!hadMathCue && TIME_LIKE.containsMatchIn(expr)) return null
        // Restore leading '(' if VietnameseNormalizer EDGE_PUNCT stripped it
        if (original.trimStart().startsWith("(") && expr.count { it == ')' } == expr.count { it == '(' } + 1) {
            expr = "($expr"
        }

        val tokens = tokenizeMath(expr) ?: return null
        val numCount = tokens.count { it is ExprToken.Num }
        val opCount = tokens.count { it is ExprToken.Op }
        if (numCount < 2 || opCount < 1) return null
        if (!hadMathCue && tokens.any { it is ExprToken.Op && it.ch == '/' }) {
            // Bare "a/b" without math cue could be a fraction/date in normal prose
            return null
        }

        val result = evalTokens(tokens) ?: return null
        return when (result) {
            EvalResult.DivByZero -> ReflexIntent.DirectAnswer(
                answerVi = "Không thể chia cho 0.",
                category = "math",
            )
            is EvalResult.Ok -> {
                val moneyTrail = ascii.endsWith("dong") || ascii.endsWith("tien") || ascii.endsWith("vnd")
                formatMathAnswer(result.value, result.isMoney || moneyTrail)
            }
        }
    }

    private fun formatMathAnswer(value: Double, isMoney: Boolean): ReflexIntent.DirectAnswer {
        if (!value.isFinite()) {
            return ReflexIntent.DirectAnswer("Không thể chia cho 0.", category = "math")
        }
        val answer = if (isMoney) {
            "${formatVietnameseNumber(value, maxDecimals = 2)} đồng"
        } else {
            formatVietnameseNumber(value, maxDecimals = 4)
        }
        return ReflexIntent.DirectAnswer(answerVi = answer, category = "math")
    }

    private val MULT_NUMBER_REGEX = Regex("""^\d+(?:[.,]\d+)*""")

    private fun tokenizeMath(expr: String): List<ExprToken>? {
        val tokens = mutableListOf<ExprToken>()
        var i = 0
        val n = expr.length

        fun skipSpaces() {
            while (i < n && expr[i].isWhitespace()) i++
        }

        while (i < n) {
            skipSpaces()
            if (i >= n) break
            val ch = expr[i]
            when (ch) {
                '(' -> { tokens += ExprToken.LParen; i++ }
                ')' -> { tokens += ExprToken.RParen; i++ }
                '+' -> { tokens += ExprToken.Op('+'); i++ }
                '-' -> {
                    // Unary minus if at start or after operator / '('
                    val prev = tokens.lastOrNull()
                    if ((prev == null || prev is ExprToken.Op || prev is ExprToken.LParen) && i + 1 < n && expr[i + 1].isDigit()) {
                        i++
                        val num = readNumberWithUnit(expr, i) ?: return null
                        tokens += ExprToken.Num(-num.first.value, num.first.isMoney)
                        i = num.second
                    } else {
                        tokens += ExprToken.Op('-')
                        i++
                    }
                }
                '*', '×' -> { tokens += ExprToken.Op('*'); i++ }
                '/', '÷', ':' -> { tokens += ExprToken.Op('/'); i++ }
                'x' -> {
                    // 'x' as multiply only when previous token is Num or ')'
                    val prev = tokens.lastOrNull()
                    if (prev is ExprToken.Num || prev is ExprToken.RParen) {
                        val nextIsBoundary = i + 1 == n || expr[i + 1].isWhitespace() || expr[i + 1].isDigit() || expr[i + 1] == '('
                        if (!nextIsBoundary) return null
                        tokens += ExprToken.Op('*')
                        i++
                    } else {
                        return null
                    }
                }
                else -> {
                    if (ch.isDigit()) {
                        val parsed = readNumberWithUnit(expr, i) ?: return null
                        tokens += parsed.first
                        i = parsed.second
                    } else if (ch.isLetter()) {
                        val wordStart = i
                        while (i < n && expr[i].isLetter()) i++
                        val word = expr.substring(wordStart, i)
                        when (word) {
                            "cong" -> tokens += ExprToken.Op('+')
                            "tru" -> tokens += ExprToken.Op('-')
                            "nhan" -> tokens += ExprToken.Op('*')
                            "chia" -> {
                                skipSpaces()
                                if (expr.startsWith("cho", i) && (i + 3 == n || !expr[i + 3].isLetterOrDigit())) {
                                    i += 3
                                }
                                tokens += ExprToken.Op('/')
                            }
                            "nua" -> {
                                skipSpaces()
                                val mult = readMultiplier(expr, i) ?: return null
                                tokens += ExprToken.Num(0.5 * mult.factor, mult.isMoney)
                                i = mult.nextPos
                            }
                            else -> {
                                // Try spoken Vietnamese cardinal number (e.g. "muoi lam nghin", "hai trieu")
                                i = wordStart
                                val spoken = readSpokenNumberWithUnit(expr, i) ?: return null
                                tokens += spoken.first
                                i = spoken.second
                            }
                        }
                    } else {
                        return null
                    }
                }
            }
        }
        return tokens
    }

    private fun readNumberWithUnit(expr: String, start: Int): Pair<ExprToken.Num, Int>? {
        val m = MULT_NUMBER_REGEX.find(expr.substring(start)) ?: return null
        val baseVal = parseNumberLiteral(m.value) ?: return null
        var pos = start + m.value.length
        val n = expr.length
        while (pos < n && expr[pos].isWhitespace()) pos++
        val mult = readMultiplier(expr, pos)
        return if (mult != null) {
            ExprToken.Num(baseVal * mult.factor, mult.isMoney) to mult.nextPos
        } else {
            ExprToken.Num(baseVal, false) to (start + m.value.length)
        }
    }

    private fun readSpokenNumberWithUnit(expr: String, start: Int): Pair<ExprToken.Num, Int>? {
        // Consume up to 4 lowercase ASCII words while valid Vietnamese number tokens
        val words = mutableListOf<String>()
        val ends = mutableListOf<Int>()
        var pos = start
        val n = expr.length
        while (words.size < 4 && pos < n) {
            while (pos < n && expr[pos].isWhitespace()) pos++
            if (pos >= n || !expr[pos].isLetter()) break
            val wStart = pos
            while (pos < n && expr[pos].isLetter()) pos++
            val w = expr.substring(wStart, pos)
            if (w in setOf("cong", "tru", "nhan", "chia", "x", "nghin", "ngan", "trieu", "ty", "ti", "cu", "dong", "vnd", "ruoi")) {
                break
            }
            words += w
            ends += pos
        }
        for (len in words.size downTo 1) {
            val parsed = VietnameseTimeParser.parseVietnameseTokens(words.subList(0, len))
            if (parsed != null) {
                var endPos = ends[len - 1]
                while (endPos < n && expr[endPos].isWhitespace()) endPos++
                val mult = readMultiplier(expr, endPos)
                return if (mult != null) {
                    ExprToken.Num(parsed.toDouble() * mult.factor, mult.isMoney) to mult.nextPos
                } else {
                    ExprToken.Num(parsed.toDouble(), false) to ends[len - 1]
                }
            }
        }
        return null
    }

    private data class MultMatch(val factor: Double, val isMoney: Boolean, val nextPos: Int)

    private fun readMultiplier(expr: String, start: Int): MultMatch? {
        val n = expr.length
        if (start >= n) return null

        fun matchWord(w: String, at: Int): Int? {
            if (!expr.startsWith(w, at)) return null
            val after = at + w.length
            if (after < n && expr[after].isLetterOrDigit()) return null
            return after
        }

        fun skipWs(at: Int): Int {
            var p = at
            while (p < n && expr[p].isWhitespace()) p++
            return p
        }

        var factor = 1.0
        var isMoney = false
        var pos = start

        val twoWord: Pair<String, Double>? = listOf(
            "tram nghin" to 100_000.0,
            "tram ngan" to 100_000.0,
            "chuc nghin" to 10_000.0,
            "chuc ngan" to 10_000.0,
        ).firstOrNull { (phrase, _) ->
            val parts = phrase.split(' ')
            val p1 = matchWord(parts[0], pos) ?: return@firstOrNull false
            val p2 = skipWs(p1)
            matchWord(parts[1], p2) != null
        }

        if (twoWord != null) {
            val parts = twoWord.first.split(' ')
            val p1 = matchWord(parts[0], pos)!!
            pos = matchWord(parts[1], skipWs(p1))!!
            factor = twoWord.second
            isMoney = true
        } else {
            val single = listOf(
                "ty" to (1_000_000_000.0 to true),
                "ti" to (1_000_000_000.0 to true),
                "trieu" to (1_000_000.0 to true),
                "cu" to (1_000_000.0 to true),
                "nghin" to (1_000.0 to true),
                "ngan" to (1_000.0 to true),
                "k" to (1_000.0 to true),
                "tram" to (100.0 to false),
            ).firstNotNullOfOrNull { (w, pair) ->
                matchWord(w, pos)?.let { end -> Triple(end, pair.first, pair.second) }
            }
            if (single != null) {
                pos = single.first
                factor = single.second
                isMoney = single.third
            }
        }

        if (factor > 1.0) {
            val afterWs = skipWs(pos)
            matchWord("ruoi", afterWs)?.let { afterRuoi ->
                factor *= 1.5
                pos = afterRuoi
            }
        }

        // Optional trailing currency ("dong", "vnd", "d")
        val afterWs = skipWs(pos)
        val currencyEnd = matchWord("dong", afterWs) ?: matchWord("vnd", afterWs) ?: matchWord("d", afterWs)
        if (currencyEnd != null) {
            pos = currencyEnd
            isMoney = true
        }

        return if (pos > start) MultMatch(factor, isMoney, pos) else null
    }

    private fun evalTokens(tokens: List<ExprToken>): EvalResult? {
        var idx = 0
        val anyMoney = tokens.any { it is ExprToken.Num && it.isMoney }
        var divByZero = false

        val evaluator = object {
            fun expr(): Double? {
                var left = term() ?: return null
                while (idx < tokens.size) {
                    val op = (tokens[idx] as? ExprToken.Op)?.ch ?: break
                    if (op != '+' && op != '-') break
                    idx++
                    val right = term() ?: return null
                    left = if (op == '+') left + right else left - right
                }
                return left
            }

            fun term(): Double? {
                var left = factor() ?: return null
                while (idx < tokens.size) {
                    val op = (tokens[idx] as? ExprToken.Op)?.ch ?: break
                    if (op != '*' && op != '/') break
                    idx++
                    val right = factor() ?: return null
                    if (op == '*') {
                        left *= right
                    } else {
                        if (abs(right) < 1e-12) {
                            divByZero = true
                            return null
                        }
                        left /= right
                    }
                }
                return left
            }

            fun factor(): Double? {
                if (idx >= tokens.size) return null
                return when (val t = tokens[idx]) {
                    is ExprToken.Num -> { idx++; t.value }
                    is ExprToken.LParen -> {
                        idx++
                        val v = expr() ?: return null
                        if (idx >= tokens.size || tokens[idx] !is ExprToken.RParen) return null
                        idx++
                        v
                    }
                    else -> null
                }
            }
        }

        val value = evaluator.expr()
        if (divByZero) return EvalResult.DivByZero
        if (value == null || idx != tokens.size) return null
        return EvalResult.Ok(value, anyMoney)
    }

    // -------------------------------------------------------------------------
    // Number Parsing & Vietnamese Formatting
    // -------------------------------------------------------------------------

    private val THOUSANDS_DOTS = Regex("""^\d{1,3}(?:\.\d{3})+$""")
    private val THOUSANDS_COMMAS = Regex("""^\d{1,3}(?:,\d{3}){2,}$""")

    internal fun parseNumberLiteral(raw: String): Double? {
        val s = raw.trim()
        if (s.isEmpty()) return null
        val normalized = when {
            s.contains('.') && s.contains(',') -> s.replace(".", "").replace(',', '.')
            THOUSANDS_DOTS.matches(s) -> s.replace(".", "")
            THOUSANDS_COMMAS.matches(s) -> s.replace(",", "")
            s.contains(',') -> s.replace(',', '.')
            else -> s
        }
        return normalized.toDoubleOrNull()
    }

    internal fun formatVietnameseNumber(value: Double, maxDecimals: Int = 2): String {
        if (!value.isFinite()) return "0"
        val bd = BigDecimal.valueOf(value)
            .setScale(maxDecimals, RoundingMode.HALF_UP)
            .stripTrailingZeros()
        val normalized = if (bd.compareTo(BigDecimal.ZERO) == 0) BigDecimal.ZERO else bd
        val plain = normalized.toPlainString()
        val negative = plain.startsWith("-")
        val unsigned = if (negative) plain.substring(1) else plain
        val dotIdx = unsigned.indexOf('.')
        val intPart = if (dotIdx >= 0) unsigned.substring(0, dotIdx) else unsigned
        val fracPart = if (dotIdx >= 0) unsigned.substring(dotIdx + 1) else ""

        val groupedInt = buildString {
            for (i in intPart.indices) {
                if (i > 0 && (intPart.length - i) % 3 == 0) append('.')
                append(intPart[i])
            }
        }
        return buildString {
            if (negative) append('-')
            append(groupedInt)
            if (fracPart.isNotEmpty()) {
                append(',')
                append(fracPart)
            }
        }
    }

    private fun parsePositiveInt(raw: String, max: Int): Int? {
        val tokens = raw.trim().split(' ').filter { it.isNotBlank() }
        val v = VietnameseTimeParser.parseVietnameseTokens(tokens) ?: return null
        return v.takeIf { it in 1..max }
    }

    // -------------------------------------------------------------------------
    // Ho Ngoc Duc Astronomical Helper Functions
    // -------------------------------------------------------------------------

    private fun jdFromDate(dd: Int, mm: Int, yy: Int): Int {
        val a = (14 - mm) / 12
        val y = yy + 4800 - a
        val m = mm + 12 * a - 3
        var jd = dd + (153 * m + 2) / 5 + 365 * y + y / 4 - y / 100 + y / 400 - 32045
        if (jd < 2299161) {
            jd = dd + (153 * m + 2) / 5 + 365 * y + y / 4 - 32083
        }
        return jd
    }

    private fun newMoon(k: Int): Double {
        val t = k / 1236.85
        val t2 = t * t
        val t3 = t2 * t
        val dr = PI / 180.0
        var jd1 = 2415020.75933 + 29.53058868 * k + 0.0001178 * t2 - 0.000000155 * t3
        jd1 += 0.00033 * sin((166.56 + 132.87 * t - 0.009173 * t2) * dr)
        val m = 359.2242 + 29.10535608 * k - 0.0000333 * t2 - 0.00000347 * t3
        val mpr = 306.0253 + 385.81691806 * k + 0.0107306 * t2 + 0.00001236 * t3
        val f = 21.2964 + 390.67050646 * k - 0.0016528 * t2 - 0.00000239 * t3
        var c1 = (0.1734 - 0.000393 * t) * sin(m * dr) + 0.0021 * sin(2 * m * dr)
        c1 = c1 - 0.4068 * sin(mpr * dr) + 0.0161 * sin(2 * mpr * dr)
        c1 -= 0.0004 * sin(3 * mpr * dr)
        c1 = c1 + 0.0104 * sin(2 * f * dr) - 0.0051 * sin((m + mpr) * dr)
        c1 = c1 - 0.0074 * sin((m - mpr) * dr) + 0.0004 * sin((2 * f + m) * dr)
        c1 = c1 - 0.0004 * sin((2 * f - m) * dr) - 0.0006 * sin((2 * f + mpr) * dr)
        c1 = c1 + 0.0010 * sin((2 * f - mpr) * dr) + 0.0005 * sin((2 * mpr + m) * dr)
        val deltaT = if (t < -11) {
            0.001 + 0.000839 * t + 0.0002261 * t2 - 0.00000845 * t3 - 0.000000081 * t * t3
        } else {
            -0.000278 + 0.000265 * t + 0.000262 * t2
        }
        return jd1 + c1 - deltaT
    }

    private fun getNewMoonDay(k: Int, timeZone: Double): Int =
        floor(newMoon(k) + 0.5 + timeZone / 24.0).toInt()

    private fun sunLongitude(jdn: Double): Double {
        val t = (jdn - 2451545.0) / 36525.0
        val t2 = t * t
        val dr = PI / 180.0
        val m = 357.52910 + 35999.05030 * t - 0.0001559 * t2 - 0.00000048 * t * t2
        val l0 = 280.46645 + 36000.76983 * t + 0.0003032 * t2
        var dl = (1.914600 - 0.004817 * t - 0.000014 * t2) * sin(dr * m)
        dl += (0.019993 - 0.000101 * t) * sin(dr * 2 * m) + 0.000290 * sin(dr * 3 * m)
        var l = (l0 + dl) * dr
        l -= PI * 2 * floor(l / (PI * 2))
        return l
    }

    private fun getSunLongitude(dayNumber: Int, timeZone: Double): Int =
        floor(sunLongitude(dayNumber - 0.5 - timeZone / 24.0) / PI * 6).toInt()

    private fun getLunarMonth11(yy: Int, timeZone: Double): Int {
        val off = jdFromDate(31, 12, yy) - 2415021
        val k = floor(off / 29.530588853).toInt()
        var nm = getNewMoonDay(k, timeZone)
        val sunLong = getSunLongitude(nm, timeZone)
        if (sunLong >= 9) {
            nm = getNewMoonDay(k - 1, timeZone)
        }
        return nm
    }

    private fun getLeapMonthOffset(a11: Int, timeZone: Double): Int {
        val k = floor((a11 - 2415021.076998695) / 29.530588853 + 0.5).toInt()
        var last: Int
        var i = 1
        var arc = getSunLongitude(getNewMoonDay(k + i, timeZone), timeZone)
        do {
            last = arc
            i++
            arc = getSunLongitude(getNewMoonDay(k + i, timeZone), timeZone)
        } while (arc != last && i < 14)
        return i - 1
    }
}
