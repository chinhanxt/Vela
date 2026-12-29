package com.wangzan101.mika.core.reflex

import java.math.BigDecimal
import java.math.RoundingMode

/**
 * Sums as people say them at the market or at home ("mua ba ký cam, mỗi ký bốn mươi lăm nghìn, đưa hai trăm nghìn thì
 * thối lại bao nhiêu"), worked out on the phone at once and, when asked for, shown being typed into the calculator.
 *
 * Careful by design: every number in the sentence must have found its place, otherwise nothing is answered here and the
 * sentence goes on to the model. A wrong sum about somebody's money is worse than a slower one.
 */
object EverydaySums {

    fun match(raw: String): ReflexIntent.Calculate? {
        var text = VietnameseNormalizer.analyze(raw).cleaned
        if (text.length > LONGEST) return null
        val show = MACHINE.containsMatchIn(text)
        text = OPEN.replace(text, " ").trim()
        text = LEAD.replaceFirst(text, "").trim()
        val words = text.replace(Regex("""(?<=\d)\s*%"""), " phần trăm").replace(Regex("""(?<!\d)[.,]|[.,](?!\d)|[?!:;=]"""), " ")
            .replace(Regex("""(?<=\d)\s*[x×*]\s*(?=\d)"""), " nhân ").replace(Regex("""\s[+]\s|(?<=\d)[+](?=\d)"""), " cộng ")
            .replace(Regex("""\s[-–]\s"""), " trừ ").replace(Regex("""\s[/÷]\s"""), " chia ")
            .split(Regex("""\s+""")).filter { it.isNotEmpty() }
        val parts = read(words)
        if (parts.count { it is Amount } == 0) return null
        val bare = plain(parts)
        // only numbers and signs: the older quick maths answers those it can read
        if (bare != null && !show && VietnameseLunarAndMath.classify(raw) != null) return null
        val sum = bare ?: story(parts, show) ?: return null
        return ReflexIntent.Calculate(sum.keys, sum.spoken, show)
    }

    /** The keys to press for what was only a question of numbers ("12 nhân 15"), while the calculator is open anyway. */
    fun keysFor(raw: String): ReflexIntent.Calculate? = match("máy tính tính $raw")?.copy(show = false)

    /**
     * The sum is still being told ("mở máy tính tính giùm tui", "mua ba ký cam, mỗi ký 45 nghìn"): numbers but no question
     * yet, or the wish for a sum and no numbers. People stop for breath there; Vela must go on listening.
     */
    fun unfinished(raw: String): Boolean {
        val text = VietnameseNormalizer.analyze(raw).cleaned
        if (text.length > LONGEST) return false
        // spoken quickly, "máy tính tính giùm tui" is written down with one "tính": the favour asked for is the sum
        if (opensOnly(raw)) return WISH.containsMatchIn(OPEN.replace(text, " ")) || FAVOUR.containsMatchIn(raw.lowercase())
        val told = LEAD.replaceFirst(OPEN.replace(text, " ").trim(), "")
        val parts = read(told.replace(Regex("[,;.](?!\\d)"), " ").split(Regex("""\s+""")).filter { it.isNotEmpty() })
        if (parts.none { it is Amount }) return false
        val said = parts.joinToString(" ") { if (it is Word) it.text else "#" }
        return TELLS.containsMatchIn(told) && !ASKS.containsMatchIn(said) && !NOT_HERE.containsMatchIn(said) && match(raw) == null
    }

    private val FAVOUR = Regex("""(?<!\p{L})(?:giúp|giùm|dùm|hộ|giup|gium|dum)(?!\p{L})""")
    private val WISH = Regex("""(?<!\p{L})(?:tính|cộng)(?!\p{L})""")
    private val TELLS = Regex("""^(?:(?:tui|tôi|bác|bà|ông|mình|hôm nay|sáng nay|hồi sáng)\s+)*(?:mua|đi chợ|tiền|lương|mỗi|có|cái|bán|ăn|rau|thịt|cá|gạo)(?!\p{L})""")

