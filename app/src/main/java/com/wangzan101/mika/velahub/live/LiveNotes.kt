package com.wangzan101.mika.velahub.live

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import com.wangzan101.mika.MikaApp
import com.wangzan101.mika.core.learn.memory.MemoryKind
import com.wangzan101.mika.core.learn.memory.MemoryRejected
import com.wangzan101.mika.core.learn.memory.MemorySource
import com.wangzan101.mika.core.learn.memory.MemoryStatus
import com.wangzan101.mika.core.reflex.live.LiveList
import com.wangzan101.mika.core.reflex.live.LiveSteps
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What somebody asked Vela to keep in mind (the app's own encrypted memory, to be seen and deleted there) and their list of things to do. */
internal class LiveNotes(private val app: MikaApp) {
    private val prefs = app.getSharedPreferences("vela_list", android.content.Context.MODE_PRIVATE)

    suspend fun remember(what: String, heard: String): Pair<String, Boolean> = withContext(Dispatchers.IO) {
        if (what.isBlank()) return@withContext "Chưa rõ cần nhớ gì, hỏi lại." to true
        app.memory.store().add(MemoryKind.fact, what, LiveSteps.fold(what).split(' ').filter { it.length > 2 }.distinct().take(8), MemorySource("user_said", quote = heard.ifBlank { what }, atMs = System.currentTimeMillis())).fold(
            { "Đã ghi nhớ: $what." to false },
            { e -> (if ((e as? MemoryRejected)?.code == "sensitive") "Đây là chuyện riêng tư như mật khẩu, số thẻ nên không ghi lại." else "Chưa ghi nhớ được.") to true },
        )
    }

    suspend fun recall(about: String): String = withContext(Dispatchers.IO) {
        val all = app.memory.store().apply { reloadIfNeeded() }.items.value.filter { it.status == MemoryStatus.active }.sortedByDescending { it.updatedAt }
        LiveList.matching(all.map { it.content }, about).let { hits ->
            if (hits.isEmpty()) (if (all.isEmpty()) "Chưa được dặn nhớ điều gì." else "Không nhớ có điều gì về chuyện này.") else "Đã được dặn: " + hits.take(6).joinToString("; ") + "."
        }
    }

    fun todo(add: String?, done: String?): Pair<String, Boolean> {
        val now = prefs.getString("items", "").orEmpty().split('\n').filter(String::isNotBlank)
        val (next, told, failed) = LiveList.change(now, add, done)
        if (next != now) prefs.edit().putString("items", next.joinToString("\n")).apply()
        return told to failed
    }
}

/** Bigger letters on the whole phone, the thing older eyes ask for most. */
internal object LiveTextSize {
    private val sizes = listOf(.85f, 1f, 1.15f, 1.3f, 1.5f, 1.8f)

    fun set(app: MikaApp, step: Int): Pair<String, Boolean> {
        if (!Settings.System.canWrite(app)) {
            val page = runCatching { app.startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:${app.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
            return (if (page) "Chưa đổi được: Vela cần được phép chỉnh cài đặt. Đã mở trang đó, nhờ người dùng bật công tắc một lần rồi nói lại." else "Chưa đổi được cỡ chữ.") to true
        }
        val now = Settings.System.getFloat(app.contentResolver, Settings.System.FONT_SCALE, 1f)
        val at = sizes.indices.minByOrNull { kotlin.math.abs(sizes[it] - now) } ?: 1
        val next = if (step == 0) 1 else (at + step).coerceIn(sizes.indices)
        if (sizes[next] == now || next == at && step != 0) return (if (step > 0) "Chữ đã to nhất rồi." else if (step < 0) "Chữ đã nhỏ nhất rồi." else "Chữ đang ở cỡ bình thường.") to false
        return if (Settings.System.putFloat(app.contentResolver, Settings.System.FONT_SCALE, sizes[next])) "Đã đổi cỡ chữ ${if (step > 0) "to hơn" else if (step < 0) "nhỏ lại" else "về bình thường"}. Hỏi người dùng thấy vừa mắt chưa." to false
        else "Chưa đổi được cỡ chữ." to true
    }
}
