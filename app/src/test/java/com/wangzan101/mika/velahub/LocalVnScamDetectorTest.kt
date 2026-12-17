package com.wangzan101.mika.velahub

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalVnScamDetectorTest {

    private fun assertCleanCopy(verdict: ScamVerdict) {
        val allText = buildString {
            appendLine(verdict.headline)
            verdict.reasons.forEach { appendLine(it) }
            appendLine(verdict.advice)
            appendLine(verdict.spokenSummary)
        }
        assertFalse("Verdict must not contain em-dash: $allText", allText.contains('\u2014'))
        assertFalse("Verdict must not contain emoji: $allText", containsEmoji(allText))
        assertTrue("Headline must not be blank", verdict.headline.isNotBlank())
        assertTrue("Reasons must not be empty", verdict.reasons.isNotEmpty())
        assertTrue("Advice must not be blank", verdict.advice.isNotBlank())
        assertTrue("Spoken summary must not be blank", verdict.spokenSummary.isNotBlank())
    }

    private fun containsEmoji(text: String): Boolean {
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            val isEmoji = cp in 0x1F300..0x1FAFF ||
                cp in 0x2600..0x27BF ||
                cp in 0xFE00..0xFE0F
            if (isEmoji) return true
            i += Character.charCount(cp)
        }
        return false
    }

    @Test
    fun category1_policeProsecutorAndCourtImpersonation_detectedIncludingLeetspeak() {
        val accented =
            "Thông báo từ Cơ quan Cảnh sát điều tra Bộ Công an: Tài khoản của ông liên quan đường dây rửa tiền. " +
                "Yêu cầu kết bạn Zalo cán bộ và chuyển tiền xác minh vào tài khoản tạm giữ, tuyệt đối giữ bí mật không được nói với ai."
        val verdict1 = LocalVnScamDetector.analyze(accented)
        assertEquals(RiskLevel.DANGER, verdict1.level)
        assertCleanCopy(verdict1)

        val leetspeak =
            "Th0ng ba0 c0ng an va v1en k1em sat da ra lenh bat tam g1am. Yeu cau chuyen t1en xac m1nh va g1u b1 mat qua zal0."
        val verdict2 = LocalVnScamDetector.analyze(leetspeak)
        assertEquals(RiskLevel.DANGER, verdict2.level)
        assertCleanCopy(verdict2)
    }

    @Test
    fun category2_fakeVneidPublicServiceTaxAndEvn_detectedWithNonGovLinksOrApk() {
        val vneidFake =
            "Tài khoản VNeID định danh mức 2 của bạn sắp bị khóa do chưa đồng bộ CCCD. " +
                "Truy cập ngay https://vneid-dichvucong.com/capnhat hoặc tải file VNeID_CapNhat.apk để hoàn tất."
        val verdict1 = LocalVnScamDetector.analyze(vneidFake)
        assertEquals(RiskLevel.DANGER, verdict1.level)
        assertCleanCopy(verdict1)

        val leetVneid =
            "Thong bao tong cuc thue: Quyet toan thue va cap nhat vne1d tai ung dung tai http://thuedientu-vn.top/app.apk"
        val verdict2 = LocalVnScamDetector.analyze(leetVneid)
        assertEquals(RiskLevel.DANGER, verdict2.level)
        assertCleanCopy(verdict2)

        val evnScam =
            "Điện lực EVN thông báo cắt điện sau 2 giờ nữa do nợ tiền điện. Kết bạn Zalo nhân viên điện lực hoặc bấm vào link https://dienluc-miennam.xyz để thanh toán gấp."
        val verdict3 = LocalVnScamDetector.analyze(evnScam)
        assertEquals(RiskLevel.DANGER, verdict3.level)
        assertCleanCopy(verdict3)
    }

    @Test
    fun category3_bankLockBiometricsAndOtpPhishing_detectedWhileSafetyNoticeRemainsSafe() {
        val otpTheft =
            "Ngân hàng thông báo phát hiện giao dịch bất thường. Quý khách vui lòng đọc mã OTP vừa gửi về máy để hủy giao dịch ngay."
        val verdict1 = LocalVnScamDetector.analyze(otpTheft)
        assertEquals(RiskLevel.DANGER, verdict1.level)
        assertCleanCopy(verdict1)

        val biometricLink =
            "Vietcombank: Tài khoản của quý khách bị tạm khóa do hết hạn sinh trắc học. Truy cập https://vietcombank-sinhtrachoc.vn để xác thực trong 24h."
        val verdict2 = LocalVnScamDetector.analyze(biometricLink)
        assertEquals(RiskLevel.DANGER, verdict2.level)
        assertCleanCopy(verdict2)

        val legitimateBankReminder =
            "Quý khách tuyệt đối không cung cấp mã OTP và mật khẩu ngân hàng cho bất kỳ ai để bảo vệ tài khoản."
        val safeVerdict = LocalVnScamDetector.analyze(legitimateBankReminder)
        assertEquals(RiskLevel.SAFE, safeVerdict.level)
        assertCleanCopy(safeVerdict)
    }

    @Test
    fun category4_fakeRelativeEmergencyMoneyTransfer_detected() {
        val emergencyScam =
            "Mẹ ơi con đang cấp cứu ở bệnh viện, điện thoại con hỏng mic không gọi được. Mẹ chuyển khoản gấp 15 triệu nộp viện phí vào tài khoản bạn con nhé, đừng gọi lại."
        val verdict1 = LocalVnScamDetector.analyze(emergencyScam)
        assertEquals(RiskLevel.DANGER, verdict1.level)
        assertCleanCopy(verdict1)

        val standaloneBorrow =
            "Cô ơi cho cháu mượn tiền gấp 5 triệu chiều cháu trả ngay."
        val verdict2 = LocalVnScamDetector.analyze(standaloneBorrow)
        assertTrue(verdict2.level == RiskLevel.CAUTION || verdict2.level == RiskLevel.DANGER)
        assertCleanCopy(verdict2)
    }

    @Test
    fun category5_prizeAndTaskRefundJobScam_detected() {
        val prizeScam =
            "Chúc mừng bạn đã trúng giải thưởng xe SH từ chương trình quà tặng tri ân! Vui lòng chuyển phí hồ sơ 500.000đ để nhận thưởng."
        val verdict1 = LocalVnScamDetector.analyze(prizeScam)
        assertEquals(RiskLevel.DANGER, verdict1.level)
        assertCleanCopy(verdict1)

        val ctvTaskScam =
            "Tuyển cộng tác viên chốt đơn tại nhà, việc nhẹ lương cao, thả tim nhận tiền hoàn tiền gốc và hoa hồng 20% mỗi đơn."
        val verdict2 = LocalVnScamDetector.analyze(ctvTaskScam)
        assertEquals(RiskLevel.DANGER, verdict2.level)
        assertCleanCopy(verdict2)
    }

    @Test
    fun category6_urlInspector_flagsRawIpApkBrandSpoofAndShorteners() {
        val rawIpVerdict = LocalVnScamDetector.analyze("Mời kiểm tra biên lai tại http://103.142.88.19:8080/xac-minh")
        assertEquals(RiskLevel.DANGER, rawIpVerdict.level)
        assertCleanCopy(rawIpVerdict)

        val apkLinkVerdict = LocalVnScamDetector.analyze("Cài đặt phần mềm hỗ trợ tại https://hotrokhachhang.net/DichVuCong.apk")
        assertEquals(RiskLevel.DANGER, apkLinkVerdict.level)
        assertCleanCopy(apkLinkVerdict)

        for (spoofUrl in listOf(
            "https://vietcombank-baomat.com/login",
            "https://vneid-xacthuc.org",
            "https://zalo-hotro.vip/dangnhap",
        )) {
            val spoofVerdict = LocalVnScamDetector.analyze("Vui lòng kiểm tra tại $spoofUrl")
            assertEquals("Expected DANGER for $spoofUrl", RiskLevel.DANGER, spoofVerdict.level)
            assertCleanCopy(spoofVerdict)
        }

        val shortenerOnly = LocalVnScamDetector.analyze("Xem chi tiết tại https://bit.ly/3AbCdEf")
        assertEquals(RiskLevel.CAUTION, shortenerOnly.level)
        assertCleanCopy(shortenerOnly)

        val shortenerWithUrgency = LocalVnScamDetector.analyze("Tài khoản ngân hàng cần xác minh khẩn cấp tại https://bit.ly/3AbCdEf")
        assertEquals(RiskLevel.DANGER, shortenerWithUrgency.level)
        assertCleanCopy(shortenerWithUrgency)
    }

    @Test
    fun everydayVietnameseMessages_produceZeroFalsePositivesAndZeroEmDashes() {
        val everydayMessages = listOf(
            "",
            "Chiều nay 6 giờ con về ăn cơm với bố mẹ nhé, mẹ nấu canh chua cá lóc rồi.",
            "Bác nhớ uống thuốc huyết áp lúc 7 giờ sáng sau bữa ăn sáng nhé.",
            "Sáng mai mình đi chợ mua rau muống, thịt heo với ít trái cây nha.",
            "Cổng Dịch vụ công Quốc gia chính thức có địa chỉ tại https://dichvucong.gov.vn để tra cứu thủ tục hành chính.",
            "Chúc ông bà cuối tuần nhiều sức khỏe và vui vẻ bên con cháu!",
        )
        for (msg in everydayMessages) {
            val verdict = LocalVnScamDetector.analyze(msg)
            assertEquals("Expected SAFE for everyday message: $msg", RiskLevel.SAFE, verdict.level)
            assertCleanCopy(verdict)
        }
    }
}
