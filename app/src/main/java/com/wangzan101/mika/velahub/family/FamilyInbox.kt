package com.wangzan101.mika.velahub.family

import android.app.KeyguardManager
import android.app.Notification
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Bundle
import android.os.Parcelable
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Telephony
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import androidx.core.content.ContextCompat
import com.wangzan101.mika.MikaApp
import com.wangzan101.mika.core.reflex.ReflexOutcome
import com.wangzan101.mika.velahub.sos.EmergencyContacts
import com.wangzan101.mika.velahub.sos.EmergencyPlan
import com.wangzan101.mika.velahub.sos.EmergencyRun
import com.wangzan101.mika.velahub.sos.SosContact
import com.wangzan101.mika.velahub.orb.CallQuiet
import com.wangzan101.mika.velahub.zalo.ZaloDriver
import com.wangzan101.mika.velahub.zalo.ZaloText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * "Con cháu nhờ Vela": a son or daughter far away writes to the parent on Zalo (or by SMS) "Vela ơi, nhắc mẹ uống thuốc
 * lúc 8 giờ tối", and Vela on the parent's phone does it, tells the parent aloud, and answers them.
 *
 * Only people on the parent's family list are heard, only messages that start by calling Vela, and only safe things are
 * done ([FamilyRequests.allowed]). The answer goes back through the notification's own reply (works with the phone
 * locked), else through Zalo itself, else by SMS.
 */
