package com.wangzan101.mika.core.reflex.live

import com.wangzan101.mika.core.safety.gate.IrrevAction
import com.wangzan101.mika.core.safety.gate.IrreversibleDetector
import com.wangzan101.mika.core.screen.uistate.ScreenSnapshot
import com.wangzan101.mika.core.screen.uistate.UiElement
import com.wangzan101.mika.core.screen.uistate.UiStates
import java.text.Normalizer

enum class Side { Above, Below, Left, Right }

/** What to do with words that already stand in a box: leave them ([Empty], only an empty box is written in), take their place, or go on after them. */
enum class Fill { Empty, Replace, Append }

/** One thing a finger does. */
sealed interface LiveStep {
    data class Open(val app: String) : LiveStep
    /** [nth]: which one, when several carry the same words (1 first, -1 last); null: there must be only one. */
    data class Tap(val words: String, val hold: Boolean = false, val nth: Int? = null) : LiveStep
    /** The button on that side of the one pressed last: "không, cái ở trên kia". */
    data class Beside(val side: Side) : LiveStep
    data class Type(val text: String, val into: String? = null, val fill: Fill = Fill.Empty) : LiveStep
    /** From one thing to another ([to]) or some way in a direction ([dir]); [hold]: pressed long first, as for moving an icon. */
    data class Drag(val from: String, val to: String? = null, val dir: Side? = null, val hold: Boolean = false) : LiveStep
    /** Not pressed but circled, for the person's own finger. */
    data class Point(val words: String, val nth: Int? = null) : LiveStep
    /** What was left of the row before. */
    data object GoOn : LiveStep
    /** The app the person was in before this one, on the page they left. */
    data object Before : LiveStep
    data object Enter : LiveStep
    data class Scroll(val down: Boolean) : LiveStep
    data object Back : LiveStep
    data object Home : LiveStep
    data object Wait : LiveStep
}

/**
 * Several steps said in one go ("mở Shopee; bấm Tìm kiếm; gõ nồi cơm điện; enter"): the server decides once, the phone
 * walks through them and stops at the first one that does not come out as expected.
 */
object LiveSteps {
    const val MOST = 8

    /**
     * The person's own words win over what the server made of them: the one side they named ("không, cái ở trên kia") over
     * the opposite one, and a bare "làm tiếp đi" over steps made up anew, when a row really was [left] undone.
     */
    fun asSaid(steps: List<LiveStep>, heard: String, left: Boolean): List<LiveStep> {
        val h = fold(heard)
        if (left && GO_ON.matches(h)) return listOf(LiveStep.GoOn)
        if (h.split(' ').size > SHORT) return steps
        val side = SIDES.findAll(h).map { it.value.substringAfterLast(' ') }.toSet().singleOrNull() ?: return steps
        val meant = when (side) { "tren" -> Side.Above; "duoi" -> Side.Below; "trai" -> Side.Left; else -> Side.Right }
        return if (steps.count { it is LiveStep.Beside } == 1) steps.map { if (it is LiveStep.Beside) LiveStep.Beside(meant) else it } else steps
    }
    private const val SHORT = 9
    private val GO_ON = Regex("(?:(?:con|vela|oi|u|roi|thi|thoi|gio) )*(?:cu )?(?:lam tiep|tiep tuc)(?: (?:di|nha|nhe|con|nao|viec do|viec luc nay|(?:giup|gium|cho) \\p{L}+))*")
    private val SIDES = Regex("(?<!\\p{L})(?:(?:o |phia |ben )?(?:tren|duoi)|(?:ben |phia |tay )(?:trai|phai))(?!\\p{L})")

    /** Null when a part is no step at all: nothing is done then, rather than half of it. */
    fun parse(text: String): List<LiveStep>? {
        val parts = text.split(';', '\n').map { it.trim().trim('.', ',').trim() }.filter(String::isNotEmpty)
        if (parts.isEmpty() || parts.size > MOST) return null
        val steps = parts.map { step(it.replace(Regex("^\\d+[.)]\\s*"), "")) ?: return null }
        // what the person is to press themselves cannot be waited for in the middle of a row
        return steps.takeIf { l -> l.dropWhile { it !is LiveStep.Point }.all { it is LiveStep.Point } }
    }

