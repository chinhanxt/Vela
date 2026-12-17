package com.wangzan101.mika.velahub

import com.wangzan101.mika.core.safety.callscam.CallRiskLevel
import com.wangzan101.mika.core.safety.callscam.CallScamTactic
import com.wangzan101.mika.core.safety.callscam.LiveCallScamAnalyzer
import com.wangzan101.mika.core.screen.skydive.SkydiveSafetyMonitor
import com.wangzan101.mika.core.screen.skydive.SkydiveStreamDiffer
import com.wangzan101.mika.core.screen.skydive.SkydiveTier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VelaSkydiveAndCallScamIntegrationTest {

    @Test
    fun realisticCambodiaPoliceAndZaloVneidDrill_escalatesToDangerAndLocksSkydiveBanking() {
        val analyzer = LiveCallScamAnalyzer()
        val pre = analyzer.setCallerContext(
            phoneNumber = "+855974112809",
            isSavedContact = false,
            isVoipAppCall = false,
        )
        assertTrue(pre.tactics.contains(CallScamTactic.SUSPICIOUS_NUMBER))

        val turn1 = analyzer.onTranscriptChunk(
            "Alo tôi gọi từ Cơ quan Cảnh sát điều tra Bộ Công an, hồ sơ của ông bà liên quan đường dây rửa tiền",
        )
        assertTrue(turn1.score >= 75)
        assertEquals(CallRiskLevel.DANGER, turn1.level)
        assertTrue(turn1.tactics.contains(CallScamTactic.AUTHORITY_IMPERSONATION))

        val turn2 = analyzer.onTranscriptChunk(
            "Đây là hồ sơ mật quốc gia, yêu cầu đóng cửa phòng làm việc riêng, tuyệt đối giữ bí mật không được nói với ai",
        )
        assertEquals(CallRiskLevel.DANGER, turn2.level)
        assertTrue(turn2.tactics.contains(CallScamTactic.ISOLATION_COERCION))

        val turn3 = analyzer.onTranscriptChunk(
            "Bây giờ kết bạn Zalo hướng dẫn bật chia sẻ màn hình để cập nhật VNeID và đọc mã OTP chuyển tiền xác minh",
        )
        assertEquals(CallRiskLevel.DANGER, turn3.level)
        assertEquals(100, turn3.score)
        assertTrue(turn3.shouldVibrateSos)
        assertTrue(turn3.shouldSuggestHangup)
        assertTrue(turn3.spokenAlertVi.isNotBlank())
        assertFalse(turn3.headlineVi.contains('\u2014'))
        assertFalse(turn3.warningVi.contains('\u2014'))

        // Cross-shield protection: if Skydive is invoked during an active call to open Banking or install APK,
        // SkydiveSafetyMonitor synchronously blocks without even allowing user bypass while on the call.
        for (pkg in listOf("com.VCB", "com.vnid", "com.google.android.packageinstaller")) {
            assertTrue(LiveCallScamAnalyzer.isProtectedFinanceOrInstallPackage(pkg))
            val skydiveVerdict = SkydiveSafetyMonitor.evaluateAction(
                actionLabel = "Chuyển tiền xác minh",
                packageName = pkg,
                inActiveCall = true,
                screenTexts = listOf("Nhập mã OTP 6 số"),
            )
            assertFalse("Skydive must block $pkg during active call", skydiveVerdict.allowed)
            assertFalse("Active-call financial lockout must not offer risky bypass", skydiveVerdict.requiresUserConfirm)
        }
    }

    @Test
    fun skydiveTiersAndStreamDiffer_preserveVietnameseLabelsAndSmoothInterpolation() {
        assertEquals("17x · Chỉ dẫn", SkydiveTier.DEFAULT_COACH.speedMultiplierLabel)
        assertEquals("26x · Siêu tốc", SkydiveTier.FASTEST_AUTO.speedMultiplierLabel)

        val trail = SkydiveStreamDiffer.interpolateCursorTrail(120, 1800, 860, 420, steps = 9)
        assertEquals(9, trail.size)
        assertEquals(120 to 1800, trail.first())
        assertEquals(860 to 420, trail.last())
    }
}
