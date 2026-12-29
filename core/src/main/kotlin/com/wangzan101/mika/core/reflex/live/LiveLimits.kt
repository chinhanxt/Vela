package com.wangzan101.mika.core.reflex.live

/** Said back to the server together with, or ([refuse]) instead of, a result. */
data class Nudge(val text: String, val refuse: Boolean)

/** Keeps the server from asking the phone for the very same thing over and over, and every command from running for ever. */
class LiveLimits {
    private val calls = HashMap<String, Int>()

    /** The person has said something new: what was asked for before that does not count. */
    fun begin() = calls.clear()

    /** Null as long as the call is worth making. */
    fun note(name: String, args: String): Nudge? {
        val n = (calls["$name $args"] ?: 0) + 1
        calls["$name $args"] = n
        return when {
            n < REMIND -> null
            n < REFUSE -> Nudge("Đã gọi y hệt $n lần, kết quả không đổi. Đổi cách khác hoặc hỏi người dùng.", false)
            else -> Nudge("Dừng gọi lệnh này. Nói thật với người dùng là chưa làm được và hỏi cách khác.", true)
        }
    }

    companion object {
        private const val REMIND = 3
        private const val REFUSE = 5
        private val LONG = mapOf(
            // the row of steps has 14 s of its own and says what is missing; then it still looks at what came of it
            "thao_tac" to 20_000L, "gui_tin" to 18_000L, "chup_anh" to 20_000L, "nhin_giup" to 20_000L,
            "goi_nguoi_than" to 18_000L, "nhan_tin" to 18_000L, "tra_loi_tin" to 18_000L, "doc_tin_nhan" to 15_000L,
            "mo_ung_dung" to 12_000L, "mo_video" to 12_000L, "tim_trong_app" to 12_000L, "tim_web" to 12_000L, "chi_duong" to 12_000L,
        )

        /** The longest this command may take, in milliseconds. */
        fun ms(name: String): Long = LONG[name] ?: 8_000L
    }
}