    private fun step(s: String): LiveStep? {
        when (fold(s)) {
            "enter", "bam enter", "nhan enter", "tim", "tim luon", "bam tim", "xac nhan tim" -> return LiveStep.Enter
            "cuon xuong", "cuon xuong duoi", "keo xuong", "keo xuong duoi", "luot xuong", "vuot len" -> return LiveStep.Scroll(true)
            "cuon len", "cuon len tren", "keo len", "keo len tren", "luot len", "vuot xuong" -> return LiveStep.Scroll(false)
            "quay lai", "tro lai", "lui lai", "back" -> return LiveStep.Back
            "ve man hinh chinh", "man hinh chinh", "ve trang chu dien thoai", "home" -> return LiveStep.Home
            "lam tiep", "lam tiep di", "tiep tuc", "tiep tuc di", "lam tiep viec luc nay" -> return LiveStep.GoOn
            "cho luc nay", "quay lai cho luc nay", "ve cho luc nay", "ve lai cho luc nay", "ung dung luc nay" -> return LiveStep.Before
            "cho", "doi", "cho mot chut", "doi mot chut" -> return LiveStep.Wait
        }
        TYPE.find(s)?.let { m ->
            val fill = when (fold(m.groupValues[1])) { "" -> Fill.Empty; "them" -> Fill.Append; else -> Fill.Replace }
            val rest = m.groupValues[2]
            val into = INTO.find(rest)
            val body = quoteless(if (into != null) rest.substring(0, into.range.first) else rest)
            return if (body.isEmpty()) null else LiveStep.Type(body, into?.groupValues?.get(1)?.let(::quoteless)?.takeIf(String::isNotEmpty), fill)
        }
        drag(s)?.let { return it }
        POINT.find(s)?.let { m -> return (tap(m.groupValues[1], hold = false) as? LiveStep.Tap)?.let { LiveStep.Point(it.words, it.nth) } }
        HOLD.find(s)?.let { return tap(it.groupValues[1], hold = true) }
        TAP.find(s)?.let { return tap(it.groupValues[1], hold = false) }
        OPEN.find(s)?.let { m -> return quoteless(m.groupValues[1].replace(Regex("^(ứng dụng|app)\\s+", RegexOption.IGNORE_CASE), "")).takeIf(String::isNotEmpty)?.let(LiveStep::Open) }
        return null
    }

    private fun drag(s: String): LiveStep? {
        DRAG_WAY.find(s)?.let { m ->
            val what = quoteless(m.groupValues[2].replace(BUTTON, ""))
            val way = when (fold(m.groupValues[3])) { "phai" -> Side.Right; "trai" -> Side.Left; "len" -> Side.Above; else -> Side.Below }
            if (fold(what) in setOf("man hinh", "trang", "trang nay", "danh sach")) return if (way == Side.Above || way == Side.Below) LiveStep.Scroll(way == Side.Below) else null
            return if (what.isEmpty()) null else LiveStep.Drag(what, dir = way, hold = m.groupValues[1].isNotEmpty())
        }
        DRAG_TO.find(s)?.let { m ->
            val (from, to) = m.groupValues.drop(2).map { quoteless(it.replace(BUTTON, "")) }
            return if (from.isEmpty() || to.isEmpty()) null else LiveStep.Drag(from, to = to, hold = m.groupValues[1].isNotEmpty())
        }
        return null
    }

    private fun tap(raw: String, hold: Boolean): LiveStep? {
        if (!hold) BESIDE.matchEntire(fold(raw))?.let { m -> return LiveStep.Beside(when (m.groupValues[1]) { "tren" -> Side.Above; "duoi" -> Side.Below; "trai" -> Side.Left; else -> Side.Right }) }
        if (!hold && fold(raw) in setOf("quay lai", "nut quay lai", "back", "tro lai")) return LiveStep.Back
        val nth = NTH.find(raw)
        val words = quoteless((if (nth != null) raw.removeRange(nth.range) else raw).replace(BUTTON, ""))
        if (words.isEmpty()) return null
        val n = nth?.value?.let(::fold)?.let { o ->
            when {
                "cuoi" in o -> -1
                "dau" in o || "nhat" in o || "mot" in o -> 1
                "hai" in o -> 2
                "ba" in o -> 3
                "bon" in o || "tu" in o.removePrefix("thu") -> 4
                "nam" in o -> 5
                else -> o.filter(Char::isDigit).toIntOrNull()?.takeIf { it in 1..20 }
            }
        }
        return LiveStep.Tap(words, hold, n)
    }

