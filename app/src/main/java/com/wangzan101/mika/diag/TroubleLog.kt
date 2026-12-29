package com.wangzan101.mika.diag

import android.content.Context
import com.wangzan101.mika.core.reflex.live.LiveStep
import com.wangzan101.mika.core.reflex.live.LiveSteps
import org.json.JSONArray
import org.json.JSONObject

/** Something that did not go well: [kind] of thing, [what] was tried, and [why] it failed. */
data class Trouble(val at: Long, val kind: String, val what: String, val why: String)

internal object TroubleRules {
    private const val MOST = 200
    private const val KEEP_MS = 14 * 86_400_000L
    private const val LONGEST = 160
    private val NUMBER = Regex("\\+?\\d(?:[\\d .\\-]{2,}\\d)")
    /** Only of these is more written down than the name: they carry no names of people and no messages. */
    private val OPEN = mapOf("thao_tac" to "buoc", "mo_ung_dung" to "ten", "dieu_khien" to "hanh_dong", "bat_tat" to "cai_gi", "xem_thong_tin" to "loai", "tim_trong_app" to "app")

    fun mask(text: String): String = text.replace(NUMBER, "•••").replace('\n', ' ').trim().take(LONGEST)

    fun what(command: String, args: Map<String, String>): String {
        val field = OPEN[command] ?: return command
        val said = args[field]?.takeIf(String::isNotBlank) ?: return command
        return mask("$command: " + if (command == "thao_tac") steps(said) else said)
    }

    /** What kind of step, and which app: what a button is called may be somebody's name. */
    private fun steps(text: String): String = text.split(';').joinToString("; ") { part ->
        when (val s = LiveSteps.parse(part)?.singleOrNull()) {
            is LiveStep.Open -> "mở ${s.app}"
            is LiveStep.Tap, is LiveStep.Beside -> "bấm"
            is LiveStep.Type -> "gõ"
            is LiveStep.Drag -> "kéo"
            is LiveStep.Point -> "chỉ"
            null -> "bước lạ"
            else -> part.trim()
        }
    }

    /** One of a few known reasons and nothing of the sentence itself: it may quote a chat, a draft or a name. */
    fun why(told: String): String = REASONS.firstOrNull { it.first.containsMatchIn(told) }?.second ?: "chưa làm được"

    private val REASONS = listOf(
        "QUÁ GIỜ|hết giờ" to "quá giờ", "Trợ năng" to "Trợ năng đang tắt", "khoá|khóa màn" to "máy đang khóa", "có sẵn chữ" to "ô đã có chữ",
        "chỗ ghi" to "nhiều nút cùng tên", "không thấy" to "không thấy nút cần bấm", "chưa được phép|chưa nói đồng ý" to "cần người dùng đồng ý",
        "trả tiền" to "trang trả tiền", "đổi ý|bảo dừng" to "người dùng đổi ý", "Có bước không hiểu" to "bước không hiểu", "đang dở|chỗ nào trước" to "không có việc dở",
        "là ai|Không có ai tên" to "không rõ người", "[Mm]ạng|kết nối" to "lỗi mạng", "không được" to "bấm không được", "không mở" to "không mở được ứng dụng",
    ).map { (r, w) -> Regex(r) to w }

    fun keep(all: List<Trouble>, now: Long): List<Trouble> = all.filter { now - it.at <= KEEP_MS }.sortedBy { it.at }.takeLast(MOST)
}

/**
 * What went wrong lately, on this phone only and to be read and deleted in the settings: for whoever looks after Vela
 * here. No messages, no names, no numbers ([TroubleRules]).
 */
object TroubleLog {
    private const val PREFS = "vela_trouble"
    private const val KEY = "all"

    @Synchronized fun add(context: Context, kind: String, what: String, why: String, now: Long = System.currentTimeMillis()) {
        val a = JSONArray()
        TroubleRules.keep(all(context) + Trouble(now, kind, TroubleRules.mask(what), TroubleRules.mask(why)), now)
            .forEach { a.put(JSONObject().put("at", it.at).put("k", it.kind).put("w", it.what).put("y", it.why)) }
        prefs(context).edit().putString(KEY, a.toString()).apply()
    }

    /** Oldest first. */
    fun all(context: Context): List<Trouble> = runCatching {
        val a = JSONArray(prefs(context).getString(KEY, "[]"))
        (0 until a.length()).map { a.getJSONObject(it) }.map { Trouble(it.getLong("at"), it.optString("k"), it.optString("w"), it.optString("y")) }
    }.getOrDefault(emptyList())

    fun clear(context: Context) = prefs(context).edit().remove(KEY).apply()

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
