package com.wangzan101.mika.core.frontdesk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CompletionClaimTest {
    @Test fun repliesThatSayAPhoneActionIsDoneAreClaims() {
        for (reply in listOf(
            "Đã mở YouTube và bật một bài nhạc nhẹ nhàng cho bác rồi ạ.", // run log, nothing was done
            "Dạ vâng, tôi đã mở YouTube rồi.",
            "Tôi đã gọi cho Lan.",
            "Mở YouTube rồi ạ",
            "Xong rồi bác nhé!",
            "Tôi đã giúp bác bật nhạc.",
            "Bài hát đang phát, bác nghe nhé.",
            "Đã mở YouTube rồi, bác thấy chưa?",
            "YouTube đã được mở.",
            "Tôi đã ghi nhớ điều đó.",
            "I've opened YouTube for you.",
        )) assertTrue(reply, CompletionClaim.asserts(reply))
    }

    @Test fun plainChatQuestionsAndPromisesAreNotClaims() {
        for (reply in listOf(
            "Dạ vâng, hiện tại tôi đang lắng nghe bạn. Bạn cần tôi hỗ trợ công việc gì hôm nay không?", // run log greeting
            "Bây giờ là 9 giờ 30 sáng ạ.",
            "Bác đã gọi cho Lan chưa?",
            "Hôm nay bác đã uống thuốc chưa?",
            "Tôi sẽ mở YouTube cho bác ngay.",
            "Để tôi mở YouTube rồi tìm bài cho bác.",
            "Tôi chưa mở được YouTube.",
            "Tôi đã không mở được YouTube, bác thử lại nhé.",
            "Khi bác đã bật Trợ năng, tôi sẽ làm tiếp.",
            "Nếu bác đã mở rồi thì bấm nút phát.",
            "Bác đã bật rồi đấy.",
            "Trời hôm nay khá lạnh, bác nhớ mặc ấm.",
            "Vâng, tôi làm ngay đây. Xong tôi sẽ báo.",
            "Tôi đang làm việc đó, chưa xong. Xong tôi sẽ báo ngay.",
            "",
        )) assertFalse(reply, CompletionClaim.asserts(reply))
    }

    @Test fun gateLetsHonestSentencesThroughAndCutsTheClaim() {
        val gate = ClaimGate()
        val out = StringBuilder()
        for (piece in listOf("Dạ vâng", ", bác chờ chút. ", "Đã mở You", "Tube và bật một bài ", "nhạc nhẹ nhàng rồi ạ. ", "Chúc bác vui.")) {
            out.append(gate.feed(piece))
        }
        out.append(gate.finish())
        assertEquals("Dạ vâng, bác chờ chút.", out.toString())
        assertTrue(gate.blocked)
    }

    @Test fun gatePassesEverythingWithoutAClaimAndReleasesAtClauseEnds() {
        val gate = ClaimGate()
        assertEquals("", gate.feed("Bây giờ là"))
        assertEquals("Bây giờ là 9 giờ 30,", gate.feed(" 9 giờ 30, trời"))
        assertEquals(" trời hơi lạnh.", gate.feed(" hơi lạnh.") + gate.finish())
        assertFalse(gate.blocked)
    }

    @Test fun gateAllowsAClaimAnActionReallyBacksUp() {
        val gate = ClaimGate(verified = { true })
        assertEquals("Đã mở YouTube rồi ạ.", gate.feed("Đã mở YouTube rồi ạ.") + gate.finish())
        assertFalse(gate.blocked)
    }

    @Test fun gateDoesNotHoldTextItCannotJudge() {
        val gate = ClaimGate()
        assertEquals("好,", gate.feed("好,"))
    }
}
