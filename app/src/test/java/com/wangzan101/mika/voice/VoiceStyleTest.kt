package com.wangzan101.mika.voice

import com.wangzan101.mika.voice.VoiceManners.shouldSpeak
import com.wangzan101.mika.voice.VoiceManners.spokenOutcome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceStyleTest {
    @Test
    fun defaultIsBriefAndUnknownWireFallsBackToIt() {
        assertEquals(VoiceStyle.Brief, VoiceStyle.DEFAULT)
        assertEquals(VoiceStyle.Brief, VoiceStyle.of(null))
        assertEquals(VoiceStyle.Brief, VoiceStyle.of("nonsense"))
        assertEquals(VoiceStyle.Full, VoiceStyle.of("full"))
        assertEquals(VoiceStyle.Brief, VoiceStyle.of("brief"))
    }

    @Test
    fun fullSaysEverything() {
        for (kind in SpeechKind.entries) assertTrue(kind.name, shouldSpeak(kind, VoiceStyle.Full))
    }

    @Test
    fun briefNeverNarratesSteps() {
        assertFalse(shouldSpeak(SpeechKind.Narration, VoiceStyle.Brief))
        assertFalse(shouldSpeak(SpeechKind.Narration, VoiceStyle.Brief, waitedMs = 60_000))
    }

    @Test
    fun briefFillerOnlyAfterALongWait() {
        assertFalse(shouldSpeak(SpeechKind.Filler, VoiceStyle.Brief))
        assertFalse(shouldSpeak(SpeechKind.Filler, VoiceStyle.Brief, waitedMs = 1_800))
        assertFalse(shouldSpeak(SpeechKind.Filler, VoiceStyle.Brief, waitedMs = 4_000))
        assertTrue(shouldSpeak(SpeechKind.Filler, VoiceStyle.Brief, waitedMs = 4_001))
        assertTrue(VoiceManners.fillerAfterMs(VoiceStyle.Brief) > 4_000)
        assertEquals(1_800L, VoiceManners.fillerAfterMs(VoiceStyle.Full))
    }

    @Test
    fun briefAlwaysSaysWhatMatters() {
        for (kind in listOf(SpeechKind.Question, SpeechKind.Confirmation, SpeechKind.Failure, SpeechKind.NeedsYou, SpeechKind.Answer, SpeechKind.TaskResult)) {
            assertTrue(kind.name, shouldSpeak(kind, VoiceStyle.Brief))
        }
    }

    @Test
    fun briefFillerIsOneShortWord() {
        assertEquals(listOf("Vâng."), VoiceManners.fillers(VoiceStyle.Brief))
        assertTrue(VoiceManners.fillers(VoiceStyle.Full).size > 1)
    }

    @Test
    fun briefTaskResultIsShortUnlessItAnswersAQuestion() {
        val long = "Tôi đã mở Zalo, tìm thấy cuộc trò chuyện với Lan và gửi tin nhắn hẹn chiều nay gặp nhau ở chợ."
        assertEquals(VoiceManners.DONE_LINE, spokenOutcome(long, VoiceStyle.Brief, askedQuestion = false))
        assertEquals(long, spokenOutcome(long, VoiceStyle.Brief, askedQuestion = true))
        assertEquals(long, spokenOutcome(long, VoiceStyle.Full, askedQuestion = false))
        // a result that is already short is said as it is
        assertEquals("Đã bật đèn pin.", spokenOutcome("Đã bật đèn pin.", VoiceStyle.Brief, askedQuestion = false))
        assertEquals(VoiceManners.DONE_LINE, spokenOutcome("  ", VoiceStyle.Brief, askedQuestion = false))
        assertTrue(VoiceManners.DONE_LINE.split(' ').size <= 8)
    }

    @Test
    fun recognisesQuestionsAndInformationRequests() {
        for (q in listOf(
            "Hôm nay thời tiết thế nào?",
            "mấy giờ rồi",
            "pin còn bao nhiêu",
            "Lan có nhắn gì không",
            "ai vừa gọi cho tôi",
            "thuốc để ở đâu",
            "cho tôi biết lịch hẹn ngày mai",
            "kiểm tra xem còn bao nhiêu tiền",
            "đọc tin nhắn mới",
            "tại sao điện thoại chậm",
        )) assertTrue(q, VoiceManners.isQuestion(q))
        for (c in listOf("Bật đèn pin", "Gửi tin nhắn cho Lan là chiều nay gặp", "Mở Zalo", "gọi cho Hải", "tăng âm lượng", "")) {
            assertFalse(c, VoiceManners.isQuestion(c))
        }
    }
}
