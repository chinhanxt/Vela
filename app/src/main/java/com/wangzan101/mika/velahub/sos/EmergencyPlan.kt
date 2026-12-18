package com.wangzan101.mika.velahub.sos

import java.util.Locale

/** One person to alert. [zaloName] is how they appear in Zalo when it differs from [name] (blank = same). */
data class SosContact(val name: String, val phone: String, val zaloName: String = "")

/** Where the phone is, as far as it knows. */
data class SosPlace(val lat: Double, val lng: Double, val accuracyM: Float?)

/** The pure parts of an emergency alert: what the message says, who is called, what counts as answered. */
object EmergencyPlan {
    const val MAX_CONTACTS = 3
    const val COUNTDOWN_S = 5

    fun message(owner: String, reason: String, place: SosPlace?, batteryPct: Int?, clock: String): String = buildString {
        val who = owner.trim().ifEmpty { "Người nhà của bạn" }
        append("KHẨN CẤP từ Vela: ").append(who).append(" ").append(reason.trim().ifEmpty { "cần giúp đỡ gấp" }).append(", cần giúp ngay!")
        if (place != null) {
            append("\nVị trí: ").append(mapLink(place))
            place.accuracyM?.let { append(" (sai số khoảng ").append(it.toInt().coerceAtLeast(1)).append(" m)") }
        } else {
            append("\nChưa lấy được vị trí.")
        }
        batteryPct?.let { append("\nPin điện thoại: ").append(it).append("%.") }
        append("\nLúc ").append(clock).append(". Hãy gọi lại ngay.")
    }

    fun allClear(owner: String, clock: String): String =
        "Vela: ${owner.trim().ifEmpty { "Người nhà của bạn" }} báo đã ổn lúc $clock, không cần lo nữa."

    fun mapLink(p: SosPlace): String = String.format(Locale.ROOT, "https://maps.google.com/?q=%.6f,%.6f", p.lat, p.lng)

    /** Contacts in the order they are called, without duplicates and without numbers that cannot be dialled. */
    fun callOrder(contacts: List<SosContact>): List<SosContact> =
        contacts.map { it.copy(name = it.name.trim(), phone = dialable(it.phone)) }
            .filter { it.phone.length >= 3 }
            .distinctBy { digits(it.phone) }
            .take(MAX_CONTACTS)

    fun dialable(phone: String): String = phone.filter { it.isDigit() || it == '+' }

    /** Last 9 digits: "+84 912…" and "0912…" are the same number. */
    fun digits(phone: String): String = phone.filter(Char::isDigit).takeLast(9)

    /** An outgoing call that was picked up has a talk time; an unanswered or declined one has none. */
    fun answered(durationS: Long?): Boolean = (durationS ?: 0L) > 0L

    /** What Vela says before calling, while the person can still cancel. */
    fun countdownLine(first: SosContact?): String =
        if (first == null) "Bác chưa có người liên hệ khẩn cấp. Sau năm giây Vela sẽ mở sẵn số cấp cứu một trăm mười lăm. Nếu bác không sao, bấm nút xanh to."
        else "Bác có sao không? Vela sẽ nhắn tin và gọi cho ${first.name} sau năm giây. Nếu bác không sao, bấm nút xanh to."
}
