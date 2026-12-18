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
        setIntent(intent)
        render()
    }

    private var asked = 0

    /** Volume keys take the photo too: easier than the screen for shaky hands. */
    private var onShutterKey: (() -> Unit)? = null

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        val shoot = onShutterKey
        if (shoot != null && keyCode in SHUTTER_KEYS) {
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
        setContent { key(turn) { LookScreen(mode, question, fromGallery) } }
    }

    override fun onDestroy() {
        if (isFinishing) runCatching { app.reflex.stopSpeaking() }
        super.onDestroy()
    }

    @Composable
    private fun LookScreen(mode: LookMode, question: String, fromGallery: Boolean) {
        var step by remember { mutableStateOf<Step>(Step.Camera) }
        val camera = remember { LookCamera(this) }
        var allowed by remember { mutableStateOf(checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
        val hide by remember { VelaDisplayPrefs.hideAiText(this) }.collectAsState()
        val scope = rememberCoroutineScope()

        fun explain(uri: Uri, said: String, previous: LookAnswer?) {
            scope.launch {
                val photo = withContext(Dispatchers.IO) { runCatching { decode(uri) }.getOrNull() }
                if (photo == null) {
                    step = Step.Trouble(null, "Vela không mở được ảnh. Bác chụp lại nhé.")
                    app.reflex.say("Vela không mở được ảnh. Bác chụp lại nhé.")
                    return@launch
                }
                step = Step.Thinking(photo)
                app.reflex.say(if (previous == null) "Bác giữ yên nhé, Vela đang xem." else "Để Vela xem lại.")
                val result = withContext(Dispatchers.IO) { runCatching { ask(mode, photo, said, previous) } }
                result.onSuccess { answer ->
                    step = Step.Answer(photo, answer, uri)
                    if (answer.risk == LookRisk.Danger) buzz()
                    app.reflex.say(answer.spoken)
                }.onFailure {
                    val text = "Vela chưa kết nối được để xem ảnh. Bác kiểm tra mạng rồi thử lại nhé."
                    step = Step.Trouble(photo, text)
                    app.reflex.say(text)
                }
            }
        }

        val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            if (uri != null) explain(uri, question, null)
        }
        fun shoot() {
            if (step !is Step.Camera) return
            camera.shoot(newPhotoFile()) { uri ->
                if (uri != null) explain(uri, question, null) else app.reflex.say("Chưa chụp được. Bác chạm lại lần nữa nhé.")
            }
        }
        val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            allowed = granted
            if (granted) step = Step.Camera else {
                step = Step.Trouble(null, "Vela cần quyền dùng máy ảnh để nhìn giúp bác.")
                app.reflex.say("Vela cần quyền dùng máy ảnh để nhìn giúp bác. Bác bấm cho phép nhé.")
            }
        }
        fun start() {
            if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) { allowed = true; step = Step.Camera }
            else permission.launch(Manifest.permission.CAMERA)
        }
        fun pick() = gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))

        val listen = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
            val said = r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull().orEmpty()
            val now = step as? Step.Answer ?: return@rememberLauncherForActivityResult
            if (said.isNotBlank()) explain(now.photoUri, said, now.answer)
        }

        LaunchedEffect(Unit) {
            app.reflex.say(if (fromGallery) "Bác chọn ảnh cần xem nhé." else "Bác đưa máy ảnh vào thứ cần xem, rồi chạm vào màn hình để chụp nhé.")
            if (fromGallery) pick() else start()
        }

        Column(
            Modifier.fillMaxSize().background(Ink).systemBarsPadding().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text("Nhìn giúp tôi", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.ExtraBold)
            when (val s = step) {
                Step.Camera -> {
                    if (allowed) {
                        DisposableEffect(Unit) { onShutterKey = { shoot() }; onDispose { onShutterKey = null } }
                        camera.Viewfinder(Modifier.fillMaxWidth().weight(1f)) { shoot() }
                    } else {
                        Spacer(1f)
                        Big("Cho phép dùng máy ảnh", Orange) { start() }
                    }
                    Big("Chọn ảnh có sẵn", Slate) { pick() }
                }
                is Step.Thinking -> {
                    Photo(s.photo, Modifier.weight(1f))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        CircularProgressIndicator(color = Orange, strokeWidth = 5.dp, modifier = Modifier.size(42.dp))
                        Text("Vela đang xem…", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                    }
                }
                is Step.Answer -> {
                    Photo(s.photo, Modifier.height(170.dp))
                    Verdict(s.answer.risk, s.answer.title)
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                        Text(
                            if (hide) "Vela đã đọc câu trả lời cho bác nghe. Bấm \"Đọc lại\" để nghe lần nữa." else s.answer.spoken,
                            color = Color.White, fontSize = if (hide) 22.sp else 23.sp, lineHeight = 32.sp,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Big("Đọc lại", Orange, Modifier.weight(1f)) { app.reflex.say(s.answer.spoken) }
                        Big("Hỏi thêm", Blue, Modifier.weight(1f)) {
                            app.reflex.stopSpeaking()
                            runCatching {
                                listen.launch(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "vi-VN")
                                    .putExtra(RecognizerIntent.EXTRA_PROMPT, "Bác hỏi thêm về ảnh này"))
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Big("Chụp lại", Slate, Modifier.weight(1f)) { app.reflex.stopSpeaking(); start() }
                        Big("Gửi cho con", Green, Modifier.weight(1f)) { share(s.photoUri, s.answer) }
                    }
                }
                is Step.Trouble -> {
                    s.photo?.let { Photo(it, Modifier.height(200.dp)) }
                    Text(s.text, color = Color.White, fontSize = 24.sp, lineHeight = 32.sp, modifier = Modifier.weight(1f))
                    Big("Chụp lại", Orange) { start() }
                    Big("Chọn ảnh có sẵn", Slate) { pick() }
                }
            }
            Big("Xong", Color(0xFF2A2F3A)) { finish() }
        }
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

    @Composable private fun Big(label: String, color: Color, modifier: Modifier = Modifier.fillMaxWidth(), onClick: () -> Unit) {
        Button(
            onClick, modifier.heightIn(min = 68.dp), shape = RoundedCornerShape(20.dp),
            colors = ButtonDefaults.buttonColors(containerColor = color, contentColor = Color.White),
        ) { Text(label, fontSize = 22.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, lineHeight = 27.sp) }
    }

    @Composable private fun androidx.compose.foundation.layout.ColumnScope.Spacer(weight: Float) {
        Box(Modifier.weight(weight))
    }

    companion object {
        const val EXTRA_MODE = "mode"
        const val EXTRA_QUESTION = "question"
        const val EXTRA_GALLERY = "gallery"
        private val SHUTTER_KEYS = setOf(KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_CAMERA)
        private const val ASK_TIMEOUT_MS = 20_000L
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