    private fun quoteless(s: String) = s.trim().trim('"', '\'', '“', '”', '«', '»', '‘', '’').trim()

    private const val I = "(?i)"
    private val TYPE = Regex("$I^(?:gõ|nhập|viết|điền)\\s+(?:(thêm|thay(?:\\s+bằng)?|đè)\\s+)?(?:chữ\\s+)?(.+)$")
    private val INTO = Regex("$I\\s+vào\\s+(?:ô|khung)\\s+(.+)$")
    private val DRAG_WAY = Regex("$I^(giữ rồi\\s+)?kéo\\s+(.+?)\\s+(?:(?:sang|qua|về)\\s+)?(?:bên\\s+)?(phải|trái|lên|xuống)$")
    private val DRAG_TO = Regex("$I^(giữ rồi\\s+)?kéo\\s+(.+?)\\s+(?:tới|đến|vào|qua|sang)\\s+(.+)$")
    private val POINT = Regex("$I^(?:chỉ|khoanh)\\s+(?:(?:vào|cho|chỗ)\\s+)?(.+)$")
    private val BESIDE = Regex("cai (?:o )?(?:phia |ben )?(tren|duoi|trai|phai)(?: kia| do| nay| ay)?")
    private val HOLD = Regex("$I^(?:nhấn giữ|bấm giữ|giữ|ấn giữ)\\s+(.+)$")
    private val TAP = Regex("$I^(?:bấm vào|nhấn vào|chạm vào|ấn vào|bấm|nhấn|chạm|ấn|chọn)\\s+(.+)$")
    private val OPEN = Regex("$I^(?:mở|vào)\\s+(.+)$")
    private val NTH = Regex("$I\\s+(?:đầu tiên|cuối cùng|thứ\\s+(?:nhất|hai|ba|tư|bốn|năm|\\d+)|số\\s+(?:một|hai|ba|bốn|năm|\\d+))$")
    private val BUTTON = Regex("$I^(?:(?:nút|mục|dòng chữ|thẻ|tab)\\s+|chữ\\s+(?=[\"'“«‘]))")

    /** Lower case without accents and punctuation, one blank between words. */
    fun fold(s: String): String = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(MARKS, "").replace('đ', 'd').replace(OTHER, " ").trim()
    private val MARKS = Regex("\\p{InCombiningDiacriticalMarks}+")
    private val OTHER = Regex("[^\\p{L}\\p{N}]+")
}

/** A screen in words, and the one thing on it that was meant. */
object LiveScreen {
    sealed interface Found {
        data class One(val e: UiElement) : Found
        /** More than one fits and nothing says which: never pressed by guess. */
        data class Several(val e: List<UiElement>) : Found
        data object None : Found
    }

    private fun shown(s: ScreenSnapshot) = s.elements.filter { (it.name.isNotBlank() || it.editable) && !edge(it) }
        .sortedWith(compareBy({ (it.bounds.getOrElse(1) { 0 }) / 14 }, { it.bounds.getOrElse(0) { 0 } }))

    /** A row read out as a whole ("Ngủ, Luôn bật") is followed by its own parts once more: those are left out. */
    private fun whole(all: List<UiElement>): List<UiElement> {
        val rows = all.filter { it.clickable && ' ' in it.name.trim() }.map { it to " ${LiveSteps.fold(it.name)} " }
        return all.filter { e ->
            if (e.clickable || e.editable) return@filter true
            val own = " ${LiveSteps.fold(e.name)} "
            rows.none { (row, name) -> row !== e && own in name && within(e, row) }
        }
    }

    /** The clock and battery line on top and the phone's own three keys below (positions run from 0 to 999): not part of any app. */
    private fun edge(e: UiElement) = e.bounds.size == 4 && !e.editable && (e.bounds[3] <= TOP_EDGE || e.bounds[1] >= BOTTOM_EDGE)
    private const val TOP_EDGE = 56
    private const val BOTTOM_EDGE = 930

