package com.wangzan101.mika.core.safety.callscam

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScamFollowUpTest {
    private var t = 1_000_000L
    private val f = ScamFollowUp { t }
    private val a = LiveCallScamAnalyzer()

    private fun swindler(): CallScamAssessment {
        a.reset(); a.setCallerContext("+8820012345", isSavedContact = false)
        a.onTranscriptChunk("tôi là đại úy công an đây, bác liên quan đường dây rửa tiền")
        a.onTranscriptChunk("bác phải giữ bí mật, không được nói cho ai biết")
        return a.onTranscriptChunk("bác đọc mã otp và chuyển tiền vào tài khoản an toàn để xác minh")
    }

    @Test fun offersOnceACallAndTellsFamilyWhenItIsOver() {
        val bad = swindler()
        assertEquals(CallRiskLevel.DANGER, bad.level)
        assertTrue(f.judged(bad, "+8820012345"))
        assertFalse(f.judged(bad, "+8820012345"))
        val told = f.ended()!!
        assertEquals("+8820012345", told.number)
        assertFalse(CallScamTactic.SUSPICIOUS_NUMBER in told.tactics)
        // over is over
        assertNull(f.ended())
    }

    @Test fun anOrdinaryCallLeavesNothingBehind() {
        a.setCallerContext("0912345678", isSavedContact = false)
        assertFalse(f.judged(a.onTranscriptChunk("chiều nay con về ăn cơm nhé mẹ"), null))
        assertNull(f.ended())
        assertFalse(f.stepsIn("com.VCB"))
    }

    /** A daughter who helps with the bank app over the phone is no swindler. */
    @Test fun aBankAppDuringACallAloneDoesNotAlarmTheFamily() {
        a.setCallerContext("0912345678", isSavedContact = false)
        val bank = a.onForegroundAppDuringCall("com.VCB")
        assertFalse(f.judged(bank, "0912345678"))
        assertNull(f.ended())
    }

    @Test fun theBankIsWatchedForHalfAnHourAfter() {
        f.judged(swindler(), null); f.ended()
        assertTrue(f.stepsIn("com.VCB"))
        // not again every second it is open
        assertFalse(f.stepsIn("com.VCB"))
        f.stepsIn(null)
        assertTrue(f.stepsIn("com.VCB"))
        f.stepsIn(null); t += ScamFollowUp.WATCH_MS
        assertFalse(f.stepsIn("com.VCB"))
    }

    @Test fun someoneTheyKnowIsLeftAlone() {
        f.judged(swindler(), null); f.trust()
        assertFalse(f.judged(swindler(), null))
        assertNull(f.ended())
        assertFalse(f.stepsIn("com.VCB"))
        // the next caller is judged anew
        assertTrue(f.judged(swindler(), null))
    }

    @Test fun trustedAtTheBankStopsTheWatch() {
        f.judged(swindler(), null); f.ended(); assertTrue(f.stepsIn("com.VCB")); f.trust(); f.stepsIn(null)
        assertFalse(f.stepsIn("com.VCB"))
    }

    /** They ring again and again: one message, not ten. */
    @Test fun familyIsNotToldOfEveryRing() {
        f.judged(swindler(), null); assertNotNull(f.ended())
        t += 60_000; f.judged(swindler(), null); assertNull(f.ended())
        t += ScamFollowUp.TELL_GAP_MS; f.judged(swindler(), null); assertNotNull(f.ended())
    }

    /** Shown at a contest, tried by a curious grandfather: the children must not be frightened by it. */
    @Test fun aDrillLeavesNothingBehind() {
        assertTrue(f.judged(swindler(), null))
        assertNull(f.ended(pretended = true))
        assertFalse(f.stepsIn("com.VCB"))
        // and does not use up the message for a real one right after it
        f.judged(swindler(), null); assertNotNull(f.ended())
    }

    @Test fun hearsTheWishToHangUpAndNotTheCallersOrder() {
        for (s in listOf("Vela ơi cúp máy", "cúp máy giúp bác", "cúp máy đi con", "vela tắt máy")) assertTrue(s, ScamFollowUp.asksToHangUp(s))
        for (s in listOf("bác đừng cúp máy", "không được cúp máy giúp tôi", "cấm cúp máy đi con", "bác mà cúp máy là bị bắt", "cúp máy là tôi khóa tài khoản")) assertFalse(s, ScamFollowUp.asksToHangUp(s))
    }

    @Test fun theMessageSaysWhoWhenAndWhat() {
        val s = ScamFollowUp.familyLine("Mẹ", ScamFollowUp.BadCall("0999", listOf(CallScamTactic.OTP_SAFE_ACCOUNT), 0), "15:04")
        assertTrue(s, s.startsWith("Mẹ vừa nghe một cuộc gọi giống lừa đảo từ số 0999 lúc 15:04"))
        assertTrue(s, "đòi mã OTP hoặc chuyển tiền" in s)
    }
}
