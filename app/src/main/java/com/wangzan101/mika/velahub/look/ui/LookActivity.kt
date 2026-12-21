package com.wangzan101.mika.velahub.look.ui

import android.Manifest
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.speech.RecognizerIntent
import android.view.KeyEvent
import android.util.Base64
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.wangzan101.mika.MikaApp
import com.wangzan101.mika.chat.AttachFilesProvider
import com.wangzan101.mika.core.model.Author
import com.wangzan101.mika.core.model.Message
import com.wangzan101.mika.core.model.ModelRole
import com.wangzan101.mika.core.model.Part
import com.wangzan101.mika.core.model.Role
import com.wangzan101.mika.core.reflex.LookMode
import com.wangzan101.mika.settings.ProviderStore
import com.wangzan101.mika.settings.modelFor
import com.wangzan101.mika.velahub.LocalVnScamDetector
import com.wangzan101.mika.velahub.RiskLevel
import com.wangzan101.mika.velahub.look.LookAnswer
import com.wangzan101.mika.velahub.look.LookPrompts
import com.wangzan101.mika.velahub.look.LookRisk
import com.wangzan101.mika.velahub.orb.VelaDisplayPrefs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.launch
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import com.wangzan101.mika.velahub.look.LookCommand
import com.wangzan101.mika.velahub.look.LookVoice
import com.wangzan101.mika.velahub.sos.EmergencyContacts
import com.wangzan101.mika.velahub.zalo.ZaloDriver
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * "Nhìn giúp tôi": the camera opens at once, the photo goes to the vision model with instructions for what was asked
 * ([LookMode]), and the answer is read aloud. Big buttons only: read again, ask more by voice, take another, pick a
 * photo already on the phone (a document someone sent), send the photo to family on Zalo.
 */
class LookActivity : ComponentActivity() {

    private sealed interface Step {
        data object Camera : Step
        data class Thinking(val photo: Bitmap) : Step
        data class Answer(val photo: Bitmap, val answer: LookAnswer, val photoUri: Uri) : Step
        data class Trouble(val photo: Bitmap?, val text: String) : Step
    }

