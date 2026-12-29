package com.wangzan101.mika.velahub.callscam

import android.Manifest
import android.app.Notification
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.Build
import android.telecom.TelecomManager
import android.telephony.TelephonyManager
import android.util.Log
import android.view.Gravity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.wangzan101.mika.MikaApp
import com.wangzan101.mika.cap.phone.a11y.OverlayPlacement
import com.wangzan101.mika.cap.phone.a11y.OverlayWindow
import com.wangzan101.mika.cap.phone.a11y.ScreenAccessibility
import com.wangzan101.mika.core.safety.callscam.StrangerCall
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Says that nobody in the contacts has this number while the phone still rings, before anybody has picked it up. The
 * phone app's own notification tells who is ringing; where Vela may read the phone's state, that does too.
 */
internal class IncomingStranger private constructor(private val app: MikaApp) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var telling: Job? = null
    private var toldAt = 0L
    /** What is known of the call that rings now. */
    private var title: String? = null
    private var number: String? = null
    private var label: String? = null

    fun start() {
        val r = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                @Suppress("DEPRECATION")
                when (intent?.getStringExtra(TelephonyManager.EXTRA_STATE)) {
                    TelephonyManager.EXTRA_STATE_RINGING -> { intent.getStringExtra(TelephonyManager.EXTRA_INCOMING_NUMBER)?.let { number = it }; rings() }
                    TelephonyManager.EXTRA_STATE_IDLE, TelephonyManager.EXTRA_STATE_OFFHOOK -> over()
                }
            }
        }
        runCatching { ContextCompat.registerReceiver(app, r, IntentFilter(TelephonyManager.ACTION_PHONE_STATE_CHANGED), ContextCompat.RECEIVER_EXPORTED) }
    }

    /** A notification of a call, from any app: only the phone app's incoming ones count. */
    fun onCallNotice(pkg: String, n: Notification) {
        if (pkg != app.getSystemService(TelecomManager::class.java)?.defaultDialerPackage && !pkg.endsWith(".incallui")) return
        if (Build.VERSION.SDK_INT >= 31 && n.extras.getInt(Notification.EXTRA_CALL_TYPE, 1) != 1) return
        if (!ringing()) return
        val shown = n.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
        // without the line's own word only a notification that can be answered is a ringing one, and that is told once
        if (!mayAsk() && (n.actions.orEmpty().none { ANSWER.containsMatchIn(it.title?.toString()?.lowercase().orEmpty()) } || shown == title && System.currentTimeMillis() - toldAt < AGAIN_MS)) return
        title = n.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
        val rest = listOf(Notification.EXTRA_TITLE, Notification.EXTRA_TEXT, Notification.EXTRA_SUB_TEXT).mapNotNull { n.extras.getCharSequence(it)?.toString() }.joinToString(" ")
        label = LABEL.find(rest.lowercase())?.value
        rings()
    }

    private var pretended = false

    /** For the test hooks, on phones without a line. */
    fun simulate(shown: String, from: String?) {
        over()
        pretended = shown.isNotEmpty()
        if (pretended) { title = shown; number = from; rings() }
    }

    private fun mayAsk() = app.checkSelfPermission(Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED

    private fun ringing(): Boolean {
        if (pretended) return true
        if (!mayAsk()) return true
        @Suppress("DEPRECATION")
        return runCatching { app.getSystemService(TelephonyManager::class.java)?.callState == TelephonyManager.CALL_STATE_RINGING }.getOrDefault(true)
    }

    private fun rings() {
        if (telling?.isActive == true || !VelaCallScamGuardian.get(app).state.value.shieldEnabled) return
        if (System.currentTimeMillis() - toldAt < SAME_CALL_MS) return
        telling = scope.launch {
            // the first ring first, and by then both sources have told what they know
            delay(FIRST_RING_MS)
            if (!ringing()) return@launch
            val saved = number?.let { VelaCallScamGuardian.get(app).savedInContacts(it) } ?: title?.takeIf { t -> t.count(Char::isDigit) >= 3 }?.let { VelaCallScamGuardian.get(app).savedInContacts(it) }
            val who = StrangerCall.judge(title, number, saved)
            val line = StrangerCall.line(who, label)
            Log.i(TAG, "rings: $who${label?.let { ", the network says so too" }.orEmpty()}")
            toldAt = System.currentTimeMillis()
            if (line == null) return@launch
            val card = show(line)
            try {
                if (app.getSystemService(AudioManager::class.java)?.ringerMode == AudioManager.RINGER_MODE_NORMAL) app.reflex.tell(line)
                var left = CARD_MS
                while (left > 0 && ringing()) { delay(LOOK_MS); left -= LOOK_MS }
            } finally {
                card?.close()
            }
        }
    }

    private fun over() {
        telling?.cancel()
        title = null; number = null; label = null
        toldAt = 0L
    }

    /** Below the middle: the phone app shows the call on top, and its buttons stand at the very bottom. */
    private fun show(line: String): OverlayWindow? = ScreenAccessibility.instance.value?.overlays()?.let { host ->
        host.open(OverlayPlacement(Gravity.CENTER), touchable = false) {
            Column(Modifier.fillMaxWidth().padding(16.dp).clip(RoundedCornerShape(28.dp)).background(Color(0xFFB3261E)).padding(24.dp)) {
                Text("Số lạ đang gọi", color = Color.White, fontSize = 30.sp, lineHeight = 38.sp, fontWeight = FontWeight.Bold)
                Text(line, Modifier.padding(top = 6.dp), color = Color.White, fontSize = 22.sp, lineHeight = 30.sp)
            }
        }?.also { it.setWidth(host.area().width) }
    }

    companion object {
        private const val TAG = "VelaCall"
        private const val FIRST_RING_MS = 1_500L
        private const val CARD_MS = 40_000L
        private const val LOOK_MS = 400L
        private const val SAME_CALL_MS = 60_000L
        private const val AGAIN_MS = 10 * 60_000L
        private val ANSWER = Regex("trả lời|chấp nhận|nghe|answer|accept")
        private val LABEL = Regex("quảng cáo|lừa đảo|làm phiền|spam|rác|nghi ngờ")
        @Volatile private var one: IncomingStranger? = null
        fun get(app: MikaApp): IncomingStranger = one ?: synchronized(this) { one ?: IncomingStranger(app).also { one = it } }
    }
}
