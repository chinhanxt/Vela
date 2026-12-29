package com.wangzan101.mika.core.reflex.live

/** Where the voice server looks at pictures, and the key it gave for that. */
data class LiveVision(val url: String, val token: String)

/** A photo in words, for the server's voice to explain. */
object LiveSight {
    /** What the server's eye is asked: writing word for word first, since a number told wrongly is worse than none. */
    fun question(asked: String): String =
        "Chép lại NGUYÊN VĂN mọi chữ và số trong ảnh, giữ tiếng Việt. Rồi nói đây là vật gì." + asked.trim().take(160).let { if (it.isEmpty()) "" else " Người xem hỏi: $it" }

    /** [seen] by the server, [read] by this phone itself: two readings, so that what only one of them has can be doubted. */
    fun told(seen: String?, read: List<String>, warning: String?): String? {
        val lines = read.map { it.trim() }.filter { it.length > 1 }.distinct()
        if (seen.isNullOrBlank() && lines.isEmpty()) return null
        return buildString {
            warning?.let { append("CẢNH BÁO, nói điều này trước: ").append(it.trim()).append('\n') }
            seen?.trim()?.takeIf { it.isNotEmpty() }?.let { append("Ảnh có (có thể viết bằng tiếng Trung, hãy nói lại bằng tiếng Việt): ").append(it.take(900)).append('\n') }
            if (lines.isNotEmpty()) append("Chữ điện thoại tự đọc, dấu có thể sai: ").append(lines.joinToString(" | ").take(500)).append('\n')
            append("Trả lời đúng điều người dùng hỏi, 1 đến 2 câu ngắn. Số, ngày, giờ, liều dùng chỉ nói khi có ở trên, đọc đúng như ghi. ")
            append("Thuốc: nói tên, dùng làm gì, cách dùng ghi trên hộp; không khuyên thêm bớt liều. Hai bản đọc khác nhau hoặc thiếu chữ thì nói chưa rõ, bảo đưa gần lại rồi nói chụp lại.")
        }
    }
}
