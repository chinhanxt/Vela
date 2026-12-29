package com.wangzan101.mika.velahub.live

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.Intent
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.KeyEvent
import com.wangzan101.mika.MikaApp
import com.wangzan101.mika.cap.phone.MainDisplayAccessibilityScreen
import com.wangzan101.mika.cap.phone.a11y.ScreenAccessibility
import com.wangzan101.mika.core.cap.phone.GesturePacing
import com.wangzan101.mika.core.reflex.live.Fill
import com.wangzan101.mika.core.reflex.live.LiveRoutes
import com.wangzan101.mika.core.reflex.live.LiveScreen
import com.wangzan101.mika.core.reflex.live.LiveStep
import com.wangzan101.mika.core.reflex.live.LiveSteps
import com.wangzan101.mika.core.reflex.live.LiveTrail
import com.wangzan101.mika.core.safety.gate.IrrevAction
import com.wangzan101.mika.core.screen.uistate.ActionResult
import com.wangzan101.mika.core.screen.uistate.AppAccessScreenPort
import com.wangzan101.mika.core.screen.uistate.ScreenBox
import com.wangzan101.mika.core.screen.uistate.ScreenPort
import com.wangzan101.mika.core.screen.uistate.ScreenSnapshot
import com.wangzan101.mika.core.screen.uistate.UiElement
import com.wangzan101.mika.core.screen.uistate.Verification
import com.wangzan101.mika.reflex.VietnameseAppCatalog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** What became of some steps: [told] goes back to the server as it is. */
internal data class HandsDone(val told: String, val failed: Boolean)

/** What the person said last, and what Vela had said before that: only this decides about sending, deleting, ordering. */
internal data class Consent(val heard: String, val asked: String)

/**
 * Vela's fingers during a live talk. Every step is looked for on the screen as it is now, done, and checked; the first one
 * that does not come out ends the row, and what the screen shows then is told, so the server never has to guess and never
 * claims what did not happen.
 */
