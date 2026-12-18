package com.wangzan101.mika.velahub.orb

import android.media.AudioManager
import android.telephony.TelephonyManager
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CallQuietTest {
    private val idle = TelephonyManager.CALL_STATE_IDLE
    private val normal = AudioManager.MODE_NORMAL

    @Test fun nothingGoingOnIsNoCall() = assertFalse(CallQuiet.onCall(idle, normal, guardSeesCall = false))

    @Test fun aRingingOrAnsweredPhoneCallCounts() {
        assertTrue(CallQuiet.onCall(TelephonyManager.CALL_STATE_RINGING, normal, false))
        assertTrue(CallQuiet.onCall(TelephonyManager.CALL_STATE_OFFHOOK, normal, false))
        assertTrue(CallQuiet.onCall(idle, AudioManager.MODE_IN_CALL, false))
    }

    @Test fun aZaloStyleAppCallCounts() = assertTrue(CallQuiet.onCall(idle, AudioManager.MODE_IN_COMMUNICATION, false))

    @Test fun whatTheScamGuardSawCountsEvenWhenThePhoneSaysIdle() = assertTrue(CallQuiet.onCall(idle, normal, guardSeesCall = true))
}
