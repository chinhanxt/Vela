package com.wangzan101.mika.settings.ui

import android.content.Intent
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.wangzan101.mika.diag.TroubleLog
import com.wangzan101.mika.ui.components.AiryGroup
import com.wangzan101.mika.ui.components.AiryNote
import com.wangzan101.mika.ui.components.AiryPage
import com.wangzan101.mika.ui.components.AiryRow
import com.wangzan101.mika.velahub.HabitStore
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** What did not work lately, for whoever set Vela up here; and one place to make it forget. */
@Composable
internal fun TroubleContent(onBack: () -> Unit, scrollState: ScrollState = rememberScrollState()) = AiryPage("Sổ ghi lỗi", onBack, scrollState) {
    val context = LocalContext.current
    var all by remember { mutableStateOf(TroubleLog.all(context).reversed()) }
    var sure by remember { mutableStateOf(false) }
    var forgot by remember { mutableStateOf(false) }
    AiryNote("Chỉ nằm trên máy này, giữ 14 ngày. Không ghi lời nhắn, tên người hay số điện thoại.")
    if (all.isNotEmpty()) AiryGroup("Làm gì với sổ này") {
        AiryRow("Chia sẻ cho người cài đặt") {
            val text = all.joinToString("\n") { "${when_(it.at)}  ${it.what}: ${it.why}" }
            runCatching { context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null)) }
        }
        AiryRow(if (sure) "Bấm lần nữa để xóa hết" else "Xóa hết", warn = sure) {
            if (sure) { TroubleLog.clear(context); all = emptyList() }
            sure = !sure
        }
    }
    AiryGroup("Thói quen") {
        AiryRow(if (forgot) "Đã quên hết thói quen" else "Quên thói quen đã nhớ", hint = "Những câu hay nói vào cùng một giờ") { HabitStore.clear(context); forgot = true }
    }
    AiryGroup("Gần đây") {
        if (all.isEmpty()) AiryNote("Chưa có lỗi nào.") else all.take(SHOWN).forEach { AiryRow(it.what, hint = "${when_(it.at)}. ${it.why}") }
    }
}

private fun when_(at: Long) = SimpleDateFormat("HH:mm dd/MM", Locale.ROOT).format(Date(at))
private const val SHOWN = 60
