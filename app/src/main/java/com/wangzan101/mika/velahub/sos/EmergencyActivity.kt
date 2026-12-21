package com.wangzan101.mika.velahub.sos

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.ContactsContract
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wangzan101.mika.MikaApp
import kotlinx.coroutines.delay

/**
 * Khẩn cấp. Opened by voice ("cứu tôi", "tôi bị ngã") or from Settings in setup mode.
 * Alert mode: red screen, five-second countdown with a huge "Tôi không sao" button, then [EmergencyRun].
 * Setup mode: up to three people (picked from contacts), the person's own name, and the permissions it needs.
 */
class EmergencyActivity : ComponentActivity() {
    private val app get() = application as MikaApp

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        render(intent, fresh = true)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        render(intent, fresh = intent.hasExtra(EXTRA_REASON) || intent.hasExtra(EXTRA_SETUP))
    }

    private fun render(intent: Intent, fresh: Boolean) {
        val setup = intent.getBooleanExtra(EXTRA_SETUP, false)
        val drill = intent.getBooleanExtra(EXTRA_DRILL, false)
        val reason = intent.getStringExtra(EXTRA_REASON).orEmpty()
        // an alert screen brought back long after (process restart, recents) must not count down again by itself
        val at = intent.getLongExtra(EXTRA_AT, 0L)
        val live = EmergencyRun.state.value.let { it.running || it.finished }
        if (!setup && !live && (at == 0L || System.currentTimeMillis() - at > STALE_MS)) { finish(); return }
        if (fresh && !setup && EmergencyRun.state.value.finished) EmergencyRun.reset()
        val kind = intent.getStringExtra(EXTRA_KIND) ?: KIND_ALERT
        talking = kind == KIND_ASK || kind == KIND_FALL
        if (talking) app.talk.lend()
        // a new alarm on a screen still open from the last one starts from nothing: kept state would skip the question
        if (fresh) turn++
        val mine = turn
        setContent {
            androidx.compose.runtime.key(mine) {
                var now by remember { mutableStateOf(kind) }
                when {
                    setup -> Setup()
                    now == KIND_ASK || now == KIND_FALL -> Check(reason, fall = now == KIND_FALL, drill = drill) { now = KIND_ALERT }
                    else -> Alert(reason, drill, family = now == KIND_FAMILY)
                }
            }
        }
    }

    /** This screen talks with the person (asking whether to call); Vela's own conversation waits meanwhile. */
    private var talking = false
    private var turn = 0

    override fun onStop() {
        super.onStop()
        if (isFinishing) {
            if (talking) app.talk.giveBack()
        }
    }

    private fun buzz() {
        val v = getSystemService(android.os.Vibrator::class.java) ?: return
        runCatching { v.vibrate(android.os.VibrationEffect.createWaveform(longArrayOf(0, 600, 300, 600, 300, 600), -1)) }
    }

    // ------------------------------------------------------------------------------------------------ ask first
    /**
     * "Mệt quá", "đau ngực", or a fall the phone felt: Vela asks first. "Không sao" ends it; a yes, or no answer at all
     * (someone who fell may not be able to speak), calls family. The two big buttons do the same by touch.
     */
    @Composable
    private fun Check(reason: String, fall: Boolean, drill: Boolean, onCall: () -> Unit) {
        var done by remember { mutableStateOf(false) }
        var listening by remember { mutableStateOf(false) }
        var fine by remember { mutableStateOf(false) }
        val why = if (fall) "có thể vừa bị ngã (điện thoại cảm nhận được cú ngã)" else reason
        fun read(said: String) = if (fall) EmergencyPlan.replyAfterFall(said) else EmergencyPlan.reply(said)
        fun call() {
            if (done) return
            done = true
            app.talk.hush()
            if (!drill) { EmergencyRun.reset(); EmergencyRun.start(app, why) }
            onCall()
        }
        fun ok() {
            if (done) return
            done = true
            fine = true
            app.talk.hush()
            app.reflex.say("Vâng, may quá. Bác cẩn thận nhé.")
        }
        LaunchedEffect(Unit) {
            if (!drill) EmergencyRun.prepare(app)
            if (fall && !drill) com.wangzan101.mika.velahub.family.FamilyLog.add(app, "fall", "điện thoại cảm nhận cú ngã")
            if (fall) buzz()
            val lines = if (fall) listOf(EmergencyPlan.FALL_LINE, EmergencyPlan.FALL_AGAIN, EmergencyPlan.FALL_AGAIN)
                else listOf(EmergencyPlan.askLine(reason), EmergencyPlan.ASK_AGAIN)
            for (line in lines) {
                if (done) return@LaunchedEffect
                if (fall) buzz()
                listening = true
                val said = try { app.talk.exchange(line, if (fall) FALL_ANSWER_MS else ANSWER_MS, cutIn = false) { read(it) != EmergencyPlan.Reply.Unclear } } finally { listening = false }
                android.util.Log.i("VelaSos", "asked (fall=$fall): ${said?.let { "answer by «${EmergencyPlan.decidedBy(it)}»" } ?: "no answer"}")
                if (done) return@LaunchedEffect
                when (said?.let(::read)) {
                    EmergencyPlan.Reply.Fine -> { ok(); return@LaunchedEffect }
                    EmergencyPlan.Reply.Call -> { call(); return@LaunchedEffect }
                    else -> Unit
                }
            }
            // nobody answered
            call()
        }
        if (fine) LaunchedEffect(Unit) { delay(4_000); finish() }
        Column(
            Modifier.fillMaxSize().background(if (fine) Color(0xFF1B5E20) else if (fall) Red else Color(0xFFB45309)).systemBarsPadding().padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(if (fall) "BÁC CÓ SAO KHÔNG?" else "GỌI CON NHÉ?", color = Color.White, fontSize = 38.sp, fontWeight = FontWeight.Black, lineHeight = 44.sp)
            Text(
                when {
                    fine -> "Vâng. Vela không gọi ai."
                    fall -> "Vela thấy điện thoại vừa rơi mạnh. Nói «không sao» nếu bác ổn. Không trả lời, Vela sẽ gọi con."
                    else -> "Nói «có» để Vela gọi con. Nói «không sao» nếu bác ổn. Không trả lời, Vela sẽ gọi con."
                },
                color = Color.White, fontSize = 25.sp, lineHeight = 34.sp, modifier = Modifier.weight(1f),
            )
            if (listening) Text("Vela đang nghe…", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            if (!fine) {
                Big("GỌI CON NGAY", Ink, tall = true) { call() }
                Big("TÔI KHÔNG SAO", Color(0xFF2E7D32), tall = true) { ok() }
            }
        }
    }

    // ------------------------------------------------------------------------------------------------ alert
    @Composable
    private fun Alert(reason: String, drill: Boolean, family: Boolean = false) {
        val run by EmergencyRun.state.collectAsState()
        val contacts = remember { EmergencyContacts.effective(this) }
        var left by remember { mutableIntStateOf(if (family || run.running || run.finished || drill && talking) 0 else EmergencyPlan.COUNTDOWN_S) }
        var cancelled by remember { mutableStateOf(false) }

        LaunchedEffect(Unit) {
            if (left == 0) return@LaunchedEffect
            if (!drill) EmergencyRun.prepare(app)
            app.reflex.say(EmergencyPlan.countdownLine(contacts.firstOrNull()))
            while (left > 0 && !cancelled) { delay(1_000); left-- }
            if (cancelled) return@LaunchedEffect
            if (drill) {
                app.reflex.say("Đây chỉ là bài thử. Nếu thật, Vela đã nhắn tin và gọi cho người nhà.")
                delay(20_000); finish()
            }
            else EmergencyRun.start(app, reason)
        }

        Column(
            Modifier.fillMaxSize().background(if (cancelled) Color(0xFF1B5E20) else if (family) Color(0xFF1E4FA8) else Red).systemBarsPadding().padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(if (family) "GỌI NGƯỜI NHÀ" else "KHẨN CẤP", color = Color.White, fontSize = 40.sp, fontWeight = FontWeight.Black)
            when {
                drill && !cancelled && left == 0 -> {
                    Text("Bài thử xong. Nếu thật, Vela sẽ:", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (family) listOf(
                            "Gọi lần lượt: ${contacts.joinToString(", ") { it.name }.ifEmpty { "(chưa có ai)" }}",
                            "Không ai nghe: nhắn Zalo nhờ gọi lại (nói «gấp» thì nhắn kèm vị trí và gọi Zalo)",
                        ).forEach { Text("•  $it", color = Color.White, fontSize = 22.sp, lineHeight = 30.sp) }
                        else listOf(
                            "Nhắn tin kèm vị trí cho ${contacts.joinToString(", ") { it.name }.ifEmpty { "(chưa có ai)" }}",
                            "Gọi lần lượt từng người cho tới khi có người nghe",
                            "Nhắn Zalo vị trí, và gọi Zalo nếu chưa ai nghe máy",
                        ).forEach { Text("•  $it", color = Color.White, fontSize = 22.sp, lineHeight = 30.sp) }
                    }
                    Big("Đóng", Ink) { finish() }
                }
                cancelled -> {
                    Text("Đã huỷ. Vela không gọi ai cả.", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    LaunchedEffect(Unit) { delay(6_000); finish() }
                    Big("Đóng", Ink) { finish() }
                }
                left > 0 -> {
                    Text(
                        if (contacts.isEmpty()) "Chưa có người liên hệ. Sẽ mở sẵn số cấp cứu 115 sau" else "Sẽ nhắn tin và gọi cho ${contacts.joinToString(", ") { it.name }} sau",
                        color = Color.White, fontSize = 24.sp, lineHeight = 32.sp,
                    )
                    Text("$left", color = Color.White, fontSize = 140.sp, fontWeight = FontWeight.Black,
                        modifier = Modifier.fillMaxWidth().weight(1f), textAlign = TextAlign.Center)
                    Big("TÔI KHÔNG SAO — HUỶ", Color(0xFF2E7D32), tall = true) {
                        cancelled = true
                        app.reflex.say("Đã huỷ. Bác giữ gìn sức khoẻ nhé.")
                    }
                    Big("GỌI NGAY", Ink) { left = 0; if (!drill) EmergencyRun.start(app, reason) }
                }
                else -> {
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        run.answeredBy?.let {
                            Text("$it đã nghe máy", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Black)
                        }
                        run.lines.forEach { l ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(when (l.ok) { true -> "✓  "; false -> "✗  "; null -> "•  " }, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Black)
                                Text(l.text, color = Color.White, fontSize = 23.sp, lineHeight = 30.sp)
                            }
                        }
                        if (run.running) Text(if (family) "Vela đang gọi người nhà…" else "Vela đang báo cho người nhà…", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    }
                    if (run.running) Big("DỪNG", Ink) { EmergencyRun.stop() }
                    else if (family) {
                        Big("Xong", Ink) { EmergencyRun.reset(); finish() }
                    } else {
                        Big("Gọi cấp cứu 115", Ink) { startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:115")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Big("Báo lại lần nữa", Color(0xFF8E1B1B), Modifier.weight(1f)) { EmergencyRun.reset(); EmergencyRun.start(app, reason) }
                            Big("Tôi ổn rồi", Color(0xFF2E7D32), Modifier.weight(1f)) {
                                EmergencyRun.allClear(app)
                                app.reflex.say("Vela đã nhắn cho người nhà là bác ổn rồi.")
                                EmergencyRun.reset(); finish()
                            }
                        }
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------------------------------------------ setup
    @Composable
    private fun Setup() {
        var list by remember { mutableStateOf(EmergencyContacts.saved(this).ifEmpty { EmergencyContacts.effective(this) }) }
        var owner by remember { mutableStateOf(EmergencyContacts.owner(this)) }
        var missing by remember { mutableStateOf(missingPermissions()) }
        val perms = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { missing = missingPermissions() }
        val pick = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
            val uri = r.data?.data ?: return@rememberLauncherForActivityResult
            contentResolver.query(uri, arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    list = EmergencyPlan.callOrder(list + SosContact(c.getString(0).orEmpty(), c.getString(1).orEmpty()))
                    EmergencyContacts.save(this, list)
                }
            }
        }

        Column(
            Modifier.fillMaxSize().background(Ink).systemBarsPadding().padding(18.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text("Người liên hệ khẩn cấp", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.ExtraBold)
            Text("Khi bác nói \"gọi con\", \"cứu tôi\", hoặc điện thoại cảm nhận cú ngã, Vela gọi lần lượt những người dưới đây, nhắn tin kèm vị trí và gọi Zalo. " +
                "Những người này cũng nhờ được Vela từ xa: nhắn Zalo cho bác bắt đầu bằng \"Vela ơi\", ví dụ \"Vela ơi mẹ hôm nay thế nào\", \"Vela ơi nhắc mẹ uống thuốc lúc 8 giờ tối\".",
                color = Color(0xFFCFD3DC), fontSize = 18.sp, lineHeight = 25.sp)
            OutlinedTextField(
                owner, { owner = it; EmergencyContacts.setOwner(this@EmergencyActivity, it) }, Modifier.fillMaxWidth(),
                label = { Text("Tên của bác (ví dụ: Bà Lan, Ông Tư)") }, singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Color.White, unfocusedTextColor = Color.White,
                    focusedLabelColor = Orange, unfocusedLabelColor = Color(0xFFB0B5C0), focusedBorderColor = Orange),
            )
            list.forEachIndexed { i, c ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color(0xFF1C212B)).padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("${i + 1}. ${c.name}", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                        Text(c.phone.ifBlank { "Chỉ liên lạc qua Zalo" }, color = Color(0xFFB0B5C0), fontSize = 18.sp)
                        OutlinedTextField(
                            c.zaloName, { z -> list = list.mapIndexed { j, x -> if (j == i) x.copy(zaloName = z) else x }; EmergencyContacts.save(this@EmergencyActivity, list) },
                            Modifier.fillMaxWidth().padding(top = 6.dp), singleLine = true,
                            label = { Text("Tên trên Zalo (nếu khác tên danh bạ)") },
                            colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Color.White, unfocusedTextColor = Color.White,
                                focusedLabelColor = Orange, unfocusedLabelColor = Color(0xFFB0B5C0), focusedBorderColor = Orange),
                        )
                    }
                    Button({ list = list - c; EmergencyContacts.save(this@EmergencyActivity, list) },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF3B4252))) { Text("Xoá", fontSize = 18.sp) }
                }
            }
            if (list.size < EmergencyPlan.MAX_CONTACTS) {
                var zaloOnly by remember { mutableStateOf("") }
                OutlinedTextField(
                    zaloOnly, { zaloOnly = it }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text("Hoặc thêm bằng tên Zalo (gõ đủ họ tên)") },
                    colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Color.White, unfocusedTextColor = Color.White,
                        focusedLabelColor = Orange, unfocusedLabelColor = Color(0xFFB0B5C0), focusedBorderColor = Orange),
                )
                if (zaloOnly.isNotBlank()) Big("Thêm ${zaloOnly.trim()}", Orange) {
                    list = EmergencyPlan.callOrder(list + SosContact(zaloOnly.trim(), "", zaloOnly.trim()))
                    EmergencyContacts.save(this@EmergencyActivity, list)
                    zaloOnly = ""
                }
            }
            if (list.size < EmergencyPlan.MAX_CONTACTS) Big("Thêm người từ danh bạ", Orange) {
                pick.launch(Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI))
            }
            if (!com.wangzan101.mika.velahub.family.FamilyNoticeListener.allowed(this@EmergencyActivity)) {
                Big("Cho Vela đọc thông báo tin nhắn", Color(0xFF1E6FD9)) { com.wangzan101.mika.velahub.family.FamilyNoticeListener.askFor(this@EmergencyActivity) }
            }
            if (missing.isNotEmpty()) Big("Cấp quyền gọi, nhắn tin, vị trí", Color(0xFF1E6FD9)) { perms.launch(missing.toTypedArray()) }
            else Text("✓ Đã đủ quyền gọi điện, nhắn tin, vị trí", color = Color(0xFF7CD992), fontSize = 18.sp)
            Big("Thử (không gọi ai)", Red) { drill(this@EmergencyActivity) }
            Big("Xong", Color(0xFF2A2F3A)) { finish() }
        }
    }

    private fun missingPermissions(): List<String> = listOf(
        Manifest.permission.CALL_PHONE, Manifest.permission.SEND_SMS, Manifest.permission.ACCESS_FINE_LOCATION,
        Manifest.permission.READ_CALL_LOG, Manifest.permission.READ_PHONE_STATE, Manifest.permission.READ_CONTACTS,
    ).filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }

    @Composable
    private fun Big(label: String, color: Color, modifier: Modifier = Modifier.fillMaxWidth(), tall: Boolean = false, onClick: () -> Unit) {
        Button(onClick, modifier.heightIn(min = if (tall) 110.dp else 68.dp), shape = RoundedCornerShape(22.dp),
            colors = ButtonDefaults.buttonColors(containerColor = color, contentColor = Color.White)) {
            Text(label, fontSize = if (tall) 28.sp else 22.sp, fontWeight = FontWeight.Black, textAlign = TextAlign.Center,
                lineHeight = if (tall) 34.sp else 27.sp)
        }
    }

    companion object {
        private const val EXTRA_SETUP = "setup"
        private const val EXTRA_REASON = "reason"
        private const val EXTRA_DRILL = "drill"
        private const val EXTRA_AT = "at"
        private const val EXTRA_KIND = "kind"
        private const val KIND_ALERT = "alert"
        private const val KIND_ASK = "ask"
        private const val KIND_FALL = "fall"
        private const val KIND_FAMILY = "family"
        private const val ANSWER_MS = 10_000L
        private const val FALL_ANSWER_MS = 6_500L
        private const val STALE_MS = 2 * 60_000L
        private val Red = Color(0xFFC62828)
        private val Ink = Color(0xFF0B0D12)
        private val Orange = Color(0xFFF26A21)

        private fun start(context: Context, kind: String, reason: String, drill: Boolean) = context.startActivity(
            Intent(context, EmergencyActivity::class.java).putExtra(EXTRA_KIND, kind).putExtra(EXTRA_REASON, reason)
                .putExtra(EXTRA_DRILL, drill).putExtra(EXTRA_AT, System.currentTimeMillis())
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        )

        /** A call for help ([explicit]: countdown, then alert) or a word of being unwell (ask first). */
        fun open(context: Context, reason: String, explicit: Boolean = true, drill: Boolean = false) =
            start(context, if (explicit) KIND_ALERT else KIND_ASK, reason, drill)

        /** The phone felt a fall ([FallWatch]). */
        fun fall(context: Context, drill: Boolean = false) = start(context, KIND_FALL, "", drill)

        /** "Gọi con": shows the calls [EmergencyRun.startFamily] makes (with [drill], only who would be called). */
        fun family(context: Context, drill: Boolean = false) = start(context, KIND_FAMILY, "", drill)

        fun drill(context: Context) = open(context, "", explicit = true, drill = true)

        fun setup(context: Context) = context.startActivity(
            Intent(context, EmergencyActivity::class.java).putExtra(EXTRA_SETUP, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )

        /** Back on top after the dialer or Zalo, showing what was done. */
        fun bringBack(context: Context) = runCatching {
            context.startActivity(Intent(context, EmergencyActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        }
    }
}