    private val app get() = application as MikaApp

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        render()
    }

    /** Asked again while this screen is still open: start over with the new question. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // brought back from Zalo ("gửi cho con"): the conversation goes on where it was
        if (!intent.hasExtra(EXTRA_MODE)) return
        setIntent(intent)
        render()
    }

    private var asked = 0

    /** Volume keys take the photo too: easier than the screen for shaky hands. */

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        val shoot = shootNow
        if (shoot != null && keyCode in SHUTTER_KEYS && step is Step.Camera) {
            if (event?.repeatCount == 0) shoot()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun render() {
        val turn = ++asked
        val mode = runCatching { LookMode.valueOf(intent.getStringExtra(EXTRA_MODE).orEmpty()) }.getOrDefault(LookMode.General)
        val question = intent.getStringExtra(EXTRA_QUESTION).orEmpty()
        val fromGallery = intent.getBooleanExtra(EXTRA_GALLERY, false)
        step = Step.Camera
        setContent { key(turn) { LookScreen(mode, question, fromGallery) } }
    }

    override fun onDestroy() {
        if (isFinishing) runCatching { app.reflex.stopSpeaking() }
        super.onDestroy()
    }

    /** Where the screen is; the voice loop and the picture both follow it. */
    private var step by mutableStateOf<Step>(Step.Camera)
    private var listening by mutableStateOf(false)
    private var allowed by mutableStateOf(false)
    private var shootNow: (() -> Unit)? = null

    override fun onStart() {
        super.onStart()
        // this screen talks with the person itself; Vela's own conversation waits until it is gone
        app.talk.lend()
    }

    override fun onStop() {
        super.onStop()
        if (isFinishing) app.talk.giveBack()
    }

    @Composable
    private fun LookScreen(mode: LookMode, question: String, fromGallery: Boolean) {
        val camera = remember { LookCamera(this) }
        val hide by remember { VelaDisplayPrefs.hideAiText(this) }.collectAsState()
        val scope = rememberCoroutineScope()
        // what the person asked for; a question said at the camera ("thuốc này là gì") replaces it
        var asked by remember { mutableStateOf(question) }
        /** A photo was taken or picked: it comes back through here, wherever the request came from. */
        val photo = remember { Channel<Uri?>(Channel.CONFLATED) }

        val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> photo.trySend(uri) }
        fun shoot() {
            if (step !is Step.Camera || !allowed) return
            camera.shoot(newPhotoFile()) { uri -> photo.trySend(uri) }
        }
        DisposableEffect(Unit) { shootNow = { shoot() }; onDispose { shootNow = null } }
        val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> allowed = granted }
        fun pick() = gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))

        /** Says [text], then hears the answer: what the person said over it or just after, or null. */
        suspend fun talk(text: String?, waitMs: Long = WAIT_MS): String? {
            listening = true
            val began = android.os.SystemClock.uptimeMillis()
            return try {
                app.talk.exchange(text, waitMs, cutIn = step !is Step.Camera) {
                    (if (step is Step.Camera) LookVoice.beforePhoto(it) else LookVoice.afterAnswer(it)) != LookCommand.Unclear
                }.also {
                    // how long and whether something was heard, never the words
                    android.util.Log.i("VelaLook", "${step.javaClass.simpleName}: ${it?.length ?: 0} letters after ${android.os.SystemClock.uptimeMillis() - began} ms, understood ${it?.let { w -> (if (step is Step.Camera) LookVoice.beforePhoto(w) else LookVoice.afterAnswer(w)).javaClass.simpleName }}")
                }
            } finally { listening = false }
        }

        /** Looks at [uri] and moves [step] to the answer, or to what went wrong. */
        suspend fun explain(uri: Uri, said: String, previous: LookAnswer?) {
            val bmp = withContext(Dispatchers.IO) { runCatching { decode(uri) }.getOrNull() }
            if (bmp == null) { step = Step.Trouble(null, "Vela không mở được ảnh. Bác nói chụp lại nhé."); return }
            step = Step.Thinking(bmp)
            app.reflex.say(if (previous == null) "Bác giữ yên nhé, Vela đang xem." else "Để Vela xem lại.")
            withContext(Dispatchers.IO) { runCatching { ask(mode, bmp, said, previous) } }.fold(
                { a ->
                    step = Step.Answer(bmp, a, uri)
                    if (a.risk == LookRisk.Danger) buzz()
                    if (previous == null) com.wangzan101.mika.velahub.family.FamilyLog.add(this@LookActivity, "look", a.title.ifBlank { "một tấm ảnh" } + if (a.risk == LookRisk.Danger) " (nguy hiểm)" else "")
                },
                { step = Step.Trouble(bmp, "Vela chưa kết nối được để xem ảnh. Bác kiểm tra mạng rồi nói chụp lại nhé.") },
            )
        }

        // ---- the conversation: nothing on this screen has to be pressed ----
        LaunchedEffect(Unit) {
            allowed = checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
            if (!allowed && !fromGallery) {
                app.reflex.tell("Vela cần quyền dùng máy ảnh. Bác bấm cho phép một lần nhé.")
                permission.launch(Manifest.permission.CAMERA)
                if (withTimeoutOrNull(60_000) { while (!allowed) delay(200) } == null) { finish(); return@LaunchedEffect }
            }
            var lines: String? = if (fromGallery) null else "Bác đưa máy ảnh vào thứ cần xem. Nói chụp là Vela chụp cho bác nhé."
            if (fromGallery) pick()
            var quiet = 0
            while (true) {
                when (val s = step) {
                    Step.Camera -> {
                        // a photo may also come from a touch, the volume key or the gallery while Vela listens
                        val heard = scope.async { talk(lines) }
                        lines = null
                        val taken: Uri? = select {
                            photo.onReceive { it }
                            heard.onAwait { null }
                        }
                        if (!heard.isCompleted) { heard.cancel(); app.talk.hush() }
                        if (taken != null) { explain(taken, asked, null); continue }
                        if (!heard.isCompleted) continue
                        val said = runCatching { heard.await() }.getOrNull()
                        if (said == null) {
                            quiet++
                            when (quiet) {
                                1 -> lines = "Bác nói chụp khi đã thấy rõ trên màn hình nhé."
                                // still nothing: maybe they do not know what to say; take it
                                2 -> { app.reflex.tell("Vela chụp luôn nhé."); shoot() }
                                5 -> { finish(); return@LaunchedEffect }
                            }
                            continue
                        }
                        quiet = 0
                        when (val c = LookVoice.beforePhoto(said)) {
                            is LookCommand.Shoot -> { c.question?.let { asked = it }; shoot() }
                            LookCommand.Gallery -> { app.reflex.tell("Bác chọn ảnh nhé."); pick() }
                            LookCommand.Done -> { app.reflex.tell("Vâng."); finish(); return@LaunchedEffect }
                            else -> Unit
                        }
                    }
                    is Step.Thinking -> delay(100)
                    is Step.Answer -> {
                        var say: String? = s.answer.spoken
                        var silent = 0
                        while (step === s) {
                            val said = talk(say)
                            say = null
                            if (said == null) {
                                silent++
                                when (silent) {
                                    1 -> say = "Bác muốn nghe lại thì nói đọc lại. Xem cái khác thì nói chụp lại. Muốn con cháu xem thì nói gửi cho con. Xong thì nói cảm ơn."
                                    3 -> { finish(); return@LaunchedEffect }
                                }
                                continue
                            }
                            silent = 0
                            when (val c = LookVoice.afterAnswer(said)) {
                                LookCommand.ReadAgain -> say = s.answer.spoken
                                LookCommand.Retake -> { step = Step.Camera; lines = "Bác đưa máy vào, nói chụp khi đã thấy rõ nhé." }
                                LookCommand.Gallery -> { step = Step.Camera; pick() }
                                LookCommand.SendFamily -> say = sendToFamily(s.photoUri, s.answer)
                                LookCommand.Done -> { app.reflex.tell("Vâng. Khi cần bác cứ gọi Vela nhé."); finish(); return@LaunchedEffect }
                                is LookCommand.Ask -> explain(s.photoUri, c.question, s.answer)
                                else -> Unit
                            }
                        }
                    }
                    is Step.Trouble -> {
                        val said = talk(s.text)
                        val c = said?.let { LookVoice.afterAnswer(it) }
                        when {
                            said == null -> { quiet++; if (quiet > 2) { finish(); return@LaunchedEffect } }
                            c == LookCommand.Done -> { finish(); return@LaunchedEffect }
                            c == LookCommand.Gallery -> { step = Step.Camera; pick() }
                            else -> { step = Step.Camera; lines = "Bác đưa máy vào, nói chụp khi đã thấy rõ nhé." }
                        }
                    }
                }
            }
        }

        // ---- what is seen: big, few words, no buttons ----
        Column(
            Modifier.fillMaxSize().background(Ink).systemBarsPadding().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text("Nhìn giúp tôi", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.ExtraBold)
            when (val s = step) {
                Step.Camera -> if (allowed) {
                    camera.Viewfinder(Modifier.fillMaxWidth().weight(1f)) { shoot() }
                } else Box(Modifier.weight(1f))
                is Step.Thinking -> {
                    Photo(s.photo, Modifier.weight(1f))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        CircularProgressIndicator(color = Orange, strokeWidth = 5.dp, modifier = Modifier.size(42.dp))
                        Text("Vela đang xem…", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                    }
                }
                is Step.Answer -> {
                    Photo(s.photo, Modifier.height(200.dp))
                    Verdict(s.answer.risk, s.answer.title)
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                        if (!hide) Text(s.answer.spoken, color = Color.White, fontSize = 23.sp, lineHeight = 32.sp)
                    }
                }
                is Step.Trouble -> {
                    s.photo?.let { Photo(it, Modifier.height(200.dp)) }
                    Text(s.text, color = Color.White, fontSize = 24.sp, lineHeight = 32.sp, modifier = Modifier.weight(1f))
                }
            }
            Hint(step, listening)
        }
    }

    /** The words to say, beside a microphone that turns orange while Vela listens. */
    @Composable private fun Hint(step: Step, listening: Boolean) {
        val words = when (step) {
            Step.Camera -> "Nói «chụp»"
            is Step.Thinking -> ""
            is Step.Answer -> "Nói «đọc lại» · «chụp lại» · «gửi cho con» · «cảm ơn»"
            is Step.Trouble -> "Nói «chụp lại»"
        }
        if (words.isEmpty()) return
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(if (listening) Orange else Slate).padding(18.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Canvas(Modifier.size(34.dp)) {
                val w = size.width
                drawRoundRect(Color.White, topLeft = Offset(w * .32f, 0f), size = Size(w * .36f, w * .62f), cornerRadius = CornerRadius(w * .18f))
                drawArc(Color.White, 0f, 180f, false, topLeft = Offset(w * .18f, w * .25f), size = Size(w * .64f, w * .55f), style = Stroke(w * .08f))
                drawLine(Color.White, Offset(w / 2, w * .8f), Offset(w / 2, w), w * .08f)
            }
            Text(words, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold, lineHeight = 28.sp)
        }
    }

    /**
     * "Gửi cho con": the first family / emergency contact gets what Vela saw on Zalo, without a touch. Gives back what to
     * say. Without anyone set up, Zalo's own share screen opens with the photo.
     */
    private suspend fun sendToFamily(uri: Uri, answer: LookAnswer): String {
        val to = EmergencyContacts.effective(this).firstOrNull()
        if (to == null) {
            share(uri, answer)
            return "Vela chưa biết gửi cho ai. Bác chọn người nhận trong Zalo, hoặc nhờ con cháu cài người liên hệ trong Cài đặt nhé."
        }
        app.reflex.tell("Vela gửi cho ${to.name} nhé.")
        val text = "Vela nhờ xem giúp: " + answer.title.ifBlank { "một tấm ảnh" } + ". " + answer.spoken
        val sent = runCatching { ZaloDriver(app) { null }.sendNow(to.zaloName.ifBlank { to.name }, to.phone, text) }.getOrDefault(false)
        // come back from Zalo to this screen
        startActivity(Intent(this, LookActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        return if (sent) "Đã gửi cho ${to.name} trên Zalo." else "Vela chưa gửi được Zalo cho ${to.name}."
    }

    // ------------------------------------------------------------------------------------------------ model
    private suspend fun ask(mode: LookMode, photo: Bitmap, said: String, previous: LookAnswer?): LookAnswer {
        val providers = ProviderStore.get(this)
        // the quick model first: on sample letters, bills and medicine it judged as well as the main one in a fifth of the time
        val models = listOf(ModelRole.Light, ModelRole.Vision, ModelRole.Main).mapNotNull { providers.modelFor(it) }
            .filter { it.capabilities.vision }.distinctBy { it.name }
        val jpeg = ByteArrayOutputStream().use { photo.compress(Bitmap.CompressFormat.JPEG, 85, it); it.toByteArray() }
        val image = Part.Image(Base64.encodeToString(jpeg, Base64.NO_WRAP), "image/jpeg", photo.width, photo.height)
        val text = if (previous == null) LookPrompts.firstQuestion(mode, said) else LookPrompts.followUp(previous.spoken, said)
        val messages = listOf(Message(Role.User, listOf(image, Part.Text(text)), Author.Mika))
        var failure: Throwable = IllegalStateException("no model that can see")
        for (model in models) {
            val answer = try {
                val reply = withTimeout(ASK_TIMEOUT_MS) { model.complete(LookPrompts.system(mode), messages, emptyList()) }
                LookPrompts.parse(reply.parts.filterIsInstance<Part.Text>().joinToString("") { it.text })
            } catch (e: TimeoutCancellationException) {
                failure = e; continue
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failure = e; continue
            }
            return withOfflineScamCheck(answer)
        }
        throw failure
    }

    /** The on-phone scam rules read the writing too: they know Vietnamese scam scripts the model may let through. */
    private fun withOfflineScamCheck(a: LookAnswer): LookAnswer {
        if (a.keyText.isBlank() || a.risk == LookRisk.Danger) return a
        val v = runCatching { LocalVnScamDetector.analyze(a.keyText) }.getOrNull() ?: return a
        return when (v.level) {
            RiskLevel.DANGER -> a.copy(risk = LookRisk.Danger, spoken = "Cẩn thận, giấy này có dấu hiệu lừa đảo: ${v.headline}. ${v.advice} ${a.spoken}")
            RiskLevel.CAUTION -> if (a.risk == LookRisk.Safe) a.copy(risk = LookRisk.Caution) else a
            RiskLevel.SAFE -> a
        }
    }

    // ------------------------------------------------------------------------------------------------ helpers
    internal fun shareable(f: File): Uri = FileProvider.getUriForFile(this, AttachFilesProvider.authority(packageName), f)

    private fun newPhotoFile(): File {
        val dir = File(cacheDir, "attach/camera").apply { mkdirs() }
        val stale = System.currentTimeMillis() - 24 * 3600_000L
        dir.listFiles()?.filter { it.lastModified() < stale }?.forEach { it.delete() }
        return File(dir, "LOOK_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.ROOT).format(Date()) + ".jpg")
    }

    /** Decoded upright (ImageDecoder applies the camera's rotation), longest side at most 1600 px: enough for small print. */
    private fun decode(uri: Uri): Bitmap {
        val src = ImageDecoder.createSource(contentResolver, uri)
        return ImageDecoder.decodeBitmap(src) { d, info, _ ->
            val w = info.size.width; val h = info.size.height
            val scale = minOf(1f, 1600f / maxOf(w, h))
            d.setTargetSize((w * scale).toInt().coerceAtLeast(1), (h * scale).toInt().coerceAtLeast(1))
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
    }

    private fun buzz() {
        val v = getSystemService(Vibrator::class.java) ?: return
        runCatching { v.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 400, 200, 400, 200, 600), -1)) }
    }

    /** Zalo when installed (that is where the family is), else the share sheet. */
    private fun share(uri: Uri, answer: LookAnswer) {
        val text = "Vela nhờ xem giúp: " + answer.title.ifBlank { "ảnh này" } + "\n" + answer.spoken
        val send = Intent(Intent.ACTION_SEND).setType("image/jpeg")
            .putExtra(Intent.EXTRA_STREAM, uri).putExtra(Intent.EXTRA_TEXT, text)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = ClipData.newRawUri("photo", uri)
        val zalo = Intent(send).setPackage(ZALO)
        app.reflex.say("Bác chọn người thân để gửi ảnh nhé.")
        runCatching { startActivity(zalo) }.onFailure { runCatching { startActivity(Intent.createChooser(send, "Gửi cho người thân")) } }
    }

    @Composable private fun Photo(b: Bitmap, modifier: Modifier) {
        Image(b.asImageBitmap(), null, modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)), contentScale = ContentScale.Fit)
    }

    @Composable private fun Verdict(risk: LookRisk, title: String) {
        val (bg, label) = when (risk) {
            LookRisk.Danger -> Color(0xFFD32F2F) to "NGUY HIỂM — CẨN THẬN"
            LookRisk.Caution -> Color(0xFFF9A825) to "CẦN XEM KỸ"
            LookRisk.Safe -> Color(0xFF2E7D32) to "BÌNH THƯỜNG"
        }
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(bg).padding(14.dp)) {
            Text(label, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold)
            if (title.isNotBlank()) Text(title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        }
    }

    companion object {
        const val EXTRA_MODE = "mode"
        const val EXTRA_QUESTION = "question"
        const val EXTRA_GALLERY = "gallery"
        private val SHUTTER_KEYS = setOf(KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_CAMERA)
        private const val ASK_TIMEOUT_MS = 20_000L
        private const val WAIT_MS = 9_000L
        private const val ZALO = "com.zing.zalo"
        private val Ink = Color(0xFF0B0D12)
        private val Orange = Color(0xFFF26A21)
        private val Slate = Color(0xFF3B4252)
        private val Blue = Color(0xFF1E6FD9)
        private val Green = Color(0xFF2E7D32)

        fun open(context: Context, mode: LookMode, question: String, gallery: Boolean = false) {
            context.startActivity(
                Intent(context, LookActivity::class.java)
                    .putExtra(EXTRA_MODE, mode.name).putExtra(EXTRA_QUESTION, question).putExtra(EXTRA_GALLERY, gallery)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            )
        }
    }
}
