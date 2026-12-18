package com.wangzan101.mika.core.agent

import java.text.Normalizer

/**
 * Catches a plain-text final answer that should not count as "done":
 * - the answer itself says the task could not be done ("không tìm thấy", "không thể", "bạn có muốn…");
 * - the answer claims an action ("đã gọi", "đang phát", "đã đặt") although no tool ran in this task.
 * Used on the product path, where final answers are not reviewed by a second model.
 */
internal object AnswerHonesty {
    const val NOT_ACTED_REASON = "Vela chưa thực hiện thao tác nào trên điện thoại, nên chưa thể coi là đã làm xong."

    private val FAILURE = Regex(
        """\b(?:khong tim thay|khong the|chua the|khong lam duoc|chua lam duoc|khong thanh cong|that bai|""" +
            """khong co quyen|khong mo duoc|khong goi duoc|khong gui duoc|khong co lien he|""" +
            """i (?:could not|couldn't|can't|cannot)|unable to|not found|failed to)\b"""
    )
    private val CLAIM = Regex(
        """\b(?:da|dang|vua)\s+(?:goi|mo|bat|tat|dat|gui|nhan|phat|chuyen|tao|luu|xoa|chup|ghi|hen|cai|thuc hien|tim kiem|ket noi)\b"""
    )

    fun admitsFailure(answer: String): Boolean = FAILURE.containsMatchIn(fold(firstSentences(answer)))

    fun claimsActionWithoutActing(answer: String, acted: Boolean): Boolean =
        !acted && CLAIM.containsMatchIn(fold(firstSentences(answer)))

    /** The verdict lives in the opening; later text is often a hedge ("nếu không tìm thấy…"). */
    private fun firstSentences(s: String): String =
        s.trim().split(Regex("""(?<=[.!?\n])\s+""")).take(2).joinToString(" ")

    internal fun fold(s: String): String =
        Normalizer.normalize(s.lowercase().replace('đ', 'd'), Normalizer.Form.NFD)
            .replace(Regex("""\p{Mn}+"""), "")
            .replace(Regex("""[*_`"“”«»]"""), "")
}
