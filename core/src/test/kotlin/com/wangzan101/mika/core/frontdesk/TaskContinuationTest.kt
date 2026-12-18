package com.wangzan101.mika.core.frontdesk

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What said during one running task is plainly about it (steered straight in), and what still needs the desk model. */
class TaskContinuationTest {
    private fun yes(vararg said: String) = said.forEach { assertTrue("should steer: $it", TaskContinuation.matches(it)) }
    private fun no(vararg said: String) = said.forEach { assertFalse("should go to the desk: $it", TaskContinuation.matches(it)) }

    @Test fun pointingAtAnotherItemIsACorrection() = yes(
        "không, cái kia",
        "Không, cái kia.",
        "không phải cái đó, chọn bài thứ hai",
        "không phải cái đó",
        "sai rồi",
        "nhầm rồi, bài khác",
        "cái kia",
        "cái bên cạnh",
        "bài thứ hai",
        "chọn bài thứ hai",
        "chọn bài thứ 2 nhé",
        "chọn số 3",
        "bấm vào cái đầu tiên",
        "bấm giúp bác cái thứ ba",
        "mở video cuối cùng",
        "xem cái này đi",
        "bài tiếp theo",
        "chọn lại cái khác",
    )

    @Test fun askingForAnotherOneIsACorrection() = yes(
        "thôi tìm cái khác",
        "Thôi, tìm cái khác đi con",
        "đổi bài khác",
        "bật bài khác đi",
        "cái khác",
        "chuyển sang kênh khác",
    )

    @Test fun screenGesturesAreContinuations() = yes(
        "cuộn xuống nữa",
        "Vela ơi cuộn xuống nữa",
        "kéo lên chút",
        "lướt xuống thêm chút nữa",
        "xuống nữa",
        "quay lại",
        "quay lại trang trước",
        "sang trang sau",
        "vuốt sang phải",
    )

    @Test fun paceChangesAreContinuations() = yes(
        "nhanh lên",
        "nhanh lên con",
        "nhanh nhanh",
        "lẹ lên",
        "chậm lại",
        "từ từ thôi",
    )

    @Test fun questionsGoToTheDesk() = no(
        "cái kia là gì",
        "cái kia?",
        "chọn bài thứ hai được không",
        "sao chưa xong",
        "bao giờ xong",
        "xong chưa",
        "đang làm gì vậy",
        "bài nào hay nhất",
        "chọn cái nào",
        "có nên chọn cái kia không",
    )

    @Test fun newRequestsGoToTheDesk() = no(
        "mở zalo",
        "gọi cho Lan",
        "tìm bài Bolero",
        "thôi tìm bài Bolero của Như Quỳnh",
        "đặt báo thức 6 giờ",
        "bật đèn pin",
        "mở youtube và bật một bài nhạc",
        "nhắn cho con gái là mẹ về muộn",
        "đặt lịch thứ hai",
        "tăng âm lượng",
    )

    @Test fun unclearOrBareWordsGoToTheDesk() = no(
        "",
        "   ",
        "không",
        "ừ",
        "vâng",
        "được rồi",
        "thôi",
        "dừng lại",
        "tiếp tục",
        "nhanh",
        "xuống",
        "kia",
        "thứ hai",
        "cái",
        "chọn",
        "cảm ơn con",
        "hôm nay trời đẹp quá",
    )

    @Test fun longOrMultiLineGoesToTheDesk() = no(
        "không, cái kia, mà thôi để mẹ nghĩ lại xem có nên mua hay không đã",
        "cái kia\nmở zalo",
        "chọn bài thứ hai rồi gửi cho Lan",
    )
}
