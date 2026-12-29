package com.wangzan101.mika.velahub.orb

import com.wangzan101.mika.chat.ui.Exchange
import com.wangzan101.mika.chat.ui.ExchangeStatus
import com.wangzan101.mika.velahub.live.LivePhase
import com.wangzan101.mika.velahub.live.LiveView
import com.wangzan101.mika.voice.HoldToTalk

/** The seven things the orb can be doing. Everything the person sees follows from this and one caption. */
enum class OrbMood { Idle, Listening, Thinking, Speaking, Acting, NeedsYou, Trouble }

/**
 * One moment of the Vela screen. [key] changes when the caption is about something new (it then cross-fades);
 * while it stays the same the text just grows. [tail] is the part of live speech that may still change.
 */
internal data class VelaScene(
    val mood: OrbMood,
    val label: String,
    val caption: String = "",
    val tail: String = "",
    val key: String = "idle",
)

/** Everything [velaScene] looks at, gathered from the voice, the conversation and the running tasks. */
internal data class VelaMoment(
    val voice: HoldToTalk.State = HoldToTalk.State.Idle,
    val speaking: Boolean = false,
    /** The last question and answer of this visit; null before the first one. */
    val last: Exchange? = null,
    val need: VelaNeed? = null,
    /** What a running task is doing right now; null when nothing runs. */
    val acting: String? = null,
    /** A short remark from the screen itself ("Tôi chưa nghe rõ"). */
    val remark: String? = null,
    /** Set when Vela cannot work until someone fixes something. */
    val setup: String? = null,
    /** What was just asked for could not start because of [setup]: say so now, over whatever was there. */
    val blocked: Boolean = false,
    /** What was already heard of a sentence the person broke off and is now carrying on with. */
    val begun: String = "",
    /** "Ẩn chữ AI": answers are spoken, not printed ([VelaDisplayPrefs]). */
    val hideReply: Boolean = false,
    /** The talk over an open line, while there is one. */
    val live: LiveView? = null,
)

internal fun velaScene(m: VelaMoment): VelaScene {
    m.live?.let { l ->
        if (l.note.isNotEmpty()) return VelaScene(OrbMood.NeedsYou, "Sắp gửi", l.note, key = "live-note")
        return when (l.phase) {
            LivePhase.Listening -> VelaScene(OrbMood.Listening, "Đang nghe", if (m.hideReply) "" else l.reply, key = "live-hear")
            LivePhase.Thinking -> VelaScene(OrbMood.Thinking, "Đang nghĩ", l.heard, key = "live-think")
            LivePhase.Speaking -> VelaScene(OrbMood.Speaking, "Đang nói", if (m.hideReply) VelaDisplayPrefs.SPEAKING else l.reply.ifEmpty { l.heard }, key = "live-say")
        }
    }
    val voice = m.voice
    if (voice is HoldToTalk.State.Listening) {
        return VelaScene(OrbMood.Listening, "Đang nghe", listOf(m.begun, voice.stable).filter(String::isNotBlank).joinToString(" "), voice.tail, "hear")
    }
    if (voice is HoldToTalk.State.Converting) return VelaScene(OrbMood.Thinking, "Đang nghĩ", key = "hear")
    m.need?.let { return VelaScene(OrbMood.NeedsYou, "Chờ trả lời", it.text, key = "need-${it.key}") }
    if (m.blocked && m.setup != null) return VelaScene(OrbMood.Trouble, IDLE_LABEL, m.setup, key = "setup")
    m.remark?.let { return VelaScene(OrbMood.Idle, IDLE_LABEL, it, key = "remark") }

    val last = m.last
    val said = last?.let(::replyOf).orEmpty()
    val reply = if (m.hideReply && said.isNotEmpty()) (if (m.speaking) VelaDisplayPrefs.SPEAKING else VelaDisplayPrefs.SPOKEN) else said
    val turn = last?.runId ?: "turn"
    if (last != null && last.status == ExchangeStatus.Working && reply.isEmpty()) {
        // show what was heard, so a mishearing is caught before anything happens
        return VelaScene(OrbMood.Thinking, "Đang nghĩ", last.goal, key = "goal-$turn")
    }
    if (m.speaking) return VelaScene(OrbMood.Speaking, "Đang nói", reply, key = "reply-$turn")
    m.acting?.let { return VelaScene(OrbMood.Acting, "Đang làm", if (m.hideReply) "Vela đang làm, chờ một chút nhé" else it.ifBlank { reply }, key = "act") }
    if (last != null && last.status == ExchangeStatus.Working) return VelaScene(OrbMood.Thinking, "Đang trả lời", reply, key = "reply-$turn")
    m.setup?.let { return VelaScene(OrbMood.Trouble, IDLE_LABEL, it, key = "setup") }
    val failed = last?.status as? ExchangeStatus.Failed
    if (failed != null) return VelaScene(OrbMood.Trouble, IDLE_LABEL, if (m.hideReply) "Tôi chưa làm được việc này." else failureText(failed.reason), key = "fail-$turn")
    return VelaScene(OrbMood.Idle, IDLE_LABEL, reply, key = if (reply.isEmpty()) "idle" else "reply-$turn")
}

/** The answer of one exchange as plain words: no Markdown, nothing while there is nothing to say. */
internal fun replyOf(ex: Exchange): String {
    val done = ex.status as? ExchangeStatus.Done
    return plain(ex.deskReply?.takeIf { it.isNotBlank() } ?: done?.answer ?: ex.draft.orEmpty())
}

private val technical = Regex("url|api|key|http|token|mô hình|model|máy chủ|server|timeout", RegexOption.IGNORE_CASE)

/** A failure in words that help: technical reasons are for whoever set Vela up, and stay in the run record. */
internal fun failureText(reason: String): String {
    val why = plain(reason)
    return if (technical.containsMatchIn(why)) "Tôi chưa kết nối được. Hãy thử lại sau một lát, hoặc nhờ người nhà xem giúp."
    else "Tôi chưa làm được. $why".trim()
}

private val mdLink = Regex("!?\\[([^\\]]*)]\\([^)]*\\)")
private val mdLead = Regex("(?m)^\\s*(#{1,6}\\s+|>+\\s?|[-*+•]\\s+)")
private val mdMarks = Regex("\\*\\*|__|~~|`+")

/** A line of dashes, and a stray mark some models put before their first word. */
private val rule = Regex("(?m)^\\s*[-_*]{3,}\\s*$")
private val leadJunk = Regex("^[\\s.,;:]+(?=\\S)")

/** Two pieces of one reply streamed around a tool call arrive with nothing between them. */
private val glued = Regex("(?<=\\p{Ll}[.!?…])(?=\\p{Lu})")

internal fun plain(text: String): String =
    text.replace(leadJunk, "").replace(rule, "").replace(leadJunk, "").replace(mdLink, "$1").replace(mdLead, "").replace(mdMarks, "").replace(glued, " ").replace(Regex("\\n{3,}"), "\n\n").trim()

private const val IDLE_LABEL = "Hỏi Vela"
