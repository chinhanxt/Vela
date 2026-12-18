package com.wangzan101.mika.velahub.orb

import android.content.Context
import android.media.AudioManager
import android.telephony.TelephonyManager
import com.wangzan101.mika.velahub.callscam.VelaCallScamGuardian

/**
 * While the person is on a call (a phone call, or a Zalo/Messenger/… call), Vela's own ear and voice step aside: the
 * microphone belongs to the call and to the scam guard that listens along, and an answer read out loud would be heard by
 * the caller. Scam warnings are not Vela's normal voice: the guard speaks them itself, call or not.
 */
internal object CallQuiet {

    /** A call is ringing or under way, from the phone's call state, the audio mode, or what the scam guard has seen. */
    fun onCall(callState: Int, audioMode: Int, guardSeesCall: Boolean): Boolean =
        guardSeesCall ||
            callState == TelephonyManager.CALL_STATE_RINGING || callState == TelephonyManager.CALL_STATE_OFFHOOK ||
            audioMode == AudioManager.MODE_IN_CALL || audioMode == AudioManager.MODE_IN_COMMUNICATION ||
            audioMode == AudioManager.MODE_RINGTONE

    fun now(context: Context): Boolean {
        val audio = runCatching { context.getSystemService(AudioManager::class.java)?.mode }.getOrNull() ?: AudioManager.MODE_NORMAL
        @Suppress("DEPRECATION")
        val call = runCatching { context.getSystemService(TelephonyManager::class.java)?.callState }.getOrNull()
            ?: TelephonyManager.CALL_STATE_IDLE
        val guard = runCatching { VelaCallScamGuardian.get(context).state.value.activeCallDetected }.getOrDefault(false)
        return onCall(call, audio, guard)
    }
}
