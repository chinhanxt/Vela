package com.wangzan101.mika.core.screen.skydive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SkydiveEngineTest {

    @Test
    fun `rect properties and clamp work within screen bounds`() {
        val rect = SkydiveRect(left = -20, top = 50, right = 1200, bottom = 2500)
        assertEquals(1220, rect.width)
        assertEquals(2450, rect.height)
        assertEquals(590, rect.centerX)
        assertEquals(1275, rect.centerY)

        val clamped = rect.clamp(maxW = 1080, maxH = 2400)
        assertEquals(SkydiveRect(0, 50, 1080, 2400), clamped)
        assertEquals(1080, clamped.width)
        assertEquals(2350, clamped.height)

        val inverted = SkydiveRect(left = 500, top = 500, right = 100, bottom = 200)
        assertEquals(0, inverted.width)
        assertEquals(0, inverted.height)
    }

    @Test
    fun `stream differ triggers keyframe on package switch`() {
        val delta = SkydiveStreamDiffer.diff(
            prevPackage = "com.example.launcher",
            currPackage = "com.example.browser",
            prevHash = 111L,
            currHash = 111L,
            prevElementCount = 20,
            currElementCount = 20,
            elapsedMs = 100L,
        )

        assertTrue(delta.changed)
        assertEquals(1.0f, delta.motionScore, 0.001f)
        assertTrue(delta.shouldSendVisualKeyframe)
        assertTrue(delta.summaryVi.contains("com.example.browser"))
    }

    @Test
    fun `stream differ triggers keyframe on major structural shift`() {
        val delta = SkydiveStreamDiffer.diff(
            prevPackage = "com.example.shop",
            currPackage = "com.example.shop",
            prevHash = 100L,
            currHash = 200L,
            prevElementCount = 20,
            currElementCount = 15, // 5 / 20 = 25%
            elapsedMs = 250L,
        )

        assertTrue(delta.changed)
        assertEquals(0.25f, delta.motionScore, 0.001f)
        assertTrue(delta.shouldSendVisualKeyframe)
    }

    @Test
    fun `stream differ skips keyframe on minor change below interval`() {
        val delta = SkydiveStreamDiffer.diff(
            prevPackage = "com.example.chat",
            currPackage = "com.example.chat",
            prevHash = 100L,
            currHash = 101L,
            prevElementCount = 20,
            currElementCount = 21, // 1 / 21 < 25%
            elapsedMs = 1_500L,
        )

        assertTrue(delta.changed)
        assertFalse(delta.shouldSendVisualKeyframe)
        assertTrue(delta.motionScore > 0f && delta.motionScore < 0.25f)
    }

    @Test
    fun `stream differ triggers periodic keyframe at 4000ms when hash changed`() {
        val delta = SkydiveStreamDiffer.diff(
            prevPackage = "com.example.chat",
            currPackage = "com.example.chat",
            prevHash = 100L,
            currHash = 101L,
            prevElementCount = 20,
            currElementCount = 20,
            elapsedMs = 4_000L,
        )

        assertTrue(delta.changed)
        assertTrue(delta.shouldSendVisualKeyframe)
    }

    @Test
    fun `stream differ avoids keyframe on identical static frames even after 4000ms`() {
        val delta = SkydiveStreamDiffer.diff(
            prevPackage = "com.example.reader",
            currPackage = "com.example.reader",
            prevHash = 777L,
            currHash = 777L,
            prevElementCount = 12,
            currElementCount = 12,
            elapsedMs = 6_000L,
        )

        assertFalse(delta.changed)
        assertEquals(0f, delta.motionScore, 0.001f)
        assertFalse(delta.shouldSendVisualKeyframe)
    }

    @Test
    fun `interpolateCursorTrail produces cubic ease-out points from start to end`() {
        val points = SkydiveStreamDiffer.interpolateCursorTrail(
            fromX = 100,
            fromY = 200,
            toX = 500,
            toY = 1000,
            steps = 7,
        )

        assertEquals(7, points.size)
        assertEquals(100 to 200, points.first())
        assertEquals(500 to 1000, points.last())

        // Cubic ease-out at midpoint (index 3, t = 0.5) covers 87.5% of the travel distance
        val mid = points[3]
        assertEquals(450, mid.first)
        assertEquals(900, mid.second)

        val single = SkydiveStreamDiffer.interpolateCursorTrail(0, 0, 42, 84, steps = 1)
        assertEquals(listOf(42 to 84), single)
    }

    @Test
    fun `safety monitor blocks banking and sensitive actions during active call without user confirm`() {
        val bankingVerdict = SkydiveSafetyMonitor.evaluateAction(
            actionLabel = "Tiếp tục",
            packageName = "com.vietcombank.mobile",
            inActiveCall = true,
        )
        assertFalse(bankingVerdict.allowed)
        assertFalse(bankingVerdict.requiresUserConfirm)
        assertEquals(
            "Đã chặn thao tác nhạy cảm vì máy đang trong cuộc gọi. Tuyệt đối không chuyển tiền, đọc mã OTP hoặc cài tệp lạ khi đang nghe điện thoại.",
            bankingVerdict.reasonVi,
        )

        val otpScreenVerdict = SkydiveSafetyMonitor.evaluateAction(
            actionLabel = "Đọc ngay",
            packageName = "com.example.messages",
            inActiveCall = true,
            screenTexts = listOf("Quý khách vui lòng nhập Mã OTP để hoàn tất"),
        )
        assertFalse(otpScreenVerdict.allowed)
        assertFalse(otpScreenVerdict.requiresUserConfirm)

        val accessibilityCallVerdict = SkydiveSafetyMonitor.evaluateAction(
            actionLabel = "Cấp quyền trợ năng",
            packageName = "com.android.settings",
            inActiveCall = true,
        )
        assertFalse(accessibilityCallVerdict.allowed)
        assertFalse(accessibilityCallVerdict.requiresUserConfirm)
    }

    @Test
    fun `safety monitor gates Vietnamese payment and irreversible actions with confirmation`() {
        val transferVerdict = SkydiveSafetyMonitor.evaluateAction(
            actionLabel = "Chuyển khoản",
            packageName = "com.mservice.momotransfer",
            inActiveCall = false,
        )
        assertFalse(transferVerdict.allowed)
        assertTrue(transferVerdict.requiresUserConfirm)
        assertEquals(
            "Tạm dừng an toàn trước thao tác quan trọng: Chuyển khoản. Chạm xác nhận nếu bạn thực sự muốn thực hiện.",
            transferVerdict.reasonVi,
        )

        val orderVerdict = SkydiveSafetyMonitor.evaluateAction(
            actionLabel = "Đặt hàng ngay",
            packageName = "com.example.commerce",
            inActiveCall = false,
        )
        assertFalse(orderVerdict.allowed)
        assertTrue(orderVerdict.requiresUserConfirm)

        val deleteAccountVerdict = SkydiveSafetyMonitor.evaluateAction(
            actionLabel = "Xóa tài khoản",
            packageName = "com.example.profile",
            inActiveCall = false,
        )
        assertFalse(deleteAccountVerdict.allowed)
        assertTrue(deleteAccountVerdict.requiresUserConfirm)

        // Works even when diacritics are missing
        val unaccentedVerdict = SkydiveSafetyMonitor.evaluateAction(
            actionLabel = "Khoi phuc cai dat goc",
            packageName = "com.android.settings",
            inActiveCall = false,
        )
        assertFalse(unaccentedVerdict.allowed)
        assertTrue(unaccentedVerdict.requiresUserConfirm)
    }

    @Test
    fun `safety monitor gates apk package installer actions with clear apk warning`() {
        val installVerdict = SkydiveSafetyMonitor.evaluateAction(
            actionLabel = "Cài đặt",
            packageName = "com.google.android.packageinstaller",
            inActiveCall = false,
        )
        assertFalse(installVerdict.allowed)
        assertTrue(installVerdict.requiresUserConfirm)
        assertNotNull(installVerdict.reasonVi)
        assertTrue(installVerdict.reasonVi!!.contains(".apk"))

        val allowVerdict = SkydiveSafetyMonitor.evaluateAction(
            actionLabel = "Install",
            packageName = "com.android.packageinstaller",
            inActiveCall = false,
        )
        assertFalse(allowVerdict.allowed)
        assertTrue(allowVerdict.requiresUserConfirm)
        assertTrue(allowVerdict.reasonVi!!.contains(".apk"))

        val confirmApkScreenVerdict = SkydiveSafetyMonitor.evaluateAction(
            actionLabel = "Xác nhận",
            packageName = "com.google.android.packageinstaller",
            inActiveCall = false,
            screenTexts = listOf("Bạn có muốn cài đặt tệp dichvucong.apk?"),
        )
        assertFalse(confirmApkScreenVerdict.allowed)
        assertTrue(confirmApkScreenVerdict.requiresUserConfirm)
        assertTrue(confirmApkScreenVerdict.reasonVi!!.contains(".apk"))

        val continueInstallScreenVerdict = SkydiveSafetyMonitor.evaluateAction(
            actionLabel = "Tiếp tục",
            packageName = "com.android.packageinstaller",
            inActiveCall = false,
            screenTexts = listOf("Cài đặt ứng dụng này từ nguồn không xác định"),
        )
        assertFalse(continueInstallScreenVerdict.allowed)
        assertTrue(continueInstallScreenVerdict.requiresUserConfirm)
        assertTrue(continueInstallScreenVerdict.reasonVi!!.contains(".apk"))

        val agreeApkVerdict = SkydiveSafetyMonitor.evaluateAction(
            actionLabel = "Đồng ý",
            packageName = "com.android.packageinstaller",
            inActiveCall = false,
            screenTexts = listOf("Cập nhật gói .apk"),
        )
        assertFalse(agreeApkVerdict.allowed)
        assertTrue(agreeApkVerdict.requiresUserConfirm)

        val cancelInstallVerdict = SkydiveSafetyMonitor.evaluateAction(
            actionLabel = "Hủy",
            packageName = "com.android.packageinstaller",
            inActiveCall = false,
            screenTexts = listOf("Cài đặt tệp app.apk?"),
        )
        assertTrue(cancelInstallVerdict.allowed)
        assertFalse(cancelInstallVerdict.requiresUserConfirm)
    }

    @Test
    fun `safety monitor allows safe everyday navigation`() {
        val searchVerdict = SkydiveSafetyMonitor.evaluateAction(
            actionLabel = "Tìm kiếm",
            packageName = "com.example.maps",
            inActiveCall = false,
        )
        assertTrue(searchVerdict.allowed)
        assertFalse(searchVerdict.requiresUserConfirm)
        assertNull(searchVerdict.reasonVi)

        val settingsVerdict = SkydiveSafetyMonitor.evaluateAction(
            actionLabel = "Mở cài đặt Wi-Fi",
            packageName = "com.android.settings",
            inActiveCall = false,
        )
        assertTrue(settingsVerdict.allowed)

        // Everyday non-sensitive action while on a phone call remains allowed
        val mapDuringCall = SkydiveSafetyMonitor.evaluateAction(
            actionLabel = "Xem chỉ đường",
            packageName = "com.example.maps",
            inActiveCall = true,
            screenTexts = listOf("Quận 1, TP.HCM"),
        )
        assertTrue(mapDuringCall.allowed)
    }

    @Test
    fun `voice barge-in stop detects Vietnamese stop phrases and avoids false positives`() {
        assertTrue(SkydiveSafetyMonitor.isVoiceBargeInStop("Khoan"))
        assertTrue(SkydiveSafetyMonitor.isVoiceBargeInStop("Khoan đã!"))
        assertTrue(SkydiveSafetyMonitor.isVoiceBargeInStop("Dừng lại đi"))
        assertTrue(SkydiveSafetyMonitor.isVoiceBargeInStop("Dừng"))
        assertTrue(SkydiveSafetyMonitor.isVoiceBargeInStop("Thôi, để tôi tự làm"))
        assertTrue(SkydiveSafetyMonitor.isVoiceBargeInStop("Tắt đi giúp tôi"))
        assertTrue(SkydiveSafetyMonitor.isVoiceBargeInStop("Hủy thao tác này"))
        assertTrue(SkydiveSafetyMonitor.isVoiceBargeInStop("dung lai ngay"))

        assertFalse(SkydiveSafetyMonitor.isVoiceBargeInStop("Mở thời tiết hôm nay"))
        assertFalse(SkydiveSafetyMonitor.isVoiceBargeInStop("Sử dụng ứng dụng này"))
        assertFalse(SkydiveSafetyMonitor.isVoiceBargeInStop("Nhắn cho bạn Huy"))
        assertFalse(SkydiveSafetyMonitor.isVoiceBargeInStop("Chuyển khoản 5 triệu"))
        assertFalse(SkydiveSafetyMonitor.isVoiceBargeInStop("Chuyen khoan 5 trieu"))
        assertFalse(SkydiveSafetyMonitor.isVoiceBargeInStop("Kiểm tra tài khoản ngân hàng"))
        assertFalse(SkydiveSafetyMonitor.isVoiceBargeInStop("Kiem tra tai khoan"))
        assertFalse(SkydiveSafetyMonitor.isVoiceBargeInStop("Nhắn tin cho bạn tôi"))
        assertFalse(SkydiveSafetyMonitor.isVoiceBargeInStop(""))
    }

    @Test
    fun `computeFrameMotionScore returns bounded motion ratio`() {
        assertEquals(1.0f, SkydiveSafetyMonitor.computeFrameMotionScore("com.a", "com.b", 10, 10), 0.001f)
        assertEquals(0.0f, SkydiveSafetyMonitor.computeFrameMotionScore("com.a", "com.a", 0, 0), 0.001f)
        assertEquals(0.5f, SkydiveSafetyMonitor.computeFrameMotionScore("com.a", "com.a", 10, 20), 0.001f)
        assertEquals(0.25f, SkydiveSafetyMonitor.computeFrameMotionScore("com.a", "com.a", 20, 15), 0.001f)
    }
}