    /** What stands on the screen from top to bottom, short enough to be read again with every answer. */
    fun describe(s: ScreenSnapshot, app: String?, most: Int = 620): String {
        val out = StringBuilder()
        val seen = HashSet<String>()
        for (e in whole(shown(s))) {
            if (e.secret) { if (seen.add("(mật khẩu)")) out.add("(ô mật khẩu)", most); continue }
            val name = e.name.replace(Regex("\\s+"), " ").trim().let { if (it.length > 46) it.take(45) + "…" else it }
            val said = when {
                e.editable -> "[ô nhập${if (name.isEmpty()) "" else ": $name"}]"
                UiStates.SELECTED in e.states || UiStates.CHECKED in e.states -> "$name (đang chọn)"
                UiStates.DISABLED in e.states -> continue
                else -> name
            }
            if (seen.add(LiveSteps.fold(said)) && !out.add(said, most)) break
        }
        val where = app?.takeIf { it.isNotBlank() }?.let { "$it đang mở. " }.orEmpty()
        return if (out.isEmpty()) "${where}Màn hình chưa có chữ nào đọc được." else "${where}Đang hiện: $out"
    }

    private fun StringBuilder.add(s: String, most: Int): Boolean {
        if (length + s.length + 3 > most) return false
        if (isNotEmpty()) append(" | ")
        append(s)
        return true
    }

    fun find(s: ScreenSnapshot, words: String, nth: Int? = null): Found {
        val want = LiveSteps.fold(words)
        if (want.isEmpty()) return Found.None
        val all = shown(s).filter { UiStates.DISABLED !in it.states && !it.secret }
        val scored = all.mapNotNull { e -> score(LiveSteps.fold(e.name.ifBlank { e.placeholder.orEmpty() }), want)?.let { e to it } }
            .ifEmpty { all.mapNotNull { e -> nearly(LiveSteps.fold(e.name), want)?.let { e to it } } }
        val best = scored.minOfOrNull { it.second } ?: return Found.None
        val hits = single(scored.filter { it.second == best }.map { it.first }).let { l ->
            // the headline of the page beside the button that led there: plain words, part of nothing that can be pressed
            val press = l.singleOrNull { it.clickable } ?: l.takeIf { it.none(UiElement::clickable) }?.singleOrNull { already(s, it) }
            if (nth != null || press == null || l.any { h -> h !== press && s.elements.any { it.clickable && it !== h && within(h, it) } }) l else listOf(press)
        }
        return when {
            nth != null -> (if (nth < 0) hits.lastOrNull() else hits.getOrNull(nth - 1))?.let(Found::One) ?: Found.None
            hits.size == 1 -> Found.One(hits[0])
            else -> Found.Several(hits)
        }
    }

    /** 0 the same words, then words that begin with them, then words around them, then all of them in any order. */
    private fun score(name: String, want: String): Int? = when {
        name.isEmpty() -> null
        name == want -> 0
        name.startsWith("$want ") -> 1
        " $name ".contains(" $want ") -> 2
        want.length >= 4 && name.length <= want.length * 3 && want.split(' ').let { w -> w.size > 1 && name.split(' ').containsAll(w) } -> 3
        else -> null
    }

    /**
     * The label as somebody remembers it: "Màn hình và độ sáng" for "Màn hình & độ sáng", "Kích thước phông chữ" for "Kích
     * thước chữ". Two words at least must be the same, and more than two thirds of both; smaller is nearer, from 10 on.
     */
    private fun nearly(name: String, want: String): Int? {
        val a = name.split(' ').filter { it !in SMALL }.toSet()
        val b = want.split(' ').filter { it !in SMALL }.toSet()
        val both = a.count { it in b }
        if (both < 2 || both * 3 <= a.size * 2 || both * 3 <= b.size * 2) return null
        return 10 + a.size + b.size - 2 * both
    }

    private val SMALL = setOf("va", "cua", "cho", "cac", "nhung", "nut", "muc", "phan", "the")

