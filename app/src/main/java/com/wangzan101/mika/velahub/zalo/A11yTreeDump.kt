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
        if (!BuildConfig.TEST_HOOKS) return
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
        // `am broadcast -a com.wangzan101.mika.debug.MED --es name "thuốc huyết áp" --ei in 20 [--ei again 30]`: a medicine
        // reminder in `in` seconds (the plan is added at that time of day), asked again every `again` seconds instead of 10 minutes
        val med = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                val name = intent?.getStringExtra("name") ?: "thuốc huyết áp"
                val inS = intent?.getIntExtra("in", 20) ?: 20
                val app = service.application as? com.wangzan101.mika.MikaApp ?: return
                com.wangzan101.mika.velahub.meds.MedStore.setAgainSeconds(app, intent?.getIntExtra("again", 0)?.takeIf { it > 0 })
                val at = java.util.Calendar.getInstance().apply { add(java.util.Calendar.SECOND, inS) }
                val plan = com.wangzan101.mika.velahub.meds.MedStore.add(app, name, listOf(com.wangzan101.mika.core.reflex.MedSlot(at.get(java.util.Calendar.HOUR_OF_DAY), at.get(java.util.Calendar.MINUTE))))
                    .firstOrNull() ?: com.wangzan101.mika.velahub.meds.MedStore.plans(app).firstOrNull { it.name == name } ?: return
                com.wangzan101.mika.velahub.meds.MedAlarms.rearm(app)
                com.wangzan101.mika.velahub.meds.MedAlarms.test(app, plan.id, inS)
                Log.i("VelaMeds", "test reminder ${plan.id} in $inS s")
            }
        }
        runCatching { ContextCompat.registerReceiver(service, med, IntentFilter("com.wangzan101.mika.debug.MED"), ContextCompat.RECEIVER_EXPORTED) }
        // `am broadcast -a com.wangzan101.mika.debug.SAY --es text "…"`: the words go through the fast path as if spoken
        val say = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                val text = intent?.getStringExtra("text") ?: return
                // `--ez real true`: really call and message the family list, only for a test the person agreed to
                val real = intent.getBooleanExtra("real", false)
                val app = service.application as? com.wangzan101.mika.MikaApp ?: return
                kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Main).launch {
                    val t0 = android.os.SystemClock.elapsedRealtime()
                    val match = app.reflex.match(text)
                    // `--ez chat true`: words no quick command takes go into the conversation, as if spoken on Vela's screen
                    if (match == null && intent.getBooleanExtra("chat", false)) {
                        val size = app.chat.ui.value.exchanges.size
                        app.talk.typed(text)
                        var first = 0L
                        kotlinx.coroutines.withTimeoutOrNull(60_000) {
                            while (true) {
                                val ex = app.chat.ui.value.exchanges.let { l -> l.lastOrNull()?.takeIf { l.size > size } }
                                if (first == 0L && !ex?.draft.isNullOrBlank()) first = android.os.SystemClock.elapsedRealtime() - t0
                                if (ex != null && ex.status != com.wangzan101.mika.chat.ui.ExchangeStatus.Working) {
                                    Log.i("VelaSay", "CHAT first=$first ms all=${android.os.SystemClock.elapsedRealtime() - t0} ms ${ex.status.javaClass.simpleName}: ${(ex.deskReply ?: ex.status.toString()).take(200)}")
                                    break
                                }
                                kotlinx.coroutines.delay(40)
                            }
                        } ?: Log.i("VelaSay", "CHAT still working after 60 s")
                        return@launch
                    }
                    if (match == null) { Log.i("VelaSay", "PASS (no reflex) text=$text"); return@launch }
                    // emergencies are only ever drilled from here: never text or call real family while testing
                    if (!real && match is com.wangzan101.mika.core.reflex.ReflexIntent.CallFamily) {
                        com.wangzan101.mika.velahub.sos.EmergencyActivity.family(app, drill = true)
                        Log.i("VelaSay", "${android.os.SystemClock.elapsedRealtime() - t0} ms $match -> DRILL")
                        return@launch
                    }
                    if (!real && match is com.wangzan101.mika.core.reflex.ReflexIntent.Emergency) {
                        com.wangzan101.mika.velahub.sos.EmergencyActivity.open(app, match.reason, match.explicit, drill = true)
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
            // `am broadcast -a com.wangzan101.mika.debug.FAMILY --es from Lan --es text "Vela ơi mẹ thế nào"`: a family request, answer only logged
            ContextCompat.registerReceiver(service, object : BroadcastReceiver() {
                override fun onReceive(context: Context?, intent: Intent?) {
                    com.wangzan101.mika.velahub.family.FamilyInbox.get(service).simulate(intent?.getStringExtra("from").orEmpty(), intent?.getStringExtra("text").orEmpty())
                }
            }, IntentFilter("com.wangzan101.mika.debug.FAMILY"), ContextCompat.RECEIVER_EXPORTED)
            // `am broadcast -a com.wangzan101.mika.debug.LIVE --ez on true --es server https://…`: the live voice; logs the pairing code
            ContextCompat.registerReceiver(service, object : BroadcastReceiver() {
                override fun onReceive(context: Context?, intent: Intent?) {
                    val live = (service.application as? com.wangzan101.mika.MikaApp)?.talk?.live ?: return
                    // `--es habit "mở cải lương"`: as if it had been asked for at this time on the last three days
                    intent?.getStringExtra("habit")?.let { h -> for (d in 1..3) com.wangzan101.mika.velahub.HabitStore.note(service, "mo_video", h, System.currentTimeMillis() - d * 86_400_000L); return }
                    intent?.getStringExtra("steps")?.let { steps ->
                        // `--es steps "mở Đồng hồ; bấm Hẹn giờ" [--es heard "gửi đi"]`: Vela's fingers alone, without the server
                        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Main).launch { Log.i("VelaLive", "STEPS ${live.tryOut(steps, intent.getStringExtra("heard").orEmpty())}") }
                        return
                    }
                    if (intent?.hasExtra("on") == true) live.settings.on = intent.getBooleanExtra("on", false)
                    intent?.getStringExtra("server")?.let { live.settings.server = it; live.changed() }
                    kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Main).launch { Log.i("VelaLive", "on=${live.settings.on} known=${live.check()} code=${live.code}") }
                }
            }, IntentFilter("com.wangzan101.mika.debug.LIVE"), ContextCompat.RECEIVER_EXPORTED)
            // `am broadcast -a com.wangzan101.mika.debug.CALL --es said "tôi là công an…"` (or `--ez drill true`): words heard in the call going on
            ContextCompat.registerReceiver(service, object : BroadcastReceiver() {
                override fun onReceive(context: Context?, intent: Intent?) {
                    val guard = com.wangzan101.mika.velahub.callscam.VelaCallScamGuardian.get(service)
                    if (intent?.getBooleanExtra("drill", false) == true) guard.runRealisticScamDrill()
                    intent?.getStringExtra("said")?.let(guard::feedTranscriptForCheck)
                    // `--es ringing "0912 345 678" [--es number 0912345678]`: as if the phone app showed this caller; empty ends it
                    intent?.getStringExtra("ringing")?.let { t -> (service.application as? com.wangzan101.mika.MikaApp)?.let { com.wangzan101.mika.velahub.callscam.IncomingStranger.get(it).simulate(t, intent.getStringExtra("number")) } }
                }
            }, IntentFilter("com.wangzan101.mika.debug.CALL"), ContextCompat.RECEIVER_EXPORTED)
            // `am broadcast -a com.wangzan101.mika.debug.FALL`: as if the phone felt a fall (a drill: nobody is called)
            ContextCompat.registerReceiver(service, object : BroadcastReceiver() {
                override fun onReceive(context: Context?, intent: Intent?) { com.wangzan101.mika.velahub.sos.EmergencyActivity.fall(service, drill = true) }
            }, IntentFilter("com.wangzan101.mika.debug.FALL"), ContextCompat.RECEIVER_EXPORTED)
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
