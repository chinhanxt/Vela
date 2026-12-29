package com.wangzan101.mika.velahub.callscam

import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import com.wangzan101.mika.core.reflex.live.LiveSteps
import com.wangzan101.mika.velahub.LocalVnScamDetector
import com.wangzan101.mika.velahub.RiskLevel
import com.wangzan101.mika.velahub.ScamVerdict
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal object OpenPageRules {
    val BROWSERS = setOf(
        "com.android.chrome", "com.sec.android.app.sbrowser", "com.mi.globalbrowser", "com.android.browser", "com.coccoc.trinhduyet",
        "org.mozilla.firefox", "com.microsoft.emmx", "com.opera.browser", "com.opera.mini.native", "com.brave.browser",
    )
    /** Where people write to each other. Feeds and mail are left out: there everybody writes about swindles. */
    val CHATS = setOf(
        "com.samsung.android.messaging", "com.google.android.apps.messaging", "com.android.mms", "com.zing.zalo", "com.facebook.orca",
        "com.facebook.mlite", "org.telegram.messenger", "org.thunderdog.challegram", "com.viber.voip", "com.whatsapp", "jp.naver.line.android",
    )
    private val STATE = setOf("gov.vn", "chinhphu.vn")
    /** Where people read about swindles: what stands there is no swindle itself. */
    private val NEWS = setOf(
        "vnexpress.net", "tuoitre.vn", "thanhnien.vn", "dantri.com.vn", "vietnamnet.vn", "vtv.vn", "vov.vn", "nhandan.vn", "laodong.vn",
        "nld.com.vn", "tienphong.vn", "baomoi.com", "wikipedia.org", "24h.com.vn", "znews.vn", "zingnews.vn", "cand.com.vn", "soha.vn", "kenh14.vn", "vnanet.vn",
    )
    private val SEARCH = setOf("google.com", "www.google.com", "google.com.vn", "www.google.com.vn", "youtube.com", "m.youtube.com", "www.youtube.com")
    enum class Whose { State, News, Anybody }
    private val HOST = Regex("^(?:https?://)?((?:[a-z0-9](?:[a-z0-9-]*[a-z0-9])?\\.)+[a-z]{2,})(?::\\d+)?(?:[/?#].*)?$", RegexOption.IGNORE_CASE)

    fun worthLooking(pkg: String): Boolean = pkg in BROWSERS || pkg in CHATS

    fun host(address: String?): String? = address?.trim()?.let { HOST.find(it) }?.groupValues?.get(1)?.lowercase()

    private fun Set<String>.hold(host: String) = any { host == it || host.endsWith(".$it") }

    fun whose(url: String?): Whose = host(url).let { h -> when { h == null -> Whose.Anybody; STATE.hold(h) -> Whose.State; NEWS.hold(h) -> Whose.News; else -> Whose.Anybody } }

    /**
     * What is worth interrupting somebody for on a web page. Null when the address was not read, belongs to the state, a
     * newspaper or a search engine, or when the page only tells of swindles.
     */
    fun verdict(url: String?, text: String): ScamVerdict? {
        val host = host(url) ?: return null
        if (whose(url) != Whose.Anybody || host in SEARCH) return null
        // an address that imitates a bank is one whatever the page says
        LocalVnScamDetector.analyze(host).takeIf { it.level == RiskLevel.DANGER }?.let { return it }
        return message(text)
    }

    /** The same for one message in a chat: a danger that wants something of the reader, not a report or a warning about one. */
    fun message(text: String): ScamVerdict? {
        val f = LiveSteps.fold(text)
        if (ABOUT.containsMatchIn(f) || !WANTS.containsMatchIn(f)) return null
        return LocalVnScamDetector.analyze(text).takeIf { it.level == RiskLevel.DANGER }
    }
    private val ABOUT = Regex("\\b(?:nan nhan|thu doan|ke gian|ke xau|ke lua dao|lua dao|chiem doat|doi tuong|bi can|canh giac|gia danh|gia mao|mao danh|dung (?:nghe|tin|bam|chuyen|lam theo))\\b")
    private val WANTS = Regex(
        "\\b(?:(?:bam|nhan|truy cap|click|an) (?:vao |ngay )?(?:link|duong dan|day|nut)|(?:nhap|cung cap|doc|gui|cho xin) (?:ma )?(?:otp|pin|xac nhan)|mat khau|" +
            "chuyen (?:tien|khoan|ngay|gap)|nop (?:tien|phat)|tai khoan (?:an toan|tam giu|xac minh)|ket ban zalo|(?:tai|cai)(?: dat)? (?:ung dung|app|file|tep)|" +
            "lien he (?:ngay|can bo|zalo)|giu bi mat|khong duoc (?:noi|ke)|cap nhat (?:cccd|sinh trac))\\b",
    )
}

