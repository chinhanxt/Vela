package com.wangzan101.mika.core.safety.callscam

/**
 * What Vela does about a bad call besides warning of it: offers once to hang up and ring family, keeps an eye on the bank
 * apps after the call is over (callers of this kind say "hang up and then transfer"), and has family told.
 *
 * Bad means the caller said things a swindler says. An unknown number, or a bank app opened while talking to somebody, is
 * warned of elsewhere but is not reason enough to alarm the children. One thread.
 */
class ScamFollowUp(private val now: () -> Long) {
    data class BadCall(val number: String?, val tactics: List<CallScamTactic>, val atMs: Long)

    private var current: BadCall? = null
    private var offered = false
    private var trusted = false
    private var watchUntil = 0L
    private var toldAt = 0L
    private var stoodBefore: String? = null

    /** The call going on is judged like this. True once a call: now offer to hang up. */
    fun judged(a: CallScamAssessment, number: String?): Boolean {
        val said = a.tactics - NOT_SAID
        if (trusted || a.level != CallRiskLevel.DANGER || said.isEmpty()) return false
        current = BadCall(number ?: current?.number, said, current?.atMs ?: now())
        return !offered.also { offered = true }
    }

    /** The person knows the caller: nothing more about this call, and no watch after it. */
    fun trust() { trusted = true; current = null; watchUntil = 0L; stoodBefore = null }

    /**
     * The call is over. What family is to be told, or null: nothing was wrong, or they heard from Vela a moment ago.
     * A [pretended] call leaves nothing behind: nobody is told, no bank app is watched.
     */
    fun ended(pretended: Boolean = false): BadCall? {
        val bad = current
        current = null; offered = false; trusted = false; stoodBefore = null
        if (bad == null || pretended) return null
        val t = now()
        watchUntil = t + WATCH_MS
        if (toldAt != 0L && t - toldAt < TELL_GAP_MS) return null
        toldAt = t
        return bad
    }

    /** With no call going on, [app] is in front (null: nothing where money moves). True when Vela should step in, once each time it is opened. */
    fun stepsIn(app: String?): Boolean {
        if (app == null) { stoodBefore = null; return false }
        if (now() >= watchUntil || app == stoodBefore) return false
        stoodBefore = app
        return true
    }

    companion object {
        const val WATCH_MS = 30 * 60_000L
        const val TELL_GAP_MS = 30 * 60_000L
        private val NOT_SAID = setOf(CallScamTactic.SUSPICIOUS_NUMBER, CallScamTactic.BANKING_DURING_CALL)

        private val HANG_UP = Regex("\\bvela( oi)? (cup|tat|ngat) may\\b|\\b(cup|ngat) may (di con|giup|ho) ?(bac|me|ba|ong|toi|tui|co|chu)?\\b|\\b(cup|ngat) may cho (bac|me|ba|ong|toi|tui|co|chu)\\b")
        private val NOT = Regex("\\b(dung|khong|khong duoc|cam|chua|ma)( co)? (vela )?(cup|ngat|tat) may\\b")

        /** "Vela ơi cúp máy", "cúp máy giúp bác". The caller's own "bác đừng cúp máy" is not it. [said] as [LiveCallScamAnalyzer] folds it. */
        fun asksToHangUp(said: String): Boolean = LiveCallScamAnalyzer.fold(said).let { HANG_UP.containsMatchIn(it) && !NOT.containsMatchIn(it) }

        /** What the caller did, in the words one tells another person. */
        fun plain(t: Collection<CallScamTactic>): String = t.filter { it !in NOT_SAID }.joinToString(", ") {
            when (it) {
                CallScamTactic.AUTHORITY_IMPERSONATION -> "xưng là công an, tòa án"
                CallScamTactic.ISOLATION_COERCION -> "bắt giữ bí mật"
                CallScamTactic.SCREEN_SHARE_APK -> "đòi chia sẻ màn hình hoặc cài ứng dụng lạ"
                CallScamTactic.OTP_SAFE_ACCOUNT -> "đòi mã OTP hoặc chuyển tiền"
                CallScamTactic.DEEPFAKE_EMERGENCY -> "giả người thân gặp nạn"
                CallScamTactic.UTILITY_SIM_THREAT -> "dọa cắt điện, khóa sim"
                else -> it.titleVi
            }
        }

        /** To the children. [clock]: when the call was. */
        fun familyLine(owner: String, bad: BadCall, clock: String): String {
            val who = bad.number?.takeIf { it.isNotBlank() }?.let { "từ số $it" } ?: "từ số lạ"
            return "$owner vừa nghe một cuộc gọi giống lừa đảo $who lúc $clock (${plain(bad.tactics)}). " +
                "Con gọi lại hỏi thăm và dặn đừng chuyển tiền nhé. (Vela)"
        }
    }
}
