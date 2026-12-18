package com.wangzan101.mika.core.reflex

import com.wangzan101.mika.core.agent.IntentGate
import com.wangzan101.mika.core.prompt.PersonaPrompt
import com.wangzan101.mika.core.reflex.ReflexIntent.BrightnessAction
import com.wangzan101.mika.core.reflex.ReflexIntent.ControlCommand
import com.wangzan101.mika.core.reflex.ReflexIntent.NavAction
import com.wangzan101.mika.core.reflex.ReflexIntent.SettingTarget
import com.wangzan101.mika.core.reflex.ReflexIntent.ToggleOp
import com.wangzan101.mika.core.reflex.ReflexIntent.VolumeAction
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VietnameseReflexTest {

    @Test
    fun whisperHomophonesAreNormalizedAndClassified() {
        assertEquals(
            ReflexIntent.SetTorch(enable = true),
            VietnameseReflexClassifier.classify("Bật đèn bin"),
        )
        assertEquals(
            ReflexIntent.SetTorch(enable = false),
            VietnameseReflexClassifier.classify("Tắt đèn binh"),
        )
        assertEquals(
            ReflexIntent.ToggleSetting(SettingTarget.WIFI, ToggleOp.ON),
            VietnameseReflexClassifier.classify("Bật oai phai"),
        )
        assertEquals(
            ReflexIntent.ToggleSetting(SettingTarget.WIFI, ToggleOp.OFF),
            VietnameseReflexClassifier.classify("Tắt quai phai"),
        )
        assertEquals(
            ReflexIntent.ToggleSetting(SettingTarget.BLUETOOTH, ToggleOp.ON),
            VietnameseReflexClassifier.classify("Bật bờ lu tút"),
        )
        assertEquals(
            ReflexIntent.OpenApp(rawTarget = "zalo", normalizedTarget = "zalo"),
            VietnameseReflexClassifier.classify("Mở gia lô"),
        )
        assertEquals(
            ReflexIntent.OpenApp(rawTarget = "youtube", normalizedTarget = "youtube"),
            VietnameseReflexClassifier.classify("Mở diu túp"),
        )
        assertEquals(
            ReflexIntent.AdjustVolume(VolumeAction.UP),
            VietnameseReflexClassifier.classify("Tăng âm nượng"),
        )
        assertEquals(
            ReflexIntent.AdjustBrightness(BrightnessAction.DOWN),
            VietnameseReflexClassifier.classify("Giảm độ xáng"),
        )
    }

    @Test
    fun regionalDialectsAndElderlyPoliteWrappersMatchCleanly() {
        assertEquals(
            ReflexIntent.SetTorch(enable = true),
            VietnameseReflexClassifier.classify("Dạ Vela ơi, bật cái đèn bin cho mẹ với nhé ạ!"),
        )
        assertEquals(
            ReflexIntent.QueryTime,
            VietnameseReflexClassifier.classify("Vê la ơi coi mấy giờ rồi giúp bác"),
        )
        assertEquals(
            ReflexIntent.QueryDate,
            VietnameseReflexClassifier.classify("Cháu ơi bữa ni thứ mấy vậy"),
        )
        assertEquals(
            ReflexIntent.QueryDate,
            VietnameseReflexClassifier.classify("Bữa nay ngày mấy rồi con"),
        )
        assertEquals(
            ReflexIntent.QueryBattery,
            VietnameseReflexClassifier.classify("Pin còn bi nhiêu phần trăm rồi con ơi"),
        )
        assertEquals(
            ReflexIntent.OpenApp(rawTarget = "bản đồ", normalizedTarget = "ban do"),
            VietnameseReflexClassifier.classify("Dạ làm ơn mở giùm chú ứng dụng Bản đồ với nghen"),
        )
        assertEquals(
            ReflexIntent.ReadUnreadSms,
            VietnameseReflexClassifier.classify("Cho bác hỏi có tin nhắn mới không ạ"),
        )
        assertEquals(
            ReflexIntent.ReadNotifications,
            VietnameseReflexClassifier.classify("Coi thông báo mới dùm má nha"),
        )
    }

    @Test
    fun missingDiacriticsKeyboardInputsAreSupported() {
        assertEquals(ReflexIntent.SetTorch(enable = true), VietnameseReflexClassifier.classify("bat den pin"))
        assertEquals(ReflexIntent.QueryTime, VietnameseReflexClassifier.classify("may gio roi"))
        assertEquals(ReflexIntent.QueryBattery, VietnameseReflexClassifier.classify("pin con bao nhieu phan tram"))
        assertEquals(ReflexIntent.QueryNetwork, VietnameseReflexClassifier.classify("kiem tra mang"))
        assertEquals(
            ReflexIntent.OpenApp(rawTarget = "youtube", normalizedTarget = "youtube"),
            VietnameseReflexClassifier.classify("mo youtube giup bac"),
        )
        assertEquals(
            ReflexIntent.AdjustVolume(VolumeAction.SET_PERCENT, 70),
            VietnameseReflexClassifier.classify("chinh am luong 70%"),
        )
        assertEquals(
            ReflexIntent.AdjustBrightness(BrightnessAction.SET_PERCENT, 40),
            VietnameseReflexClassifier.classify("do sang man hinh 40 phan tram"),
        )
    }

    @Test
    fun spokenVietnameseClockTimesAndTimersParseAccurately() {
        assertEquals(
            VietnameseTimeParser.ParsedClockTime(6, 30),
            VietnameseTimeParser.parseClockTime("6 rưỡi sáng"),
        )
        assertEquals(
            VietnameseTimeParser.ParsedClockTime(18, 30),
            VietnameseTimeParser.parseClockTime("sáu giờ rưỡi tối"),
        )
        assertEquals(
            VietnameseTimeParser.ParsedClockTime(6, 45),
            VietnameseTimeParser.parseClockTime("7 giờ kém 15 sáng"),
        )
        assertEquals(
            VietnameseTimeParser.ParsedClockTime(18, 45),
            VietnameseTimeParser.parseClockTime("bảy giờ kém mười lăm tối"),
        )
        assertEquals(
            VietnameseTimeParser.ParsedClockTime(12, 50),
            VietnameseTimeParser.parseClockTime("1 giờ kém 10 chiều"),
        )
        assertEquals(
            VietnameseTimeParser.ParsedClockTime(23, 45),
            VietnameseTimeParser.parseClockTime("12 giờ kém 15 đêm"),
        )
        assertEquals(
            ReflexIntent.SetAlarm(6, 30, null),
            VietnameseReflexClassifier.classify("Dạ Vela ơi đặt báo thức lúc 6 rưỡi sáng cho mẹ với nhé"),
        )
        assertEquals(
            ReflexIntent.SetAlarm(6, 45, null),
            VietnameseReflexClassifier.classify("Hẹn báo thức 7 giờ kém 15"),
        )
        assertEquals(
            ReflexIntent.SetTimer(300, null),
            VietnameseReflexClassifier.classify("Hẹn giờ 5 phút giúp bác"),
        )
        assertEquals(
            ReflexIntent.SetTimer(5400, null),
            VietnameseReflexClassifier.classify("Đếm ngược 1 tiếng rưỡi"),
        )
        assertEquals(
            ReflexIntent.SetTimer(150, null),
            VietnameseReflexClassifier.classify("Bấm giờ 2 phút 30 giây"),
        )
        assertEquals(
            ReflexIntent.SetTimer(1800, null),
            VietnameseReflexClassifier.classify("Hẹn giờ nửa tiếng"),
        )
    }

    @Test
    fun compoundMultiStepAndHypotheticalCommandsPassCleanlyToSystem2() {
        val system2Cases = listOf(
            "Mở Zalo nhắn cho Lan chiều nay về ăn cơm sớm nhé",
            "Mở Grab đặt xe đi bệnh viện Chợ Rẫy",
            "Bật wifi rồi mở YouTube cho bác",
            "Tại sao đèn pin không bật được?",
            "Nếu tắt wifi thì có nhận được tin nhắn không?",
            "Làm sao để tăng độ sáng màn hình?",
            "Có nên bật chế độ máy bay khi ngủ không?",
            "Ở Mỹ bây giờ là mấy giờ?",
            "Hôm nay là mùng mấy âm lịch?",
            "Hủy đơn hàng trên Shopee giúp em",
            "Mở YouTube tìm nhạc Bolero rồi chia sẻ cho con",
            "Mở bản đồ chỉ đường tới Hồ Gươm rồi gọi Grab",
        )
        for (utterance in system2Cases) {
            assertNull("Expected System 2 pass-through for: $utterance", VietnameseReflexClassifier.classify(utterance))
        }
    }

    @Test
    fun quickCallPreservesKinshipRecipientsAndParsesNumbers() {
        assertEquals(
            ReflexIntent.QuickCall(targetNameOrNumber = "mẹ", directDialNumber = null),
            VietnameseReflexClassifier.classify("Gọi cho mẹ với nhé"),
        )
        assertEquals(
            ReflexIntent.QuickCall(targetNameOrNumber = "bác sĩ hùng", directDialNumber = null),
            VietnameseReflexClassifier.classify("Gọi điện cho bác sĩ Hùng giúp mẹ nhé"),
        )
        assertEquals(
            ReflexIntent.QuickCall(targetNameOrNumber = "090 123 4567", directDialNumber = "0901234567"),
            VietnameseReflexClassifier.classify("Gọi số 090 123 4567"),
        )
        assertEquals(
            ReflexIntent.QuickCall(targetNameOrNumber = "cấp cứu", directDialNumber = "115"),
            VietnameseReflexClassifier.classify("Gọi cấp cứu"),
        )
    }

    @Test
    fun taskControlCommandsClassifyStopCancelAndResume() {
        assertEquals(
            ReflexIntent.TaskControl(ControlCommand.STOP),
            VietnameseReflexClassifier.classify("Dừng lại"),
        )
        assertEquals(
            ReflexIntent.TaskControl(ControlCommand.STOP),
            VietnameseReflexClassifier.classify("Dạ thôi dừng lại nhé"),
        )
        assertEquals(
            ReflexIntent.TaskControl(ControlCommand.CANCEL),
            VietnameseReflexClassifier.classify("Hủy tác vụ"),
        )
        assertEquals(
            ReflexIntent.TaskControl(ControlCommand.RESUME),
            VietnameseReflexClassifier.classify("Tiếp tục đi"),
        )
    }

    @Test
    fun shortNavigationCommandsBecomeNavigateIntents() {
        val table = mapOf(
            NavAction.BACK to listOf("quay lại", "trở lại", "lùi lại", "Quay lại nhé", "trở lại đi", "lùi lại giúp tôi"),
            NavAction.HOME to listOf("về màn hình chính", "ra màn hình chính", "về trang chủ", "Về màn hình chính nhé"),
            NavAction.RECENTS to listOf("mở ứng dụng gần đây", "xem các app đang mở", "mở ứng dụng gần đây giúp tôi"),
            NavAction.SCROLL_DOWN to listOf("cuộn xuống", "kéo xuống", "xuống nữa", "xuống tiếp", "cuộn xuống đi", "Kéo xuống nhé"),
            NavAction.SCROLL_UP to listOf("cuộn lên", "kéo lên", "lên trên", "cuộn lên giúp tôi", "kéo lên đi"),
        )
        for ((action, phrases) in table) {
            for (phrase in phrases) {
                assertEquals(phrase, ReflexIntent.Navigate(action), VietnameseReflexClassifier.classify(phrase))
            }
        }
    }

    @Test
    fun navigationWordsInsideLongerRequestsAreNotNavigate() {
        listOf(
            "quay lại bài hát trước",
            "kéo xuống thông báo",
            "lên mạng tìm",
            "lên mạng tìm giá vàng",
            "quay lại Zalo nhắn cho Lan",
            "cuộn xuống rồi mở bài đầu tiên",
            "xuống dưới nhà lấy đồ",
        ).forEach { phrase ->
            assertFalse(phrase, VietnameseReflexClassifier.classify(phrase) is ReflexIntent.Navigate)
        }
    }

    @Test
    fun intentGateFastPassesVietnameseImperativesAndSkipsHypotheticals() {
        assertEquals(
            IntentGate.Intent.Act,
            IntentGate.fastPassVietnamese("Mở Zalo nhắn cho Lan tối nay về ăn cơm"),
        )
        assertEquals(
            IntentGate.Intent.Act,
            IntentGate.fastPassVietnamese("Dạ Vela ơi đặt xe Grab đi sân bay giúp bác"),
        )
        assertEquals(
            IntentGate.Intent.Read,
            IntentGate.fastPassVietnamese("Kiểm tra giá vàng SJC hôm nay"),
        )
        assertEquals(
            IntentGate.Intent.Read,
            IntentGate.fastPassVietnamese("Tra cứu lịch tàu chạy Hà Nội Đà Nẵng"),
        )
        assertEquals(
            IntentGate.Intent.Read,
            IntentGate.fastPassVietnamese("Tìm quán phở ngon gần đây"),
        )
        assertNull(IntentGate.fastPassVietnamese("Nếu mở Zalo thì người khác có thấy không?"))
        assertNull(IntentGate.fastPassVietnamese("Tại sao bật wifi mà vẫn không vào mạng được?"))
        assertNull(IntentGate.fastPassVietnamese("Có nên gọi cho bác sĩ bây giờ không?"))
    }

    @Test
    fun reflexOutcomePortAndVelaDefaultNicknameContractsHold(): Unit = runBlocking {
        assertEquals("Vela", PersonaPrompt.DEFAULT_NICKNAME)
        val outcome = ReflexOutcome.Handled(spokenReply = "Đã bật đèn pin.", actionTag = "torch_on")
        assertEquals("Đã bật đèn pin.", outcome.displayReply)
        assertFalse(outcome.spokenReply.contains('\u2014'))

        val port = ReflexPort { intent ->
            when (intent) {
                ReflexIntent.QueryTime -> ReflexOutcome.Handled("Bây giờ là 8 giờ đúng.", actionTag = "query_time")
                else -> ReflexOutcome.PassToSystem2
            }
        }
        assertTrue(port.execute(ReflexIntent.QueryTime) is ReflexOutcome.Handled)
        assertEquals(ReflexOutcome.PassToSystem2, port.execute(ReflexIntent.QueryBattery))
    }
}