/** True for something the first time, and again once [forMs] have gone by. */
internal class SaidOnce(private val forMs: Long, private val most: Int = 400, private val now: () -> Long) {
    private val at = LinkedHashMap<String, Long>()
    @Synchronized fun first(what: String): Boolean {
        at.entries.removeAll { now() - it.value >= forMs }
        if (what in at) return false
        if (at.size >= most) at.remove(at.keys.first())
        at[what] = now()
        return true
    }
}

/**
 * Looks at the page or chat the person is reading, once it has come to rest, and speaks up by itself when it is a swindle:
 * nobody has to think of asking. All of it stays on the phone, every text is judged once, only a clear danger is said, and
 * that once a day for a site or a message.
 */
internal class OpenPageWatch(private val watch: MessageScamWatch, private val enabled: () -> Boolean) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var looking: Job? = null

    fun onScreen(pkg: String, root: () -> AccessibilityNodeInfo?) {
        if (!enabled() || !OpenPageRules.worthLooking(pkg)) return
        looking?.cancel()
        looking = scope.launch {
            delay(REST_MS)
            val page = withContext(Dispatchers.Default) { runCatching { root()?.takeIf { it.packageName?.toString() == pkg }?.let(::read) }.getOrNull() } ?: return@launch
            withContext(Dispatchers.Default) {
                if (pkg in OpenPageRules.BROWSERS) {
                    val host = OpenPageRules.host(page.url) ?: return@withContext
                    val text = page.texts.joinToString("\n").take(MessageScamRules.MAX_CHARS)
                    if (!judged.first(MessageScamRules.key("$host $text").toString())) return@withContext
                    val v = runCatching { OpenPageRules.verdict(page.url, text) }.getOrNull() ?: return@withContext
                    if (told.first(host)) watch.onScreen(MessageScamRules.PAGE, text, v)
                } else for (t in page.texts) {
                    // a chat is judged message by message, as its notifications are
                    if (t.length < LEAST || watch.known(t)) continue
                    val key = MessageScamRules.key(t).toString()
                    if (!judged.first(key)) continue
                    val v = runCatching { OpenPageRules.message(t) }.getOrNull() ?: continue
                    if (told.first(key)) { watch.onScreen(MessageScamRules.label(pkg), t, v); break }
                }
            }
        }
    }

    private val judged = SaidOnce(DAY_MS) { SystemClock.elapsedRealtime() }
    private val told = SaidOnce(DAY_MS) { SystemClock.elapsedRealtime() }

    class Page(val url: String?, val texts: List<String>)

    companion object {
        private const val REST_MS = 900L
        private const val LEAST = 40
        private const val DAY_MS = 24 * 3_600_000L
        private const val MOST_NODES = 700
        private val ADDRESS = setOf("url_bar", "location_bar_edit_text", "mozac_browser_toolbar_url_view", "url", "url_field", "address_bar", "bro_omnibar_address_title_text")

        /** The words and the address of what is open; null when there is a password box on it. */
        fun read(root: AccessibilityNodeInfo): Page? {
            val texts = LinkedHashSet<String>()
            var url: String? = null
            val todo = ArrayDeque(listOf(root))
            var n = 0
            while (todo.isNotEmpty() && n++ < MOST_NODES) {
                val at = todo.removeFirst()
                if (at.isPassword) return null
                val t = (at.text ?: at.contentDescription)?.toString()?.trim().orEmpty()
                if (at.viewIdResourceName?.substringAfter(":id/") in ADDRESS) { if (url == null && OpenPageRules.host(t) != null) url = t }
                else if (t.isNotEmpty() && at.isVisibleToUser) texts += t
                for (i in 0 until at.childCount) at.getChild(i)?.let(todo::addLast)
            }
            return Page(url, texts.toList())
        }
    }
}
