package com.wangzan101.mika.reflex

import android.accessibilityservice.AccessibilityService
import android.content.ContentUris
import android.content.Intent
import android.graphics.Rect
import android.media.AudioManager
import android.os.Bundle
import android.os.Environment
import android.os.StatFs
import android.provider.MediaStore
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.wangzan101.mika.MikaApp
import com.wangzan101.mika.cap.phone.a11y.ScreenAccessibility
import com.wangzan101.mika.core.reflex.ReflexIntent
import com.wangzan101.mika.core.reflex.ReflexOutcome
import com.wangzan101.mika.core.reflex.Ringer
import com.wangzan101.mika.core.reflex.VietnameseLunarAndMath
import com.wangzan101.mika.velahub.family.FamilyRequests
import com.wangzan101.mika.velahub.zalo.ZaloText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDate
import java.time.ZoneId

/**
 * Commands that work over whatever app is on the screen, through the accessibility service: press a button by its words,
 * write into the box the cursor is in, read the screen aloud, lock it, take a screenshot. Plus a few phone facts.
 */
internal class ScreenTools(private val app: MikaApp, private val shell: suspend (String) -> Boolean) {

    suspend fun run(intent: ReflexIntent): ReflexOutcome = when (intent) {
        is ReflexIntent.ScreenTap -> tap(intent.label)
        is ReflexIntent.TypeText -> type(intent.text)
        ReflexIntent.ReadScreen -> readScreen()
        ReflexIntent.LockScreen -> global(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN, "", "lock_screen")
        ReflexIntent.TakeScreenshot -> global(AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT, "Đã chụp màn hình.", "screenshot")
        ReflexIntent.StorageLeft -> storage()
        ReflexIntent.OpenLastPhoto -> lastPhoto()
        is ReflexIntent.RingerMode -> ringer(intent.mode)
        is ReflexIntent.LunarDate -> lunar(intent.dayOffset)
        else -> ReflexOutcome.PassToSystem2
    }

    private fun service(): ScreenAccessibility? = ScreenAccessibility.instance.value

