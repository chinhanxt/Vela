package com.wangzan101.mika.velahub.sos

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.CancellationSignal
import android.provider.CallLog
import android.telephony.SmsManager
import android.telephony.TelephonyManager
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import com.wangzan101.mika.MikaApp
import com.wangzan101.mika.velahub.zalo.ZaloDriver
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.coroutines.resume

/**
 * One emergency alert, run in the app's scope so it keeps going while the dialer and Zalo are on screen:
 * 1. SMS with the location to everyone on the list (works without internet);
 * 2. phone calls down the list until someone picks up;
 * 3. the same message on Zalo to the first person, and a Zalo call when no phone call was answered.
 * [EmergencyActivity] shows [state]; the person can stop at any moment.
 */
object EmergencyRun {
    data class Line(val text: String, val ok: Boolean?)
    data class State(
        val running: Boolean = false,
        val lines: List<Line> = emptyList(),
        val answeredBy: String? = null,
        val finished: Boolean = false,
        val message: String = "",
        /** Only calling family ("gọi con"), not an alert. */
        val family: Boolean = false,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()
    private var job: Job? = null

    private var early: kotlinx.coroutines.Deferred<SosPlace?>? = null

    /** Called when the countdown starts, so the location is usually ready by the time it ends. */
    fun prepare(app: MikaApp) {
        if (job?.isActive == true || early?.isActive == true) return
        early = app.appScope.async { withTimeoutOrNull(12_000) { runCatching { locate(app) }.getOrNull() } }
    }

    fun start(app: MikaApp, reason: String) {
        if (job?.isActive == true) return
        _state.value = State(running = true)
        com.wangzan101.mika.velahub.family.FamilyLog.add(app, "sos", reason.ifBlank { "báo động" })
        job = app.appScope.launch { run(app, reason) }
    }

    /**
     * "Gọi con": phone calls down the list, [first] first, until somebody picks up. When nobody does: with [urgent], the
     * alert message with the location by SMS and Zalo and a Zalo call; otherwise a Zalo note asking them to call back.
     */
    fun startFamily(app: MikaApp, first: SosContact?, urgent: Boolean) {
        if (job?.isActive == true) return
        _state.value = State(running = true, family = true)
        com.wangzan101.mika.velahub.family.FamilyLog.add(app, "sos", if (urgent) "gọi gấp cho người nhà" else "gọi người nhà")
        job = app.appScope.launch { family(app, first, urgent) }
    }

    private suspend fun family(app: MikaApp, first: SosContact?, urgent: Boolean) {
        val contacts = EmergencyPlan.callOrder(listOfNotNull(first) + EmergencyContacts.effective(app))
        if (contacts.isEmpty()) {
            log("Chưa có người nhà nào trong danh sách", false)
            app.reflex.say("Vela chưa biết số của con cháu. Bác nhờ con cài người liên hệ trong Cài đặt của Vela nhé.")
            return finish()
        }
        if (urgent) prepare(app)
        val answered = callDown(app, contacts)
        _state.value = _state.value.copy(answeredBy = answered?.name)
        if (answered != null) return finish()
        val to = contacts.first()
        val zalo = ZaloDriver(app) { null }
        val zaloName = to.zaloName.ifBlank { to.name }
        if (to.phone.isBlank() && !urgent) {
            // reached only on Zalo: that is the call itself, not a way out after unanswered ones
            app.reflex.say("Vela gọi Zalo cho ${to.name}.")
            val called = runCatching { zalo.callNow(zaloName, null) }.getOrDefault(false)
            log(if (called) "Zalo đang đổ chuông tới ${to.name}" else "Chưa gọi được Zalo cho ${to.name}", called)
            if (!called) {
                EmergencyActivity.bringBack(app)
                app.reflex.say("Vela chưa gọi được Zalo cho ${to.name}. Bác thử lại sau một lát nhé.")
            }
            return finish()
        }
        if (urgent) {
            app.reflex.say("Chưa ai nghe máy. Vela nhắn tin kèm vị trí cho mọi người, rồi gọi Zalo cho ${to.name}.")
            val owner = EmergencyContacts.owner(app)
            val place = withTimeoutOrNull(6_000) { (early ?: app.appScope.async { locate(app) }).await() }
            early = null
            val text = EmergencyPlan.message(owner, "gọi gấp mà chưa ai nghe máy", place, battery(app), SimpleDateFormat("HH:mm", Locale.ROOT).format(Date()))
            val sms = coroutineScope { contacts.filter { it.phone.isNotBlank() }.map { c -> async(Dispatchers.IO) { sendSms(app, c.phone, text) } }.awaitAll() }.count { it }
            log(if (sms > 0) "Đã nhắn tin kèm vị trí cho $sms người" else "Tin nhắn SMS chưa gửi đi được", sms == contacts.size)
            val sent = runCatching { zalo.sendNow(zaloName, to.phone, text) }.getOrDefault(false)
            log(if (sent) "Đã nhắn Zalo cho ${to.name}" else "Chưa nhắn được Zalo cho ${to.name}", sent)
            val called = runCatching { zalo.callNow(zaloName, to.phone) }.getOrDefault(false)
            log(if (called) "Zalo đang đổ chuông tới ${to.name}" else "Chưa gọi được Zalo", called)
            if (!called) EmergencyActivity.bringBack(app)
        } else {
            val owner = EmergencyContacts.owner(app).ifBlank { "Bố mẹ" }
            val note = "$owner vừa gọi mà chưa ai nghe máy. Con gọi lại nhé. (Vela)"
            val sent = runCatching { zalo.sendNow(zaloName, to.phone, note) }.getOrDefault(false)
            log(if (sent) "Đã nhắn Zalo nhờ ${to.name} gọi lại" else "Chưa nhắn được Zalo cho ${to.name}", sent)
            EmergencyActivity.bringBack(app)
            app.reflex.say(if (sent) "Chưa ai nghe máy. Vela đã nhắn ${to.name} gọi lại cho bác." else "Chưa ai nghe máy. Bác thử lại sau một lát nhé.")
        }
        finish()
    }

    /** Calls [contacts] in turn; gives the one who picked up, or null. */
    private suspend fun callDown(app: MikaApp, contacts: List<SosContact>): SosContact? {
        for (c in contacts.filter { it.phone.isNotBlank() }) {
            app.reflex.say("Vela đang gọi cho ${c.name}.")
            log("Đang gọi ${c.name}…")
            delay(1_500)
            if (!dial(app, c.phone)) { log("Không gọi được ${c.name}", false); continue }
            if (waitCall(app, c.phone)) { log("${c.name} đã nghe máy", true); return c }
            log("${c.name} không nghe máy", false)
        }
        return null
    }

    fun stop() {
        job?.cancel()
        _state.value = _state.value.copy(running = false, finished = true)
    }

    fun reset() { if (job?.isActive != true) _state.value = State() }

    private fun log(text: String, ok: Boolean? = null) {
        Log.i(TAG, text)
        _state.value = _state.value.copy(lines = _state.value.lines + Line(text, ok))
    }

    private suspend fun run(app: MikaApp, reason: String) {
        val contacts = EmergencyContacts.effective(app)
        val owner = EmergencyContacts.owner(app)
        // at most a few seconds more: help must not wait for GPS
        val place = withTimeoutOrNull(6_000) { (early ?: app.appScope.async { locate(app) }).await() }
        early = null
        val clock = SimpleDateFormat("HH:mm", Locale.ROOT).format(Date())
        val text = EmergencyPlan.message(owner, reason, place, battery(app), clock)
        _state.value = _state.value.copy(message = text)
        if (place != null) log("Đã lấy được vị trí", true) else log("Chưa lấy được vị trí, vẫn báo tiếp", false)

        if (contacts.isEmpty()) {
            // never dial 115 by itself: a misheard "cứu" must not send an ambulance; the number is ready, one tap away
            log("Chưa có người liên hệ: đã mở sẵn số cấp cứu 115, bấm nút gọi màu xanh", null)
            app.reflex.say("Bác chưa có người liên hệ khẩn cấp. Vela mở sẵn số cấp cứu một trăm mười lăm, bác bấm nút gọi màu xanh nhé.")
            runCatching { app.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:115")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            finish()
            return
        }

        // 1. SMS to everyone
        val sms = coroutineScope { contacts.filter { it.phone.isNotBlank() }.map { c -> async(Dispatchers.IO) { sendSms(app, c.phone, text) } }.awaitAll() }.count { it }
        log(if (sms > 0) "Đã gửi tin nhắn cho $sms trên ${contacts.size} người" else "Tin nhắn SMS chưa gửi đi được", sms == contacts.size)

        // 2. Phone calls down the list
        val answered = callDown(app, contacts)
        _state.value = _state.value.copy(answeredBy = answered?.name)

        // 3. Zalo: the same message (with the map link) to the first person; a Zalo call if nobody picked up
        val zaloTo = answered ?: contacts.first()
        val zalo = ZaloDriver(app) { null }
        val zaloName = zaloTo.zaloName.ifBlank { zaloTo.name }
        val sentZalo = runCatching { zalo.sendNow(zaloName, zaloTo.phone, text) }.getOrDefault(false)
        log(if (sentZalo) "Đã nhắn Zalo cho ${zaloTo.name}" else "Chưa nhắn được Zalo cho ${zaloTo.name}", sentZalo)
        if (answered == null) {
            app.reflex.say("Chưa ai nghe máy. Vela gọi Zalo cho ${zaloTo.name}.")
            val called = runCatching { zalo.callNow(zaloName, zaloTo.phone) }.getOrDefault(false)
            log(if (called) "Zalo đang đổ chuông tới ${zaloTo.name}" else "Chưa gọi được Zalo", called)
            if (!called) EmergencyActivity.bringBack(app)
        } else {
            EmergencyActivity.bringBack(app)
            app.reflex.say("${answered.name} đã biết rồi. Bác cứ nằm yên, người nhà đang tới.")
        }
        finish()
    }

    private fun finish() {
        _state.value = _state.value.copy(running = false, finished = true)
    }

    /** "Tôi ổn rồi": tell everyone it is over, so nobody keeps panicking. */
    fun allClear(app: MikaApp) {
        val clock = SimpleDateFormat("HH:mm", Locale.ROOT).format(Date())
        val text = EmergencyPlan.allClear(EmergencyContacts.owner(app), clock)
        app.appScope.launch(Dispatchers.IO) { EmergencyContacts.effective(app).filter { it.phone.isNotBlank() }.forEach { sendSms(app, it.phone, text) } }
    }

    // ------------------------------------------------------------------------------------------------ phone parts
    @SuppressLint("MissingPermission")
    private suspend fun locate(context: Context): SosPlace? {
        val fine = context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarse = context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!fine && !coarse) return null
        val lm = context.getSystemService(LocationManager::class.java) ?: return null
        val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER).filter { runCatching { lm.isProviderEnabled(it) }.getOrDefault(false) }
        val fresh = providers.firstNotNullOfOrNull { p ->
            withTimeoutOrNull(if (p == LocationManager.GPS_PROVIDER) 6_000L else 4_000L) {
                suspendCancellableCoroutine<Location?> { cont ->
                    val cancel = CancellationSignal()
                    cont.invokeOnCancellation { cancel.cancel() }
                    runCatching {
                        LocationManagerCompat.getCurrentLocation(lm, p, cancel, context.mainExecutor) { if (cont.isActive) cont.resume(it) }
                    }.onFailure { if (cont.isActive) cont.resume(null) }
                }
            }
        }
        val best = fresh ?: providers.mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }.maxByOrNull { it.time }
        return best?.let { SosPlace(it.latitude, it.longitude, if (it.hasAccuracy()) it.accuracy else null) }
    }

    private fun battery(context: Context): Int? =
        context.getSystemService(BatteryManager::class.java)?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)?.takeIf { it in 0..100 }

    private suspend fun sendSms(context: Context, phone: String, text: String): Boolean {
        if (context.checkSelfPermission(Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED) return false
        return runCatching {
            val sms = if (Build.VERSION.SDK_INT >= 31) context.getSystemService(SmsManager::class.java) else @Suppress("DEPRECATION") SmsManager.getDefault()
            val parts = sms.divideMessage(text)
            val action = "${context.packageName}.SOS_SMS.${System.nanoTime()}"
            val results = Channel<Boolean>(Channel.UNLIMITED)
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(c: Context?, i: Intent?) { results.trySend(resultCode == Activity.RESULT_OK) }
            }
            ContextCompat.registerReceiver(context, receiver, IntentFilter(action), ContextCompat.RECEIVER_NOT_EXPORTED)
            try {
                val sent = ArrayList(parts.indices.map {
                    PendingIntent.getBroadcast(context, it, Intent(action).setPackage(context.packageName), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_ONE_SHOT)
                })
                sms.sendMultipartTextMessage(phone, null, parts, sent, null)
                // "sent" only when the network took every part
                withTimeoutOrNull(SMS_WAIT_MS) { parts.all { results.receive() } } == true
            } finally {
                runCatching { context.unregisterReceiver(receiver) }
            }
        }.onFailure { if (it is CancellationException) throw it }.getOrDefault(false)
    }

    private fun dial(context: Context, phone: String): Boolean {
        val uri = Uri.fromParts("tel", phone, null)
        val direct = context.checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED
        val intent = Intent(if (direct) Intent.ACTION_CALL else Intent.ACTION_DIAL, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching { context.startActivity(intent) }.isSuccess
    }

    /**
     * Waits for the call to [phone] to start and end, then asks the call log whether it had talk time.
     */
    @SuppressLint("MissingPermission")
    private suspend fun waitCall(context: Context, phone: String): Boolean {
        val tm = context.getSystemService(TelephonyManager::class.java) ?: return false
        val startedAt = System.currentTimeMillis()
        val audio = context.getSystemService(AudioManager::class.java)
        // without the phone-state permission the audio mode still tells that a call is up; never dial the next person over it
        fun state() = runCatching { @Suppress("DEPRECATION") tm.callState }.getOrNull()
            ?: if (audio?.mode == AudioManager.MODE_IN_CALL) TelephonyManager.CALL_STATE_OFFHOOK else TelephonyManager.CALL_STATE_IDLE
        withTimeoutOrNull(12_000) { while (state() == TelephonyManager.CALL_STATE_IDLE) delay(300) } ?: return false
        // a picked-up call may go on for a long time; an unanswered one ends by itself after about a minute
        withTimeoutOrNull(45 * 60_000L) { while (state() != TelephonyManager.CALL_STATE_IDLE) delay(500) }
        delay(1_500) // the call log entry is written just after the call ends
        return EmergencyPlan.answered(lastOutgoingDuration(context, phone, startedAt))
    }

    private fun lastOutgoingDuration(context: Context, phone: String, since: Long): Long? {
        if (context.checkSelfPermission(Manifest.permission.READ_CALL_LOG) != PackageManager.PERMISSION_GRANTED) return null
        val want = EmergencyPlan.digits(phone)
        return runCatching {
            context.contentResolver.query(
                CallLog.Calls.CONTENT_URI, arrayOf(CallLog.Calls.NUMBER, CallLog.Calls.DURATION, CallLog.Calls.TYPE),
                "${CallLog.Calls.DATE} >= ?", arrayOf((since - 5_000).toString()), "${CallLog.Calls.DATE} DESC",
            )?.use { c ->
                while (c.moveToNext()) {
                    if (c.getInt(2) == CallLog.Calls.OUTGOING_TYPE && EmergencyPlan.digits(c.getString(0).orEmpty()) == want) return@use c.getLong(1)
                }
                null
            }
        }.getOrNull()
    }

    /** Where the phone is now (for the family's "mẹ đang ở đâu"), or null within ten seconds. */
    internal suspend fun whereNow(app: MikaApp): SosPlace? = withTimeoutOrNull(10_000) { runCatching { locate(app) }.getOrNull() }

    /** One SMS, true once the network took it. */
    internal suspend fun smsNow(app: MikaApp, phone: String, text: String): Boolean = phone.isNotBlank() && sendSms(app, phone, text)

    private const val TAG = "VelaSos"
    private const val SMS_WAIT_MS = 10_000L
}
