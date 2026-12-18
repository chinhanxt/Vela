package com.wangzan101.mika.velahub.zalo

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Rect
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import androidx.core.content.ContextCompat
import com.wangzan101.mika.BuildConfig
import kotlinx.coroutines.launch

/**
 * Debug builds only: `adb shell am broadcast -a com.wangzan101.mika.debug.DUMP_TREE [--ez text true]` logs the active
 * window's accessibility tree (class, id, description, flags, bounds) under the tag VelaTree. Text is left out unless asked.
 */
internal object A11yTreeDump {
    private const val ACTION = "com.wangzan101.mika.debug.DUMP_TREE"
    private const val TAG = "VelaTree"

    fun register(service: AccessibilityService) {
        if (!BuildConfig.DEBUG) return
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                val withText = intent?.getBooleanExtra("text", false) == true
                val root = service.rootInActiveWindow ?: run { Log.i(TAG, "no active window"); return }
                Log.i(TAG, "pkg=${root.packageName}")
                walk(root, 0, withText)
            }
        }
        runCatching {
            ContextCompat.registerReceiver(service, receiver, IntentFilter(ACTION), ContextCompat.RECEIVER_EXPORTED)
        }
        // `am broadcast -a com.wangzan101.mika.debug.SAY --es text "…"`: the words go through the fast path as if spoken
        val say = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                val text = intent?.getStringExtra("text") ?: return
                val app = service.application as? com.wangzan101.mika.MikaApp ?: return
                kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Main).launch {
                    val t0 = android.os.SystemClock.elapsedRealtime()
                    val match = app.reflex.match(text)
                    if (match == null) { Log.i("VelaSay", "PASS (no reflex) text=$text"); return@launch }
                    // emergencies are only ever drilled from here: never text or call real family while testing
                    if (match is com.wangzan101.mika.core.reflex.ReflexIntent.Emergency) {
                        com.wangzan101.mika.velahub.sos.EmergencyActivity.drill(app)
                        Log.i("VelaSay", "${android.os.SystemClock.elapsedRealtime() - t0} ms $match -> DRILL")
                        return@launch
                    }
                    val out = runCatching { app.reflex.execute(match) }.getOrElse { Log.w("VelaSay", "error", it); return@launch }
                    Log.i("VelaSay", "${android.os.SystemClock.elapsedRealtime() - t0} ms $match -> $out")
                }
            }
        }
        runCatching {
            ContextCompat.registerReceiver(service, say, IntentFilter("com.wangzan101.mika.debug.SAY"), ContextCompat.RECEIVER_EXPORTED)
        }
    }

    private fun walk(n: AccessibilityNodeInfo, depth: Int, withText: Boolean) {
        if (depth > 40) return
        val r = Rect().also(n::getBoundsInScreen)
        val flags = buildString {
            if (n.isClickable) append('C')
            if (n.isLongClickable) append('L')
            if (n.isEditable) append('E')
            if (n.isScrollable) append('S')
            if (n.isFocusable) append('F')
        }
        val text = n.text?.toString().orEmpty()
        val shown = if (withText) text.take(60) else if (text.isEmpty()) "" else "#${text.length}"
        Log.i(TAG, "${" ".repeat(depth)}${n.className?.toString()?.substringAfterLast('.')} id=${n.viewIdResourceName?.substringAfter(":id/")} " +
            "desc=${n.contentDescription?.toString()?.take(50)} t=$shown [$flags] ${r.left},${r.top},${r.right},${r.bottom}")
        for (i in 0 until n.childCount) n.getChild(i)?.let { walk(it, depth + 1, withText) }
    }
}