    /** "Mở máy tính tính giùm tui" with nothing to work out yet: the calculator is opened and Vela waits for the sum. */
    fun opensOnly(raw: String): Boolean {
        val text = VietnameseNormalizer.analyze(raw).cleaned
        if (!OPEN.containsMatchIn(text)) return false
        return LEAD.replaceFirst(OPEN.replace(text, " ").trim() + " ", "").trim().let { it.isEmpty() || it == "tính" || it == "tính toán" }
    }

    private class Sum(val keys: String, val spoken: String)

    // ------------------------------------------------------------------------------------------------ the numbers
    private sealed interface Part
    private class Word(val text: String) : Part
    private class Amount(var value: BigDecimal, var money: Boolean, var unit: String?) : Part {
        var percent = false
        /** This is the price (or the number) for one of these. */
        var per: String? = null
        var used = false
    }

    private val DIGIT = mapOf(
        "một" to 1, "hai" to 2, "ba" to 3, "bốn" to 4, "năm" to 5, "sáu" to 6, "bảy" to 7, "bẩy" to 7, "tám" to 8, "chín" to 9,
    )
    private val LAST = DIGIT + mapOf("mốt" to 1, "tư" to 4, "lăm" to 5, "nhăm" to 5)
    private val SCALE = mapOf(
        "nghìn" to 1_000L, "ngàn" to 1_000L, "k" to 1_000L, "ca" to 1_000L, "ka" to 1_000L, "triệu" to 1_000_000L, "củ" to 1_000_000L, "tỷ" to 1_000_000_000L, "tỉ" to 1_000_000_000L,
    )
    private val UNITS = setOf(
        "ký", "kí", "kg", "cân", "kilo", "kilô", "lạng", "gam", "hộp", "vỉ", "bó", "trái", "quả", "cái", "con", "gói", "chai", "lon", "thùng", "bao",
        "ổ", "tô", "ly", "bịch", "túi", "cây", "món", "người", "cuốn", "lít", "mét", "miếng", "xấp", "cặp", "đôi", "ngày", "tuần", "tháng", "lần",
        "phần", "đĩa", "dĩa", "viên", "tấm", "nải", "bát", "chén", "đứa", "cháu", "nhà", "suất", "vé", "bình", "lọ", "hũ", "tờ", "bữa", "chiếc", "bông", "kí lô", "ki lô",
    )

    private fun word(w: List<String>, i: Int) = w.getOrNull(i).orEmpty()

    /** A number below a thousand, or one written in digits: its value and where it ends. */
    private fun small(w: List<String>, i: Int): Pair<BigDecimal, Int>? {
        val first = word(w, i)
        if (Regex("""\d{1,3}(?:[.,]\d{3})+""").matches(first)) return BigDecimal(first.replace(Regex("[.,]"), "")) to i + 1
        if (Regex("""\d+(?:[.,]\d{1,2})?""").matches(first)) return BigDecimal(first.replace(',', '.')) to i + 1
        var at = i
        var total = 0
        val hundreds = DIGIT[first]?.takeIf { word(w, i + 1) == "trăm" }
        if (hundreds != null || first == "trăm" && word(w, i - 1) != "phần") {
            total = (hundreds ?: 1) * 100
            at = i + if (hundreds != null) 2 else 1
            when {
                word(w, at) == "rưỡi" -> return BigDecimal(total + 50) to at + 1
                word(w, at) in setOf("linh", "lẻ") && DIGIT[word(w, at + 1)] != null -> return BigDecimal(total + DIGIT.getValue(word(w, at + 1))) to at + 2
            }
        }
        val d = DIGIT[word(w, at)]
        val second = word(w, at + 1)
        when {
            word(w, at) == "mười" -> LAST[second]?.takeIf { word(w, at + 2) != "trăm" }.let { return BigDecimal(total + 10 + (it ?: 0)) to at + if (it != null) 2 else 1 }
            d != null && second in setOf("mươi", "chục") -> LAST[word(w, at + 2)]?.takeIf { second == "mươi" && word(w, at + 3) !in setOf("trăm", "mươi") }
                .let { return BigDecimal(total + d * 10 + (it ?: 0)) to at + if (it != null) 3 else 2 }
            // "bốn lăm", "hai mốt"; two bare digits ("hai ba") only in front of "nghìn"
            d != null && d > 1 && (second in setOf("lăm", "mốt", "tư", "nhăm") || second in DIGIT && word(w, at + 2) in SCALE) ->
                return BigDecimal(total + d * 10 + LAST.getValue(second)) to at + 2
            // "hai trăm hai": 220
            d != null && total > 0 && word(w, at + 1) !in UNITS -> return BigDecimal(total + d * 10) to at + 1
            total > 0 -> return BigDecimal(total) to at
            d != null -> return BigDecimal(d) to at + 1
            word(w, at) == "chục" -> return BigDecimal.TEN to at + 1
        }
        return null
    }

