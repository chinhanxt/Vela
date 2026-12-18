package com.wangzan101.mika.chat.ui

import com.wangzan101.mika.core.frontdesk.DeskTaskPhase
import com.wangzan101.mika.core.frontdesk.DeskTaskView
import com.wangzan101.mika.voice.VoiceManners
import com.wangzan101.mika.voice.VoiceStyle
import org.junit.Assert.assertEquals
import org.junit.Test

class SpokenOutcomeTest {
    private val long = "Tôi đã mở Zalo, tìm cuộc trò chuyện với Lan và gửi lời hẹn chiều nay gặp nhau ở chợ nhé."

    private fun done(goal: String, text: String, deskReply: String? = null, tasks: List<String> = emptyList()) =
        Exchange(goal, emptyList(), ExchangeStatus.Done(text, null), live = false, deskReply = deskReply, deskTasks = tasks)

    private fun view(id: String, phase: DeskTaskPhase) = DeskTaskView(id, "t", phase, null, null)

    @Test fun taskPathResultIsShortInBrief() {
        val ex = done("Nhắn Lan chiều nay gặp ở chợ", long)
        val ui = ChatUi(exchanges = listOf(ex))
        assertEquals(VoiceManners.DONE_LINE, spokenTextOf(ex, ui, VoiceStyle.Brief))
        assertEquals(long, spokenTextOf(ex, ui, VoiceStyle.Full))
    }

    @Test fun taskPathAnswerToAQuestionIsReadInFull() {
        val ex = done("Hôm nay thời tiết thế nào?", long)
        assertEquals(long, spokenTextOf(ex, ChatUi(exchanges = listOf(ex)), VoiceStyle.Brief))
    }

    @Test fun frontDeskReplyIsAnAnswerAndReadInFull() {
        val ex = done("Nhắn Lan giúp tôi", long, deskReply = long, tasks = listOf("t1"))
        assertEquals(long, spokenTextOf(ex, ChatUi(exchanges = listOf(ex)), VoiceStyle.Brief))
    }

    @Test fun reportOfASucceededTaskIsShortUnlessItWasAQuestion() {
        val asked = done("Nhắn Lan chiều nay gặp ở chợ", "Vâng.", deskReply = "Vâng.", tasks = listOf("t1"))
        val report = done("", long, deskReply = long, tasks = listOf("t1"))
        val ui = ChatUi(exchanges = listOf(asked, report), deskTasks = listOf(view("t1", DeskTaskPhase.Done)))
        assertEquals(VoiceManners.DONE_LINE, spokenTextOf(report, ui, VoiceStyle.Brief))

        val question = asked.copy(goal = "Lan nhắn gì cho tôi?")
        assertEquals(long, spokenTextOf(report, ui.copy(exchanges = listOf(question, report)), VoiceStyle.Brief))
    }

    @Test fun reportOfAFailedOrUnknownTaskIsReadInFull() {
        val report = done("", long, deskReply = long, tasks = listOf("t1"))
        assertEquals(long, spokenTextOf(report, ChatUi(exchanges = listOf(report), deskTasks = listOf(view("t1", DeskTaskPhase.Failed))), VoiceStyle.Brief))
        assertEquals(long, spokenTextOf(report, ChatUi(exchanges = listOf(report)), VoiceStyle.Brief))
    }

    @Test fun nothingToSayWhileNotDone() {
        val ex = Exchange("Mở Zalo", emptyList(), ExchangeStatus.Working, live = true)
        assertEquals("", spokenTextOf(ex, ChatUi(exchanges = listOf(ex)), VoiceStyle.Brief))
    }
}