    /** A page inside an app rather than its first one: there is a way back on top. */
    fun inner(s: ScreenSnapshot): Boolean = s.elements.any { it.clickable && it.bounds.size == 4 && it.bounds[1] < 150 && UPWARDS.containsMatchIn(LiveSteps.fold(it.name)) }
    private val UPWARDS = Regex("^(quay lai|di chuyen len|dieu huong len|navigate up|back|tro ve)\\b")

    /** The tab or page [e] stands for is the one showing already: pressing it again would change nothing, and nothing is wrong. */
    fun already(s: ScreenSnapshot, e: UiElement): Boolean = UiStates.SELECTED in e.states ||
        s.elements.any { UiStates.SELECTED in it.states && (within(e, it) || within(it, e)) }

    /** Everything that can be read there, for a page looked through from top to bottom without finding the thing. */
    fun names(s: ScreenSnapshot): List<String> = whole(shown(s)).filter { !it.secret && it.name.isNotBlank() }.map { it.name.replace(Regex("\\s+"), " ").trim().take(40) }

    /** A caption inside its own button is the same place, not a second one; of the two the one that can be pressed stays. */
    private fun single(hits: List<UiElement>): List<UiElement> {
        val kept = ArrayList<UiElement>()
        for (e in hits) {
            val i = kept.indexOfFirst { within(e, it) || within(it, e) }
            if (i < 0) kept += e else if (!kept[i].clickable && e.clickable) kept[i] = e
        }
        return kept
    }

    private fun within(a: UiElement, b: UiElement): Boolean {
        if (a.bounds.size != 4 || b.bounds.size != 4) return false
        return a.bounds[0] >= b.bounds[0] - 4 && a.bounds[1] >= b.bounds[1] - 4 && a.bounds[2] <= b.bounds[2] + 4 && a.bounds[3] <= b.bounds[3] + 4
    }

    /** The box to write into: the one named, else the one with the cursor, else the only one there is. */
    fun field(s: ScreenSnapshot, named: String?): Found {
        val boxes = s.elements.filter { it.editable && UiStates.DISABLED !in it.states }
        if (named != null) {
            val want = LiveSteps.fold(named)
            boxes.filter { b -> listOf(b.name, b.placeholder.orEmpty()).any { want in LiveSteps.fold(it) } }.let { if (it.isNotEmpty()) return if (it.size == 1) Found.One(it[0]) else Found.Several(it) }
        }
        boxes.firstOrNull { it.focused }?.let { return Found.One(it) }
        return when (boxes.size) { 0 -> Found.None; 1 -> Found.One(boxes[0]); else -> Found.Several(boxes) }
    }

    /** What the person (or an earlier step) has already written in [box]; a search box is written over without asking. */
    fun occupied(box: UiElement): String? = box.name.trim().takeIf { it.isNotEmpty() && !box.hint && !box.searchField && it != box.placeholder?.trim() }

    /** The nearest thing to press on that side of [from], in the same row or column. */
    fun beside(s: ScreenSnapshot, from: List<Int>, side: Side): Found {
        if (from.size != 4) return Found.None
        val upright = side == Side.Above || side == Side.Below
        val (lo, hi) = if (upright) 0 to 2 else 1 to 3
        fun middle(b: List<Int>, axis: Int) = (b[axis] + b[axis + 2]) / 2
        val own = if (upright) 1 else 0
        return shown(s).filter { e ->
            val b = e.bounds
            e.clickable && b.size == 4 && UiStates.DISABLED !in e.states && e.name.isNotBlank() &&
                minOf(b[hi], from[hi]) - maxOf(b[lo], from[lo]) >= minOf(b[hi] - b[lo], from[hi] - from[lo]) / 2 &&
                if (side == Side.Above || side == Side.Left) b[own + 2] <= from[own] + SLACK else b[own] >= from[own + 2] - SLACK
        }.minByOrNull { kotlin.math.abs(middle(it.bounds, own) - middle(from, own)) }?.let(Found::One) ?: Found.None
    }
    private const val SLACK = 4