    private fun amount(w: List<String>, i: Int): Pair<Amount, Int>? {
        Regex("""(\d+(?:[.,]\d+)*)(k|đ|tr)""").matchEntire(word(w, i))?.let { m ->
            val n = small(listOf(m.groupValues[1]), 0)?.first ?: return null
            val by = when (m.groupValues[2]) { "k" -> 1_000L; "tr" -> 1_000_000L; else -> 1L }
            return Amount(n * BigDecimal(by), true, null) to i + 1
        }
        if (word(w, i) == "nửa" && word(w, i + 1) in UNITS) return Amount(BigDecimal("0.5"), false, word(w, i + 1)) to i + 2
        var (n, at) = small(w, i) ?: return null
        var total = BigDecimal.ZERO
        var scale = SCALE[word(w, at)]
        if (scale == null) {
            total = n
        } else {
            var last = Long.MAX_VALUE
            while (scale != null && scale < last) {
                total += n * BigDecimal(scale)
                last = scale
                at++
                if (word(w, at) == "rưỡi") { total += BigDecimal(scale / 2); at++; break }
                val next = small(w, at) ?: break
                val nextScale = SCALE[word(w, next.second)]
                if (nextScale == null) {
                    // "ba triệu hai": three million two hundred thousand
                    val v = next.first
                    if (scale >= 1_000_000L && next.second == at + 1 && v < BigDecimal.TEN && word(w, next.second) !in UNITS) {
                        total += v * BigDecimal(scale / 10); at = next.second
                    }
                    break
                }
                if (nextScale >= last) break
                n = next.first; at = next.second; scale = nextScale
            }
        }
        val a = Amount(total, scale != null || total >= BigDecimal(1000) && word(w, at) !in UNITS, null)
        when {
            word(w, at) in setOf("đồng", "đ", "vnđ") -> { a.money = true; at++ }
            word(w, at) == "phần" && word(w, at + 1) == "trăm" -> { a.percent = true; a.money = false; at += 2 }
            word(w, at) in setOf("ki", "kí") && word(w, at + 1) in setOf("lô", "lo") -> { a.unit = "ký"; at += 2 }
            !a.money && word(w, at) in UNITS -> { a.unit = same(word(w, at)); at++ }
        }
        if (a.unit != null && word(w, at) == "rưỡi") { a.value += BigDecimal("0.5"); at++ }
        return a to at
    }

    private fun same(unit: String) = when (unit) { "kí", "kg", "cân", "kilo", "kilô" -> "ký"; "quả" -> "trái"; else -> unit }

    private fun read(w: List<String>): List<Part> {
        val out = ArrayList<Part>()
        var i = 0
        while (i < w.size) {
            val year = w[i] == "năm" && word(w, i + 1) in setOf("nay", "sau", "ngoái", "trước", "tới")
            val a = if (year) null else amount(w, i)
            if (a == null) { out += Word(w[i]); i++ } else { out += a.first; i = a.second }
        }
        return out
    }

    // ------------------------------------------------------------------------------------------------ only numbers
    private val OPERATOR = mapOf("cộng" to '+', "trừ" to '-', "nhân" to '×', "chia" to '÷')
    private val AFTER_OPERATOR = setOf("với", "cho", "đi")
    private val TAIL = setOf("bằng", "là", "ra", "còn", "được", "bao", "nhiêu", "mấy", "tiền", "đồng", "vậy", "hả", "thì", "hết")

