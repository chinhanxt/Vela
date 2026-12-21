package com.wangzan101.mika.velahub.zalo

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.graphics.Rect
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.view.Display
import android.view.accessibility.AccessibilityNodeInfo
import com.wangzan101.mika.MikaApp
import com.wangzan101.mika.cap.phone.a11y.ScreenAccessibility
import com.wangzan101.mika.core.reflex.ReflexOutcome
import com.wangzan101.mika.core.reflex.VietnameseNormalizer
import com.wangzan101.mika.reflex.DeepLinkPlans
import com.wangzan101.mika.velahub.family.NoticeHub
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * Zalo by voice, done on the user's own screen through the accessibility service — no model call per step:
 * read the newest chats / one person's latest messages aloud, write a message (sent only after "gửi đi"), and start a
 * voice or video call. The person is found by phone contact (zalo.me/<number>) first, then by Zalo's own chat list and
 * search. Every step waits on what Zalo shows; when Zalo looks different from expected the request goes to the agent.
 */
internal class ZaloDriver(
    private val app: MikaApp,
    private val findContact: (String) -> Pair<String, String>?,
) {
    /** A message written into a chat and waiting for "gửi đi". */
    private data class Draft(val chat: String, val body: String, val at: Long)

    @Volatile private var draft: Draft? = null

    suspend fun read(target: String?): ReflexOutcome = withContext(Dispatchers.Default) {
        val svc = service() ?: return@withContext ReflexOutcome.PassToSystem2
        if (target == null) {
            if (!openHome(svc)) return@withContext ReflexOutcome.PassToSystem2
            val rows = waitFor(svc, 2_500) { r -> ZaloText.chatRows(byId(r, "recycler_view_msgList")) .takeIf { it.isNotEmpty() } }
                ?: return@withContext ReflexOutcome.PassToSystem2
            val said = ZaloText.spokenInbox(rows)
            return@withContext ReflexOutcome.Handled(said, ZaloText.displayInbox(rows), actionTag = "zalo_read_inbox")
        }
        // their newest messages are in the notification already: no need to open Zalo for them
        NoticeHub.find(target, ZALO)?.let { c ->
            return@withContext ReflexOutcome.Handled(ZaloText.spokenChat(c.who, c.texts.map { ZaloText.sayable(it) }), actionTag = "zalo_read_notice")
        }
        val chat = openChat(svc, target) ?: return@withContext notFound(target)
        val lines = waitFor(svc, 2_000) { r ->
            byId(r, "chatlinelist")?.let { list -> ZaloText.messages(children(list).mapNotNull { it.text?.toString() }) }
                ?.takeIf { it.isNotEmpty() }
        }.orEmpty()
        val said = if (lines.isEmpty()) "Chưa thấy tin nhắn nào với $chat." else ZaloText.spokenChat(chat, lines)
        ReflexOutcome.Handled(said, actionTag = "zalo_read_chat")
    }

    suspend fun send(target: String, said: String): ReflexOutcome = withContext(Dispatchers.Default) {
        val body = said.trim().replaceFirstChar { it.titlecase() }
        // they wrote lately: answer through the notification, in the background, at once
        NoticeHub.find(target, ZALO)?.takeIf { it.reply != null }?.let { c ->
            draft = null
            NoticeHub.hold(c, body)
            return@withContext ReflexOutcome.Handled("Nhắn ${c.who}: $body. Nói gửi đi để gửi.", "Zalo · ${c.who}\n“$body”\nNói “gửi đi” để gửi.", actionTag = "zalo_draft")
        }
        NoticeHub.drop()
        val svc = service() ?: return@withContext ReflexOutcome.PassToSystem2
        val chat = openChat(svc, target) ?: return@withContext notFound(target)
        if (!stillRight(svc, chat, target, contactName(target))) return@withContext wrongChat(chat, target)
        val input = waitFor(svc, 2_500) { r -> byId(r, "chatinput_text") } ?: return@withContext ReflexOutcome.PassToSystem2
        input.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val args = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, body) }
        if (!input.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) return@withContext ReflexOutcome.PassToSystem2
        waitFor(svc, 1_500) { r -> byId(r, "new_chat_input_btn_chat_send") } ?: return@withContext ReflexOutcome.PassToSystem2
        draft = Draft(chat, body, SystemClock.elapsedRealtime())
        ReflexOutcome.Handled(
            "Đã viết cho $chat: $body. Nói gửi đi để gửi.",
            "Zalo · $chat\n“$body”\nNói “gửi đi” để gửi.",
            actionTag = "zalo_draft",
        )
    }

    /** "gửi đi": press Zalo's send button for the draft written a moment ago, if that chat is still open. */
    suspend fun sendDraft(): ReflexOutcome = withContext(Dispatchers.Default) {
        val d = draft?.takeIf { SystemClock.elapsedRealtime() - it.at < DRAFT_TTL_MS } ?: return@withContext ReflexOutcome.PassToSystem2
        val svc = service() ?: return@withContext ReflexOutcome.PassToSystem2
        val root = zaloRoot(svc) ?: return@withContext ReflexOutcome.PassToSystem2
        val input = byId(root, "chatinput_text")?.text?.toString().orEmpty()
        val button = byId(root, "new_chat_input_btn_chat_send")
        if (button == null || input.trim() != d.body.trim()) return@withContext ReflexOutcome.PassToSystem2
        if (!click(svc, button)) return@withContext ReflexOutcome.PassToSystem2
        draft = null
        ReflexOutcome.Handled("Đã gửi cho ${d.chat}.", actionTag = "zalo_sent")
    }

    fun hasDraft(): Boolean = draft?.let { SystemClock.elapsedRealtime() - it.at < DRAFT_TTL_MS } == true

    /** Open the chat with [target]; when [call], press Zalo's voice or [video] call button. */
    suspend fun chat(target: String, call: Boolean, video: Boolean): ReflexOutcome = withContext(Dispatchers.Default) {
        val svc = service() ?: return@withContext ReflexOutcome.PassToSystem2
        val chat = openChat(svc, target) ?: return@withContext notFound(target)
        if (!call) return@withContext ReflexOutcome.Handled("Đã mở Zalo với $chat.", actionTag = "zalo_chat")
        if (!stillRight(svc, chat, target, contactName(target))) return@withContext wrongChat(chat, target)
        val label = if (video) "Gọi video" else "Gọi điện thoại"
        val button = waitFor(svc, 2_000) { r -> byDesc(r, label) } ?: return@withContext ReflexOutcome.Handled(
            "Đã mở Zalo với $chat, bấm nút gọi ở góc trên nhé.", actionTag = "zalo_chat",
        )
        if (!click(svc, button)) return@withContext ReflexOutcome.PassToSystem2
        ReflexOutcome.Handled(if (video) "Đang gọi video cho $chat." else "Đang gọi Zalo cho $chat.", actionTag = "zalo_call")
    }

    /**
     * Emergency only: write [body] to [name] (found by [phone] first) and press send at once — no "gửi đi" step.
     * True when Zalo showed the message going out.
     */
    suspend fun sendNow(name: String, phone: String?, body: String): Boolean = withContext(Dispatchers.Default) {
        val svc = service() ?: return@withContext false
        val chat = openChat(svc, name, phone) ?: return@withContext false
        if (!stillRight(svc, chat, name, null)) return@withContext false
        val input = waitFor(svc, 2_500) { r -> byId(r, "chatinput_text") } ?: return@withContext false
        input.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val args = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, body) }
        if (!input.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) return@withContext false
        val button = waitFor(svc, 1_500) { r -> byId(r, "new_chat_input_btn_chat_send") } ?: return@withContext false
        // gone from the box = Zalo took it; pressing the button alone proves nothing
        click(svc, button) && waitFor(svc, 3_000) { r ->
            byId(r, "chatinput_text")?.takeIf { it.text?.toString()?.contains(body.take(20)) != true }
        } != null
    }

    /** Emergency only: start a Zalo voice call to [name] (found by [phone] first). True when the call button was pressed. */
    suspend fun callNow(name: String, phone: String?, video: Boolean = false): Boolean = withContext(Dispatchers.Default) {
        val svc = service() ?: return@withContext false
        val chat = openChat(svc, name, phone) ?: return@withContext false
        if (!stillRight(svc, chat, name, null)) return@withContext false
        val button = waitFor(svc, 2_000) { r -> byDesc(r, if (video) "Gọi video" else "Gọi điện thoại") } ?: return@withContext false
        // the chat's own buttons disappear once the call screen is up
        click(svc, button) && waitFor(svc, 5_000) { r -> r.takeIf { byId(r, "chatinput_text") == null } } != null
    }

    // --- Finding the chat ---------------------------------------------------------------------------------------------------

    /** The chat's title once its screen is open, or null when nobody matches. */
    private suspend fun openChat(svc: ScreenAccessibility, target: String, knownPhone: String? = null): String? {
        // 0. That chat is on the screen already
        zaloRoot(svc)?.let { r ->
            if (byId(r, "chatinput_text") != null) byId(r, "actionbar_txtTitle")?.text?.toString()?.trim()?.takeIf { it.isNotEmpty() && ZaloText.sameName(it, target) }?.let { return it }
        }
        // 0b. They wrote lately: the notification's own tap goes straight to the chat
        NoticeHub.find(target, ZALO, gone = true)?.let { c ->
            if (NoticeHub.open(app, c)) waitFor(svc, 2_500) { r ->
                byId(r, "actionbar_txtTitle")?.text?.toString()?.trim()?.takeIf { byId(r, "chatinput_text") != null && ZaloText.sameName(it, target) }
            }?.let { return it }
        }
        // 1. A phone contact with that name: zalo.me/<number> opens that person's chat directly
        val contact = if (knownPhone != null) target to knownPhone else runCatching { findContact(target) }.getOrNull()
        val phone = contact?.second?.let(DeepLinkPlans::zaloPhone)
        if (phone != null) {
            // a chat already on the screen is not the one the link opens: wait for the screen to change to it
            val before = zaloRoot(svc)?.let { r -> if (byId(r, "chatinput_text") != null) byId(r, "actionbar_txtTitle")?.text?.toString()?.trim() else null }
            val opened = runCatching {
                app.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://zalo.me/$phone"))
                    .setPackage(ZALO).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
                true
            }.getOrDefault(false)
            if (opened) waitFor(svc, 5_000) { r ->
                val title = if (byId(r, "chatinput_text") != null) byId(r, "actionbar_txtTitle")?.text?.toString()?.trim() else null
                title?.takeIf { it.isNotEmpty() && (it != before || fits(it, listOfNotNull(target, contact?.first))) }
            }?.let { return it }
        }
        // 2. Zalo's chat list, then Zalo search, by the spoken name (or the contact's name)
        val names = listOfNotNull(target, contact?.first).distinct()
        if (!openHome(svc)) return null
        for (name in names) {
            val rows = waitFor(svc, 2_000) { r -> byId(r, "recycler_view_msgList")?.let(::children) } ?: break
            rows.firstOrNull { ZaloText.sameName(ZaloText.firstLine(it.text), name) }?.let { row ->
                if (click(svc, row)) chatTitle(svc, 3_000)?.let { return it }
            }
        }
        for (name in names) {
            if (!openHome(svc)) return null
            val search = byId(zaloRoot(svc) ?: return null, "action_bar_search_btn") ?: return null
            click(svc, search)
            val box = waitFor(svc, 2_000) { r -> byId(r, "searchEditTxt") } ?: return null
            val args = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, name) }
            box.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
            val hit = waitFor(svc, 3_000) { r ->
                byId(r, "contentList")?.let(::children)?.firstOrNull { ZaloText.sameName(ZaloText.firstLine(it.text), name) }
            } ?: continue
            if (click(svc, hit)) chatTitle(svc, 3_000)?.let { return it }
        }
        return null
    }

    /** The chat [title] is the person meant: every word said (or the contact's name) is in it, either way round. */
    private fun fits(title: String, names: List<String>): Boolean = names.any { n ->
        ZaloText.sameName(title, n) || ZaloText.sameName(n, title) || com.wangzan101.mika.velahub.family.FamilyRequests.samePerson(title, n)
    }

    /**
     * Right before a call or a message goes out: the chat on the screen is still [chat] and is the person asked for
     * ([target], or the phone contact [contactName] found for them). Anything else, nothing is pressed.
     */
    private fun stillRight(svc: ScreenAccessibility, chat: String, target: String, contactName: String?): Boolean {
        val now = zaloRoot(svc)?.let { r -> byId(r, "actionbar_txtTitle")?.text?.toString()?.trim() }
        val ok = now == chat && fits(chat, listOfNotNull(target, contactName))
        if (!ok) android.util.Log.w("VelaZalo", "stopped: the chat on the screen is not the person asked for")
        return ok
    }

    private fun contactName(target: String, knownPhone: String? = null): String? =
        if (knownPhone != null) null else runCatching { findContact(target)?.first }.getOrNull()

    private fun wrongChat(chat: String, target: String) = ReflexOutcome.Handled(
        "Vela mở ra khung chat của $chat, không chắc là $target nên Vela chưa làm gì. Bác nói rõ họ tên người cần gọi nhé.",
        actionTag = "zalo_wrong_chat",
    )

    private suspend fun chatTitle(svc: ScreenAccessibility, timeoutMs: Long): String? = waitFor(svc, timeoutMs) { r ->
        if (byId(r, "chatinput_text") == null && byId(r, "chatlinelist") == null) null
        else byId(r, "actionbar_txtTitle")?.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }
    }

    /** Zalo in front on its main tabs, messages tab selected. */
    private suspend fun openHome(svc: ScreenAccessibility): Boolean {
        val launch = app.packageManager.getLaunchIntentForPackage(ZALO) ?: return false
        if (zaloRoot(svc) == null) {
            runCatching { app.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.onFailure { return false }
            waitFor(svc, 5_000) { r -> r } ?: return false
        }
        repeat(5) {
            val root = zaloRoot(svc) ?: return false
            if (byId(root, "maintab_root_layout") != null) {
                byId(root, "maintab_message")?.let { tab -> if (!tab.isSelected) click(svc, tab) }
                return true
            }
            svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
            // go on as soon as the tabs are there, not after a fixed wait
            waitFor(svc, 450) { r -> byId(r, "maintab_root_layout") }
        }
        return false
    }

    private fun notFound(target: String) = ReflexOutcome.Handled("Không tìm thấy $target trên Zalo.", actionTag = "zalo_not_found")

    // --- Accessibility helpers ----------------------------------------------------------------------------------------------

    private fun service(): ScreenAccessibility? = ScreenAccessibility.instance.value

    private fun zaloRoot(svc: ScreenAccessibility): AccessibilityNodeInfo? =
        svc.rootInActiveWindow?.takeIf { it.packageName?.toString() == ZALO }

    private suspend fun <T : Any> waitFor(svc: ScreenAccessibility, timeoutMs: Long, probe: (AccessibilityNodeInfo) -> T?): T? {
        val end = SystemClock.elapsedRealtime() + timeoutMs
        while (true) {
            zaloRoot(svc)?.let { r -> runCatching { probe(r) }.getOrNull()?.let { return it } }
            if (SystemClock.elapsedRealtime() >= end) return null
            delay(POLL_MS)
        }
    }

    private fun byId(root: AccessibilityNodeInfo, id: String): AccessibilityNodeInfo? =
        root.findAccessibilityNodeInfosByViewId("$ZALO:id/$id").firstOrNull { it.isVisibleToUser }

    private fun byDesc(root: AccessibilityNodeInfo, desc: String): AccessibilityNodeInfo? {
        val queue = ArrayDeque<AccessibilityNodeInfo>().apply { add(root) }
        while (queue.isNotEmpty()) {
            val n = queue.removeFirst()
            if (n.contentDescription?.toString()?.equals(desc, ignoreCase = true) == true && n.isVisibleToUser) return n
            for (i in 0 until n.childCount) n.getChild(i)?.let(queue::add)
        }
        return null
    }

    private fun children(n: AccessibilityNodeInfo): List<AccessibilityNodeInfo> =
        (0 until n.childCount).mapNotNull { n.getChild(it) }.filter { it.isVisibleToUser }

    /** The node's own click when it has one, else a tap in its middle. */
    private suspend fun click(svc: ScreenAccessibility, node: AccessibilityNodeInfo): Boolean {
        if (node.isClickable && node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
        val r = Rect().also(node::getBoundsInScreen)
        if (r.isEmpty) return false
        return svc.taps(Display.DEFAULT_DISPLAY, r.exactCenterX(), r.exactCenterY(), 1, 60, 0)
    }

    private companion object {
        const val ZALO = "com.zing.zalo"
        const val POLL_MS = 120L
        const val DRAFT_TTL_MS = 3 * 60_000L
    }
}

/** Reading Zalo's row texts (pure, unit-tested). */
internal object ZaloText {
    private val SYSTEM_CHATS = setOf("lich zalo", "my documents", "cloud cua toi", "media box", "zalo", "tin nhan tu nguoi la")
    private val TIME = Regex(
        """^(?:\d{1,2}:\d{2}(?:\s.*)?|\d+\s*(?:giay|phut|gio|ngay|tuan|thang)|vua xong|hom qua|hom nay.*|t[2-7]|cn|chu nhat|\d{1,2}/\d{1,2}(?:/\d{2,4})?(?:\s.*)?)$""",
    )
    private val COUNT = Regex("""^\d{1,3}\+?$|^n$""")
    private val STATUS = setOf("da nhan", "da xem", "da gui", "dang gui")
    private val FILE_SIZE = Regex("""^\S+\s*•\s*[\d.,]+\s*(?:kb|mb|gb|b)$""")

    private val INVISIBLE = Regex("""[\p{Cf}\uFFFD]""")

    private fun clean(s: String) = s.replace(INVISIBLE, "")

    fun firstLine(text: CharSequence?): String = text?.toString()?.lineSequence()?.map { it.trim() }?.firstOrNull { it.isNotEmpty() }.orEmpty()

    private fun ascii(s: String) = VietnameseNormalizer.stripDiacritics(s.lowercase()).replace(Regex("""\s+"""), " ").trim()

    /** The Zalo name matches what was said: equal, or every spoken word is one of its words. */
    fun sameName(zaloName: String, spoken: String): Boolean {
        val z = ascii(zaloName)
        val s = ascii(spoken)
        if (z.isEmpty() || s.isEmpty()) return false
        if (z == s) return true
        val zw = z.split(' ').toSet()
        return s.split(' ').all { it in zw }
    }

    data class Row(val name: String, val preview: String, val time: String?)

    fun chatRows(list: AccessibilityNodeInfo?): List<Row> {
        list ?: return emptyList()
        return (0 until list.childCount).mapNotNull { list.getChild(it)?.text?.toString()?.let(::clean) }.mapNotNull(::row)
    }

    fun row(text: String): Row? {
        val lines = text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        val name = lines.firstOrNull() ?: return null
        if (ascii(name) in SYSTEM_CHATS) return null
        val rest = lines.drop(1).filterNot { COUNT.matches(ascii(it)) }
        val time = rest.firstOrNull { TIME.matches(ascii(it)) }
        val preview = rest.filter { it != time }.maxByOrNull { it.length } ?: return null
        return Row(name, preview, time)
    }

    fun spokenInbox(rows: List<Row>, max: Int = 3): String {
        if (rows.isEmpty()) return "Zalo chưa có tin nhắn nào."
        return buildString {
            append("Tin mới trên Zalo. ")
            rows.take(max).forEach { r ->
                append(r.name).append(": ").append(r.preview.removePrefix("Bạn: ").let { if (r.preview.startsWith("Bạn: ")) "bạn đã gửi, $it" else it })
                append(". ")
            }
        }.trim()
    }

    fun displayInbox(rows: List<Row>, max: Int = 5): String =
        rows.take(max).joinToString("\n") { r -> "${r.name}: ${r.preview}" + (r.time?.let { " · $it" } ?: "") }

    /** Message contents from chat line texts (date headers, times, file sizes dropped), newest last. */
    fun messages(rows: List<String>, max: Int = 3): List<String> =
        rows.mapNotNull { t ->
            clean(t).lineSequence().map { it.trim() }.filter { it.isNotEmpty() }
                .filterNot { val a = ascii(it); TIME.matches(a) || FILE_SIZE.matches(a) || a in STATUS }
                .joinToString(" ").takeIf { it.isNotEmpty() }
        }.takeLast(max)

    private val URL = Regex("""(?:https?://|www\.)\S+""")

    /** What a listener needs: links and attachments named, not spelled out. */
    fun sayable(line: String): String {
        var t = line
        if (URL.containsMatchIn(t)) return "một đường link"
        t = t.replace(Regex("""^\[File]\s*.*"""), "một tệp đính kèm")
            .replace("[Hình ảnh]", "một hình ảnh").replace("[Video]", "một video")
            .replace("[Sticker]", "một nhãn dán").replace("[Tin nhắn thoại]", "một tin nhắn thoại")
        return t.take(200)
    }

    fun spokenChat(chat: String, lines: List<String>): String =
        "Tin gần nhất với $chat. " + lines.joinToString(". ") { sayable(it).trimEnd('.') } + "."
}
