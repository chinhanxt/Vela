package com.wangzan101.mika.velahub.callscam

import android.app.Notification
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Parcelable
import android.os.SystemClock
import android.provider.Telephony
import androidx.core.content.ContextCompat
import com.wangzan101.mika.velahub.LocalVnScamDetector
import com.wangzan101.mika.velahub.RiskLevel
import com.wangzan101.mika.velahub.ScamVerdict
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Checks every incoming message by itself: SMS straight from the radio, and Zalo / Messenger / Telegram /
 * mail… from the notification the accessibility service already sees. Nothing to paste, nothing to tap.
 * Only a risky verdict reaches the user (spoken + heads-up), and the same text is judged once.
 */
internal object MessageScamRules {
    /** Apps whose notifications carry messages from other people. The default SMS app is added at runtime. */
    val MESSAGING = setOf(
        "com.samsung.android.messaging", "com.google.android.apps.messaging", "com.android.mms",
        "com.zing.zalo", "com.facebook.orca", "com.facebook.mlite", "com.facebook.katana",
        "org.telegram.messenger", "org.thunderdog.challegram", "com.viber.voip", "com.whatsapp",
        "jp.naver.line.android", "com.skype.raider", "com.google.android.gm", "com.microsoft.office.outlook",
        "com.instagram.android", "com.ss.android.ugc.trill", "com.zhiliaoapp.musically",
    )

    private val LABELS = mapOf(
        "com.zing.zalo" to "Zalo", "com.facebook.orca" to "Messenger", "com.facebook.mlite" to "Messenger",
        "com.facebook.katana" to "Facebook", "org.telegram.messenger" to "Telegram", "org.thunderdog.challegram" to "Telegram",
        "com.viber.voip" to "Viber", "com.whatsapp" to "WhatsApp", "jp.naver.line.android" to "LINE",
        "com.skype.raider" to "Skype", "com.google.android.gm" to "Gmail", "com.microsoft.office.outlook" to "Outlook",
        "com.instagram.android" to "Instagram", "com.ss.android.ugc.trill" to "TikTok", "com.zhiliaoapp.musically" to "TikTok",
    )

    fun isMessaging(pkg: String?, defaultSms: String?): Boolean =
        pkg != null && (pkg in MESSAGING || pkg == defaultSms)

    fun label(pkg: String?): String = LABELS[pkg] ?: "tin nhắn"

    /** Title, body and every expanded line, each once, in order. */
    fun join(parts: List<CharSequence?>): String =
        parts.mapNotNull { it?.toString()?.trim()?.takeIf(String::isNotEmpty) }
            .distinct()
            .joinToString("\n")
            .take(MAX_CHARS)

    /** Same words (case, spacing and punctuation aside) count as the same message. */
    fun key(text: String): Int =
        text.lowercase().replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim().take(240).hashCode()

    fun worthSaying(level: RiskLevel): Boolean = level != RiskLevel.SAFE

    /** What Vela says out loud: where it came from, how bad, and the detector's own one-line summary. */
    fun spoken(source: String, verdict: ScamVerdict): String {
        val lead = if (verdict.level == RiskLevel.DANGER) "Cảnh báo lừa đảo" else "Cần cẩn thận"
        val from = when (source) { "tin nhắn" -> "tin nhắn vừa tới"; PAGE -> "trang web đang mở"; else -> "tin $source vừa tới" }
        return "$lead: $from có dấu hiệu lừa đảo. ${verdict.spokenSummary}".trim()
    }

    /** The source of a warning about a web page. */
    const val PAGE = "trang web"
    const val MAX_CHARS = 2_000
    const val REPEAT_MS = 10 * 60_000L
}

class MessageScamWatch internal constructor(
    private val app: Context,
    private val warn: (source: String, verdict: ScamVerdict, text: String) -> Unit,
    private val enabled: () -> Boolean,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val seen = LinkedHashMap<Int, Long>()
    private var smsReceiver: BroadcastReceiver? = null

    fun start() {
        if (smsReceiver != null) return
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
                val parts = runCatching { Telephony.Sms.Intents.getMessagesFromIntent(intent) }.getOrNull() ?: return
                val body = parts.joinToString("") { it?.messageBody.orEmpty() }
                val from = parts.firstOrNull()?.originatingAddress
                check("tin nhắn", MessageScamRules.join(listOf(from, body)))
            }
        }
        smsReceiver = runCatching {
            ContextCompat.registerReceiver(
                app, receiver, IntentFilter(Telephony.Sms.Intents.SMS_RECEIVED_ACTION),
                ContextCompat.RECEIVER_EXPORTED,
            )
            receiver
        }.getOrNull()
    }

    fun stop() {
        smsReceiver?.let { runCatching { app.unregisterReceiver(it) } }
        smsReceiver = null
    }

    /** Called from the accessibility service for TYPE_NOTIFICATION_STATE_CHANGED. */
    fun onNotification(pkg: String?, data: Parcelable?, eventText: List<CharSequence?>) {
        if (!enabled() || pkg == null || pkg == app.packageName) return
        val defaultSms = runCatching { Telephony.Sms.getDefaultSmsPackage(app) }.getOrNull()
        if (!MessageScamRules.isMessaging(pkg, defaultSms)) return
        val n = data as? Notification
        if (n != null && n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        val parts = ArrayList<CharSequence?>()
        n?.extras?.let { x ->
            parts += x.getCharSequence(Notification.EXTRA_TITLE)
            parts += x.getCharSequence(Notification.EXTRA_TEXT)
            parts += x.getCharSequence(Notification.EXTRA_BIG_TEXT)
            x.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.let { parts.addAll(it) }
            messages(x.getParcelableArray(Notification.EXTRA_MESSAGES))?.let { parts.addAll(it) }
        }
        if (parts.all { it.isNullOrBlank() }) parts.addAll(eventText)
        check(MessageScamRules.label(pkg), MessageScamRules.join(parts))
    }

    @Suppress("DEPRECATION")
    private fun messages(raw: Array<Parcelable>?): List<CharSequence?>? =
        raw?.mapNotNull { (it as? android.os.Bundle)?.getCharSequence("text") }?.takeLast(4)

    /** Judged within the last minutes already, from its notification or from the screen. */
    fun known(text: String): Boolean = synchronized(seen) { seen[MessageScamRules.key(text)]?.let { SystemClock.elapsedRealtime() - it <= MessageScamRules.REPEAT_MS } == true }

    /** Found on the page that is open ([OpenPageWatch]). */
    fun onScreen(source: String, text: String, verdict: ScamVerdict) {
        if (!enabled()) return
        synchronized(seen) { seen[MessageScamRules.key(text)] = SystemClock.elapsedRealtime() }
        warn(source, verdict, text)
    }

    private fun check(source: String, text: String) {
        if (!enabled() || text.isBlank()) return
        val now = SystemClock.elapsedRealtime()
        val key = MessageScamRules.key(text)
        synchronized(seen) {
            seen.entries.removeAll { now - it.value > MessageScamRules.REPEAT_MS }
            if (seen.containsKey(key)) return
            seen[key] = now
            // the same message is read again when the chat is opened
            text.lineSequence().filter { it.length >= 40 }.forEach { seen[MessageScamRules.key(it)] = now }
        }
        scope.launch {
            val verdict = runCatching { LocalVnScamDetector.analyze(text) }.getOrNull() ?: return@launch
            if (MessageScamRules.worthSaying(verdict.level)) warn(source, verdict, text)
        }
    }
}