internal class LiveHands(private val app: MikaApp) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val stage get() = app.stage
    private class Eyes(val main: MainDisplayAccessibilityScreen, val port: ScreenPort)
    /** [told]: what the screen shows is said in [why] already. */
    private class Stop(val why: String, val told: Boolean = false) : Exception(why)

    /** After the phone has restarted Vela its hands come back a few seconds later than its voice. */
    suspend fun awake(): ScreenAccessibility? = ScreenAccessibility.instance.value ?: run {
        val on = Settings.Secure.getString(app.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
        if (app.packageName in on) withTimeoutOrNull(HANDS_MS) { ScreenAccessibility.instance.first { it != null } } else null
    }

    private suspend fun eyes(): Eyes {
        val a11y = awake() ?: throw Stop("Quyền Trợ năng của Vela đang tắt nên chưa bấm được màn hình. Nhờ người dùng bật trong Cài đặt.")
        if (app.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true) throw Stop("Điện thoại đang khoá. Nhờ người dùng mở khoá.")
        @Suppress("DEPRECATION")
        val m = android.util.DisplayMetrics().also { app.getSystemService(android.hardware.display.DisplayManager::class.java).getDisplay(android.view.Display.DEFAULT_DISPLAY).getRealMetrics(it) }
        val main = MainDisplayAccessibilityScreen(a11y, m.widthPixels, m.heightPixels, app.appAccess, GesturePacing.Instant)
        val port = AppAccessScreenPort(
            main, app.appAccess, packages = { main.accessPackages() }, protectedUi = { app.appAccess.sensitiveUi }, ownPackage = app.packageName,
            windowToken = { ScreenAccessibility.windowGeneration() },
        )
        return Eyes(main, port)
    }

    /** What stands on the screen now. */
    suspend fun look(): HandsDone = guarded { e -> HandsDone(described(e, e.port.snapshot()), false) }

    private val trail = LiveTrail(SystemClock::elapsedRealtime)
    private val routes by lazy { LiveRoutes(app.memory.screenMaps()) }
    /** The last press and the page it was made on; where it led is written down with the next look at the screen. */
    private var step: Triple<String, ScreenSnapshot, UiElement>? = null

    private suspend fun learn(e: Eyes, now: ScreenSnapshot) {
        val (pkg, from, on) = step ?: return
        step = null
        val at = top(e)
        scope.launch(Dispatchers.IO) { runCatching { synchronized(routes) { routes.walked(pkg, from, on, now, at) } }.onFailure { Log.w(TAG, "way not kept: ${it.javaClass.simpleName}") } }
    }

    /** Vela itself and the home screen are no place to come back to. */
    private fun leaving(pkg: String?) { if (pkg != null && pkg != app.packageName && pkg != home) trail.leaving(pkg) }
    /** A row was left undone that "làm tiếp đi" can go on with. */
    val left: Boolean get() = trail.left() != null
    private val home by lazy { app.packageManager.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)?.activityInfo?.packageName }

    suspend fun go(asked: List<LiveStep>, consent: Consent, expect: String? = null): HandsDone = guarded { e ->
        // "làm tiếp đi": the rest of the row before, in the app it was in
        val rest = if (asked.firstOrNull() == LiveStep.GoOn) trail.left() ?: throw Stop("không có việc nào đang dở. Hỏi người dùng muốn làm gì") else null
        val steps = if (rest != null) rest.steps + asked.drop(1) else asked
        if (rest?.app != null && rest.steps.first() !is LiveStep.Open && top(e) != rest.app) { bring(rest.app!!, cold = false); arrived(e, rest.app!!) }
        val until = SystemClock.uptimeMillis() + ROW_MS
        val done = ArrayList<String>()
        var trouble: String? = null
        var told = false
        guiding?.cancel()
        val shown = visible(steps)
        var at = 0
        try { for (s in steps) {
            at = done.size
            if (SystemClock.uptimeMillis() > until) { trouble = "hết giờ trước bước «${said(s)}»"; break }
            gate()
            val t0 = SystemClock.uptimeMillis()
            if (shown) stage.acting(said(s).replaceFirstChar(Char::uppercase))
            trouble = try { step(e, s, consent); null } catch (x: Stop) { told = x.told; x.why }
            Log.i(TAG, "step ${s.javaClass.simpleName} ${if (trouble == null) "done" else "stopped"} in ${SystemClock.uptimeMillis() - t0} ms")
            if (trouble != null) break
            done += pressed?.takeIf { s is LiveStep.Tap || s is LiveStep.Beside }?.let { "bấm «$it»" } ?: said(s)
            if (s is LiveStep.Point) {
                val all = steps.filterIsInstance<LiveStep.Point>()
                guiding = scope.launch { guide(all) }
                return@guarded HandsDone("Đã làm: ${done.joinToString("; ")}. Bảo người dùng bấm vào chỗ khoanh cam${if (all.size > 1) ", bấm xong sẽ khoanh chỗ kế tiếp" else ""}.", false)
            }
            at = done.size
        } } finally {
            val end = runCatching { top(e) }.getOrNull()
            trail.stopped(steps, at, end?.takeIf { it != app.packageName })
            leaving(end) // the person may go home by hand and ask to come back here
            if (kotlinx.coroutines.currentCoroutineContext()[Job]?.isCancelled == true) stage.stopped() else stage.acting(null)
        }
        // after a press the page has been waited for already
        if (trouble == null) settle(e, if (steps.last().let { it is LiveStep.Open || it == LiveStep.Home || it == LiveStep.Back || it == LiveStep.Enter }) SETTLE_MS else SETTLED_MS)
        // what was to be seen is looked for before anybody says that it is done
        val doubt = if (trouble == null && expect != null && !seen(e, expect)) "Chưa thấy «${expect.take(40)}» như dự đoán, chỉ nói điều đang hiện. " else ""
        val screen = if (told) "" else runCatching { e.port.snapshot().let { learn(e, it); described(e, it) } }.onFailure { if (it is CancellationException) throw it }.getOrDefault("")
        val did = if (done.isEmpty()) "" else "Đã làm: ${done.joinToString("; ")}. "
        if (trouble == null) HandsDone(did + doubt + screen, false) else HandsDone("${did}CHƯA XONG: $trouble. $screen", true)
    }

    private suspend fun seen(e: Eyes, words: String): Boolean {
        val until = SystemClock.uptimeMillis() + SEEN_MS
        while (true) {
            if (LiveScreen.shows(e.port.snapshot(), words)) return true
            if (SystemClock.uptimeMillis() >= until) return false
            e.port.awaitChange(POLL_MS)
        }
    }

    private suspend fun arrived(e: Eyes, pkg: String) {
        val until = SystemClock.uptimeMillis() + OPEN_MS
        while (top(e) != pkg) { if (SystemClock.uptimeMillis() > until) throw Stop("đã gọi mở lại ứng dụng nhưng nó chưa hiện lên"); delay(POLL_MS) }
    }

    private suspend fun guarded(block: suspend (Eyes) -> HandsDone): HandsDone = try {
        block(eyes())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Stop) {
        HandsDone(e.why, true)
    } catch (e: Exception) {
        // an app the person has closed to Vela, or a page that must not be read
        Log.w(TAG, "screen not usable: ${e.javaClass.simpleName}")
        HandsDone("Màn hình này Vela không được phép xem hay bấm. Nhờ người dùng tự làm.", true)
    }

    /** The app opened by the step before this one: what was last looked at in it may still be showing. */
    private var fresh: String? = null

    /** What was really pressed, which may say more than what was asked for: "Màn hình khóa" for "Màn hình". */
    private var pressed: String? = null

    private suspend fun step(e: Eyes, s: LiveStep, consent: Consent) {
        pressed = null
        if (s !is LiveStep.Tap && s !is LiveStep.Type) fresh = null
        if (s !is LiveStep.Open && s != LiveStep.Home && s != LiveStep.Wait && top(e) == app.packageName) throw Stop("đang ở màn hình của Vela, phải mở ứng dụng trước")
        when (s) {
            is LiveStep.Open -> open(e, s.app)
            is LiveStep.Tap -> tap(e, s, consent)
            is LiveStep.Type -> type(e, s)
            is LiveStep.Beside -> beside(e, s, consent)
            is LiveStep.Drag -> drag(e, s, consent)
            is LiveStep.Point -> circled(e, s).let { (_, on) -> if (LiveScreen.never(on)) throw Stop(NEVER.format(on.name.take(40))) }
            LiveStep.GoOn -> throw Stop("làm tiếp phải đứng đầu, một mình")
            LiveStep.Before -> {
                val was = trail.before(top(e)) ?: throw Stop("chưa nhớ chỗ nào trước đó")
                leaving(top(e))
                if (!bring(was.app, cold = false)) throw Stop("không mở lại được ứng dụng lúc nãy")
                arrived(e, was.app)
            }
            LiveStep.Enter -> {
                val now = e.port.snapshot()
                if (LiveScreen.enterSends(now) && !LiveScreen.allowed(IrrevAction.send, consent.heard, consent.asked)) throw Stop(ask("gửi"))
                check(e.port.pressKey(KeyEvent.KEYCODE_ENTER), "enter")
            }
            is LiveStep.Scroll -> check(e.port.scroll(null, null, s.down), "cuộn")
            LiveStep.Back -> check(e.port.back(), "quay lại")
            LiveStep.Home -> { ScreenAccessibility.instance.value?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME); settle(e) }
            LiveStep.Wait -> delay(WAIT_MS)
        }
        if (s !is LiveStep.Open) fresh = null
    }

    /** Opened is what is in front, not what was started: some phones refuse to let another app come up. */
    private suspend fun open(e: Eyes, name: String) {
        val before = top(e)
        leaving(before)
        val pkg = VietnameseAppCatalog.packageOf(app, name)
        if (pkg != null) bring(pkg, cold = pkg == SETTINGS) else when (val r = VietnameseAppCatalog.launch(app, name)) {
            is VietnameseAppCatalog.LaunchResult.OpenedStoreFallback -> throw Stop("${r.displayName} chưa được cài, đã mở trang tải về")
            is VietnameseAppCatalog.LaunchResult.NotFound -> throw Stop("máy không có ứng dụng «$name»")
            else -> Unit
        }
        val until = SystemClock.uptimeMillis() + OPEN_MS
        var closed = 0L
        while (SystemClock.uptimeMillis() < until) {
            val open = e.main.accessPackages()
            val now = open.firstOrNull()
            // the phone hides its own questions about permissions from every helper, and Vela could not press them either
            if (open.isNotEmpty() && now == null) {
                if (closed == 0L) closed = SystemClock.uptimeMillis()
                if (SystemClock.uptimeMillis() - closed > HIDDEN_MS) throw Stop(HIDDEN)
            } else closed = 0L
            if (now != null && (now == pkg || pkg == null && now != app.packageName && now != before)) {
                // Settings would come back on the page somebody was last lost in, so they are always begun anew
                fresh = now.takeIf { it != SETTINGS }
                return
            }
            // "Cho phép Đồng hồ gửi thông báo?" the first time an app is opened: theirs to answer, not Vela's
            if (now?.endsWith(ASKS_PERMISSION) == true) throw Stop(HIDDEN)
            delay(POLL_MS)
        }
        // asked for by what it does ("máy ảnh"): it may have been in front all along
        if (pkg == null && before != app.packageName) return
        throw Stop("đã gọi mở $name nhưng nó chưa hiện lên")
    }

    /** Another app came to the front after [act], or something began to play: only then is it "opened". */
    suspend fun cameUp(act: suspend () -> HandsDone): HandsDone {
        val e = try { eyes() } catch (_: Stop) { return act() }
        val before = top(e)
        leaving(before)
        val told = act()
        if (told.failed) return told
        val until = SystemClock.uptimeMillis() + OPEN_MS
        while (SystemClock.uptimeMillis() < until) {
            val now = top(e)
            if (now != null && now != app.packageName && (now != before || before != app.packageName) || app.playsSomething()) return told
            delay(POLL_MS)
        }
        return HandsDone("Đã gọi mở nhưng chưa thấy hiện lên. ${if (e.main.accessPackages().let { it.isNotEmpty() && it[0] == null }) HIDDEN else "Nói thật là chưa mở được."}", true)
    }

    /** [cold]: from its first page, not from where somebody was in it last time. */
    private fun bring(pkg: String, cold: Boolean): Boolean {
        app.appAccess.current().denial(pkg)?.let { throw it }
        val from = ScreenAccessibility.instance.value ?: return false
        val go = from.packageManager.getLaunchIntentForPackage(pkg) ?: return false
        go.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (cold) go.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        return runCatching { from.startActivity(go) }.isSuccess
    }

    private suspend fun tap(e: Eyes, s: LiveStep.Tap, consent: Consent, again: Boolean = false) {
        val seen = LinkedHashSet<String>()
        fun look(now: ScreenSnapshot): LiveScreen.Found = LiveScreen.find(now, s.words, s.nth).also { if (it == LiveScreen.Found.None) seen += LiveScreen.names(now) }
        val pkg = top(e)
        var (now, hit) = await(e, FIND_MS, ::look)
        learn(e, now)
        if (hit == LiveScreen.Found.None && pkg != null && walk(e, pkg, now, s.words, consent)) await(e, FIND_MS, ::look).let { now = it.first; hit = it.second }
        val opened = fresh
        fresh = null
        if (hit == LiveScreen.Found.None && opened != null && bring(opened, cold = true)) {
            seen.clear()
            await(e, FIND_MS, ::look).let { now = it.first; hit = it.second }
        }
        // further down the page: a finger would look there too
        var more = 0
        while (hit == LiveScreen.Found.None && s.nth == null && more++ < LOOK_FURTHER) {
            if (now.elements.count { it.name.isNotBlank() } < FEW) byPicture(e, s, consent)?.let { return }
            if ((e.port.scroll(null, null, true) as? ActionResult.Ok)?.changed != true) break
            now = e.port.snapshot()
            hit = look(now)
        }
        if (hit == LiveScreen.Found.None) throw Stop("không thấy «${s.words}». Cả trang này chỉ có: ${seen.joinToString(" | ").take(700)}", told = true)
        val on = one(now, hit, s.words)
        if (top(e)?.endsWith(ASKS_PERMISSION) == true) throw Stop(HIDDEN)
        permitted(now, on, consent)
        if (!s.hold && LiveScreen.already(now, on)) { remember(now, on); return }
        val r = if (s.hold) e.port.longPressRef(on.ref, now.snapshotId, HOLD_MS) else e.port.tapRef(on.ref, now.snapshotId)
        if ((r as? ActionResult.Failed)?.reason == "ref_expired" && !again) {
            // it moved or became something else while the light was on its way: looked for once more, from the beginning
            settle(e)
            return tap(e, s, consent, again = true)
        }
        val still = (r as? ActionResult.Ok)?.changed == false && LiveScreen.find(e.port.snapshot(), s.words, s.nth).let { it is LiveScreen.Found.One && LiveScreen.already(e.port.snapshot(), it.e) }
        if (!still && !on.clickable && (r as? ActionResult.Ok)?.changed == false) throw Stop("«${on.name.take(40)}» đang hiện trên trang này rồi và bấm vào không có gì đổi, có lẽ đã ở đúng chỗ")
        if (!still) check(r, "bấm «${on.name.take(40)}»")
        remember(now, on)
        if (pkg != null && (r as? ActionResult.Ok)?.changed == true) step = Triple(pkg, now, on)
    }

    /** Goes the way that has led to [words] before. False when there is none, or it did not come out: then the page is searched as ever. */
    private suspend fun walk(e: Eyes, pkg: String, from: ScreenSnapshot, words: String, consent: Consent): Boolean {
        val way = runCatching { synchronized(routes) { routes.way(pkg, from, words) } }.getOrNull() ?: return false
        Log.i(TAG, "known way: ${way.size} presses")
        for (name in way) {
            val (now, hit) = await(e, FIND_MS) { LiveScreen.find(it, name) }
            val on = (hit as? LiveScreen.Found.One)?.e
            val r = on?.let { permitted(now, it, consent); e.port.tapRef(it.ref, now.snapshotId) }
            if ((r as? ActionResult.Ok)?.changed != true) { runCatching { synchronized(routes) { routes.missed(pkg, now, name) } }; return false }
        }
        return true
    }

    private class Pressed(val bounds: List<Int>, val names: Set<String>, val at: Long)
    /** What was pressed last, for "không, cái ở trên kia". */
    private var last: Pressed? = null

    private fun remember(now: ScreenSnapshot, on: UiElement) {
        pressed = on.name.trim().take(40)
        last = Pressed(on.bounds, LiveScreen.names(now).toSet(), SystemClock.uptimeMillis())
    }

    /** The neighbour of the button pressed last. When that one opened another page, back to the first. */
    private suspend fun beside(e: Eyes, s: LiveStep.Beside, consent: Consent) {
        val was = last?.takeIf { SystemClock.uptimeMillis() - it.at < LAST_MS } ?: throw Stop("chưa bấm nút nào trước đó, hỏi người dùng muốn bấm chữ gì")
        var now = e.port.snapshot()
        if (LiveScreen.names(now).count { it in was.names } * 2 < was.names.size) {
            check(e.port.back(), "quay lại")
            now = e.port.snapshot()
        }
        val on = (LiveScreen.beside(now, was.bounds, s.side) as? LiveScreen.Found.One)?.e ?: throw Stop("không thấy nút nào ở phía đó")
        permitted(now, on, consent)
        check(e.port.tapRef(on.ref, now.snapshotId), "bấm «${on.name.take(40)}»")
        remember(now, on)
    }

    private suspend fun drag(e: Eyes, s: LiveStep.Drag, consent: Consent) {
        val (now, hit) = await(e, FIND_MS) { LiveScreen.find(it, s.from) }
        val from = one(now, hit, s.from)
        val to = s.to?.let { one(now, LiveScreen.find(now, it), it) }
        permitted(now, from, consent)
        if (LiveScreen.slideToPay(from)) throw Stop("đây là nút trượt để trả tiền hoặc đặt hàng, Vela không kéo thay. Nhờ người dùng tự xem lại và tự kéo")
        if (to == null && !s.hold && LiveScreen.sweeps(from, s.dir, now.elements) && !LiveScreen.allowed(IrrevAction.delete, consent.heard, consent.asked)) throw Stop("kéo cả hàng này sang bên có thể làm mất nó, ${ask("xoá")}")
        if (to != null) {
            permitted(now, to, consent)
            if (BIN.containsMatchIn(LiveSteps.fold(to.name)) && !LiveScreen.allowed(IrrevAction.delete, consent.heard, consent.asked)) throw Stop(ask("xoá"))
        }
        val (a, b) = LiveScreen.dragPath(from.bounds, to?.bounds, s.dir, gently = LiveScreen.loud(from.name))
        fun px(p: Pair<Int, Int>) = p.first * (now.width - 1) / 999 to p.second * (now.height - 1) / 999
        val (x1, y1) = px(a)
        val (x2, y2) = px(b)
        check(if (s.hold) e.main.holdDrag(x1, y1, x2, y2, PICK_UP_MS, CARRY_MS) else e.port.swipe(x1, y1, x2, y2, DRAG_MS), "kéo «${from.name.take(40)}»")
    }

    private suspend fun circled(e: Eyes, s: LiveStep.Point): Pair<ScreenSnapshot, UiElement> {
        val (now, hit) = await(e, FIND_MS) { LiveScreen.find(it, s.words, s.nth) }
        return now to one(now, hit, s.words)
    }

    private var guiding: Job? = null

    /** Nothing goes on, neither pressing nor showing. */
    fun rest() {
        guiding?.cancel()
        stage.stopped()
    }

    /** Asked before every step: waits while somebody is speaking and it is not clear yet whether they mean Vela. */
    var gate: suspend () -> Unit = {}

    /** An app the person has named while still talking comes up already ([com.wangzan101.mika.core.reflex.live.EarlyStart]). */
    suspend fun early(pkg: String): Boolean {
        if (app.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true) return false
        val e = try { eyes() } catch (_: Stop) { return false }
        return top(e) != pkg && runCatching { bring(pkg, cold = false) }.getOrDefault(false)
    }

    /** Circles one button after another, each until the person has pressed it. Whatever goes wrong only ends the showing. */
    private suspend fun guide(points: List<LiveStep.Point>) {
        try {
            for ((i, p) in points.withIndex()) {
                val e = eyes()
                val (now, on) = if (i == 0) circled(e, p) else await(e, NEXT_MARK_MS) { LiveScreen.find(it, p.words, p.nth) }.let { (n, h) -> n to one(n, h, p.words) }
                if (LiveScreen.never(on)) return
                var at = on.bounds
                stage.point(box(now, at))
                val until = SystemClock.uptimeMillis() + (com.wangzan101.mika.velahub.orb.StageMotion.MARK_S * 1_000).toLong()
                while (true) {
                    delay(LOOK_MS)
                    if (SystemClock.uptimeMillis() > until) return
                    val s = e.port.snapshot()
                    val f = (LiveScreen.find(s, p.words, p.nth) as? LiveScreen.Found.One)?.e
                    if (f == null || f.states != on.states) break
                    // the page was moved with a finger: the circle goes along
                    if (f.bounds != at) { at = f.bounds; stage.point(box(s, at)) }
                }
                Log.i(TAG, "the person pressed what was circled, ${i + 1} of ${points.size}")
                stage.point(null)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.i(TAG, "showing ended: ${e.javaClass.simpleName}")
        } finally {
            stage.point(null)
        }
    }

    private fun box(s: ScreenSnapshot, b: List<Int>) = ScreenBox(b[0] * s.width / 999, b[1] * s.height / 999, b[2] * s.width / 999, b[3] * s.height / 999)

    /** Pages drawn as one picture have no buttons to find; their words can still be read off it. */
    private suspend fun byPicture(e: Eyes, s: LiveStep.Tap, consent: Consent): Unit? {
        if (s.hold) return null
        val lines = e.port.readVisibleText().orEmpty().filter { it.bounds.size == 4 }
        if (lines.isEmpty()) return null
        val now = ScreenSnapshot("ocr", "", lines.mapIndexed { i, l -> UiElement("@o$i", "Text", l.text, 0, 0, l.bounds, null, true, false, false) }, e.main.screenWidth, e.main.screenHeight)
        val on = (LiveScreen.find(now, s.words) as? LiveScreen.Found.One)?.e ?: return null
        permitted(now, on, consent)
        check(e.port.tapXY((on.bounds[0] + on.bounds[2]) * (now.width - 1) / 1998, (on.bounds[1] + on.bounds[3]) * (now.height - 1) / 1998), "bấm «${on.name.take(40)}»")
        return Unit
    }

    private suspend fun type(e: Eyes, s: LiveStep.Type) {
        val (now, hit) = await(e, FIND_MS) { LiveScreen.field(it, s.into) }
        val box = when (hit) {
            is LiveScreen.Found.One -> hit.e
            is LiveScreen.Found.Several -> throw Stop("có ${hit.e.size} ô nhập, cần nói rõ gõ vào ô nào")
            LiveScreen.Found.None -> throw Stop("chưa thấy ô nào để gõ, có thể phải bấm vào ô tìm kiếm trước")
        }
        if (box.secret) throw Stop("đây là ô mật khẩu, người dùng phải tự gõ")
        val there = LiveScreen.occupied(box)
        if (there != null && LiveSteps.fold(there) == LiveSteps.fold(s.text)) return
        if (there != null && s.fill == Fill.Empty) throw Stop("ô này đang có sẵn chữ «${there.take(60)}». Hỏi người dùng muốn thay hay viết thêm, rồi dùng gõ thay hoặc gõ thêm")
        val r = e.port.typeText(box.ref, now.snapshotId, if (there != null && s.fill == Fill.Append) "$there ${s.text}" else s.text)
        check(r, "gõ chữ")
        if ((r as? ActionResult.Ok)?.verification == Verification.MISMATCH) throw Stop("ô nhập không nhận đúng chữ vừa gõ")
    }

    private fun one(now: ScreenSnapshot, hit: LiveScreen.Found, words: String): UiElement = when (hit) {
        is LiveScreen.Found.One -> hit.e
        is LiveScreen.Found.Several -> throw Stop(
            "có ${hit.e.size} chỗ ghi «$words»: " + hit.e.take(4).mapIndexed { i, x -> "thứ ${i + 1}${LiveScreen.near(now, x)?.let { n -> " cạnh «$n»" }.orEmpty()}" }.joinToString(", ") + ". Nói rõ thứ mấy, hoặc hỏi người dùng",
        )
        LiveScreen.Found.None -> throw Stop("không thấy «$words» trên màn hình")
    }

    private fun permitted(now: ScreenSnapshot, on: UiElement, consent: Consent) {
        if (LiveScreen.never(on)) throw Stop(NEVER.format(on.name.take(40)))
        val danger = LiveScreen.danger(now, on)
        if (danger == null || LiveScreen.allowed(danger, consent.heard, consent.asked)) return
        throw Stop(when (danger) {
            IrrevAction.pay -> "đây là bước trả tiền, Vela không bấm thay. Nhờ người dùng tự xem lại và tự bấm"
            IrrevAction.delete -> ask("xoá")
            IrrevAction.order -> ask("đặt mua")
            else -> ask("gửi")
        })
    }

    private fun ask(what: String) = "chưa được phép $what. Hỏi người dùng có muốn $what không, họ đồng ý rồi mới làm lại"

    /** Looks again until there is something, as pages take a moment to fill. */
    private suspend fun await(e: Eyes, ms: Long, seek: (ScreenSnapshot) -> LiveScreen.Found): Pair<ScreenSnapshot, LiveScreen.Found> {
        val until = SystemClock.uptimeMillis() + ms
        var still = 0
        while (true) {
            val now = e.port.snapshot()
            val hit = seek(now)
            // a full page on which nothing moves any more is not going to bring it by itself
            if (hit != LiveScreen.Found.None || SystemClock.uptimeMillis() >= until || still >= STILL && now.elements.count { it.name.isNotBlank() } > FEW * 2) return now to hit
            if (e.port.awaitChange(POLL_MS)) still = 0 else still++
        }
    }

    private fun check(r: ActionResult, what: String) {
        when (r) {
            is ActionResult.Failed -> throw Stop(when (r.reason) {
                "user_touched_screen" -> "người dùng vừa tự chạm màn hình nên con dừng"
                "ref_expired" -> "nút vừa đổi chỗ nên chưa bấm"
                "target_covered" -> "nút đang bị thứ khác che nên chưa bấm"
                else -> "$what không được"
            })
            // nothing moved after the finger came down: said as it is, never taken for done
            is ActionResult.Ok -> if (r.changed == false && r.verification != Verification.MATCH) throw Stop("$what rồi mà màn hình không đổi")
        }
    }

    private suspend fun settle(e: Eyes, ms: Long = SETTLE_MS) { e.port.waitStable(ms) }

    private suspend fun top(e: Eyes): String? = e.main.accessPackages().firstOrNull()

    private suspend fun described(e: Eyes, s: ScreenSnapshot): String {
        val pkg = top(e)
        if (pkg == app.packageName) return "Đang ở màn hình của Vela."
        val name = pkg?.let { p -> runCatching { app.packageManager.run { getApplicationLabel(getApplicationInfo(p, 0)).toString() } }.getOrNull() }
        return LiveScreen.describe(s, name)
    }

    private fun said(s: LiveStep) = when (s) {
        is LiveStep.Open -> "mở ${s.app}"
        is LiveStep.Tap -> (if (s.hold) "giữ " else "bấm ") + "«${s.words}»"
        is LiveStep.Beside -> "bấm nút bên cạnh"
        is LiveStep.Drag -> "kéo «${s.from}»"
        is LiveStep.Point -> "khoanh «${s.words}»"
        is LiveStep.Type -> "gõ chữ"
        LiveStep.GoOn -> "làm tiếp"
        LiveStep.Before -> "quay lại chỗ lúc nãy"
        LiveStep.Enter -> "enter"
        is LiveStep.Scroll -> if (s.down) "cuộn xuống" else "cuộn lên"
        LiveStep.Back -> "quay lại"
        LiveStep.Home -> "về màn hình chính"
        LiveStep.Wait -> "chờ"
    }

    internal companion object {
        /** A row that only opens an app or goes home needs neither light nor dock. */
        fun visible(steps: List<LiveStep>): Boolean = steps.any { it !is LiveStep.Open && it != LiveStep.Home && it != LiveStep.Back && it != LiveStep.Wait }

        const val TAG = "VelaLive"
        const val NEVER = "nút «%s» có thể làm mất dữ liệu hoặc tiền, Vela không bao giờ bấm. Khuyên người dùng nhờ con cháu xem giúp"
        val BIN = Regex("\\b(thung rac|xoa|remove|delete|trash|go bo)\\b")
        const val LAST_MS = 60_000L
        const val PICK_UP_MS = 550L
        const val CARRY_MS = 700L
        const val DRAG_MS = 600L
        const val LOOK_MS = 300L
        const val NEXT_MARK_MS = 6_000L
        /** The server waits for an answer: what is not done by then is told as not done. */
        const val ROW_MS = 14_000L
        const val FIND_MS = 1_800L
        const val OPEN_MS = 4_500L
        const val SETTLE_MS = 900L
        const val SETTLED_MS = 250L
        const val SEEN_MS = 1_800L
        const val POLL_MS = 140L
        const val STILL = 4
        const val WAIT_MS = 1_200L
        const val HOLD_MS = 700L
        const val LOOK_FURTHER = 3
        /** With hardly any words on it the page is one picture. */
        const val FEW = 4
        const val SETTINGS = "com.android.settings"
        const val HIDDEN = "điện thoại đang hỏi quyền trên màn hình, Vela không được xem hay bấm hộp đó. Nhờ người dùng tự chọn Cho phép hoặc Không cho phép, xong thì nói lại"
        const val HANDS_MS = 6_000L
        const val HIDDEN_MS = 900L
        const val ASKS_PERMISSION = "permissioncontroller"
    }
}
