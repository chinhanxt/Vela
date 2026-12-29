package com.wangzan101.mika.cap.phone

import android.accessibilityservice.AccessibilityService
import android.app.AlarmManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.Display
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.wangzan101.mika.cap.phone.a11y.AndroidScreen
import com.wangzan101.mika.cap.phone.a11y.CalendarBulkWriter
import com.wangzan101.mika.cap.phone.a11y.ChangeWait
import com.wangzan101.mika.cap.phone.a11y.ClickFallback
import com.wangzan101.mika.cap.phone.a11y.NodeEntry
import com.wangzan101.mika.cap.phone.a11y.NodeIds
import com.wangzan101.mika.cap.phone.a11y.NodeSnapshot
import com.wangzan101.mika.cap.phone.a11y.PhoneOcr
import com.wangzan101.mika.cap.phone.a11y.ScreenAccessibility
import com.wangzan101.mika.cap.phone.a11y.ScreenReader
import com.wangzan101.mika.cap.phone.a11y.SplashButtons
import com.wangzan101.mika.cap.phone.a11y.SplashScan
import com.wangzan101.mika.cap.phone.a11y.SystemPickers
import com.wangzan101.mika.cap.phone.a11y.WheelDriver
import com.wangzan101.mika.cap.phone.a11y.breadthFirst
import com.wangzan101.mika.cap.phone.a11y.launchableApps
import com.wangzan101.mika.cap.phone.a11y.selfAndAncestors
import com.wangzan101.mika.cap.phone.a11y.snapshotId
import com.wangzan101.mika.cap.phone.shell.SystemIntents
import com.wangzan101.mika.core.cap.phone.GesturePacing
import com.wangzan101.mika.core.cap.phone.TypingPacing
import com.wangzan101.mika.core.device.access.AppAccessPolicy
import com.wangzan101.mika.core.device.access.AppAccessState
import com.wangzan101.mika.core.screen.uistate.ActionResult
import com.wangzan101.mika.core.screen.uistate.Aimed
import com.wangzan101.mika.core.screen.uistate.ClearSpot
import com.wangzan101.mika.core.screen.uistate.ScreenBox
import com.wangzan101.mika.core.screen.uistate.TargetCheck
import com.wangzan101.mika.cap.phone.a11y.AppSwitch
import com.wangzan101.mika.core.screen.uistate.BackAffordance
import com.wangzan101.mika.core.screen.uistate.DEFAULT_SWIPE_MS
import com.wangzan101.mika.core.screen.uistate.LaunchChoice
import com.wangzan101.mika.core.screen.uistate.LaunchChooser
import com.wangzan101.mika.core.screen.uistate.PressKeys
import com.wangzan101.mika.core.screen.uistate.RELOCATE_MAX_SHIFT
import com.wangzan101.mika.core.screen.uistate.Relocation
import com.wangzan101.mika.core.screen.uistate.ScreenCheck
import com.wangzan101.mika.core.screen.uistate.ScreenDiagnosis
import com.wangzan101.mika.core.screen.uistate.ScreenEvent
import com.wangzan101.mika.core.screen.uistate.ScreenFacts
import com.wangzan101.mika.core.screen.uistate.ScreenPort
import com.wangzan101.mika.core.screen.uistate.ScreenSnapshot
import com.wangzan101.mika.core.screen.uistate.SkipScan
import com.wangzan101.mika.core.screen.uistate.SplashMemory
import com.wangzan101.mika.core.screen.uistate.SystemAction
import com.wangzan101.mika.core.screen.uistate.SystemActionResult
import com.wangzan101.mika.core.screen.uistate.TextField
import com.wangzan101.mika.core.screen.uistate.UiTreeNode
import com.wangzan101.mika.core.screen.uistate.UnseenField
import com.wangzan101.mika.core.screen.uistate.Verification
import com.wangzan101.mika.core.screen.uistate.VisibleTextLine
import com.wangzan101.mika.core.screen.uistate.WheelOutcome
import com.wangzan101.mika.core.screen.uistate.normalize
import com.wangzan101.mika.core.screen.uistate.relocate
import com.wangzan101.mika.core.screen.uistate.typeAndVerify
import com.wangzan101.mika.core.screen.visual.FrameGrid
import com.wangzan101.mika.core.tool.StepTimer
import com.wangzan101.mika.media.ShareableFile
import com.wangzan101.mika.velahub.orb.VelaStage
import java.io.ByteArrayOutputStream
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 无需无线调试配对或特权助手的主屏无障碍 [ScreenPort] 实现:
 * 当设备尚未配对内置助手、但用户已开启 [ScreenAccessibility] 时,直接在 [Display.DEFAULT_DISPLAY] 上读屏、截图、
 * 注入无障碍手势、用 API 33+ 无障碍输入法直写越南语 UTF-8 文本,以及通过标准 `Intent` 打开应用与深链。
 */