    /** The app the person is looking at: not Vela's own screens or bubble, not the keyboard or the status bar. */
    private fun appWindows(svc: ScreenAccessibility): List<AccessibilityNodeInfo> =
        runCatching { svc.windows }.getOrDefault(emptyList())
            .filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION || it.type == AccessibilityWindowInfo.TYPE_SYSTEM && it.isActive }
            .mapNotNull { it.root }
            .filter { it.packageName?.toString() != app.packageName }
            .ifEmpty { listOfNotNull(svc.rootInActiveWindow?.takeIf { it.packageName?.toString() != app.packageName }) }

    private fun walk(root: AccessibilityNodeInfo, max: Int = 1_500): List<AccessibilityNodeInfo> {
        val out = ArrayList<AccessibilityNodeInfo>()
        val queue = ArrayDeque(listOf(root))
        while (queue.isNotEmpty() && out.size < max) {
            val n = queue.removeFirst()
            out += n
            for (i in 0 until n.childCount) n.getChild(i)?.let(queue::addLast)
        }
        return out
    }

    private fun words(n: AccessibilityNodeInfo) = listOfNotNull(n.text?.toString(), n.contentDescription?.toString())
        .map { it.trim() }.filter { it.isNotEmpty() }

    private fun locked(): Boolean = app.getSystemService(android.app.KeyguardManager::class.java)?.isKeyguardLocked == true

    private fun lockedReply() = ReflexOutcome.Handled("Máy đang khoá màn hình. Bác mở khoá trước rồi nói lại nhé.", actionTag = "screen_locked")

    private fun nothingOpen() = ReflexOutcome.Handled(
        "Bác mở ứng dụng cần dùng trước, rồi gọi Vela qua bong bóng nhé.", actionTag = "screen_none",
    )

    // ------------------------------------------------------------------------------------------------ press
    private suspend fun tap(label: String): ReflexOutcome = withContext(Dispatchers.Default) {
        if (locked()) return@withContext lockedReply()
        val svc = service() ?: return@withContext ReflexOutcome.PassToSystem2
        val roots = appWindows(svc).ifEmpty { return@withContext nothingOpen() }
        val want = FamilyRequests.fold(label)
        val seen = roots.flatMap { walk(it) }.filter { it.isVisibleToUser }
        // the same words first, then words that begin with them, then words that contain all of them
        fun score(n: AccessibilityNodeInfo): Int? = words(n).map(FamilyRequests::fold).mapNotNull { w ->
            when {
                w == want -> 0
                w.startsWith("$want ") -> 1
                ZaloText.sameName(w, want) && w.length <= want.length * 3 -> 2
                else -> null
            }
        }.minOrNull()
        val hit = seen.mapNotNull { n -> score(n)?.let { it to n } }.minByOrNull { it.first }?.second
            ?: return@withContext ReflexOutcome.Handled("Vela không thấy chữ «$label» trên màn hình.", actionTag = "tap_not_found")
        val pressed = clickable(hit)?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true || gesture(svc, hit)
        if (pressed) ReflexOutcome.Handled("", "Đã bấm: $label", actionTag = "tap")
        else ReflexOutcome.Handled("Vela thấy «$label» nhưng chưa bấm được.", actionTag = "tap_failed")
    }

    private fun clickable(n: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var cur: AccessibilityNodeInfo? = n
        repeat(5) { if (cur?.isClickable == true && cur?.isEnabled == true) return cur; cur = cur?.parent }
        return null
    }

    private suspend fun gesture(svc: ScreenAccessibility, n: AccessibilityNodeInfo): Boolean {
        val r = Rect().also(n::getBoundsInScreen)
        if (r.isEmpty) return false
        return runCatching { svc.taps(android.view.Display.DEFAULT_DISPLAY, r.centerX().toFloat(), r.centerY().toFloat(), 1, 60L, 0L) }.isSuccess
    }

    // ------------------------------------------------------------------------------------------------ calculator
    private fun calculator(svc: ScreenAccessibility): AccessibilityNodeInfo? =
        appWindows(svc).firstOrNull { it.packageName?.toString()?.contains("calculator") == true }

    /** The phone's calculator is what the person is looking at. */
    fun calculatorOpen(): Boolean = service()?.let { runCatching { calculator(it) }.getOrNull() } != null

    /**
     * Presses [keys] ("200000-3×45000") on the open calculator one after the other, slowly enough to be followed, and "=".
     * False when there is no calculator with such keys; the answer is said either way.
     */
    suspend fun calculate(keys: String): Boolean = withContext(Dispatchers.Default) {
        if (locked()) return@withContext false
        val svc = service() ?: return@withContext false
        // a calculator that is only just opening swallows the first keys: when nothing shows, once more from the start
        repeat(2) { if (press(svc, keys)) return@withContext true }
        false
    }

    private suspend fun press(svc: ScreenAccessibility, keys: String): Boolean {
        val ready = withTimeoutOrNull(CALCULATOR_OPENS_MS) {
            var same = 0
            var window = -1
            while (same < 3) {
                val root = calculator(svc)
                val whole = root != null && keypad(root).let { p -> ('0'..'9').all { it in p } }
                same = if (whole && root!!.windowId == window) same + 1 else 0
                window = root?.windowId ?: -1
                delay(90)
            }
            true
        } ?: return false
        val pad = calculator(svc)?.let(::keypad)?.takeIf { ready } ?: return false
        if (keys.any { it !in pad } || '=' !in pad) return false
        pad['C']?.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        for (k in keys) {
            delay(KEY_MS)
            if (!pad.getValue(k).performAction(AccessibilityNodeInfo.ACTION_CLICK)) return false
        }
        delay(KEY_MS * 2)
        val digits = keys.takeWhile(Char::isDigit)
        val shown = calculator(svc)?.let { r -> walk(r).any { n -> words(n).any { digits in it.filter(Char::isDigit) } } } == true
        if (!shown) return false
        return pad.getValue('=').performAction(AccessibilityNodeInfo.ACTION_CLICK)
    }

    private fun keypad(root: AccessibilityNodeInfo): Map<Char, AccessibilityNodeInfo> {
        val out = HashMap<Char, AccessibilityNodeInfo>()
        for (n in walk(root)) if (n.isClickable) for (w in words(n)) {
            val key = when (w.lowercase()) {
                "×", "x", "*", "nhân", "multiply" -> '×'
                "÷", "/", ":", "chia", "divide" -> '÷'
                "−", "-", "–", "trừ", "minus" -> '-'
                "+", "cộng", "plus" -> '+'
                "=", "tính toán", "bằng", "equals" -> '='
                ",", ".", "dấu thập phân", "point" -> '.'
                "c", "ac", "xóa", "xoá", "clear" -> 'C'
                else -> w.singleOrNull()?.takeIf { it in '0'..'9' }
            }
            if (key != null) out.putIfAbsent(key, n)
        }
        return out
    }

    // ------------------------------------------------------------------------------------------------ write
    private suspend fun type(text: String): ReflexOutcome = withContext(Dispatchers.Default) {
        if (locked()) return@withContext lockedReply()
        val svc = service() ?: return@withContext ReflexOutcome.PassToSystem2
        val roots = appWindows(svc).ifEmpty { return@withContext nothingOpen() }
        val box = roots.firstNotNullOfOrNull { it.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.takeIf { f -> f.isEditable } }
            ?: roots.flatMap { walk(it) }.firstOrNull { it.isEditable && it.isVisibleToUser }
            ?: return@withContext ReflexOutcome.Handled("Vela chưa thấy ô nào để gõ chữ. Bác chạm vào ô cần gõ rồi nói lại nhé.", actionTag = "type_no_box")
        val already = box.text?.toString()?.takeUnless { box.isShowingHintText }?.trimEnd().orEmpty()
        val full = if (already.isEmpty()) text.replaceFirstChar { it.titlecase() } else "$already $text"
        box.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val args = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, full) }
        if (box.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) ReflexOutcome.Handled("", "Đã gõ: $text", actionTag = "type")
        else ReflexOutcome.Handled("Ô này không cho Vela gõ chữ vào.", actionTag = "type_refused")
    }

    // ------------------------------------------------------------------------------------------------ read
    private suspend fun readScreen(): ReflexOutcome = withContext(Dispatchers.Default) {
        val svc = service() ?: return@withContext ReflexOutcome.PassToSystem2
        val roots = appWindows(svc).ifEmpty { return@withContext nothingOpen() }
        val lines = LinkedHashSet<String>()
        roots.flatMap { walk(it) }.filter { it.isVisibleToUser && !it.isPassword }
            .sortedWith(compareBy({ Rect().also(it::getBoundsInScreen).top / 40 }, { Rect().also(it::getBoundsInScreen).left }))
            .forEach { n -> (n.text?.toString() ?: n.contentDescription?.toString().takeIf { n.isClickable })?.trim()?.takeIf { it.length > 1 }?.let { lines += ZaloText.sayable(it) } }
        val said = ScreenSpeech.read(lines.toList())
        if (said.isEmpty()) ReflexOutcome.Handled("Màn hình này không có chữ để đọc.", actionTag = "read_screen_empty")
        else ReflexOutcome.Handled("Trên màn hình: $said", actionTag = "read_screen")
    }

    private fun global(action: Int, said: String, tag: String): ReflexOutcome {
        val svc = service() ?: return ReflexOutcome.PassToSystem2
        return if (svc.performGlobalAction(action)) ReflexOutcome.Handled(said, actionTag = tag)
        else ReflexOutcome.Handled("Máy này chưa cho Vela làm việc đó.", actionTag = "${tag}_refused")
    }

    // ------------------------------------------------------------------------------------------------ phone facts
    private fun storage(): ReflexOutcome {
        val s = StatFs(Environment.getDataDirectory().path)
        val gb = 1024.0 * 1024 * 1024
        val free = s.availableBytes / gb
        val total = s.totalBytes / gb
        val note = if (free < 2) " Sắp đầy rồi, nên xoá bớt ảnh hoặc video cũ." else ""
        return ReflexOutcome.Handled("Bộ nhớ còn trống khoảng ${Math.round(free)} GB trên ${Math.round(total)} GB.$note", actionTag = "storage")
    }

    private fun lastPhoto(): ReflexOutcome {
        val uri = runCatching {
            app.contentResolver.query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, arrayOf(MediaStore.Images.Media._ID), null, null,
                "${MediaStore.Images.Media.DATE_ADDED} DESC")?.use { c -> if (c.moveToFirst()) ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, c.getLong(0)) else null }
        }.getOrNull() ?: return ReflexOutcome.Handled("Vela chưa thấy ảnh nào trong máy.", actionTag = "photo_none")
        val opened = runCatching {
            app.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "image/*").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION))
        }.isSuccess
        return if (opened) ReflexOutcome.Handled("Đây là ảnh vừa chụp.", actionTag = "last_photo") else ReflexOutcome.PassToSystem2
    }

    private suspend fun ringer(mode: Ringer): ReflexOutcome {
        val am = app.getSystemService(AudioManager::class.java) ?: return ReflexOutcome.PassToSystem2
        val want = when (mode) { Ringer.Normal -> AudioManager.RINGER_MODE_NORMAL; Ringer.Vibrate -> AudioManager.RINGER_MODE_VIBRATE; Ringer.Silent -> AudioManager.RINGER_MODE_SILENT }
        val label = when (mode) { Ringer.Normal -> "Đã bật chuông lại."; Ringer.Vibrate -> "Đã chuyển sang rung."; Ringer.Silent -> "Đã để im lặng." }
        if (am.ringerMode == want) return ReflexOutcome.Handled(label, actionTag = "ringer_same")
        runCatching { am.ringerMode = want }
        if (am.ringerMode != want) shell("cmd audio set-ringer-mode ${mode.name.uppercase()}")
        return if (am.ringerMode == want) ReflexOutcome.Handled(label, actionTag = "ringer")
        else ReflexOutcome.Handled("Máy chưa cho Vela đổi chế độ chuông. Bác vuốt thanh thông báo xuống để đổi nhé.", actionTag = "ringer_refused")
    }

    private fun lunar(dayOffset: Int): ReflexOutcome {
        val day = LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(dayOffset.toLong())
        val text = VietnameseLunarAndMath.formatLunarVi(day).removeSuffix(" Âm lịch")
        return ReflexOutcome.Handled("${if (dayOffset == 1) "Ngày mai" else "Hôm nay"} là $text âm lịch.", actionTag = "lunar")
    }
}

/** What "đọc màn hình" says: the first lines, at most about thirty seconds of speech. */
internal object ScreenSpeech {
    private const val MOST = 450

    fun read(lines: List<String>): String {
        val out = StringBuilder()
        for (l in lines) {
            val t = l.replace(Regex("""\s+"""), " ").trim().trimEnd('.')
            if (t.isEmpty() || t.all { !it.isLetterOrDigit() }) continue
            if (out.length + t.length > MOST) break
            if (out.isNotEmpty()) out.append(". ")
            out.append(t)
        }
        return if (out.isEmpty()) "" else "$out."
    }
}

private const val CALCULATOR_OPENS_MS = 4_000L
private const val KEY_MS = 110L
