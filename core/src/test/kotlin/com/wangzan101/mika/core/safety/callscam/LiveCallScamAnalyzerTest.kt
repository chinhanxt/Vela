package com.wangzan101.mika.core.safety.callscam

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveCallScamAnalyzerTest {

    @Test
    fun multiTurnCongAnIsolationAndZaloScreenShareEscalatesSafelyToDanger() {
        val analyzer = LiveCallScamAnalyzer()

        val initial = analyzer.setCallerContext("0912345678", isSavedContact = false)
        assertEquals(CallRiskLevel.SAFE, initial.level)
        assertEquals(10, initial.score)
        assertFalse(initial.shouldVibrateSos)
        assertFalse(initial.shouldSuggestHangup)

        // Turn 1: authority impersonation pushes score into CAUTION (10 + 48 = 58)
        val turn1 = analyzer.onTranscriptChunk(
            "Alo, tôi là cán bộ Cục cảnh sát điều tra, anh có liên quan đường dây rửa tiền",
        )
        assertEquals(CallRiskLevel.CAUTION, turn1.level)
        assertEquals(58, turn1.score)
        assertTrue(turn1.tactics.contains(CallScamTactic.AUTHORITY_IMPERSONATION))
        assertFalse(turn1.shouldVibrateSos)

        // Turn 2: secrecy coercion triggers multi-tactic combo bonus -> DANGER
        val turn2 = analyzer.onTranscriptChunk(
            "Đây là hồ sơ mật, anh phải giữ bí mật tuyệt đối không được nói với ai và đóng cửa phòng lại",
        )
        assertEquals(CallRiskLevel.DANGER, turn2.level)
        assertEquals(100, turn2.score)
        assertTrue(turn2.tactics.contains(CallScamTactic.AUTHORITY_IMPERSONATION))
        assertTrue(turn2.tactics.contains(CallScamTactic.ISOLATION_COERCION))
        assertTrue(turn2.shouldVibrateSos)
        assertTrue(turn2.shouldSuggestHangup)

        // Turn 3: Zalo screen-share / APK installation continues in DANGER
        val turn3 = analyzer.onTranscriptChunk(
            "Kết bạn Zalo hướng dẫn bật chia sẻ màn hình để cập nhật VNeID định danh mức 2",
        )
        assertEquals(CallRiskLevel.DANGER, turn3.level)
        assertEquals(100, turn3.score)
        assertTrue(turn3.tactics.contains(CallScamTactic.SCREEN_SHARE_APK))
        assertTrue(turn3.shouldVibrateSos)
        assertTrue(turn3.shouldSuggestHangup)
    }

    @Test
    fun spoofedCambodiaPlus855AndForeignPrefixesAreFlagged() {
        val analyzer = LiveCallScamAnalyzer()

        val assessment = analyzer.setCallerContext("+855 98 123 456", isSavedContact = false)
        assertEquals(CallRiskLevel.SAFE, assessment.level)
        assertEquals(28, assessment.score)
        assertEquals(listOf(CallScamTactic.SUSPICIOUS_NUMBER), assessment.tactics)

        // Combining spoofed prefix + utility/SIM threat escalates to DANGER (28 + 38 + 20 = 86)
        val followUp = analyzer.onTranscriptChunk(
            "Cục viễn thông khóa thuê bao hai chiều trong 2 giờ nữa nếu không xác minh",
        )
        assertEquals(CallRiskLevel.DANGER, followUp.level)
        assertEquals(86, followUp.score)
        assertTrue(followUp.tactics.contains(CallScamTactic.SUSPICIOUS_NUMBER))
        assertTrue(followUp.tactics.contains(CallScamTactic.UTILITY_SIM_THREAT))

        // Verify other spoofed / long international VoIP numbers
        analyzer.reset()
        val fakeHotline = analyzer.setCallerContext("+841130001", isSavedContact = false)
        assertTrue(fakeHotline.tactics.contains(CallScamTactic.SUSPICIOUS_NUMBER))

        analyzer.reset()
        val longVoip = analyzer.setCallerContext("+881999123456789", isSavedContact = false, isVoipAppCall = true)
        assertTrue(longVoip.tactics.contains(CallScamTactic.SUSPICIOUS_NUMBER))
    }

    @Test
    fun activeCallBankingAndInstallerSwitchEscalatesImmediatelyToDanger() {
        val analyzer = LiveCallScamAnalyzer()
        analyzer.setCallerContext("0987654321", isSavedContact = false)

        val bankingAlert = analyzer.onForegroundAppDuringCall("com.VCB")
        assertEquals(CallRiskLevel.DANGER, bankingAlert.level)
        assertTrue(bankingAlert.score >= 92)
        assertTrue(bankingAlert.tactics.contains(CallScamTactic.BANKING_DURING_CALL))
        assertTrue(bankingAlert.shouldVibrateSos)
        assertTrue(bankingAlert.shouldSuggestHangup)
        assertTrue(bankingAlert.warningVi.contains("NGUY HIỂM"))
        assertTrue(bankingAlert.warningVi.contains("cúp máy ngay"))

        analyzer.reset()
        analyzer.setCallerContext("0987654321", isSavedContact = false)
        val apkInstallerAlert = analyzer.onForegroundAppDuringCall("com.google.android.packageinstaller")
        assertEquals(CallRiskLevel.DANGER, apkInstallerAlert.level)
        assertTrue(apkInstallerAlert.score >= 92)
        assertTrue(apkInstallerAlert.tactics.contains(CallScamTactic.BANKING_DURING_CALL))

        // Saved contact with NO scam tactic does not trigger banking lockout,
        // but hacked saved contact WITH a detected tactic DOES trigger lockout.
        analyzer.reset()
        analyzer.setCallerContext("0909111222", isSavedContact = true, isVoipAppCall = true)
        val benignBankOpen = analyzer.onForegroundAppDuringCall("com.mservice.momotransfer")
        assertEquals(CallRiskLevel.SAFE, benignBankOpen.level)
        assertFalse(benignBankOpen.tactics.contains(CallScamTactic.BANKING_DURING_CALL))

        analyzer.onTranscriptChunk("Con đang bị giữ ở bệnh viện chuyển viện phí gấp cho con")
        val hackedContactBankOpen = analyzer.onForegroundAppDuringCall("com.mservice.momotransfer")
        assertEquals(CallRiskLevel.DANGER, hackedContactBankOpen.level)
        assertTrue(hackedContactBankOpen.score >= 92)
        assertTrue(hackedContactBankOpen.tactics.contains(CallScamTactic.BANKING_DURING_CALL))
    }

    @Test
    fun benignFamilyPhoneCallStaysSafeWithZeroScore() {
        val analyzer = LiveCallScamAnalyzer()
        analyzer.setCallerContext("0901234567", isSavedContact = true)

        val assessment = analyzer.onTranscriptChunk("Mẹ ăn cơm chưa, chiều con về nấu canh chua nhé")
        assertEquals(CallRiskLevel.SAFE, assessment.level)
        assertEquals(0, assessment.score)
        assertTrue(assessment.tactics.isEmpty())
        assertFalse(assessment.shouldVibrateSos)
        assertFalse(assessment.shouldSuggestHangup)
        assertEquals(assessment, analyzer.currentAssessment())
    }

    @Test
    fun supportsUnaccentedAndDiacriticFoldedVietnameseAndPackageHelpers() {
        val analyzer = LiveCallScamAnalyzer()
        analyzer.setCallerContext("0903334445", isSavedContact = true)

        // Whisper-like diacritic errors and đ -> d folding
        val chunk1 = analyzer.onTranscriptChunk("Toi o Vien kiem sat, gui ma OTP hoac chuyen tien xac minh")
        assertTrue(chunk1.tactics.contains(CallScamTactic.AUTHORITY_IMPERSONATION))
        assertTrue(chunk1.tactics.contains(CallScamTactic.OTP_SAFE_ACCOUNT))
        assertEquals(CallRiskLevel.DANGER, chunk1.level)

        analyzer.reset()
        assertEquals(0, analyzer.currentAssessment().score)
        assertEquals(CallRiskLevel.SAFE, analyzer.currentAssessment().level)

        assertTrue(LiveCallScamAnalyzer.isProtectedFinanceOrInstallPackage("com.VCB"))
        assertTrue(LiveCallScamAnalyzer.isProtectedFinanceOrInstallPackage("com.vn.vib.mobilebanking"))
        assertTrue(LiveCallScamAnalyzer.isProtectedFinanceOrInstallPackage("com.sacombank.mbanking"))
        assertTrue(LiveCallScamAnalyzer.isProtectedFinanceOrInstallPackage("com.vnpay.hdbank"))
        assertTrue(LiveCallScamAnalyzer.isProtectedFinanceOrInstallPackage("vn.com.msb.smartbanking"))
        assertTrue(LiveCallScamAnalyzer.isProtectedFinanceOrInstallPackage("com.shb.mbanking"))
        assertTrue(LiveCallScamAnalyzer.isProtectedFinanceOrInstallPackage("com.vnpay.Eximbank"))
        assertTrue(LiveCallScamAnalyzer.isProtectedFinanceOrInstallPackage("com.ocb.omni"))
        assertTrue(LiveCallScamAnalyzer.isProtectedFinanceOrInstallPackage("xyz.be.cake"))
        assertTrue(LiveCallScamAnalyzer.isProtectedFinanceOrInstallPackage("com.vnpay.wallet"))
        assertTrue(LiveCallScamAnalyzer.isProtectedFinanceOrInstallPackage("com.beeasy.toppay"))
        assertTrue(LiveCallScamAnalyzer.isProtectedFinanceOrInstallPackage("com.android.packageinstaller"))
        assertTrue(LiveCallScamAnalyzer.isProtectedFinanceOrInstallPackage("com.example.vneid.clone"))
        assertFalse(LiveCallScamAnalyzer.isProtectedFinanceOrInstallPackage("com.zing.zalo"))

        assertTrue(LiveCallScamAnalyzer.isVoipCallPackage("com.zing.zalo"))
        assertTrue(LiveCallScamAnalyzer.isVoipCallPackage("com.whatsapp"))
        assertFalse(LiveCallScamAnalyzer.isVoipCallPackage("com.VCB"))
    }

    @Test
    fun stickyTacticsPersistBeyondSixteenChunksUntilReset() {
        val analyzer = LiveCallScamAnalyzer()
        analyzer.setCallerContext("0912345678", isSavedContact = false)

        val first = analyzer.onTranscriptChunk("Alo tôi ở cơ quan điều tra có lệnh truy nã")
        assertEquals(CallRiskLevel.CAUTION, first.level)
        assertTrue(first.tactics.contains(CallScamTactic.AUTHORITY_IMPERSONATION))

        repeat(18) { idx ->
            val ongoing = analyzer.onTranscriptChunk("Anh cứ giữ máy nghe tôi giải thích bước $idx")
            assertTrue(ongoing.tactics.contains(CallScamTactic.AUTHORITY_IMPERSONATION))
            assertEquals(58, ongoing.score)
        }

        analyzer.reset()
        assertTrue(analyzer.currentAssessment().tactics.isEmpty())
        assertEquals(0, analyzer.currentAssessment().score)
    }

    @Test
    fun congAnWorkPhraseStaysSafeAndEverydayFamilyPhrasesDoNotFalsePositive() {
        val analyzer = LiveCallScamAnalyzer()
        analyzer.setCallerContext("0901234567", isSavedContact = true)

        val workPhrase = analyzer.onTranscriptChunk("Tôi đi làm công ăn lương, công ăn việc làm bình thường thôi")
        assertEquals(CallRiskLevel.SAFE, workPhrase.level)
        assertEquals(0, workPhrase.score)
        assertTrue(workPhrase.tactics.isEmpty())

        val familyChat = analyzer.onTranscriptChunk(
            "Con đóng cửa phòng làm việc riêng một chút, bật màn hình xem giúp mẹ cài đặt ứng dụng thời tiết, ngoài đường có tai nạn giao thông nhẹ",
        )
        assertEquals(CallRiskLevel.SAFE, familyChat.level)
        assertEquals(0, familyChat.score)
        assertTrue(familyChat.tactics.isEmpty())
    }

    @Test
    fun voipStrangerCallsAndInternationalPrefixesFlagSuspiciousNumber() {
        val analyzer = LiveCallScamAnalyzer()

        val voipStranger = analyzer.setCallerContext("0912345678", isSavedContact = false, isVoipAppCall = true)
        assertEquals(28, voipStranger.score)
        assertTrue(voipStranger.tactics.contains(CallScamTactic.SUSPICIOUS_NUMBER))

        val prefixes = listOf("+95 9 123 456", "0095123456", "+639171234567", "00639171234567", "0085620123456", "+66812345678", "+60123456789", "+14155551234")
        for (prefixNumber in prefixes) {
            analyzer.reset()
            val result = analyzer.setCallerContext(prefixNumber, isSavedContact = false)
            assertEquals(28, result.score)
            assertTrue(result.tactics.contains(CallScamTactic.SUSPICIOUS_NUMBER))
        }

        analyzer.reset()
        val domesticPlus84 = analyzer.setCallerContext("+84 912 345 678", isSavedContact = false)
        assertEquals(10, domesticPlus84.score)
        assertFalse(domesticPlus84.tactics.contains(CallScamTactic.SUSPICIOUS_NUMBER))
    }

    @Test
    fun detects2026VietnamScamVariantsAndSettingsCoachingLockout() {
        val analyzer = LiveCallScamAnalyzer()
        analyzer.setCallerContext("0988112233", isSavedContact = false)

        val bhxh = analyzer.onTranscriptChunk("Cần đồng bộ căn cước công dân và bảo hiểm xã hội trên ứng dụng dịch vụ công")
        assertEquals(CallRiskLevel.DANGER, bhxh.level)
        assertEquals(76, bhxh.score)
        assertTrue(bhxh.tactics.contains(CallScamTactic.SCREEN_SHARE_APK))
        assertTrue(bhxh.shouldVibrateSos)
        assertTrue(bhxh.shouldSuggestHangup)

        // Switching to Android Settings while a scam tactic is active triggers immediate lockout
        val settingsLockout = analyzer.onForegroundAppDuringCall("com.android.settings")
        assertEquals(CallRiskLevel.DANGER, settingsLockout.level)
        assertTrue(settingsLockout.score >= 92)
        assertTrue(settingsLockout.tactics.contains(CallScamTactic.BANKING_DURING_CALL))

        analyzer.reset()
        analyzer.setCallerContext("0988112233", isSavedContact = false)
        val hospitalFee = analyzer.onTranscriptChunk("Con đang cấp cứu, chuyển khoản viện phí gấp cho bác sĩ")
        assertEquals(CallRiskLevel.CAUTION, hospitalFee.level)
        assertEquals(56, hospitalFee.score)
        assertTrue(hospitalFee.tactics.contains(CallScamTactic.DEEPFAKE_EMERGENCY))

        analyzer.reset()
        analyzer.setCallerContext("0988112233", isSavedContact = false)
        val frozenAccount = analyzer.onTranscriptChunk("Tài khoản ngân hàng bị phong tỏa nếu không xác minh ngay")
        assertEquals(CallRiskLevel.DANGER, frozenAccount.level)
        assertEquals(75, frozenAccount.score)
        assertTrue(frozenAccount.tactics.contains(CallScamTactic.OTP_SAFE_ACCOUNT))
        assertTrue(frozenAccount.shouldVibrateSos)
        assertTrue(frozenAccount.shouldSuggestHangup)
    }
}