class MainDisplayAccessibilityScreen(
    internal val a11y: ScreenAccessibility,
    internal val screenWidth: Int,
    internal val screenHeight: Int,
    override val appAccess: AppAccessPolicy = AppAccessPolicy.ALLOW,
    private val pacing: GesturePacing = GesturePacing.human(),
    private val typing: (String?) -> TypingPacing = { TypingPacing.Instant },
    private val shareAudioFile: (suspend (path: String) -> ShareableFile?)? = null,
    private val shareImageFile: (suspend (path: String) -> ShareableFile?)? = null,
    private val shareVideoFile: (suspend (path: String) -> ShareableFile?)? = null,
) : ScreenPort {

    private val displayId = Display.DEFAULT_DISPLAY
    private val ids = NodeIds()

    @Volatile private var targetPackage: String? = null
    @Volatile private var chooserPackage: String? = null
    @Volatile private var lastProtected: Boolean = false
    @Volatile private var lastProtectedPackage: String? = null

    private val activeA11y: ScreenAccessibility get() = ScreenAccessibility.instance.value ?: a11y
    private val systemPickers: Set<String> by lazy { SystemPickers.resolve(activeA11y.packageManager) }
    private val settingsPackage: String? by lazy { SystemPickers.settingsPackage(activeA11y.packageManager) }
    private val systemPackages = java.util.concurrent.ConcurrentHashMap<String, Boolean>()

    private val splash = SplashScan(
        windows = { windows() },
        size = { screenWidth to screenHeight },
        clickNode = { click(it) },
    )

    private val stage: VelaStage? get() = VelaStage.of(activeA11y)

    /** Foreground mode: everything here happens on the screen the user is looking at. */
    override val actsOnUserScreen: Boolean get() = true

    init {
        // touches from before this run (another task, the person starting this one) are not "the person stepped in"
        stage?.forgetTouches()
    }

    private suspend fun shoot(): ScreenAccessibility.MainShot {
        val service = activeA11y
        return stage?.clean { service.takeMainScreenshot() } ?: service.takeMainScreenshot()
    }

    /** The person came first: after they used the screen themselves, the planned step may no longer fit what is there. */
    private suspend fun yielded(): ActionResult.Failed? =
        if (stage?.awaitTurn() == true) ActionResult.Failed("user_touched_screen", USER_TOUCHED) else null

    /** Vela's light travels to the spot during the pause a finger would take anyway, so showing it costs little time. */
    private suspend fun approach(x: Int, y: Int) {
        val began = SystemClock.uptimeMillis()
        stage?.aim(x, y)
        val left = pacing.approach() - (SystemClock.uptimeMillis() - began)
        if (left > 0) delay(left)
    }

    private fun windows(): List<AccessibilityWindowInfo> = activeA11y.windowsOn(displayId)
    private fun read() = ScreenReader.read(windows(), screenWidth, screenHeight)
    private fun treeHash(): Long = ScreenReader.hash(windows())

    /** 供 [com.wangzan101.mika.core.screen.uistate.AppAccessScreenPort] 核对主屏当前应用归属。 */
    suspend fun accessPackages(): List<String?> = withContext(Dispatchers.IO) {
        windows().filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
            .map { it.root?.packageName?.toString() }
    }

    override suspend fun snapshot(): ScreenSnapshot = StepTimer.measure(StepTimer.Part.Read) {
        capture(register = true)
    }

    override suspend fun peek(): ScreenSnapshot = StepTimer.measure(StepTimer.Part.Read) {
        capture(register = false)
    }

    private suspend fun capture(register: Boolean): ScreenSnapshot = withContext(Dispatchers.IO) {
        val r = read()
        val after = treeHash()
        val snap = NodeSnapshot(snapshotId(), r.entries)
        if (register) ids.put(snap)
        if ((r.topPackage != null && !r.passwordField) ||
            (lastProtected && r.topPackage != null && r.topPackage != lastProtectedPackage)
        ) {
            lastProtected = false
            lastProtectedPackage = null
        }
        ScreenSnapshot(
            snapshotId = snap.id,
            packageName = r.topPackage,
            elements = r.entries.map { it.element },
            width = screenWidth,
            height = screenHeight,
            changedDuringRead = after != r.hash,
            protected = lastProtected,
            hasWindow = r.anyAppWindow,
            windows = r.windows,
        )
    }

    override suspend fun screenshotPng(): ByteArray? = shotPng(Int.MAX_VALUE)

    /** The run record keeps small pictures anyway: shrinking before encoding saves most of the time. */
    override suspend fun recordShot(): ByteArray? = shotPng(RECORD_WIDTH)

    private suspend fun shotPng(maxWidth: Int): ByteArray? = StepTimer.measure(StepTimer.Part.Shot) {
        withContext(Dispatchers.IO) {
            when (val shot = shoot()) {
                is ScreenAccessibility.MainShot.Ok -> {
                    lastProtected = false
                    lastProtectedPackage = null
                    try {
                        val full = shot.bitmap
                        val sent = if (full.width <= maxWidth) full
                        else Bitmap.createScaledBitmap(full, maxWidth, (full.height.toLong() * maxWidth / full.width).toInt().coerceAtLeast(1), true)
                        try {
                            ByteArrayOutputStream().use { out ->
                                sent.compress(Bitmap.CompressFormat.PNG, 100, out)
                                out.toByteArray()
                            }
                        } finally {
                            if (sent !== full) sent.recycle()
                        }
                    } finally {
                        shot.bitmap.recycle()
                    }
                }
                is ScreenAccessibility.MainShot.Secure -> {
                    lastProtectedPackage = ScreenReader.topPackage(windows())
                    lastProtected = true
                    null
                }
                is ScreenAccessibility.MainShot.Failed -> null
            }
        }
    }

    override suspend fun readVisibleText(): List<VisibleTextLine>? = StepTimer.measure(StepTimer.Part.Ocr) {
        withContext(Dispatchers.IO) {
            when (val shot = shoot()) {
                is ScreenAccessibility.MainShot.Ok -> {
                    lastProtected = false
                    lastProtectedPackage = null
                    runCatching { PhoneOcr.read(shot.bitmap) }
                        .onFailure { if (it is CancellationException) throw it }
                        .getOrNull()
                }
                is ScreenAccessibility.MainShot.Secure -> {
                    lastProtectedPackage = ScreenReader.topPackage(windows())
                    lastProtected = true
                    null
                }
                is ScreenAccessibility.MainShot.Failed -> null
            }
        }
    }

    override suspend fun frameGrid(): FrameGrid? = withContext(Dispatchers.IO) {
        when (val shot = shoot()) {
            is ScreenAccessibility.MainShot.Ok -> {
                lastProtected = false
                lastProtectedPackage = null
                try {
                    runCatching { FrameGrid.sample(shot.bitmap.width, shot.bitmap.height, shot.bitmap::getPixel) }.getOrNull()
                } finally {
                    shot.bitmap.recycle()
                }
            }
            is ScreenAccessibility.MainShot.Secure -> {
                lastProtectedPackage = ScreenReader.topPackage(windows())
                lastProtected = true
                null
            }
            is ScreenAccessibility.MainShot.Failed -> null
        }
    }

    override suspend fun isProtected(): Boolean = lastProtected

    override suspend fun skipScan(thorough: Boolean, ids: List<String>): SkipScan? = splash.scan(thorough, ids)
    override val splashMemory: SplashMemory get() = SplashButtons.of(activeA11y)
    override suspend fun clickSkip(key: Int): Boolean = splash.click(key)
    override suspend fun pageContent(cap: Int): Int? = splash.content(cap)
    override suspend fun tapSkip(x: Int, y: Int): Boolean = withContext(Dispatchers.IO) { tapAt(x, y) }

    override fun uiChanges(): Flow<Unit> =
        activeA11y.eventsFor(displayId).filter { it.eventType and AndroidScreen.IGNORED_EVENTS == 0 }.map { }

    override suspend fun checkScreen(): ScreenCheck = withContext(Dispatchers.IO) {
        val quiet = if (activeA11y.quietForMs(displayId) >= AndroidScreen.QUIET_MS) {
            true
        } else {
            withEventClock(seedLastEvent = true) { clock ->
                clock.awaitQuiet(AndroidScreen.QUIET_MS, AndroidScreen.CHECK_CAP_MS)
            }
        }
        val r = read()
        ScreenDiagnosis.classify(
            ScreenFacts(
                currentApp = r.topPackage,
                hasWindow = r.hasAppWindow,
                anyWindow = r.anyAppWindow,
                readableElements = r.entries.count { it.element.meaningful },
                changing = !quiet,
                blackFrames = emptyList(),
                texts = r.texts,
                passwordField = r.passwordField,
            ),
        )
    }

    override suspend fun waitStable(timeoutMs: Long): Boolean = withContext(Dispatchers.IO) {
        if (activeA11y.quietForMs(displayId) >= AndroidScreen.QUIET_MS) return@withContext true
        withEventClock(seedLastEvent = true) { clock -> clock.awaitQuiet(AndroidScreen.QUIET_MS, timeoutMs) }
    }

    override suspend fun awaitChange(timeoutMs: Long): Boolean = withContext(Dispatchers.IO) {
        withTimeoutOrNull(timeoutMs.coerceAtLeast(0)) {
            activeA11y.let { a -> a.eventsFor(displayId).first { it.eventType and AndroidScreen.IGNORED_EVENTS == 0 && !a.fromOwnOverlay(it) } }
        } != null
    }

    override suspend fun waitFor(condition: String, value: String?, timeoutMs: Long): Boolean = withContext(Dispatchers.IO) {
        if (condition == "stable") return@withContext waitStable(timeoutMs)
        if (condition !in setOf("appear", "disappear", "activity") || value.isNullOrBlank()) return@withContext false
        coroutineScope {
            val changed = Channel<Boolean>(Channel.CONFLATED)
            val job = launch(start = CoroutineStart.UNDISPATCHED) {
                activeA11y.eventsFor(displayId).collect { event ->
                    if (condition == "activity" && event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
                        event.className?.toString()?.contains(value, true) == true
                    ) {
                        changed.trySend(true)
                    } else if (condition != "activity") {
                        changed.trySend(false)
                    }
                }
            }
            try {
                fun matched(): Boolean = when (condition) {
                    "activity" -> false
                    else -> {
                        val r = read()
                        val exists = r.windows.any { w ->
                            w.title?.contains(value, true) == true || w.nodes.any { n -> containsText(n, value) }
                        } || r.texts.any { it.contains(value, true) }
                        exists == (condition == "appear")
                    }
                }
                if (matched()) return@coroutineScope true
                withTimeoutOrNull(timeoutMs.coerceAtLeast(0)) {
                    while (true) {
                        val activityEvent = changed.receive()
                        if (condition == "activity") {
                            if (activityEvent) return@withTimeoutOrNull true
                        } else if (matched()) {
                            return@withTimeoutOrNull true
                        }
                    }
                    @Suppress("UNREACHABLE_CODE") false
                } ?: false
            } finally {
                job.cancel()
                changed.close()
            }
        }
    }

    private fun containsText(node: UiTreeNode, text: String): Boolean =
        (!node.secret && (node.text?.contains(text, true) == true || node.description?.contains(text, true) == true)) ||
            node.children.any { containsText(it, text) }

    override suspend fun nextEvent(kind: String, packageName: String?, timeoutMs: Long): ScreenEvent? = withContext(Dispatchers.IO) {
        if (kind == "notification") {
            return@withContext withTimeoutOrNull(timeoutMs) {
                activeA11y.notificationEvents().first { packageName == null || it.packageName == packageName }
            }
        }
        withTimeoutOrNull(timeoutMs) {
            val event = activeA11y.eventsFor(displayId).first { e ->
                (packageName == null || e.packageName?.toString() == packageName) && when (kind) {
                    "window" -> e.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED || e.eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED
                    "content" -> e.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED || e.eventType == AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED
                    else -> true
                }
            }
            ScreenEvent(AccessibilityEvent.eventTypeToString(event.eventType), event.packageName?.toString(), event.text.joinToString(" ").take(2_000))
        }
    }

    override suspend fun watchEvents(kind: String, packageName: String?, durationMs: Long, maxEvents: Int): List<ScreenEvent> =
        withContext(Dispatchers.IO) {
            if (maxEvents <= 0 || durationMs <= 0L) return@withContext emptyList()
            val collected = mutableListOf<ScreenEvent>()
            val stream = if (kind == "notification") {
                activeA11y.notificationEvents().filter { packageName == null || it.packageName == packageName }
            } else {
                activeA11y.eventsFor(displayId)
                    .filter { event ->
                        (packageName == null || event.packageName?.toString() == packageName) && when (kind) {
                            "window" -> event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED || event.eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED
                            "content" -> event.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED || event.eventType == AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED
                            else -> true
                        }
                    }
                    .map { event ->
                        ScreenEvent(
                            AccessibilityEvent.eventTypeToString(event.eventType),
                            event.packageName?.toString(),
                            event.text.joinToString(" ").ifBlank { event.className?.toString().orEmpty() }.take(2_000),
                        )
                    }
            }
            withTimeoutOrNull(durationMs) { stream.take(maxEvents).collect { collected += it } }
            collected
        }

    override suspend fun listApps(): List<Pair<String, String>> =
        withContext(Dispatchers.IO) {
            val cur = activeA11y
            launchableApps(cur.packageManager, cur.packageName)
        }

    // ---------- 点击 / 手势 / 滚动 / 滚轮 / 返回 / 按键 ----------

    override suspend fun tapRef(ref: String, snapshotId: String): ActionResult = withContext(Dispatchers.IO) {
        yielded()?.let { return@withContext it }
        val (node, relocatedTo) = resolve(ref, snapshotId) ?: return@withContext ActionResult.Failed("ref_expired")
        val target = ancestorOrSelf(node) { isClickableTarget(it) }
        val rect = aimed(node) ?: return@withContext ActionResult.Failed("ref_expired", TARGET_CHANGED)
        if (target == null) {
            val at = clear(node, rect) ?: return@withContext ActionResult.Failed("target_covered", COVERED)
            return@withContext verified(relocatedTo = relocatedTo) { touch(at) }
        }
        val outward = ClickFallback.mayBeOutward(ScreenReader.labelOf(node), node.viewIdResourceName) ||
            ClickFallback.mayBeOutward(ScreenReader.labelOf(target), target.viewIdResourceName)
        verified(
            relocatedTo = relocatedTo,
            fallback = { clock -> clear(node, rect)?.let { clock.mark(); touch(it) } ?: false },
            retryWhenUnchanged = !outward,
        ) {
            stage?.tapped(rect.centerX(), rect.centerY())
            target.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        }
    }

    override suspend fun tapXY(x: Int, y: Int): ActionResult = withContext(Dispatchers.IO) {
        yielded()?.let { return@withContext it }
        verified(fallback = { clock -> clickNodeAt(x, y, clock) }) { tapAt(x, y) }
    }

    override suspend fun doubleTapRef(ref: String, snapshotId: String): ActionResult = withContext(Dispatchers.IO) {
        yielded()?.let { return@withContext it }
        val target = resolve(ref, snapshotId) ?: return@withContext ActionResult.Failed("ref_expired")
        val rect = visibleBounds(target.first)
        verified(relocatedTo = target.second) {
            doubleTapAt(pacing.within(rect.left, rect.top, rect.right, rect.bottom))
        }
    }

    override suspend fun doubleTapXY(x: Int, y: Int): ActionResult = withContext(Dispatchers.IO) {
        yielded()?.let { return@withContext it }
        verified { doubleTapAt(pacing.near(x, y)) }
    }

    override suspend fun longPressRef(ref: String, snapshotId: String, holdMs: Long): ActionResult = withContext(Dispatchers.IO) {
        yielded()?.let { return@withContext it }
        val (node, relocatedTo) = resolve(ref, snapshotId) ?: return@withContext ActionResult.Failed("ref_expired")
        val rect = aimed(node) ?: return@withContext ActionResult.Failed("ref_expired", TARGET_CHANGED)
        val at = clear(node, rect) ?: return@withContext ActionResult.Failed("target_covered", COVERED)
        val target = ancestorOrSelf(node) { isLongClickableTarget(it) }
        if (target == null) return@withContext verified(relocatedTo = relocatedTo) { holdAt(at, holdMs) }
        verified(
            relocatedTo = relocatedTo,
            fallback = { clock -> clock.mark(); holdAt(at, holdMs) },
        ) {
            stage?.held(at.first, at.second, HOLD_SHOWN_MS)
            target.performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK)
        }
    }

    override suspend fun longPressXY(x: Int, y: Int, holdMs: Long): ActionResult = withContext(Dispatchers.IO) {
        yielded()?.let { return@withContext it }
        verified { holdAt(pacing.near(x, y), holdMs) }
    }

    override suspend fun swipe(x1: Int, y1: Int, x2: Int, y2: Int, durationMs: Long): ActionResult = withContext(Dispatchers.IO) {
        yielded()?.let { return@withContext it }
        verified { drag(listOf(x1 to y1, x2 to y2), durationMs, bow = true) }
    }

    /** Pressed until the thing comes loose, then taken along: an icon, a row of a list that can be put in order. */
    suspend fun holdDrag(x1: Int, y1: Int, x2: Int, y2: Int, holdMs: Long, moveMs: Long): ActionResult = withContext(Dispatchers.IO) {
        yielded()?.let { return@withContext it }
        verified {
            approach(x1, y1)
            stage?.held(x1, y1, holdMs)
            activeA11y.holdThenDrag(displayId, x1 to y1, x2 to y2, holdMs, moveMs) { stage?.swiped(listOf(x1 to y1, x2 to y2), moveMs) }.also { stage?.injected() }
        }
    }

    override suspend fun gesture(paths: List<List<Pair<Int, Int>>>, durationMs: Long): ActionResult = withContext(Dispatchers.IO) {
        yielded()?.let { return@withContext it }
        if (paths.isEmpty() || paths.size > 2 || paths.any { it.size < 2 || it.size > 32 }) {
            return@withContext ActionResult.Failed("invalid_gesture")
        }
        verified {
            if (paths.size == 1) return@verified drag(paths.single(), durationMs, bow = false)
            paths.first().first().let { approach(it.first, it.second) }
            paths.forEach { stage?.swiped(it, durationMs) }
            activeA11y.gesture(displayId, paths.map(::pathOf), pacing.duration(durationMs))
        }
    }

    override suspend fun scroll(ref: String?, snapshotId: String?, down: Boolean): ActionResult = withContext(Dispatchers.IO) {
        yielded()?.let { return@withContext it }
        var relocatedTo: String? = null
        val start = if (ref != null && snapshotId != null) {
            val target = resolve(ref, snapshotId) ?: return@withContext ActionResult.Failed("ref_expired")
            relocatedTo = target.second
            target.first
        } else {
            read().entries.firstOrNull { it.element.scrollable }?.node
        }
        val node = start?.let { ancestorOrSelf(it) { n -> n.isScrollable } }
        if (node == null) {
            val cx = screenWidth / 2
            val (from, to) = if (down) screenHeight * 3 / 4 to screenHeight / 4 else screenHeight / 4 to screenHeight * 3 / 4
            val r = swipe(cx, from, cx, to, DEFAULT_SWIPE_MS)
            return@withContext if (r is ActionResult.Ok && relocatedTo != null) r.copy(relocated = true, relocatedTo = relocatedTo) else r
        }
        val action = if (down) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        val area = visibleBounds(node)
        verified(relocatedTo = relocatedTo) {
            stage?.scrolled(area.left, area.top, area.right, area.bottom, down)
            node.performAction(action)
        }
    }

    override suspend fun idleScroll(fraction: Double): Boolean = withContext(Dispatchers.IO) {
        if (imeBounds() != null || focusedEditable() != null) return@withContext false
        if (ScreenReader.contentWindows(windows()).count { it.type == AccessibilityWindowInfo.TYPE_APPLICATION } > 1) return@withContext false
        val area = read().entries.filter { it.element.scrollable }
            .map { e -> Rect().also { e.node.getBoundsInScreen(it) } }
            .maxByOrNull { it.width().toLong() * it.height() } ?: return@withContext false
        if (area.width().toLong() * area.height() < screenWidth.toLong() * screenHeight * AndroidScreen.IDLE_MIN_AREA) return@withContext false
        val dist = (screenHeight * abs(fraction)).roundToInt().coerceAtMost(area.height() / 2)
        if (dist < AndroidScreen.IDLE_MIN_PX) return@withContext false
        val cx = area.centerX()
        val mid = area.centerY()
        val (from, to) = if (fraction > 0) mid + dist / 2 to mid - dist / 2 else mid - dist / 2 to mid + dist / 2
        drag(listOf(cx to from, cx to to), AndroidScreen.IDLE_SCROLL_MS, bow = true)
    }

    override suspend fun back(): ActionResult = withContext(Dispatchers.IO) {
        yielded()?.let { return@withContext it }
        verified(fallback = { clock -> tapBackControl(clock) }) {
            activeA11y.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
        }
    }

    override suspend fun pressKey(keyCode: Int): ActionResult = withContext(Dispatchers.IO) {
        yielded()?.let { return@withContext it }
        if (!PressKeys.isAllowed(keyCode)) return@withContext ActionResult.Failed("key_not_allowed")
        if (keyCode == KeyEvent.KEYCODE_BACK) return@withContext back()
        verified {
            deliverKey(keyCode)
        }
    }

    override suspend fun setWheel(ref: String, snapshotId: String, value: String): WheelOutcome = withContext(Dispatchers.IO) {
        stage?.awaitTurn()
        val (node, _) = resolve(ref, snapshotId) ?: return@withContext WheelOutcome(false, null, null, 0, "none", error = "ref_expired")
        val driver = WheelDriver(
            screenWidth,
            screenHeight,
            quiet = { q, cap -> withEventClock { it.awaitQuiet(q, cap) } },
            drag = { points, slow -> drag(points, if (slow) AndroidScreen.WHEEL_DRAG_MS else AndroidScreen.WHEEL_SWIPE_MS, bow = false) },
            ocr = { readVisibleText() },
            imeShown = { imeBounds() != null },
            back = { activeA11y.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK) },
        )
        driver.set(node, value)
    }

    // ---------- 文本输入 (SET_TEXT + API 33+ 无障碍输入法 Unicode 直写) ----------

    override suspend fun typeText(ref: String?, snapshotId: String?, text: String): ActionResult = withContext(Dispatchers.IO) {
        yielded()?.let { return@withContext it }
        when (val f = findField(ref, snapshotId, tapToFocus = true)) {
            is AndroidScreen.Field.Found -> typeField(f, text)
            is AndroidScreen.Field.Missing -> when {
                f.reason != AndroidScreen.NO_FOCUS -> ActionResult.Failed(f.reason)
                !somethingHoldsInputFocus() -> ActionResult.Failed(AndroidScreen.NO_FOCUS)
                else -> typeUnseen(text, atPoint = false)
            }
        }
    }

    override suspend fun clearText(ref: String?, snapshotId: String?): ActionResult = withContext(Dispatchers.IO) {
        yielded()?.let { return@withContext it }
        when (val f = findField(ref, snapshotId, tapToFocus = false)) {
            is AndroidScreen.Field.Found -> clearField(f)
            is AndroidScreen.Field.Missing -> when {
                f.reason != AndroidScreen.NO_FOCUS -> ActionResult.Failed(f.reason)
                !somethingHoldsInputFocus() -> ActionResult.Failed(AndroidScreen.NO_FOCUS)
                else -> clearUnseen(atPoint = false)
            }
        }
    }

    override suspend fun typeAt(x: Int, y: Int, text: String): ActionResult = withContext(Dispatchers.IO) {
        yielded()?.let { return@withContext it }
        val tapped = verified { tapAt(x, y) }
        if (tapped !is ActionResult.Ok) return@withContext tapped
        tapped.appSwitched?.takeIf { !tapped.switchedByTarget }?.let { return@withContext UnseenField.tapSwitched(it) }
        when (val focused = focusedField()) {
            is AndroidScreen.Field.Found -> typeField(focused, text)
            is AndroidScreen.Field.Missing -> {
                if (focused.reason == AndroidScreen.EDITOR_NOT_VISIBLE) ActionResult.Failed(AndroidScreen.EDITOR_NOT_VISIBLE)
                else typeUnseen(text, atPoint = true)
            }
        }
    }

    override suspend fun clearAt(x: Int, y: Int): ActionResult = withContext(Dispatchers.IO) {
        yielded()?.let { return@withContext it }
        val tapped = verified { tapAt(x, y) }
        if (tapped !is ActionResult.Ok) return@withContext tapped
        tapped.appSwitched?.takeIf { !tapped.switchedByTarget }?.let { return@withContext UnseenField.tapSwitched(it) }
        when (val focused = focusedField()) {
            is AndroidScreen.Field.Found -> clearField(focused)
            is AndroidScreen.Field.Missing -> {
                if (focused.reason == AndroidScreen.EDITOR_NOT_VISIBLE) ActionResult.Failed(AndroidScreen.EDITOR_NOT_VISIBLE)
                else clearUnseen(atPoint = true)
            }
        }
    }

    private suspend fun typeField(found: AndroidScreen.Field.Found, text: String): ActionResult {
        var field = found.node
        var original = AndroidScreen.FieldShape.of(field)
        var focusUncertain = false
        var replaced = false
        if (!field.isFocused) {
            field.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
            field.refresh()
            if (!field.isFocused) {
                val focusedBefore = focusedEditable()
                withEventClock { clock ->
                    clock.mark()
                    click(field).also { if (it) clock.awaitQuiet(AndroidScreen.QUIET_MS, AndroidScreen.FOCUS_WAIT_MS) }
                }
                val now = focusedEditable()
                when {
                    now == null -> Unit
                    sameField(original, now) -> field = now
                    now != focusedBefore && now.packageName == field.packageName &&
                        !(field.refresh() && visibleInputTarget(field)) -> {
                        field = now
                        original = AndroidScreen.FieldShape.of(now)
                        replaced = true
                    }
                }
            }
            focusUncertain = !field.isFocused
        }
        val web = ancestorOrSelf(field) { it.className == AndroidScreen.WEB_VIEW } != null
        val placeholder = ScreenReader.placeholderOf(field)
        val expectedPkg = field.packageName?.toString()
        visibleBounds(field).let { stage?.typed(it.left, it.top, it.right, it.bottom) }
        fun writeByIme(value: String): Boolean =
            !field.isPassword && activeA11y.commitUnicodeText(value, replaceExisting = true, expectedPackage = expectedPkg)
        val io = object : TextField {
            override fun read(): String? {
                if (field.refresh() && visibleInputTarget(field)) return ScreenReader.fieldText(field, placeholder, text)
                val now = focusedEditable()?.takeIf { sameField(original, it) } ?: return null
                field = now
                return ScreenReader.fieldText(now, placeholder, text)
            }
            override fun write(text: String): Boolean =
                if (web) writeByIme(text) || setNodeText(field, text)
                else setNodeText(field, text) || writeByIme(text)
            override fun retry(text: String): Boolean =
                writeByIme(text) || setNodeText(field, text)
        }
        val textsBefore = read().texts.toSet()
        StepTimer.typing { typing(expectedPkg).forField(web, field.isPassword).leadIn(io, text) }
        var frozen = false
        val verification = typeAndVerify(
            io,
            text,
            AndroidScreen.TYPE_ATTEMPTS,
            settle = { withEventClock { clock -> clock.awaitQuiet(AndroidScreen.READBACK_QUIET_MS, AndroidScreen.READBACK_CAP_MS) } },
            reacted = {
                val typed = text.filterNot { it.isWhitespace() }
                (read().texts.toSet() - textsBefore).any { typed in it.filterNot { c -> c.isWhitespace() } }.also { frozen = it }
            },
            secret = field.isPassword,
        )
        val hint = listOfNotNull(
            AndroidScreen.HINT_TAPPED_TO_FOCUS.takeIf { found.tapped },
            AndroidScreen.HINT_FIELD_REPLACED.takeIf { replaced },
            AndroidScreen.HINT_FOCUS_UNCONFIRMED.takeIf { focusUncertain },
            AndroidScreen.HINT_READBACK_FROZEN.takeIf { frozen },
        ).joinToString(" ").ifEmpty { null }
        return ok(verification = verification, hint = hint, secret = field.isPassword, relocatedTo = found.relocatedTo)
    }

    private suspend fun clearField(found: AndroidScreen.Field.Found): ActionResult {
        val field = found.node
        val expectedPkg = field.packageName?.toString()
        val web = ancestorOrSelf(field) { it.className == AndroidScreen.WEB_VIEW } != null
        val cleared = if (web) {
            (!field.isPassword && activeA11y.commitUnicodeText("", replaceExisting = true, expectedPackage = expectedPkg)) ||
                setNodeText(field, "")
        } else {
            setNodeText(field, "") ||
                (!field.isPassword && activeA11y.commitUnicodeText("", replaceExisting = true, expectedPackage = expectedPkg))
        }
        return if (cleared) verified(relocatedTo = found.relocatedTo) { true } else ActionResult.Failed("action_failed")
    }

    private suspend fun typeUnseen(text: String, atPoint: Boolean): ActionResult {
        if (blockedFocusedEditor()) return ActionResult.Failed(AndroidScreen.EDITOR_NOT_VISIBLE)
        val ime = imeBox()
        val before = readVisibleText()?.let { UnseenField.outside(it, ime) }
        val beforeTree = treeHash()
        var committed = false
        val changed = withEventClock { clock ->
            clock.mark()
            if (blockedFocusedEditor()) return@withEventClock null
            committed = activeA11y.commitUnicodeText(text, replaceExisting = true, expectedPackage = topWindowPackage())
            committed && awaitChange(clock, beforeTree)
        } ?: return ActionResult.Failed(AndroidScreen.EDITOR_NOT_VISIBLE)
        if (!committed) {
            return ActionResult.Failed(
                AndroidScreen.INPUT_NOT_SENT,
                "No active accessibility input connection accepted the Unicode text. Tap the input field or call hand_to_user.",
            )
        }
        val after = readVisibleText()?.let { UnseenField.outside(it, imeBox() ?: ime) }
        return when (val r = UnseenField.typed(text, before, after, changed, keyboardUp = ime != null, atPoint = atPoint)) {
            is ActionResult.Ok -> ok(changed = r.changed, verification = r.verification, hint = r.hint)
            else -> r
        }
    }

    private suspend fun clearUnseen(atPoint: Boolean): ActionResult {
        if (blockedFocusedEditor()) return ActionResult.Failed(AndroidScreen.EDITOR_NOT_VISIBLE)
        val keyboardUp = imeBox() != null
        if (!activeA11y.commitUnicodeText("", replaceExisting = true, expectedPackage = topWindowPackage())) {
            return ActionResult.Failed(AndroidScreen.INPUT_NOT_SENT, "No active accessibility input connection accepted clear.")
        }
        return UnseenField.cleared(verified { true }, keyboardUp, atPoint)
    }

    // ---------- 打开应用 / 链接 / 分享 / 系统动作 ----------

    override suspend fun openApp(packageName: String, cold: Boolean): ActionResult = withContext(Dispatchers.IO) {
        appAccess.current().denial(packageName)?.let { throw it }
        val cur = activeA11y
        val base = cur.packageManager.getLaunchIntentForPackage(packageName)
            ?: return@withContext ActionResult.Failed("app_not_found")
        val intent = Intent(base).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).apply {
            if (cold) addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        }
        val before = topWindowPackage()?.takeIf { it != chooserPackage }
        val started = runCatching { cur.startActivity(intent) }.isSuccess
        if (!started) return@withContext ActionResult.Failed("launch_failed")
        awaitOpened(packageName, before, sharing = false)
    }

    override suspend fun takeUserApp(): ActionResult = withContext(Dispatchers.IO) {
        val top = ScreenReader.topPackage(windows()) ?: return@withContext ActionResult.Failed("no_app_open")
        if (top == activeA11y.packageName) return@withContext ActionResult.Failed("no_app_open")
        appAccess.current().denial(top)?.let { throw it }
        targetPackage = top
        chooserPackage = null
        ok(changed = false, hint = "$top is already in front on the user's own screen, where you are working: continue in it here.")
    }

    override suspend fun presentToUser(): ActionResult = ok(changed = false, hint = ALREADY_SHOWN)

    override suspend fun openLink(action: String?, uri: String?, packageName: String?): ActionResult = withContext(Dispatchers.IO) {
        if (action == null && uri.isNullOrBlank()) return@withContext ActionResult.Failed("invalid_link")
        packageName?.let { appAccess.current().denial(it)?.let { denied -> throw denied } }
        val pinned = packageName ?: allowedLinkHandler(action, uri)
        val intent = Intent(action ?: Intent.ACTION_VIEW).apply {
            if (!uri.isNullOrBlank()) data = runCatching { Uri.parse(uri) }.getOrNull() ?: return@withContext ActionResult.Failed("invalid_link")
            addCategory(Intent.CATEGORY_DEFAULT)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            pinned?.let(::setPackage)
        }
        val cur = activeA11y
        if (cur.packageManager.resolveActivity(intent, 0) == null) {
            return@withContext ActionResult.Failed("link_unresolved")
        }
        val expected = pinned ?: settingsPackage.takeIf { action != null }
        val before = ScreenReader.topPackage(windows())
        val beforeTree = treeHash()
        if (runCatching { cur.startActivity(intent) }.isFailure) return@withContext ActionResult.Failed("launch_failed")
        fun landed(): Boolean {
            val top = ScreenReader.topPackage(windows())
            return if (expected != null) top == expected else top != null && (top != before || treeHash() != beforeTree)
        }
        val deadline = SystemClock.uptimeMillis() + AndroidScreen.LAUNCH_WAIT_MS
        while (!landed() && SystemClock.uptimeMillis() < deadline) delay(AndroidScreen.POLL_MS)
        waitStable(AndroidScreen.SETTLE_CAP_MS)
        val top = ScreenReader.topPackage(windows())
        val opened = top?.takeIf { if (expected != null) it == expected else it !in systemPickers }
        if (opened != null) {
            targetPackage = opened
            chooserPackage = null
        } else if (top != null && top in systemPickers && expected == null) {
            chooserPackage = top
        }
        val hint = if (expected != null && top != expected) {
            "The link opened, but the screen shows ${top ?: "no app yet"} instead of $expected. Observe before acting."
        } else null
        ok(changed = top != before || treeHash() != beforeTree, hint = hint)
    }

    override suspend fun shareText(packageName: String, text: String): ActionResult = withContext(Dispatchers.IO) {
        appAccess.current().denial(packageName)?.let { throw it }
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
            setPackage(packageName)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val cur = activeA11y
        if (cur.packageManager.queryIntentActivities(intent, 0).isEmpty()) {
            return@withContext ActionResult.Failed("cannot_share")
        }
        val before = topWindowPackage()?.takeIf { it != chooserPackage }
        if (runCatching { cur.startActivity(intent) }.isFailure) return@withContext ActionResult.Failed("launch_failed")
        awaitOpened(packageName, before, sharing = true)
    }

    override val canShareAudio: Boolean get() = shareAudioFile != null
    override val canShareImage: Boolean get() = shareImageFile != null
    override val canShareVideo: Boolean get() = shareVideoFile != null

    override suspend fun shareAudio(packageName: String, path: String, text: String?): ActionResult =
        shareFile(shareAudioFile, packageName, path, text)

    override suspend fun shareImage(packageName: String, path: String, text: String?): ActionResult =
        shareFile(shareImageFile, packageName, path, text)

    override suspend fun shareVideo(packageName: String, path: String, text: String?): ActionResult =
        shareFile(shareVideoFile, packageName, path, text)

    private suspend fun shareFile(
        resolve: (suspend (path: String) -> ShareableFile?)?,
        packageName: String,
        path: String,
        text: String?,
    ): ActionResult = withContext(Dispatchers.IO) {
        appAccess.current().denial(packageName)?.let { throw it }
        val share = resolve?.invoke(path) ?: return@withContext ActionResult.Failed("unsupported")
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = share.mime
            putExtra(Intent.EXTRA_STREAM, share.uri)
            if (!text.isNullOrEmpty()) putExtra(Intent.EXTRA_TEXT, text)
            setPackage(packageName)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val cur = activeA11y
        if (cur.packageManager.queryIntentActivities(intent, 0).isEmpty()) {
            return@withContext ActionResult.Failed("cannot_share")
        }
        val before = topWindowPackage()?.takeIf { it != chooserPackage }
        if (runCatching { cur.startActivity(intent) }.isFailure) return@withContext ActionResult.Failed("launch_failed")
        awaitOpened(packageName, before, sharing = true)
    }

    override suspend fun systemAction(action: SystemAction): SystemActionResult = withContext(Dispatchers.IO) {
        val intent = SystemIntents.toIntent(SystemIntents.spec(action))
        val cur = activeA11y
        val pm = cur.packageManager
        val handlers = runCatching {
            pm.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY).map {
                SystemIntents.Handler(
                    it.activityInfo.packageName,
                    it.activityInfo.name,
                    (it.activityInfo.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0,
                )
            }
        }.getOrDefault(emptyList())
        val defaultPkg = runCatching { pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName }.getOrNull()
        val allowed = permitted(appAccess.current(), handlers) { it.packageName }
        val handler = SystemIntents.choose(allowed, defaultPkg)
            ?: return@withContext SystemActionResult(ActionResult.Failed(SystemActionResult.NOT_SUPPORTED))
        val pkg = handler.packageName
        intent.component = ComponentName(pkg, handler.className)
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val alarms = cur.getSystemService(AlarmManager::class.java)
        val alarmBefore = runCatching { alarms?.nextAlarmClock?.triggerTime }
        val topBefore = ScreenReader.topPackage(windows())
        if (runCatching { cur.startActivity(intent) }.isFailure) {
            return@withContext SystemActionResult(ActionResult.Failed("launch_failed"), pkg)
        }
        var alarmAfter = alarmBefore.getOrNull()
        if (action is SystemAction.SetAlarm && alarmBefore.isSuccess) {
            val deadline = SystemClock.uptimeMillis() + AndroidScreen.ALARM_WAIT_MS
            while (SystemClock.uptimeMillis() < deadline) {
                alarmAfter = runCatching { alarms?.nextAlarmClock?.triggerTime }.getOrNull()
                if (alarmAfter != alarmBefore.getOrNull()) break
                delay(AndroidScreen.ALARM_POLL_MS)
            }
        } else if (!action.silent) {
            val deadline = SystemClock.uptimeMillis() + AndroidScreen.LAUNCH_WAIT_MS
            while (ScreenReader.topPackage(windows()) != pkg && SystemClock.uptimeMillis() < deadline) delay(AndroidScreen.POLL_MS)
        }
        waitStable(AndroidScreen.SETTLE_CAP_MS)
        val topNow = ScreenReader.topPackage(windows())
        val landed = topNow == pkg
        val showing = action.silent && landed && topBefore != pkg
        if (landed && (!action.silent || showing)) {
            targetPackage = pkg
            chooserPackage = null
        }
        val hint = if (!action.silent && !landed) {
            "$pkg took the action, but the screen shows ${topNow ?: "no app yet"}. Observe before acting."
        } else null
        SystemActionResult(
            ok(hint = hint),
            handledBy = pkg,
            nextAlarmBefore = alarmBefore.getOrNull(),
            nextAlarmAfter = alarmAfter,
            alarmReadable = alarmBefore.isSuccess,
            showing = showing,
        )
    }

    override suspend fun bulkCalendarInsert(events: List<SystemAction.AddCalendarEvent>): SystemActionResult =
        withContext(Dispatchers.IO) { CalendarBulkWriter.insert(activeA11y, events) }

    // ---------- 内部辅助 ----------

    private suspend fun awaitOpened(packageName: String, before: String?, sharing: Boolean): ActionResult {
        targetPackage = packageName
        chooserPackage = null
        fun launched(): Boolean = ScreenReader.topPackage(windows()) == packageName
        fun picker(): String? = if (sharing) systemPickerOf(packageName, before) else null
        val deadline = SystemClock.uptimeMillis() + AndroidScreen.LAUNCH_WAIT_MS
        while (!launched() && chooserOf(packageName, before) == null && picker() == null && SystemClock.uptimeMillis() < deadline) {
            delay(AndroidScreen.POLL_MS)
        }
        waitStable(AndroidScreen.SETTLE_CAP_MS)
        val onTop = launched()
        if (!onTop) {
            chooserOf(packageName, before)?.let { choice ->
                chooserPackage = choice.packageName
                return ok().copy(chooser = choice, appSwitched = null, switchedByTarget = false)
            }
            picker()?.let { pkg ->
                chooserPackage = pkg
                return ok(hint = AndroidScreen.HINT_SHARE_PICKER).copy(appSwitched = null, switchedByTarget = false)
            }
            val now = ScreenReader.topPackage(windows())
            return ActionResult.Failed(
                "app_not_in_front",
                hint = now?.let { "In the foreground now: $it." } ?: "Nothing came to the foreground.",
            )
        }
        val cover = topWindowPackage()?.takeIf { it != packageName }
        return ok().let { if (cover != null) it.copy(coveredBy = cover, appSwitched = null, switchedByTarget = false) else it }
    }

    private fun chooserOf(packageName: String, before: String?): LaunchChoice? {
        val w = ScreenReader.contentWindows(windows()).firstOrNull { it.root != null } ?: return null
        val pkg = w.root?.packageName?.toString() ?: return null
        if (pkg == packageName || pkg == before || !isSystemPackage(pkg)) return null
        val label = appLabel(packageName) ?: return null
        val elements = ScreenReader.read(listOf(w), screenWidth, screenHeight).entries.map { it.element }
        val options = LaunchChooser.options(label, elements, emptyList()) ?: return null
        return LaunchChoice(pkg, options)
    }

    private fun systemPickerOf(packageName: String, before: String?): String? {
        val pkg = topWindowPackage() ?: return null
        return pkg.takeIf { it != packageName && it != before && isSystemPackage(it) }
    }

    private fun isSystemPackage(pkg: String): Boolean = pkg in systemPickers || systemPackages.getOrPut(pkg) {
        val flags = runCatching { activeA11y.packageManager.getApplicationInfo(pkg, 0).flags }.getOrNull() ?: 0
        flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
    }

    private fun appLabel(pkg: String): String? = runCatching {
        val pm = activeA11y.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    }.getOrNull()?.takeIf { it.isNotBlank() }

    private fun topWindowPackage(): String? =
        ScreenReader.contentWindows(windows()).firstNotNullOfOrNull { it.root?.packageName?.toString() }

    private fun allowedLinkHandler(action: String?, uri: String?): String? {
        val access = appAccess.current()
        if (access.blocked.isEmpty()) return null
        val intent = Intent(action ?: Intent.ACTION_VIEW).apply {
            if (!uri.isNullOrBlank()) data = runCatching { Uri.parse(uri) }.getOrNull()
            addCategory(Intent.CATEGORY_DEFAULT)
        }
        val pm = activeA11y.packageManager
        val candidates = runCatching {
            pm.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY).map { it.activityInfo.packageName }.distinct()
        }.getOrDefault(emptyList())
        if (candidates.isEmpty()) return null
        val allowed = permitted(access, candidates) { it }
        val defaultPkg = runCatching { pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName }.getOrNull()
        return defaultPkg?.takeIf { it in allowed } ?: allowed.first()
    }

    private fun <T> permitted(access: AppAccessState, handlers: List<T>, pkg: (T) -> String): List<T> {
        if (access.blocked.isEmpty()) return handlers
        val allowed = handlers.filter { access.denial(pkg(it)) == null }
        if (handlers.isNotEmpty() && allowed.isEmpty()) access.denial(pkg(handlers.first()))?.let { throw it }
        return allowed
    }

    private fun resolve(ref: String, snapshotId: String): Pair<AccessibilityNodeInfo, String?>? {
        val (entry, snapshot) = when (val l = ids.lookup(ref, snapshotId)) {
            is NodeIds.Lookup.Unknown -> return null
            is NodeIds.Lookup.Current -> {
                if (unchanged(l.entry)) return l.entry.node to null
                l.entry to l.snapshot
            }
            is NodeIds.Lookup.Old -> l.entry to l.snapshot
        }
        val now = read()
        return when (val r = relocate(entry.locator, snapshot.locators, now.entries.map { it.locator }, min(screenWidth, screenHeight))) {
            is Relocation.Found -> now.entries[r.index].let { it.node to it.element.name }
            else -> null
        }
    }

    private fun unchanged(entry: NodeEntry): Boolean {
        val n = entry.node
        if (!n.refresh()) return false
        val now = ScreenReader.locatorOf(n, screenWidth, screenHeight) ?: return false
        return now == entry.locator.copy(context = null)
    }

    private suspend fun findField(ref: String?, snapshotId: String?, tapToFocus: Boolean): AndroidScreen.Field {
        if (ref != null && snapshotId != null) {
            val (node, relocatedTo) = resolve(ref, snapshotId) ?: return AndroidScreen.Field.Missing("ref_expired")
            val editable = if (ScreenReader.canSetText(node)) node
                else descendant(node) { ScreenReader.canSetText(it) && visibleInputTarget(it) }
            if (editable != null) {
                if (!editable.refresh() || !visibleInputTarget(editable)) {
                    return AndroidScreen.Field.Missing(AndroidScreen.EDITOR_NOT_VISIBLE)
                }
                return AndroidScreen.Field.Found(editable, relocatedTo = relocatedTo)
            }
            if (!tapToFocus || !looksLikeInputEntry(node)) return AndroidScreen.Field.Missing("not_editable")
            val focusedBefore = focusedEditable()
            val clicked = withEventClock { clock ->
                clock.mark()
                click(node).also { if (it) clock.awaitQuiet(AndroidScreen.QUIET_MS, AndroidScreen.FOCUS_WAIT_MS) }
            }
            val now = focusedField()
            return when {
                clicked && now is AndroidScreen.Field.Found && now.node != focusedBefore ->
                    AndroidScreen.Field.Found(now.node, tapped = true, relocatedTo = relocatedTo)
                clicked && now is AndroidScreen.Field.Missing && now.reason == AndroidScreen.EDITOR_NOT_VISIBLE -> now
                else -> AndroidScreen.Field.Missing("not_editable")
            }
        }
        return focusedField()
    }

    private fun sameField(a: AndroidScreen.FieldShape, n: AccessibilityNodeInfo): Boolean {
        val b = AndroidScreen.FieldShape.of(n)
        if (a.pkg != b.pkg || a.windowId != b.windowId || a.cls != b.cls || a.rid != b.rid) return false
        val short = min(screenWidth, screenHeight)
        val sizeTol = short * AndroidScreen.SAME_FIELD_SIZE
        val moveTol = short * RELOCATE_MAX_SHIFT
        return abs(a.rect.width() - b.rect.width()) <= sizeTol && abs(a.rect.height() - b.rect.height()) <= sizeTol &&
            hypot((a.rect.centerX() - b.rect.centerX()).toDouble(), (a.rect.centerY() - b.rect.centerY()).toDouble()) <= moveTol
    }

    private fun looksLikeInputEntry(n: AccessibilityNodeInfo): Boolean {
        val target = ancestorOrSelf(n) { it.isClickable } ?: return false
        val cls = target.className?.toString().orEmpty()
        if (cls.endsWith("Button")) return false
        if (ScreenReader.placeholderOf(n) != null || !n.hintText.isNullOrBlank()) return true
        val name = ScreenReader.ownLabel(n) ?: ScreenReader.ownLabel(target) ?: return false
        return AndroidScreen.SEARCH_WORDS.any { name.contains(it, ignoreCase = true) }
    }

    private fun somethingHoldsInputFocus(): Boolean = imeBounds() != null || focusedInput() != null

    private fun focusedInput(): AccessibilityNodeInfo? {
        val content = ScreenReader.contentWindows(windows())
        val focusedWindow = content.firstOrNull { it.isFocused }
        if (focusedWindow != null) return focusedWindow.root?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        return content.firstNotNullOfOrNull { it.root?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) }
    }

    private fun visibleInputTarget(node: AccessibilityNodeInfo): Boolean =
        node.isEnabled && ScreenReader.locatorOf(node, screenWidth, screenHeight) != null

    private fun focusedField(): AndroidScreen.Field {
        val focus = focusedInput() ?: return AndroidScreen.Field.Missing(AndroidScreen.NO_FOCUS)
        val editor = if (ScreenReader.canSetText(focus)) focus
            else descendant(focus) { it.isFocused && ScreenReader.canSetText(it) } ?: return AndroidScreen.Field.Missing(AndroidScreen.NO_FOCUS)
        return if (editor.refresh() && visibleInputTarget(editor)) AndroidScreen.Field.Found(editor)
            else AndroidScreen.Field.Missing(AndroidScreen.EDITOR_NOT_VISIBLE)
    }

    private fun focusedEditable(): AccessibilityNodeInfo? = (focusedField() as? AndroidScreen.Field.Found)?.node

    private fun blockedFocusedEditor(): Boolean = (focusedField() as? AndroidScreen.Field.Missing)?.reason == AndroidScreen.EDITOR_NOT_VISIBLE

    private fun setNodeText(node: AccessibilityNodeInfo, text: String): Boolean {
        if (!node.refresh() || !visibleInputTarget(node)) return false
        val args = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text) }
        return node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    private fun deliverKey(keyCode: Int): Boolean {
        if (activeA11y.sendImeKey(keyCode, topWindowPackage())) return true
        if ((keyCode == KeyEvent.KEYCODE_ENTER || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER) &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
        ) {
            val focused = focusedInput() ?: return false
            if (focused.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)) return true
        }
        return false
    }

    private fun imeBox(): List<Int>? {
        val r = imeBounds() ?: return null
        return listOf(
            normalize(r.left, screenWidth),
            normalize(r.top, screenHeight),
            normalize(r.right, screenWidth),
            normalize(r.bottom, screenHeight),
        )
    }

    private fun imeBounds(): Rect? {
        val w = windows().firstOrNull { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD } ?: return null
        return Rect().also(w::getBoundsInScreen).takeUnless { it.isEmpty }
    }

    private fun ancestorOrSelf(node: AccessibilityNodeInfo, test: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? =
        node.selfAndAncestors(AndroidScreen.MAX_ANCESTORS).firstOrNull(test)

    private fun descendant(node: AccessibilityNodeInfo, test: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? =
        node.breadthFirst(AndroidScreen.MAX_DESCENDANTS).firstOrNull(test)

    private fun isClickableTarget(node: AccessibilityNodeInfo): Boolean =
        node.isEnabled && (node.isClickable || node.actionList.any { it.id == AccessibilityNodeInfo.ACTION_CLICK })

    private fun isLongClickableTarget(node: AccessibilityNodeInfo): Boolean =
        node.isEnabled && (node.isLongClickable || node.actionList.any { it.id == AccessibilityNodeInfo.ACTION_LONG_CLICK })

    private fun clickNodeAt(x: Int, y: Int, clock: AndroidScreen.EventClock): Boolean {
        if (imeBounds()?.contains(x, y) == true) return false
        val window = ScreenReader.contentWindows(windows()).firstOrNull {
            Rect().also(it::getBoundsInScreen).contains(x, y)
        }?.takeIf { it.type == AccessibilityWindowInfo.TYPE_APPLICATION } ?: return false
        val entries = ScreenReader.read(listOf(window), screenWidth, screenHeight).entries
        val rect = Rect()
        val hitEntries = entries.filter { entry ->
            entry.node.getBoundsInScreen(rect)
            rect.intersect(0, 0, screenWidth, screenHeight) && rect.contains(x, y)
        }
        if (hitEntries.isEmpty()) return false
        if (hitEntries.any { ClickFallback.mayBeOutward(it.element.name, it.locator.resourceId, clickable = it.element.clickable) }) return false
        val seen = HashSet<AccessibilityNodeInfo>()
        val candidates = mutableListOf<ClickFallback.Candidate<AccessibilityNodeInfo>>()
        for (entry in hitEntries) {
            val target = ancestorOrSelf(entry.node) { isClickableTarget(it) } ?: continue
            if (!seen.add(target) || !target.isVisibleToUser) continue
            target.getBoundsInScreen(rect)
            if (!rect.intersect(0, 0, screenWidth, screenHeight) || rect.isEmpty) continue
            candidates += ClickFallback.Candidate(
                item = target,
                left = rect.left,
                top = rect.top,
                right = rect.right,
                bottom = rect.bottom,
                label = ScreenReader.labelOf(target).ifBlank { entry.element.name.ifBlank { null } },
                resourceId = target.viewIdResourceName ?: entry.locator.resourceId,
                scrollable = target.isScrollable,
                webView = target.className == AndroidScreen.WEB_VIEW,
            )
        }
        val picked = ClickFallback.pickTarget(x, y, screenWidth, screenHeight, candidates) ?: return false
        clock.mark()
        return picked.performAction(AccessibilityNodeInfo.ACTION_CLICK)
    }

    private fun clampPoint(pt: Pair<Int, Int>): Pair<Int, Int> =
        pt.first.coerceIn(0, (screenWidth - 1).coerceAtLeast(0)) to
            pt.second.coerceIn(0, (screenHeight - 1).coerceAtLeast(0))

    private fun visibleBounds(node: AccessibilityNodeInfo): Rect {
        val r = Rect().also(node::getBoundsInScreen)
        val maxW = screenWidth.coerceAtLeast(1)
        val maxH = screenHeight.coerceAtLeast(1)
        val left = r.left.coerceIn(0, maxW - 1)
        val top = r.top.coerceIn(0, maxH - 1)
        val right = r.right.coerceIn(left + 1, maxW)
        val bottom = r.bottom.coerceIn(top + 1, maxH)
        return Rect(left, top, right, bottom)
    }

    private fun box(r: Rect) = ScreenBox(r.left, r.top, r.right, r.bottom)

    /**
     * The light flies to [node], and only then is it looked at once more: a list that scrolled by itself or an advertisement
     * pushed in meanwhile must not get the press. Where it is now; null when it is not that button any more, or will not stand still.
     */
    private suspend fun aimed(node: AccessibilityNodeInfo): Rect? {
        val label = ScreenReader.labelOf(node)
        var at = visibleBounds(node)
        repeat(2) {
            stage?.aim(at.centerX(), at.centerY())
            val now = if (node.refresh() && node.isVisibleToUser) visibleBounds(node) else null
            when (TargetCheck.compare(label, box(at), if (now == null) null else ScreenReader.labelOf(node), now?.let(::box))) {
                Aimed.Same -> return now
                Aimed.Moved -> at = now!!
                Aimed.Other -> return null
            }
        }
        return null
    }

    /** Where a finger can come down on [node] without meeting something drawn over it; null when nothing of it is free. */
    private fun clear(node: AccessibilityNodeInfo, rect: Rect): Pair<Int, Int>? {
        val own = box(rect)
        val keys = imeBounds()?.let(::box)
        val others = read().entries.filter { it.element.clickable && it.node != node }.map { it.node to box(visibleBounds(it.node)) }.filter { it.second.meets(own) }.take(MOST_COVERS)
        val covers = listOfNotNull(keys) + others.filter { drawnOver(it.first, node) }.map { it.second }
        if (covers.none(own::meets)) return pacing.within(rect.left, rect.top, rect.right, rect.bottom)
        return ClearSpot.of(own, covers, (CLEAR_DP * activeA11y.resources.displayMetrics.density).toInt().coerceAtMost(minOf(own.width, own.height)))
    }

    /** Whether [over] is painted after [under]: decided where their parents part, since the order only counts among siblings. */
    private fun drawnOver(over: AccessibilityNodeInfo, under: AccessibilityNodeInfo): Boolean {
        fun line(n: AccessibilityNodeInfo) = generateSequence(n) { it.parent }.take(MOST_PARENTS).toList().asReversed()
        val a = line(over)
        val b = line(under)
        val i = a.indices.firstOrNull { it >= b.size || a[it] != b[it] } ?: return false
        // one lies inside the other: the same button, not a cover
        if (i == 0 || i >= b.size) return false
        return a[i].drawingOrder > b[i].drawingOrder
    }

    private suspend fun click(node: AccessibilityNodeInfo): Boolean {
        val target = ancestorOrSelf(node) { isClickableTarget(it) }
        if (target != null && target.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
        val rect = visibleBounds(node)
        return touch(pacing.within(rect.left, rect.top, rect.right, rect.bottom))
    }

    private suspend fun tapAt(x: Int, y: Int): Boolean = touch(pacing.near(x, y))

    private suspend fun touch(at: Pair<Int, Int>): Boolean {
        val pt = clampPoint(at)
        approach(pt.first, pt.second)
        val press = pacing.press()
        stage?.tapped(pt.first, pt.second)
        return activeA11y.gesture(displayId, Path().apply { moveTo(pt.first.toFloat(), pt.second.toFloat()) }, press).also { stage?.injected() }
    }

    private suspend fun doubleTapAt(at: Pair<Int, Int>): Boolean {
        val pt = clampPoint(at)
        approach(pt.first, pt.second)
        stage?.tapped(pt.first, pt.second)
        return activeA11y.taps(displayId, pt.first.toFloat(), pt.second.toFloat(), 2, pacing.doublePress(), pacing.doubleGap()).also { stage?.injected() }
    }

    private suspend fun holdAt(at: Pair<Int, Int>, holdMs: Long): Boolean =
        drag(listOf(at, at), holdMs.coerceAtLeast(1), bow = false)

    private suspend fun drag(points: List<Pair<Int, Int>>, durationMs: Long, bow: Boolean): Boolean {
        if (!pacing.paced) {
            points.first().let { stage?.aim(it.first, it.second) }
            if (points.distinct().size == 1) stage?.held(points[0].first, points[0].second, durationMs) else stage?.swiped(points, durationMs)
            return activeA11y.gesture(displayId, pathOf(points), durationMs).also { stage?.injected() }
        }
        points.first().let { approach(it.first, it.second) }
        val stroke = pacing.stroke(points.map { it.first.toDouble() to it.second.toDouble() }, durationMs, bow, screenWidth to screenHeight)
        val path = stroke.points.map { it.x.roundToInt() to it.y.roundToInt() }
        if (points.distinct().size == 1) stage?.held(points[0].first, points[0].second, stroke.durationMs) else stage?.swiped(path, stroke.durationMs)
        return activeA11y.gesture(displayId, pathOf(path), stroke.durationMs).also { stage?.injected() }
    }

    private fun pathOf(points: List<Pair<Int, Int>>) = Path().apply {
        val clamped = points.map(::clampPoint)
        moveTo(clamped.first().first.toFloat(), clamped.first().second.toFloat())
        clamped.drop(1).forEach { lineTo(it.first.toFloat(), it.second.toFloat()) }
    }

    private suspend fun tapBackControl(clock: AndroidScreen.EventClock): Boolean {
        val c = BackAffordance.find(peek().elements, screenWidth, screenHeight) ?: return false
        clock.mark()
        return tapAt(c.centerX, c.centerY)
    }

    private suspend fun verified(
        relocatedTo: String? = null,
        fallback: (suspend (AndroidScreen.EventClock) -> Boolean)? = null,
        retryWhenUnchanged: Boolean = true,
        action: suspend () -> Boolean,
    ): ActionResult {
        val beforeTree = treeHash()
        val backup = fallback?.takeIf { retryWhenUnchanged }
        val beforePkg = backup?.let { ScreenReader.topPackage(windows()) }
        val beforeIme = if (backup != null) imeBounds() else null
        val changed = withEventClock { clock ->
            clock.mark()
            if (StepTimer.measure(StepTimer.Part.Gesture) { action() }) {
                val retry: (suspend () -> Boolean)? = if (backup != null) {
                    {
                        if (ScreenReader.topPackage(windows()) == beforePkg && imeBounds() == beforeIme) {
                            backup(clock)
                        } else false
                    }
                } else null
                awaitChange(clock, beforeTree, retry)
            } else if (fallback != null) {
                if (fallback(clock)) awaitChange(clock, beforeTree) else null
            } else {
                null
            }
        } ?: return ActionResult.Failed("action_failed")
        return ok(changed = changed, relocatedTo = relocatedTo)
    }

    private suspend fun awaitChange(
        clock: AndroidScreen.EventClock,
        beforeTree: Long,
        fallback: (suspend () -> Boolean)? = null,
    ): Boolean = StepTimer.settle {
        ChangeWait.awaitSettled(
            now = SystemClock::uptimeMillis,
            sleep = { delay(it) },
            tree = ::treeHash,
            quietForMs = clock::quietForMs,
            before = beforeTree,
            fallback = fallback,
        )
    }

    private suspend fun <T> withEventClock(seedLastEvent: Boolean = false, block: suspend (AndroidScreen.EventClock) -> T): T = coroutineScope {
        val clock = AndroidScreen.EventClock()
        val cur = activeA11y
        val job = launch(start = CoroutineStart.UNDISPATCHED) {
            cur.eventsFor(displayId).collect { if (it.eventType and AndroidScreen.IGNORED_EVENTS == 0 && !cur.fromOwnOverlay(it)) clock.mark() }
        }
        if (seedLastEvent) {
            val prev = cur.lastContentEventAt(displayId)
            if (prev > 0L) clock.last.set(prev)
        }
        try {
            block(clock)
        } finally {
            job.cancel()
        }
    }

    private fun switchedTo(): AppSwitch.Switch? = AppSwitch.switchedTo(
        targetPackage,
        ScreenReader.topPackage(windows()),
        sameTask = { false },
        partOfTask = chooserPackage?.let { systemPickers + it } ?: systemPickers,
        settingsPage = { it == settingsPackage },
        otherCopy = { false },
    )

    private fun ok(
        changed: Boolean? = null,
        relocatedTo: String? = null,
        verification: Verification? = null,
        hint: String? = null,
        secret: Boolean = false,
    ): ActionResult.Ok {
        val sw = switchedTo()
        return ActionResult.Ok(
            changed = changed,
            appSwitched = sw?.packageName,
            switchedByTarget = sw?.byTarget == true,
            relocated = relocatedTo != null,
            relocatedTo = relocatedTo,
            verification = verification,
            hint = hint,
            secret = secret,
        )
    }

    private companion object {
        private const val RECORD_WIDTH = 720
        const val HOLD_SHOWN_MS = 450L
        const val ALREADY_SHOWN = "You are working on the user's own screen, so the app is already in front of them: nothing was moved."
        const val TARGET_CHANGED = "The button changed or moved away just before the press, so nothing was pressed. Read the screen again."
        const val COVERED = "Something else lies over this button; nothing was pressed."
        const val CLEAR_DP = 24
        const val MOST_COVERS = 24
        const val MOST_PARENTS = 40
        const val USER_TOUCHED = "The person just used the screen themselves, so nothing was done. Read the screen again and continue from what is there now; do not undo what they did."
    }
}
