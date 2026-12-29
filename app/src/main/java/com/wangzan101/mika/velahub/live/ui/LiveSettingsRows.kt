package com.wangzan101.mika.velahub.live.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.wangzan101.mika.MikaApp
import com.wangzan101.mika.core.reflex.live.LiveAccess
import com.wangzan101.mika.ui.components.AiryNote
import com.wangzan101.mika.ui.components.AiryRow
import com.wangzan101.mika.ui.components.AirySwitch
import com.wangzan101.mika.ui.components.MikaTextField
import com.wangzan101.mika.ui.theme.MikaTheme
import com.wangzan101.mika.velahub.live.LiveSettings
import kotlinx.coroutines.delay

/** The live voice in the settings: on or off, which server, and the code that server wants to be told once. */
internal object LiveBrain {
    fun name(s: LiveSettings): String = if (s.server == LiveAccess.PUBLIC_SERVER) "xiaozhi" else "Máy chủ riêng"

    @Composable
    fun Rows() {
        val live = (LocalContext.current.applicationContext as MikaApp).talk.live
        var on by remember { mutableStateOf(live.settings.on) }
        var server by remember { mutableStateOf(live.settings.server) }
        var state by remember { mutableStateOf("Đang kiểm tra") }
        var code by remember { mutableStateOf<String?>(null) }
        var lost by remember { mutableStateOf(false) }
        var editing by remember { mutableStateOf(false) }
        AirySwitch("Dùng ${name(live.settings)}", on, "Nghe, nghĩ, nói và nhìn ảnh qua mạng, đáp nhanh nhất") { on = it; live.settings.on = it }
        if (!on) return
        LaunchedEffect(server) {
            state = "Đang kiểm tra"; lost = false; code = null
            delay(900)
            if (server != live.settings.server) { live.settings.server = server; server = live.settings.server; live.changed() }
            // until the code has been entered in the server's console, then no more
            while (true) {
                val known = live.check()
                code = live.code
                lost = !known && code == null
                state = if (known) "Đã kết nối" else if (code != null) "Chờ ghép" else "Chưa kết nối"
                if (known) break
                delay(10_000)
            }
        }
        AiryRow("Máy chủ", value = state, warn = lost || code != null) { editing = !editing }
        code?.let { AiryNote("Mã ghép: $it. Nhập mã này vào trang quản lý của máy chủ.", MikaTheme.colors.warn) }
        if (editing) {
            MikaTextField(server, { server = it }, Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp), label = { Text("Địa chỉ máy chủ") }, singleLine = true)
            AiryNote("Mô hình của não chính được chọn trên trang quản lý của máy chủ này.")
        }
    }
}
