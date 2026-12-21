package com.wangzan101.mika.reflex

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.graphics.Rect
import android.location.LocationManager
import android.provider.Settings
import android.view.accessibility.AccessibilityNodeInfo
import com.wangzan101.mika.cap.phone.a11y.ScreenAccessibility
import com.wangzan101.mika.core.reflex.ReflexIntent.SettingTarget
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Turns Wi-Fi, Bluetooth or location on or off for "bật bluetooth" without a helper app: apps may no longer switch these
 * themselves, so the main switch of the settings page is pressed through the accessibility service. Said to be done only
 * when the phone itself reports the new state.
 */
internal object SettingsSwitch {
    enum class Result { Already, Done, CouldNot }

    suspend fun set(context: Context, target: SettingTarget, on: Boolean, open: () -> Unit): Result = withContext(Dispatchers.Default) {
        val now = isOn(context, target) ?: return@withContext Result.CouldNot
        if (now == on) return@withContext Result.Already
        val svc = ScreenAccessibility.instance.value ?: return@withContext Result.CouldNot
        open()
        val pressed = withTimeoutOrNull(FIND_MS) {
            while (true) {
                val switch = svc.rootInActiveWindow?.takeIf { it.packageName?.toString()?.contains("settings") == true }?.let(::mainSwitch)
                // only when the page agrees about the present state: another switch on it must not be flipped
                if (switch != null && switch.isChecked == now && press(switch)) return@withTimeoutOrNull true
                delay(150)
            }
            @Suppress("UNREACHABLE_CODE") false
        } ?: return@withContext Result.CouldNot
        suspend fun arrived() = withTimeoutOrNull(CHANGE_MS) { while (isOn(context, target) != on) delay(150); true } == true
        // a radio still busy with the last change ignores the press: once more, if the page still shows the old state
        val changed = pressed && (arrived() ||
            svc.rootInActiveWindow?.let(::mainSwitch)?.takeIf { it.isChecked == now && isOn(context, target) == now }?.let { press(it) && arrived() } == true)
        if (changed) svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
        if (changed) Result.Done else Result.CouldNot
    }

    private fun isOn(context: Context, target: SettingTarget): Boolean? = runCatching {
        when (target) {
            SettingTarget.WIFI -> Settings.Global.getInt(context.contentResolver, Settings.Global.WIFI_ON) != 0
            SettingTarget.BLUETOOTH -> Settings.Global.getInt(context.contentResolver, Settings.Global.BLUETOOTH_ON) != 0
            SettingTarget.LOCATION -> context.getSystemService(LocationManager::class.java)?.isLocationEnabled
            else -> null
        }
    }.getOrNull()

    /** The highest switch on the page: that is the one for the whole feature, others below it are options. */
    private fun mainSwitch(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val found = ArrayList<Pair<Int, AccessibilityNodeInfo>>()
        val queue = ArrayDeque(listOf(root))
        var seen = 0
        while (queue.isNotEmpty() && seen++ < 400) {
            val n = queue.removeFirst()
            if (n.isCheckable && n.isVisibleToUser && n.className?.toString()?.contains("Switch") == true) found += Rect().also(n::getBoundsInScreen).top to n
            for (i in 0 until n.childCount) n.getChild(i)?.let(queue::addLast)
        }
        return found.minByOrNull { it.first }?.second
    }

    private fun press(node: AccessibilityNodeInfo): Boolean {
        var n: AccessibilityNodeInfo? = node
        repeat(4) {
            if (n?.isClickable == true && n?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true) return true
            n = n?.parent
        }
        return false
    }

    private const val FIND_MS = 4_000L
    private const val CHANGE_MS = 3_000L
}