    /** From where to where a finger goes, on the 0..999 scale of the positions: onto [to], or along [dir] to the end of a slider, else a third of the screen. */
    fun dragPath(from: List<Int>, to: List<Int>?, dir: Side?, gently: Boolean = false): Pair<Pair<Int, Int>, Pair<Int, Int>> {
        fun middle(b: List<Int>) = (b[0] + b[2]) / 2 to (b[1] + b[3]) / 2
        val (x, y) = middle(from)
        if (to != null) return (x to y) to middle(to)
        fun end(at: Int, low: Int, high: Int, up: Boolean) = (if (gently && up) minOf(at + STEP, high - EDGE) else if (high - low >= TRACK) (if (up) high - EDGE else low + EDGE) else if (up) at + WAY else at - WAY).coerceIn(EDGE, 999 - EDGE)
        return (x to y) to when (dir) {
            Side.Right -> end(x, from[0], from[2], true) to y
            Side.Left -> end(x, from[0], from[2], false) to y
            Side.Above -> x to end(y, from[1], from[3], false)
            else -> x to end(y, from[1], from[3], true)
        }
    }

    /** A whole row pushed aside is thrown away or filed in most apps; a slider only moves its knob. */
    fun sweeps(e: UiElement, dir: Side?, page: List<UiElement> = emptyList()): Boolean =
        (dir == Side.Left || dir == Side.Right) && e.bounds.size == 4 && e.bounds[2] - e.bounds[0] >= TRACK && !KNOB.containsMatchIn(e.role) &&
            page.none { KNOB.containsMatchIn(it.role) && it.bounds.size == 4 && (it.bounds[1] + it.bounds[3]) / 2 in e.bounds[1]..e.bounds[3] && (it.bounds[0] + it.bounds[2]) / 2 in e.bounds[0]..e.bounds[2] }
    /** "Trượt để thanh toán": pushing it is paying. */
    fun slideToPay(e: UiElement): Boolean = LiveSteps.fold(e.name).let { n -> SLIDE.containsMatchIn(n) && MONEY.containsMatchIn(n) }
    /** Loudness goes up by a step at a time, never to the end at once. */
    fun loud(name: String): Boolean = LOUD.containsMatchIn(LiveSteps.fold(name))
    private val KNOB = Regex("seek|slider|progress|rating", RegexOption.IGNORE_CASE)
    private val SLIDE = Regex("(?<!\\p{L})(?:truot|vuot|keo|slide|swipe)(?!\\p{L})")
    private val MONEY = Regex("thanh toan|tra tien|chuyen (?:tien|khoan)|dat (?:hang|mua|xe|don)|mua (?:hang|ngay)|xac nhan|pay|order|confirm")
    private val LOUD = Regex("(?<!\\p{L})(?:am luong|volume|tieng chuong|nhac chuong|loa|ring|media|sound)(?!\\p{L})")
    private const val STEP = 150
    private const val TRACK = 500
    private const val EDGE = 10
    private const val WAY = 350

    /** Whether [words] can be read somewhere on the screen, as somebody would say them. */
    fun shows(s: ScreenSnapshot, words: String): Boolean {
        val want = LiveSteps.fold(words)
        if (want.isEmpty()) return true
        val parts = want.split(' ')
        return s.elements.any { e ->
            val name = " ${LiveSteps.fold(e.name)} "
            " $want " in name || parts.size > 2 && parts.count { " $it " in name } * 3 >= parts.size * 2 && name.length <= want.length * 3
        }
    }

    /** What the button would do that cannot be taken back; null for everything else. */
    fun danger(s: ScreenSnapshot, e: UiElement): IrrevAction? {
        if (IrreversibleDetector.paymentPage(s) != null && e.clickable) return IrrevAction.pay
        IrreversibleDetector.matchName(e.name, s, e)?.let { return it }
        val name = LiveSteps.fold(e.name)
        return if (SEND.matches(name)) IrrevAction.send else null
    }

    /**
     * Left to the person's own finger whatever they said: a misheard word must not empty their phone, take an app away or
     * lock them out.
     */
    fun never(e: UiElement): Boolean = WIPE.containsMatchIn(LiveSteps.fold(e.name))

    private val WIPE = Regex(
        "\\b(cai dat goc|khoi phuc goc|khoi phuc cai dat|xoa (toan bo|tat ca|het) (du lieu|noi dung|tin nhan|anh)|xoa du lieu|dinh dang the|factory reset|erase all|reset phone|" +
            "go cai dat|uninstall|xoa tai khoan|delete account|chuyen (tien|khoan)|rut tien|vay tien|che do sua chua)\\b",
    )