    private fun plain(parts: List<Part>): Sum? {
        val numbers = ArrayList<Amount>()
        val ops = ArrayList<Char>()
        var i = 0
        while (i < parts.size) {
            when (val p = parts[i]) {
                is Amount -> { if (numbers.size != ops.size || p.percent) return null; numbers += p }
                is Word -> {
                    val op = OPERATOR[p.text]
                    when {
                        op != null -> { if (ops.size != numbers.size - 1) return null; ops += op; if ((parts.getOrNull(i + 1) as? Word)?.text in AFTER_OPERATOR) i++ }
                        numbers.size > ops.size && p.text in TAIL -> { if (parts.drop(i).any { it !is Word || it.text !in TAIL }) return null; i = parts.size }
                        else -> return null
                    }
                }
            }
            i++
        }
        if (ops.isEmpty() || numbers.size != ops.size + 1) return null
        // × and ÷ first
        val terms = ArrayList<BigDecimal>().apply { add(numbers[0].value) }
        val signs = ArrayList<Char>()
        for ((k, op) in ops.withIndex()) {
            val n = numbers[k + 1].value
            when (op) {
                '×' -> terms[terms.lastIndex] = terms.last() * n
                '÷' -> { if (n.signum() == 0) return Sum("", "Không chia cho 0 được."); terms[terms.lastIndex] = terms.last().divide(n, 6, RoundingMode.HALF_UP) }
                else -> { signs += op; terms += n }
            }
        }
        val value = terms.drop(1).foldIndexed(terms[0]) { k, acc, t -> if (signs[k] == '+') acc + t else acc - t }
        val keys = buildString { append(key(numbers[0].value)); ops.forEachIndexed { k, op -> append(op).append(key(numbers[k + 1].value)) } }
        return Sum(keys, "Bằng ${if (numbers.any { it.money }) money(value) else number(value)}.")
    }

    // ------------------------------------------------------------------------------------------------ a little story
    private val NOT_HERE = Regex("""(?<!\p{L})(?:lãi|vay|góp|tiết kiệm|gửi|chuyển|tìm|shopee|lazada|nhắc|nhắn|gọi|km|cây số|giờ|phút|tuổi|năm|usd|đô|euro)(?!\p{L})""")
    private val ASKS = Regex("""(?<!\p{L})(?:bao nhiêu|mấy|tổng|tất cả|cộng lại)(?!\p{L})""")
    private val LEFT = Regex("""(?<!\p{L})(?:thối|thừa|dư|còn|trả lại|thối lại|thói|thúi)(?!\p{L})(?:\s+\p{L}+){0,5}?\s+(?:bao nhiêu|mấy)(?!\p{L})""")
    private val BACK = Regex("""(?<!\p{L})(?:thối|thừa|dư|trả lại|thói|thúi)(?!\p{L})""")
    private val PAID = setOf("đưa", "có", "cầm", "mang", "lương", "hưu", "lĩnh", "lãnh", "rút", "được")
    private val JOIN = setOf("giá", "là", "hết", "tiền", "bán", "có", "uống", "ăn", "tốn")