class FamilyInbox private constructor(private val app: MikaApp) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val one = Mutex()
    private val seen = LinkedHashMap<String, Long>()
    /** Vela's latest answers: they come back in the chat's own notification. */
    private val mine = ArrayList<String>()
    private var sms: BroadcastReceiver? = null

    /** Where the answer goes. */
    private class Back(val notification: Notification?, val smsTo: String?, val contact: SosContact, val zaloName: String, val dry: Boolean = false)

    /**
     * Debug builds: a message as if [from] (a family name) had written [text] on Zalo. Everything happens on this phone
     * (what Vela says and does), but the answer is only logged, never sent.
     */
    fun simulate(from: String, text: String) {
        val ask = FamilyRequests.forVela(text)
        val who = family().firstOrNull { FamilyRequests.samePerson(from, it.zaloName.ifBlank { it.name }) }
            ?: SosContact(from, "")
        if (ask == null) { if (readsAloud(app)) tellOf(who, text); return }
        take(ask, Back(null, null, who, from, dry = true))
    }

    fun start() {
        if (sms != null) return
        val r = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
                val parts = runCatching { Telephony.Sms.Intents.getMessagesFromIntent(intent) }.getOrNull() ?: return
                val from = parts.firstOrNull()?.originatingAddress ?: return
                val body = parts.joinToString("") { it?.messageBody.orEmpty() }
                val ask = FamilyRequests.forVela(body) ?: return
                val who = family().firstOrNull { it.phone.isNotBlank() && EmergencyPlan.digits(it.phone) == EmergencyPlan.digits(from) } ?: return
                take(ask, Back(null, from, who, who.zaloName.ifBlank { who.name }))
            }
        }
        sms = runCatching {
            ContextCompat.registerReceiver(app, r, IntentFilter(Telephony.Sms.Intents.SMS_RECEIVED_ACTION), ContextCompat.RECEIVER_EXPORTED); r
        }.getOrNull()
    }

    /** A Zalo notification, from the accessibility service. */
    fun onNotification(pkg: String?, data: Parcelable?) {
        if (pkg != ZALO) return
        val n = data as? Notification ?: return
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0 || n.category == Notification.CATEGORY_CALL || n.flags and Notification.FLAG_ONGOING_EVENT != 0) return
        val x = n.extras ?: return
        val title = x.getCharSequence(Notification.EXTRA_TITLE)?.toString()
        val last = lastMessage(x)
        val text = last?.first ?: x.getCharSequence(Notification.EXTRA_TEXT)?.toString()
        val stamp = last?.second ?: n.`when`
        val (sender, message) = FamilyRequests.sender(title, text) ?: return
        if (synchronized(mine) { message.trim() in mine }) return
        val who = family().firstOrNull { FamilyRequests.samePerson(sender, it.zaloName.ifBlank { it.name }) }
        val ask = FamilyRequests.forVela(message)
        if (who == null) {
            if (ask != null) Log.i(TAG, "a request from someone not on the family list was ignored")
            return
        }
        val back = Back(n, null, who, sender)
        if (ask != null) take(ask, back, stamp) else if (readsAloud(app) && first(back, message, stamp)) tellOf(who, message)
    }

    /** An ordinary message from the family, read out. */
    private fun tellOf(who: SosContact, message: String) {
        scope.launch {
            one.withLock { if (!asleep() && !CallQuiet.now(app)) aloud("${who.name} nhắn: ${ZaloText.sayable(message).take(READ_MAX)}") }
        }
    }

    // ------------------------------------------------------------------------------------------------ the open chat
    private var looking: Job? = null
    @Volatile private var lastZaloEvent = 0L
    private var openChat = ""
    private var rows = emptyList<String>()

    /**
     * Zalo shows no notification for the chat that is open on the screen, so there the messages are read where they
     * appear. Only rows that arrive while it is open count: what was there before was answered then, or is old.
     */
    fun onZaloScreen(root: () -> AccessibilityNodeInfo?) {
        // reading the screen runs on Zalo's own thread: never while it scrolls or draws, only once it has come to rest
        lastZaloEvent = SystemClock.elapsedRealtime()
        if (looking?.isActive == true || family().isEmpty()) return
        looking = scope.launch {
            while (true) {
                val rest = lastZaloEvent + SCREEN_SETTLE_MS - SystemClock.elapsedRealtime()
                if (rest <= 0) break
                delay(rest)
            }
            runCatching { readChat(root() ?: return@launch) }
        }
    }

    private fun readChat(root: AccessibilityNodeInfo) {
        if (root.packageName?.toString() != ZALO) { openChat = ""; return }
        fun find(id: String) = root.findAccessibilityNodeInfosByViewId("$ZALO:id/$id").firstOrNull { it.isVisibleToUser }
        val list = find("chatlinelist")
        val title = find("actionbar_txtTitle")?.text?.toString()?.trim().orEmpty()
        if (list == null || title.isEmpty()) { openChat = ""; return }
        val who = family().firstOrNull { FamilyRequests.samePerson(title, it.zaloName.ifBlank { it.name }) } ?: run { openChat = ""; return }
        // scrolled up into older messages: nothing there is new
        if (list.actionList.contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD)) return
        val now = (0 until list.childCount).mapNotNull { list.getChild(it)?.text?.toString() }.map { ZaloText.messages(listOf(it)).firstOrNull().orEmpty() }.filter { it.isNotEmpty() }
        if (now.isEmpty()) return
        val fresh = if (openChat == title) FamilyRequests.arrived(rows, now) else emptyList()
        openChat = title
        rows = now
        for (m in fresh) FamilyRequests.forVela(m)?.let { take(it, Back(null, null, who, title)) }
    }

    /** The newest message in the notification and when it was written. */
    @Suppress("DEPRECATION")
    private fun lastMessage(x: Bundle): Pair<String, Long>? =
        x.getParcelableArray(Notification.EXTRA_MESSAGES)?.mapNotNull { it as? Bundle }?.lastOrNull()
            ?.let { b -> b.getCharSequence("text")?.toString()?.let { it to b.getLong("time") } }

    private fun family(): List<SosContact> = EmergencyContacts.effective(app)

    /**
     * True the first time a message is seen. The same notification comes from two services and is posted again when the
     * chat updates; the same words sent again later are a new message.
     */
    private fun first(back: Back, message: String, stamp: Long): Boolean {
        val now = SystemClock.elapsedRealtime()
        val words = back.zaloName + "|" + FamilyRequests.fold(message)
        synchronized(seen) {
            seen.entries.removeAll { now - it.value > REPEAT_MS }
            if (seen["$words|$stamp"] != null || seen[words]?.let { now - it < SAME_MS } == true) return false
            seen["$words|$stamp"] = now
            seen[words] = now
        }
        return true
    }

    private fun take(ask: String, back: Back, stamp: Long = System.currentTimeMillis()) {
        if (!first(back, ask, stamp)) return
        Log.i(TAG, "request: ${FamilyRequests.parse(ask).javaClass.simpleName}")
        scope.launch { one.withLock { runCatching { handle(ask, back) }.onFailure { Log.w(TAG, "family request failed", it) } } }
    }

    /** Nobody wants a loud voice at night. */
    private fun asleep(): Boolean = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY).let { it >= 22 || it < 6 }

    /** Says it at the volume the person chose: Vela never changes that by itself. */
    private suspend fun aloud(text: String) {
        val t0 = SystemClock.elapsedRealtime()
        try {
            withContext(Dispatchers.Main) {
                // not over the person, and not into Vela's own ear
                withTimeoutOrNull(WAIT_FOR_THEM_MS) { while (app.talk.hearingSomeone) delay(200) }
                // and not into the middle of what Vela is saying: that sentence would be lost
                withTimeoutOrNull(WAIT_FOR_VOICE_MS) {
                    var quiet = 0
                    while (quiet < 3) { delay(150); quiet = if (app.talk.voicingNow) 0 else quiet + 1 }
                }
                app.talk.lend()
                try { app.reflex.tell(text) } finally { app.talk.giveBack() }
            }
        } finally {
            Log.i(TAG, "said ${text.length} letters in ${SystemClock.elapsedRealtime() - t0} ms")
        }
    }

    private suspend fun handle(ask: String, back: Back) {
        val name = back.contact.name
        val owner = EmergencyContacts.owner(app).ifBlank { "Bố/mẹ" }
        when (val a = FamilyRequests.parse(ask)) {
            FamilyAsk.Help -> reply(back, FamilyRequests.HELP)
            FamilyAsk.Ring -> { FamilyLog.add(app, "family", "$name tìm điện thoại"); reply(back, RingHere.start(app, name)) }
            FamilyAsk.Status -> {
                val bm = app.getSystemService(BatteryManager::class.java)
                val battery = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)?.takeIf { it in 0..100 }
                val last = FamilyLog.lastActive(app)?.let { (System.currentTimeMillis() - it) / 60_000L }
                val text = FamilyReport.text(owner, last, battery, bm?.isCharging == true, FamilyLog.today(app), ::clock)
                reply(back, text)
                aloud("$name vừa hỏi thăm bác. Vela đã báo cho $name rồi.")
            }
            FamilyAsk.Where -> {
                val place = EmergencyRun.whereNow(app)
                reply(back, if (place == null) "Vela chưa lấy được vị trí của $owner lúc này." else "$owner đang ở đây: ${EmergencyPlan.mapLink(place)}")
                aloud("$name hỏi bác đang ở đâu. Vela đã gửi vị trí cho $name.")
            }
            is FamilyAsk.Relay -> {
                if (asleep()) {
                    reply(back, "Đang khuya nên Vela chưa đọc to cho $owner nghe. Con nhắn lại sau 6 giờ sáng nhé.")
                    return
                }
                aloud("$name nhắn bác: ${a.words}")
                reply(back, "Vela đã đọc cho $owner nghe: \"${a.words}\"")
            }
            is FamilyAsk.CallBack -> {
                aloud("$name nhờ Vela gọi ${if (a.video) "video" else ""} lại. Vela gọi nhé.")
                val called = !back.dry && unlocked() && runCatching { ZaloDriver(app) { null }.callNow(back.zaloName, back.contact.phone, a.video) }.getOrDefault(false)
                if (!called) reply(back, "Máy của $owner đang khoá nên Vela chưa gọi được. Con gọi cho $owner nhé.")
            }
            is FamilyAsk.Do -> {
                val intent = app.reflex.match(a.sentence)
                if (intent == null && !FamilyRequests.soundsLikeWork(ask)) {
                    // called Vela, but it is something to say to the parent rather than something to do
                    if (asleep()) reply(back, "Đang khuya nên Vela chưa đọc to cho $owner nghe. Con nhắn lại sau 6 giờ sáng nhé.")
                    else { aloud("$name nhắn bác: ${ZaloText.sayable(ask).take(READ_MAX)}"); reply(back, "Vela đã đọc cho $owner nghe: \"$ask\"") }
                    return
                }
                if (intent == null || !FamilyRequests.allowed(intent)) {
                    reply(back, "Vela chưa làm được từ xa việc này: \"$ask\". Con gọi cho $owner nhé. ${FamilyRequests.HELP}")
                    return
                }
                val out = app.reflex.execute(intent, speakFeedback = false)
                val done = (out as? ReflexOutcome.Handled)?.let { h -> h.spokenReply.ifBlank { h.displayReply } }?.takeIf { it.isNotBlank() }
                if (done == null) {
                    reply(back, "Vela chưa làm được: \"$ask\".")
                    return
                }
                // setting an alarm puts the clock in front for a moment, which would cut the sentence off
                delay(SETTLE_MS)
                aloud("$name nhờ Vela. $done")
                FamilyLog.add(app, "family", "$name: $ask")
                reply(back, "Vela đã làm trên máy $owner: $done")
            }
        }
    }

    // ------------------------------------------------------------------------------------------------ answering
    private suspend fun reply(back: Back, text: String) {
        synchronized(mine) { mine += text.trim(); while (mine.size > 20) mine.removeAt(0) }
        if (back.dry) return log("would answer ${back.contact.name}: $text")
        if (back.notification != null && replyInline(back.notification, text)) return log("answered in the notification")
        back.smsTo?.let { if (EmergencyRun.smsNow(app, it, text)) return log("answered by SMS") }
        if (unlocked() && runCatching { ZaloDriver(app) { null }.sendNow(back.zaloName, back.contact.phone, text) }.getOrDefault(false)) return log("answered in Zalo")
        if (EmergencyRun.smsNow(app, back.contact.phone, text)) return log("answered by SMS")
        log("could not answer")
    }

    /** The "Trả lời" action of the notification itself, as Android Auto and watches use it. */
    private fun replyInline(n: Notification, text: String): Boolean {
        val action = n.actions?.firstOrNull { it.remoteInputs?.isNotEmpty() == true } ?: return false
        return NoticeHub.send(app, action, text)
    }

    private fun unlocked(): Boolean =
        app.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == false && app.getSystemService(PowerManager::class.java)?.isInteractive == true

    private fun clock(ms: Long) = SimpleDateFormat("HH:mm", Locale.ROOT).format(Date(ms))
    private fun log(s: String) { Log.i(TAG, s) }

    companion object {
        private const val TAG = "VelaFamily"
        private const val ZALO = "com.zing.zalo"
        private const val REPEAT_MS = 10 * 60_000L
        private const val SAME_MS = 6_000L
        private const val SETTLE_MS = 1_600L
        private const val WAIT_FOR_THEM_MS = 10_000L
        private const val WAIT_FOR_VOICE_MS = 20_000L
        private const val SCREEN_SETTLE_MS = 900L
        private const val READ_MAX = 300
        private const val PREFS = "vela_family_inbox"
        private const val KEY_READ = "read_aloud"

        /** Ordinary messages from the family are read aloud as they come. */
        fun readsAloud(context: Context): Boolean = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_READ, true)
        fun setReadsAloud(context: Context, on: Boolean) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_READ, on).apply()
        @Volatile private var made: FamilyInbox? = null
        fun get(context: Context): FamilyInbox =
            made ?: synchronized(this) { made ?: FamilyInbox(context.applicationContext as MikaApp).also { made = it } }
    }
}
