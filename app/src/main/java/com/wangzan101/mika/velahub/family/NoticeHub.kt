package com.wangzan101.mika.velahub.family

import android.app.ActivityOptions
import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.service.notification.StatusBarNotification
import com.wangzan101.mika.velahub.callscam.MessageScamRules
import com.wangzan101.mika.velahub.zalo.ZaloText

/**
 * The chats that wrote lately, from their notifications, with the notification's own ways in: its reply box and its tap.
 * Both work at once and in the background, where opening the app and finding the chat takes seconds: "trả lời Nhân là…"
 * needs no app on the screen, "mở tin nhắn của Nhân" goes straight to that chat.
 */
object NoticeHub {
    class Chat internal constructor(
        val key: String, val app: String, val who: String, val texts: List<String>, val at: Long,
        internal val reply: Notification.Action?, internal val open: PendingIntent?,
    ) {
        val label get() = MessageScamRules.label(app)
    }

    private val chats = LinkedHashMap<String, Chat>()

    @Suppress("DEPRECATION")
    fun posted(sbn: StatusBarNotification) {
        val n = sbn.notification
        if (n.category == Notification.CATEGORY_CALL || !MessageScamRules.isMessaging(sbn.packageName, null)) return
        val x = n.extras ?: return
        val who = (x.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE) ?: x.getCharSequence(Notification.EXTRA_TITLE))?.toString()?.trim().orEmpty()
        val texts = x.getParcelableArray(Notification.EXTRA_MESSAGES)?.mapNotNull { (it as? Bundle)?.getCharSequence("text")?.toString() }?.takeLast(3)
            ?.takeIf { it.isNotEmpty() } ?: listOfNotNull(x.getCharSequence(Notification.EXTRA_TEXT)?.toString())
        if (who.isEmpty() || texts.isEmpty()) return
        val reply = n.actions?.firstOrNull { a -> a.remoteInputs?.any { it.allowFreeFormInput } == true }
        synchronized(chats) {
            val id = sbn.packageName + "|" + FamilyRequests.fold(who)
            chats.remove(id)
            chats[id] = Chat(sbn.key, sbn.packageName, who, texts, SystemClock.elapsedRealtime(), reply, n.contentIntent)
            while (chats.size > KEEP) chats.remove(chats.keys.first())
        }
    }

    /** Newest first; only chats whose notification is still there unless [gone]. */
    fun recent(gone: Boolean = false): List<Chat> {
        val live = if (gone) null else FamilyNoticeListener.active()?.map { it.key }?.toSet() ?: return emptyList()
        return synchronized(chats) { chats.values.toList() }.asReversed().filter { live == null || it.key in live }
    }

    /** The chat meant by [name] (null = the newest); null when none or several different ones fit. */
    fun find(name: String?, app: String? = null, gone: Boolean = false): Chat? {
        val all = recent(gone).filter { app == null || it.app == app }
        return pick(all, name) { it.who }
    }

    internal fun <T> pick(all: List<T>, name: String?, who: (T) -> String): T? {
        if (name.isNullOrBlank()) return all.firstOrNull()
        all.firstOrNull { FamilyRequests.samePerson(who(it), name) }?.let { return it }
        val fit = all.filter { ZaloText.sameName(who(it), name) }
        return fit.firstOrNull().takeIf { fit.map { f -> FamilyRequests.fold(who(f)) }.distinct().size == 1 }
    }

    /** Sends [text] through the notification's reply box. */
    fun answer(context: Context, chat: Chat, text: String): Boolean = chat.reply?.let { send(context, it, text) } ?: false

    internal fun send(context: Context, action: Notification.Action, text: String): Boolean {
        val inputs = action.remoteInputs ?: return false
        return runCatching {
            val results = Bundle().apply { inputs.forEach { putCharSequence(it.resultKey, text) } }
            val filled = Intent()
            RemoteInput.addResultsToIntent(inputs, filled, results)
            action.actionIntent.send(context, 0, filled)
        }.isSuccess
    }

    /** As if the notification were tapped. */
    fun open(context: Context, chat: Chat): Boolean {
        val tap = chat.open ?: return false
        val from = if (Build.VERSION.SDK_INT >= 34) ActivityOptions.makeBasic()
            .setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED).toBundle() else null
        return runCatching { tap.send(context, 0, null, null, null, null, from) }.isSuccess
    }

    // --- a reply waiting for "gửi đi"
    class Draft internal constructor(val chat: Chat, val text: String, val at: Long)
    @Volatile private var waiting: Draft? = null

    fun hold(chat: Chat, text: String) { waiting = Draft(chat, text, SystemClock.elapsedRealtime()) }
    fun held(): Draft? = waiting?.takeIf { SystemClock.elapsedRealtime() - it.at < DRAFT_MS }
    fun drop() { waiting = null }

    private const val KEEP = 40
    private const val DRAFT_MS = 3 * 60_000L
}