    private fun story(parts: List<Part>, show: Boolean): Sum? {
        val said = parts.joinToString(" ") { if (it is Word) it.text else "#" }
        if (NOT_HERE.containsMatchIn(said) || !show && !ASKS.containsMatchIn(said)) return null
        fun text(i: Int) = (parts.getOrNull(i) as? Word)?.text
        val amounts = parts.filterIsInstance<Amount>()

        // "mỗi ký 45 nghìn", "một ký 45 nghìn", "45 nghìn một ký"
        val markers = HashSet<Amount>()
        for ((i, p) in parts.withIndex()) {
            val one = p as? Amount
            val unit = if (text(i) in setOf("mỗi", "từng")) text(i + 1)?.takeIf { it in UNITS }?.let(::same)
            else one?.takeIf { it.value.compareTo(BigDecimal.ONE) == 0 && !it.money && !it.percent }?.unit
            if (unit == null) continue
            val behind = parts.getOrNull(i - 1) as? Amount
            if (behind != null && behind.per == null && behind.unit == null && !behind.percent) {
                behind.per = unit
            } else {
                val from = if (one != null) i + 1 else i + 2
                val next = (from..from + 4).firstOrNull { parts.getOrNull(it) is Amount } ?: continue
                val a = parts[next] as Amount
                // "một ký cam 45 nghìn": at most the name of the thing and "giá" in between
                // "một ký gà, một ký 15 nghìn": the first is what was bought, the second names the price
                if (a.per != null || a.percent || a.unit == unit || (from until next).any { text(it) in PAID && text(it) !in JOIN }) continue
                a.per = unit
            }
            if (one != null) markers += one
        }

        // "đưa hai trăm" among prices in thousands
        val anyMoney = amounts.any { it.money }
        val split = parts.indices.firstOrNull { text(it) == "chia" }?.let { c -> (c + 1..c + 3).firstNotNullOfOrNull { parts.getOrNull(it) as? Amount } }
            ?.takeIf { !it.money && !it.percent && it.value.signum() > 0 }
        for (a in amounts) if (anyMoney && !a.money && a.unit == null && !a.percent && a !== split && a.value < BigDecimal(1000)) { a.value *= BigDecimal(1000); a.money = true }
        for (a in amounts) if (a.money && a.value < BigDecimal(1000) && a.value.signum() > 0) a.value *= BigDecimal(1000)

        class Term(val keys: String, val value: BigDecimal)
        val terms = ArrayList<Term>()
        var unitOfAnswer: String? = null
        split?.used = true
        val left = LEFT.containsMatchIn(said)
        val paid = if (!left) null else parts.withIndex().filter { (_, p) -> p is Amount && p.money && p.per == null }.let { m ->
            m.firstOrNull { (i, _) ->
                // the paying word stands before it, with no other number in between
                generateSequence(i - 1) { it - 1 }.takeWhile { it >= 0 && parts[it] is Word }.take(6).any { text(it) in PAID }
            } ?: m.firstOrNull()?.takeIf { amounts.none { a -> a.per != null } }
                // "…một ký 15 nghìn, 200 nghìn thối lại bao nhiêu": the only other money is what was handed over
                ?: m.singleOrNull()?.takeIf { BACK.containsMatchIn(said) }
        }?.value as? Amount
        if (left && paid == null && amounts.none { it.percent }) return null
        paid?.used = true

        for (a in amounts.filter { it.per != null }) {
            val count = amounts.firstOrNull { !it.used && it !in markers && it.per == null && it.unit == a.per && it !== a }
            val times = count ?: amounts.firstOrNull { it in markers && !it.used && it.unit == a.per }
            // "mỗi ký 45 nghìn" with no word of how many: the beginning was not heard, and guessing one would be wrong
            if (count == null && (times == null || split == null && !left && amounts.count { it.per != null } < 2 && !anyCost(amounts, a, markers))) return null
            count?.used = true
            times?.used = true
            a.used = true
            if (!a.money) { if (a.unit == null || unitOfAnswer != null) return null; unitOfAnswer = a.unit }
            terms += if (count == null || count.value.compareTo(BigDecimal.ONE) == 0) Term(key(a.value), a.value) else Term("${key(count.value)}×${key(a.value)}", count.value * a.value)
        }
        // "một ký" that named a price and nothing bought: the price itself
        amounts.filter { it in markers }.forEach { it.used = true }
        for (a in amounts.filter { it.money && !it.used }) { a.used = true; terms += Term(key(a.value), a.value) }

        val off = amounts.singleOrNull { it.percent }
        if (off != null) {
            val down = Regex("""giảm|bớt|khuyến mãi""").containsMatchIn(said)
            if (!down || terms.size != 1 || paid != null && terms.isNotEmpty() && paid !== null || split != null) {
                // "áo 300 nghìn giảm 20 phần trăm còn bao nhiêu": the only price may have been taken for what is paid
                if (!down || split != null || paid == null || terms.isNotEmpty()) return null
            }
            val price = terms.singleOrNull()?.value ?: paid!!.value
            val cut = (price * off.value).divide(BigDecimal(100))
            off.used = true
            if (amounts.any { !it.used }) return null
            return Sum("${terms.singleOrNull()?.keys ?: key(price)}-${key(cut)}", "Giảm ${money(cut)}, còn ${money(price - cut)}.")
        }
        if (amounts.any { !it.used }) return null
        if (terms.isEmpty()) return null
        if (unitOfAnswer != null && (terms.size > 1 || paid != null)) return null
        val total = terms.fold(BigDecimal.ZERO) { s, t -> s + t.value }
        fun say(v: BigDecimal) = if (unitOfAnswer != null) "${number(v)} $unitOfAnswer" else money(v)

        if (split != null) {
            if (paid != null && terms.isNotEmpty()) return null
            val each = total.divide(split.value, 6, RoundingMode.HALF_UP)
            val sumKeys = terms.joinToString("+") { it.keys }
            // several terms would need brackets: the calculator is given the total
            val head = if (terms.size > 1) key(total) else sumKeys
            return Sum("$head÷${key(split.value)}", "Mỗi ${split.unit ?: "phần"} ${say(each)}.")
        }
        if (paid != null) {
            val rest = paid.value - total
            val back = BACK.containsMatchIn(said)
            val spent = if (terms.size > 1 || terms[0].keys.contains('×')) "Hết ${money(total)}, " else ""
            val end = when {
                rest.signum() < 0 -> "còn thiếu ${money(-rest)}"
                back -> "thối lại ${money(rest)}"
                else -> "còn lại ${money(rest)}"
            }
            return Sum(key(paid.value) + terms.joinToString("") { "-${it.keys}" }, (spent + end).replaceFirstChar { it.titlecase() } + ".")
        }
        if (terms.size == 1 && !terms[0].keys.contains('×')) return null
        return Sum(terms.joinToString("+") { it.keys }, if (terms.size > 1) "Tất cả là ${say(total)}." else "Hết ${say(total)}.")
    }

