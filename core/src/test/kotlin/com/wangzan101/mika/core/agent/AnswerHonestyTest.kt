package com.wangzan101.mika.core.agent

import org.junit.Test
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue

class AnswerHonestyTest {
    @Test fun failureAdmissionsAreNotDone() {
        assertTrue(AnswerHonesty.admitsFailure("Không tìm thấy liên hệ nào tên là \"Trần Lan\" trong danh bạ điện thoại để gọi video. Bạn có muốn nhập số không?"))
        assertTrue(AnswerHonesty.admitsFailure("Mình không thể mở ứng dụng Zalo lúc này."))
        assertTrue(AnswerHonesty.admitsFailure("Chưa làm được: màn hình bị khóa."))
    }

    @Test fun realSuccessIsKept() {
        assertFalse(AnswerHonesty.admitsFailure("Đang gọi video cho Trần Lan trên Zalo. Màn hình hiện \"Đang đổ chuông\"."))
        assertFalse(AnswerHonesty.admitsFailure("Tôi đã mở YouTube và đang phát bài hát của Sơn Tùng."))
        assertFalse(AnswerHonesty.admitsFailure("Cảm ơn bạn rất nhiều! Rất vui vì đã giúp ích được cho bạn."))
        // hedge later in the answer does not flip a success
        assertFalse(AnswerHonesty.admitsFailure("Đã đặt báo thức 7 giờ sáng mai. Báo thức đã bật. Nếu không thể nghe thấy, hãy tăng âm lượng."))
    }

    @Test fun claimWithoutAnyToolIsNotDone() {
        assertTrue(AnswerHonesty.claimsActionWithoutActing("Đã đặt báo thức lúc 7 giờ sáng mai.", acted = false))
        assertTrue(AnswerHonesty.claimsActionWithoutActing("**Đang gọi** cho mẹ.", acted = false))
        assertFalse(AnswerHonesty.claimsActionWithoutActing("Đã đặt báo thức lúc 7 giờ sáng mai.", acted = true))
        assertFalse(AnswerHonesty.claimsActionWithoutActing("Cảm ơn bạn! Rất vui vì đã giúp được bạn.", acted = false))
    }
}
