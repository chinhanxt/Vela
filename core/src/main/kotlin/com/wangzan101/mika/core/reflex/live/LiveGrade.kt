package com.wangzan101.mika.core.reflex.live

/** One command that ran. */
data class Ran(val name: String, val failed: Boolean)

/** One turn of a talk as it went; [next] is what the person said after it, when that is known. */
data class LiveTurnRecord(val heard: String, val reply: String, val ran: List<Ran>, val next: String?, val firstSoundMs: Long)

enum class Mark { Good, Doubt, Bad }
data class Grade(val mark: Mark, val why: String)

/** Marks a turn after it is over, by plain rules on this phone: nobody waits for it and nothing is sent anywhere. */
object LiveGrade {
    fun of(r: LiveTurnRecord): Grade = when {
        r.next != null && TAKEN_BACK.containsMatchIn(LiveSteps.fold(r.next)) -> Grade(Mark.Bad, "người dùng sửa lại")
        r.ran.lastOrNull()?.failed == true && CLAIM.containsMatchIn(r.reply.lowercase()) && !HONEST.containsMatchIn(r.reply.lowercase()) ->
            Grade(Mark.Bad, "nói đã làm mà ${r.ran.last().name} chưa xong")
        r.firstSoundMs > SLOW_MS -> Grade(Mark.Doubt, "chậm ${r.firstSoundMs / 100 / 10.0} giây")
        else -> Grade(Mark.Good, "")
    }

    private const val SLOW_MS = 4_000L
    private val TAKEN_BACK = Regex("^((a|o|u|vela|oi) )*(khong phai|sai roi|sai|nham|lon roi|a khong|khong cai|dau phai)\\b")
    private val CLAIM = Regex("(?<!\\p{L})(đã|rồi|xong)(?!\\p{L})")
    private val HONEST = Regex("(?<!\\p{L})(chưa|không|lỗi|tiếc)(?!\\p{L})")
}