    private fun anyCost(all: List<Amount>, except: Amount, markers: Set<Amount>) = all.any { it !== except && it !in markers && it.money && it.per == null }

    // ------------------------------------------------------------------------------------------------ writing
    private fun key(v: BigDecimal): String = v.stripTrailingZeros().toPlainString()

    private fun number(v: BigDecimal): String {
        val r = v.setScale(2, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
        val whole = r.substringBefore('.').reversed().chunked(3).joinToString(".").reversed().replace("-.", "-")
        return whole + if ('.' in r) "," + r.substringAfter('.') else ""
    }

    /** "1 triệu 250 nghìn đồng": the way it is said, not a row of zeros. */
    private fun money(v: BigDecimal): String {
        val whole = v.setScale(0, RoundingMode.HALF_UP).toLong()
        if (whole < 0) return "âm " + money(v.negate())
        if (whole == 0L || whole % 1000 != 0L || whole >= 1_000_000_000L) return number(BigDecimal(whole)) + " đồng"
        val millions = whole / 1_000_000
        val thousands = whole % 1_000_000 / 1000
        return listOfNotNull("$millions triệu".takeIf { millions > 0 }, "$thousands nghìn".takeIf { thousands > 0 }).joinToString(" ") + " đồng"
    }

    private const val LONGEST = 220
    private val MACHINE = Regex("""(?<!\p{L})máy tính(?!\p{L})""")
    private val OPEN = Regex("""(?:(?<!\p{L})(?:mở|bật|lấy|dùng|bấm|vào)\s+)?(?:(?:giúp|hộ|cho)\s+(?:\p{L}+\s+)?)?(?:cái\s+|ứng dụng\s+)?(?<!\p{L})máy tính(?!\p{L})(?:\s+(?:lên|ra))?(?:\s*,)?(?:\s+(?:và|rồi|để|sau đó|xong))?""")
    private val LEAD = Regex("""^[\s,]*(?:rồi\s+|và\s+)?(?:tính toán|tính|cộng)\s+(?:(?:giúp|hộ|cho|thử)\s+)?(?:(?:tui|tôi|bác|bà|ông|cô|chú|mẹ|bố|má|mình|cháu)\s+)?(?:(?:xem|coi|là|phép tính|phép toán|bài toán|bài|này|thử)\s+)*""")
}