    private val SEND = Regex("(gui|gui tin nhan|gui tin|gui di|gui ngay|dang|dang bai|dang tin|dang ngay|chia se ngay|goi|goi dien|goi thoai|goi video|goi dien thoai)")

    /** Enter in a message or comment box sends it, however harmless the key looks. */
    fun enterSends(s: ScreenSnapshot): Boolean {
        val boxes = s.elements.filter { it.editable }
        val box = boxes.firstOrNull { it.focused } ?: boxes.singleOrNull() ?: return false
        return listOf(box.name, box.placeholder.orEmpty()).any { MESSAGE.containsMatchIn(LiveSteps.fold(it)) } || s.elements.any { it.clickable && SEND.matches(LiveSteps.fold(it.name)) }
    }

    private val MESSAGE = Regex("^(tin nhan|nhan tin|soan tin|nhap tin nhan|viet tin nhan|message|text message|type a message|binh luan|viet binh luan|them binh luan|comment|add a comment|aa)\\b")

    /** The words standing next to [e], to tell it from its twins: "dưới «Nồi cơm Sharp»". */
    fun near(s: ScreenSnapshot, e: UiElement): String? {
        val own = LiveSteps.fold(e.name)
        val y = (e.bounds.getOrElse(1) { 0 } + e.bounds.getOrElse(3) { 0 }) / 2
        val x = (e.bounds.getOrElse(0) { 0 } + e.bounds.getOrElse(2) { 0 }) / 2
        return s.elements.filter { it.name.isNotBlank() && !it.secret && LiveSteps.fold(it.name) != own && it.bounds.size == 4 }
            .minByOrNull { o -> kotlin.math.abs((o.bounds[1] + o.bounds[3]) / 2 - y) * 2 + kotlin.math.abs((o.bounds[0] + o.bounds[2]) / 2 - x) }
            ?.name?.trim()?.take(40)
    }

    /**
     * Whether what the person said last is enough for [action], [asked] being what Vela said before it. Only their own words
     * count, never the server's claim that they agreed: they named the thing themselves, or said yes to a question. An order
     * always needs the question. Paying is always left to their own finger.
     */
    fun allowed(action: IrrevAction, heard: String, asked: String = ""): Boolean {
        if (action == IrrevAction.pay) return false
        // with their accents: "cô" is no "có", and "đúng" no "đừng"
        val said = words(heard)
        if (REFUSAL.containsMatchIn(said)) return false
        if (agreed(heard, asked)) return true
        if (action == IrrevAction.order && !question(asked)) return false
        val verbs = when (action) {
            IrrevAction.send -> listOf("gửi", "nhắn", "đăng", "gọi", "trả lời")
            IrrevAction.delete -> listOf("xóa", "xoá", "bỏ", "gỡ")
            IrrevAction.order -> listOf("đặt", "mua", "chốt")
            else -> listOf("gửi", "xác nhận")
        }
        return verbs.any { " $it " in said }
    }

    /** A yes to a question Vela asked. */
    fun agreed(heard: String, asked: String): Boolean = words(heard).let { question(asked) && !REFUSAL.containsMatchIn(it) && YES.containsMatchIn(it) }

    private fun question(asked: String) = '?' in asked || ASKING.containsMatchIn(asked.lowercase())
    private fun words(s: String) = " ${Normalizer.normalize(s.lowercase(), Normalizer.Form.NFC).replace(APART, " ").trim()} "

    private val APART = Regex("[^\\p{L}\\p{N}]+")
    private val YES = Regex(" (đồng ý|ừ|ừm|ờ|được|ok|oke|okay|chắc|chắc chắn|phải|đúng rồi|làm đi|có|vâng|dạ|đi) (?!gì |ai |phải |mấy )")
    private val ASKING = Regex("(không|chưa|nhé|chứ|ạ)[.!…]*\\s*$")
    private val REFUSAL = Regex(" (không|đừng|thôi|khoan|chưa|hủy|huỷ) (?!sao |có gì )")
}
