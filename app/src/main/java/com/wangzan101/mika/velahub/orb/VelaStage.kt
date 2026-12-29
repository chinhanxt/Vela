package com.wangzan101.mika.velahub.orb

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.view.Gravity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.wangzan101.mika.MikaApp
import com.wangzan101.mika.cap.phone.a11y.OverlayHost
import com.wangzan101.mika.cap.phone.a11y.OverlayPlacement
import com.wangzan101.mika.cap.phone.a11y.OverlayWindow
import com.wangzan101.mika.cap.phone.a11y.ScreenAccessibility
import com.wangzan101.mika.cap.phone.a11y.ScreenAccessibility.MainShot
import com.wangzan101.mika.core.agent.TaskState
import com.wangzan101.mika.core.screen.uistate.ScreenBox
import com.wangzan101.mika.ui.MainActivity
import com.wangzan101.mika.ui.theme.animationsOff
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToLong

/** What the dock says right now. */
internal data class DockView(val mood: OrbMood, val text: String, val need: VelaNeed? = null, val stoppable: Boolean = false)

/**
 * What people see while Vela works inside other apps: a light that travels to each place it touches, and a dock at the
 * bottom with the orb, one sentence and a large stop button. Both are accessibility overlays and exist only while needed.
 *
 * The person always comes first: a real touch anywhere holds the next action back ([awaitTurn]) until the screen has been
 * left alone for a moment. Screenshots taken for the model never contain these overlays ([clean]).
 */
