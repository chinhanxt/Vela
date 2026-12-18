package com.wangzan101.mika.chat.ui

import com.wangzan101.mika.core.frontdesk.DeskTaskPhase
import com.wangzan101.mika.voice.VoiceManners
import com.wangzan101.mika.voice.VoiceStyle

/**
 * What is read aloud for a finished exchange [ex] in [style]. Only a task that is known to have succeeded is shortened
 * ([VoiceManners.spokenOutcome]); answers, failures and anything unclear are read as they are. The screen keeps the full text.
 *
 * A task result is either a task-path exchange (no front-desk reply: its Done answer is the task's) or a front-desk report
 * line (no words of the person) about a task the board marks [DeskTaskPhase.Done]. The request it answers is the exchange's
 * own goal, or for a report the person's words that sent that task out.
 */
internal fun spokenTextOf(ex: Exchange, ui: ChatUi, style: VoiceStyle): String {
    val done = ex.status as? ExchangeStatus.Done ?: return ""
    val text = done.answer
    // an outcome that could not be checked is something the person should hear in full
    if (style == VoiceStyle.Full || !done.verified || done.unconfirmed.isNotEmpty()) return text
    val request = when {
        ex.deskReply == null -> ex.goal
        else -> {
            val task = ex.deskRef ?: return text
            val view = ui.deskTasks.firstOrNull { it.taskId == task }
            if (view?.state != DeskTaskPhase.Done) return text
            ui.exchanges.lastOrNull { it.goal.isNotBlank() && task in it.deskTasks }?.goal ?: view.goal.orEmpty()
        }
    }
    return VoiceManners.spokenOutcome(text, style, askedQuestion = VoiceManners.isQuestion(request))
}