class VelaStage(private val app: MikaApp) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    internal val motion = StageMotion()
    private var service: ScreenAccessibility? = null
    private var light: OverlayWindow? = null
    private var dock: OverlayWindow? = null
    private var linger: Job? = null
    private var imeTop: Int? = null
    private var seenEnd: String? = null
    private var openedFor: String? = null
    internal val talk get() = app.talk
    internal var view by mutableStateOf<DockView?>(null)
        private set
    internal var dockShown by mutableStateOf(false)
        private set

    /** When a real finger last touched the screen outside the dock. */
    @Volatile private var touchedAt = 0L
    @Volatile private var lastInjectedAt = 0L
    @Volatile private var lastShotAt = 0L

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    fun start() {
        scope.launch {
            combine(combine(app.taskState.velaWork(appNames(app)), app.foreground.visible, ScreenAccessibility.instance) { w, f, s -> Triple(w, f, s) }, line) { t, l -> t to l }
                .collect { (t, l) -> render(t.first, t.second, t.third, l) }
        }
        scope.launch {
            ScreenAccessibility.instance.flatMapLatest { it?.overlays()?.imeTop() ?: emptyFlow() }.distinctUntilChanged()
                .collectLatest { imeTop = it; place() }
        }
    }

    /** What the hands of a live talk are doing; null while they rest. */
    private val line = MutableStateFlow<String?>(null)

    /** A row of steps of the live talk: [text] stands in the dock while the hands move, null when they are done. From any thread. */
    fun acting(text: String?) { line.value = text }

    /** The hands were stopped: said in the dock for a moment before it goes. */
    fun stopped() {
        if (line.value == null) return
        line.value = "Đã dừng"
        scope.launch { delay(STOPPED_MS); line.compareAndSet("Đã dừng", null) }
    }

    private fun render(work: VelaWork, front: Boolean, a11y: ScreenAccessibility?, line: String?) {
        if (service !== a11y) {
            service = a11y
            light = null
            dock = null
        }
        val ended = work.ended
        // the main screen tells the ending itself
        if (front || a11y == null) {
            ended?.let { seenEnd = it.first }
            motion.unmark()
            hide(now = true)
            return
        }
        val need = work.need
        when {
            need is VelaNeed.Ask && !VelaEar.open -> {
                // a question needs an ear, and without one here the screen that listens has to come forward
                if (openedFor != need.key) { openedFor = need.key; openVela() }
            }
            need != null -> show(DockView(OrbMood.NeedsYou, need.text, need, stoppable = true))
            work.running -> show(DockView(OrbMood.Acting,
                work.line.takeUnless { service?.let { VelaDisplayPrefs.hidden(it) } == true }.orEmpty().ifEmpty { "Tôi đang làm, chờ một chút nhé" }, stoppable = true))
            line != null -> { live = true; show(DockView(OrbMood.Acting, line, stoppable = true)) }
            // the last step stays readable for a moment, and the next row may follow at once
            live -> { live = false; linger?.cancel(); linger = scope.launch { delay(LIVE_LINGER_MS); hide(now = false) } }
            ended != null && ended.first != seenEnd && dockShown -> {
                seenEnd = ended.first
                finish(ended.second)
            }
            !dockShown || linger?.isActive != true -> hide(now = false)
        }
    }

    private var live = false

    private fun finish(state: TaskState) {
        val text = when (state) {
            is TaskState.Succeeded -> plain(state.answer).ifBlank { "Xong rồi." }
            is TaskState.Failed -> "Tôi chưa làm được việc này."
            else -> "Đã dừng lại."
        }
        val hide = service?.let { VelaDisplayPrefs.hidden(it) } == true
        show(DockView(if (state is TaskState.Failed) OrbMood.Trouble else OrbMood.Speaking,
            if (hide && state is TaskState.Succeeded) VelaDisplayPrefs.SPOKEN else text))
        if (state is TaskState.Succeeded) {
            val a = service?.overlays()?.area()
            if (a != null) motion.bloom(a.width / 2f, a.height - a.insetBottom - 60f)
        }
        linger?.cancel()
        linger = scope.launch {
            motion.working(false)
            var said = text
            var outcome = state is TaskState.Succeeded
            // the conversation goes on right here: what is said next is the next request
            while (true) {
                val next = talk.afterword(said, outcome) ?: break
                outcome = false
                show(DockView(OrbMood.Thinking, next))
                said = talk.askBehind(next) ?: return@launch
                show(DockView(OrbMood.Speaking, if (hide) VelaDisplayPrefs.SPOKEN else said))
            }
            delay(LINGER_MS)
            hide(now = false)
        }
    }

    /** The dock is on the screen and says everything aloud: a notification popping up beside it would only ask twice. */
    val showing get() = dockShown

    private fun show(next: DockView) {
        val a11y = service ?: return
        if (next.stoppable) { linger?.cancel(); motion.working(true) }
        view = next
        val host = a11y.overlays()
        lightUp(host)
        if (dock?.isOpen != true) {
            dock = host.open(OverlayPlacement(Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL), onOutside = ::touched) { StageDock(this) }
            place()
        }
        light?.setVisible(true)
        dock?.setVisible(true)
        dockShown = true
    }

    private fun lightUp(host: OverlayHost) {
        if (light?.isOpen != true) {
            light = host.open(OverlayPlacement(Gravity.TOP or Gravity.START), touchable = false) { StageLight(this) }?.also {
                it.setFullScreen(true)
                it.fillContent()
            }
        }
    }

    /** Circles [at] for the person's own finger; null takes the circle away. Main thread. */
    internal fun point(at: ScreenBox?) {
        val host = service?.overlays()
        if (at == null || host == null) {
            motion.unmark()
            if (!dockShown) scope.launch { delay(EXIT_MS); if (!dockShown && motion.mark == null) { light?.close(); light = null } }
            return
        }
        lightUp(host)
        light?.setVisible(true)
        motion.mark(at.left.toFloat(), at.top.toFloat(), at.right.toFloat(), at.bottom.toFloat())
    }

    /** The exit plays inside the dock; [now] skips it, for when the Vela screen itself is already in front. */
    private fun hide(now: Boolean) {
        linger?.cancel()
        if (!dockShown && dock == null) return
        dockShown = false
        motion.rest()
        onTop = false
        // a circle outlives the dock: the person has yet to press
        val l = light.takeIf { now || motion.mark == null }
        val d = dock
        if (l != null) light = null
        dock = null
        if (now) { l?.close(); d?.close(); view = null }
        else scope.launch { delay(EXIT_MS); l?.close(); d?.close(); if (!dockShown) view = null }
    }

    private fun place() {
        val area = service?.overlays()?.area() ?: return
        val aboveKeyboard = imeTop?.let { area.height - it } ?: 0
        val density = (service as Context).resources.displayMetrics.density
        val gap = (DOCK_GAP_DP * density).toInt()
        dock?.setWidth(minOf(area.width, (DOCK_WIDTH_DP * density).toInt()))
        dock?.place(
            if (onTop) OverlayPlacement(Gravity.TOP or Gravity.CENTER_HORIZONTAL, 0, area.insetTop + gap)
            else OverlayPlacement(Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL, 0, maxOf(area.insetBottom, aboveKeyboard) + gap),
        )
    }

    /** The dock has moved out of the way of a button at the bottom. */
    private var onTop = false

    private fun makeRoom(x: Int, y: Int) {
        val area = service?.overlays()?.area() ?: return
        val density = (service as Context).resources.displayMetrics.density
        val r = (FINGER_DP * density).toInt()
        val top = BubbleRules.dockOnTop(ScreenBox(x - r, y - r, x + r, y + r), area.height, area.insetBottom, ((DOCK_HEIGHT_DP + DOCK_GAP_DP) * density).toInt())
        if (top != onTop) { onTop = top; place() }
    }

    /** [at]: when the finger came down, not when a busy phone got round to telling. */
    private fun touched(at: Long) {
        val host = service?.overlays() ?: return
        // our own taps are reported here too
        if (host.gesturesIsolated || ownTouch(at, lastInjectedAt)) return
        touchedAt = SystemClock.uptimeMillis()
    }

    internal fun stop() {
        talk.stopAll()
    }

    internal fun openVela() {
        runCatching {
            (service ?: app).startActivity(
                Intent(app as Context, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT),
            )
        }
    }

    // ---------- called by the screen driver, from any thread ----------

    private val performing: Boolean get() = dockShown && !animationsOff(app)

    /**
     * Waits until the person has left the screen alone for [QUIET_MS]; gives up after [YIELD_MAX_MS] so nothing hangs.
     * True when they used the screen since the last action: what was planned may no longer fit, so look again first.
     */
    suspend fun awaitTurn(): Boolean {
        val began = SystemClock.uptimeMillis()
        var told = false
        while (true) {
            val now = SystemClock.uptimeMillis()
            val left = touchedAt + QUIET_MS - now
            if (touchedAt == 0L || left <= 0 || now - began > YIELD_MAX_MS) break
            if (!told) {
                told = true
                withContext(Dispatchers.Main) { view = view?.copy(text = "Mời tự nhiên, tôi chờ.") }
            }
            delay(left.coerceAtMost(200L))
        }
        val used = touchedAt != 0L
        touchedAt = 0L
        return used
    }

    /** Flies to the target, out of whose way the dock goes. Takes [FLIGHT_MAX_MS] at most and nothing at all when animations are off. */
    suspend fun aim(x: Int, y: Int) {
        if (!performing) return
        val ms = withContext(Dispatchers.Main) {
            val far = if (motion.x.isNaN()) 0f else kotlin.math.hypot(x - motion.x, y - motion.y)
            val ms = flightMs(far, (app as Context).resources.displayMetrics.density)
            makeRoom(x, y)
            motion.glideTo(x.toFloat(), y.toFloat(), ms / 1000f)
            ms
        }
        delay(ms)
    }

    fun tapped(x: Int, y: Int) = play { tap(x.toFloat(), y.toFloat()) }
    fun held(x: Int, y: Int, ms: Long) = play { hold(x.toFloat(), y.toFloat(), ms) }
    fun swiped(points: List<Pair<Int, Int>>, ms: Long) = play { drag(points.map { it.first.toFloat() to it.second.toFloat() }, ms) }
    fun scrolled(left: Int, top: Int, right: Int, bottom: Int, down: Boolean) =
        play { scroll(left.toFloat(), top.toFloat(), right.toFloat(), bottom.toFloat(), down) }
    fun typed(left: Int, top: Int, right: Int, bottom: Int) = play { typing(left.toFloat(), top.toFloat(), right.toFloat(), bottom.toFloat()) }
    fun injected() { lastInjectedAt = SystemClock.uptimeMillis() }

    /** A new run on the person's screen starts with a clean slate: earlier touches were not made during it. */
    fun forgetTouches() { touchedAt = 0L }

    private fun play(block: StageMotion.() -> Unit) {
        lastInjectedAt = SystemClock.uptimeMillis()
        if (performing) scope.launch { motion.block() }
    }

    /**
     * A screenshot without Vela's own light, dock and listening pill in it. They vanish for a few frames only: the system refuses
     * screenshots that follow each other too closely, so that pause is sat out before hiding, not while hidden.
     */
    suspend fun clean(shoot: suspend () -> MainShot): MainShot {
        val spare = lastShotAt + SHOT_GAP_MS - SystemClock.uptimeMillis()
        if (spare > 0) delay(spare)
        try {
            return withContext(Dispatchers.Main) {
                val bar = dock?.takeIf { it.isOpen }
                val glow = light?.takeIf { it.isOpen && (motion.alive || motion.aura > 0f) }
                val pill = ListeningPill.shown
                val bare: suspend () -> MainShot = { if (glow == null) shoot() else glow.hiddenWhile(shoot) }
                val unlit: suspend () -> MainShot = { if (pill == null) bare() else pill.hiddenWhile(bare) }
                if (bar == null) unlit() else bar.hiddenWhile(unlit)
            }
        } finally {
            lastShotAt = SystemClock.uptimeMillis()
        }
    }

    internal companion object {
        private const val FLIGHT_MIN_MS = 72f
        private const val FLIGHT_MS_PER_DP = .11f
        private const val FLIGHT_MAX_MS = 148L

        /** Farther takes a little longer; quick enough that nobody waits for it (Freedive's PipCursor, MIT). */
        fun flightMs(farPx: Float, density: Float): Long = (FLIGHT_MIN_MS + farPx / density * FLIGHT_MS_PER_DP).roundToLong().coerceAtMost(FLIGHT_MAX_MS)

        private const val LIVE_LINGER_MS = 900L
        private const val STOPPED_MS = 700L
        private const val FINGER_DP = 24
        private const val DOCK_HEIGHT_DP = 96
        const val EXIT_MS = 260L
        private const val QUIET_MS = 1_800L
        private const val YIELD_MAX_MS = 60_000L
        private const val OWN_TOUCH_MS = 700L
        /** Vela's own press comes back as a touch: at once or a little later, never well before it was sent. */
        internal fun ownTouch(at: Long, injected: Long): Boolean = at - injected in -100L..OWN_TOUCH_MS
        private const val LINGER_MS = 1_400L
        private val SHOT_GAP_MS = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) 350L else 1_020L
        private const val DOCK_GAP_DP = 14
        private const val DOCK_WIDTH_DP = 484

        fun of(context: Context): VelaStage? = (context.applicationContext as? MikaApp)?.stage
    }
}
