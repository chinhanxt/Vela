package com.wangzan101.mika.velahub.ui

import com.wangzan101.mika.velahub.LocalVnScamDetector
import com.wangzan101.mika.velahub.RiskLevel
import com.wangzan101.mika.velahub.ScamVerdict

import android.Manifest
import android.app.Activity
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.AlarmClock
import android.provider.ContactsContract
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.wangzan101.mika.MikaApp
import com.wangzan101.mika.settings.FeatureFlags
import com.wangzan101.mika.ui.components.MikaSwitch
import com.wangzan101.mika.ui.components.VelaEmberCtaPill
import com.wangzan101.mika.ui.components.pressScale
import com.wangzan101.mika.ui.components.velaElevatedCard
import com.wangzan101.mika.ui.theme.MikaIcons
import com.wangzan101.mika.ui.theme.MikaShapes
import com.wangzan101.mika.ui.theme.MikaTheme
import com.wangzan101.mika.ui.theme.MikaType
import com.wangzan101.mika.voice.FastSpeechChunker
import com.wangzan101.mika.voice.VoicePlayback
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.time.LocalTime
import java.util.Calendar
import java.util.Locale
import java.util.UUID

/**
 * Unified Vietnamese voice readout helper for Vela Hub, Scam Shield, and Hands-Free Mode.
 * Attempts MikaApp's configured TTS first and automatically falls back to Android's built-in
 * TextToSpeech engine with Locale("vi", "VN") so voice feedback works offline and on emulators.
 */
@Stable
class VelaSpeaker internal constructor(
    private val context: Context,
    private val scope: CoroutineScope,
) {
    private val appContext: Context = context.applicationContext ?: context
    private val app: MikaApp? = appContext as? MikaApp
    private val mainHandler = Handler(Looper.getMainLooper())
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var pendingUtterance: Pair<String, Float>? = null

    var localSpeaking by mutableStateOf(false)
        private set

    private fun ensureLocalTts(): TextToSpeech {
        tts?.let { return it }
        lateinit var created: TextToSpeech
        created = TextToSpeech(context.applicationContext) { status ->
            mainHandler.post {
                if (status == TextToSpeech.SUCCESS) {
                    var langResult = created.setLanguage(Locale("vi", "VN"))
                    if (langResult == TextToSpeech.LANG_MISSING_DATA || langResult == TextToSpeech.LANG_NOT_SUPPORTED) {
                        langResult = created.setLanguage(Locale("vi"))
                    }
                    if (langResult == TextToSpeech.LANG_MISSING_DATA || langResult == TextToSpeech.LANG_NOT_SUPPORTED) {
                        created.setLanguage(Locale.getDefault())
                    }
                    ttsReady = true
                    pendingUtterance?.let { (words, rate) ->
                        pendingUtterance = null
                        speakWithLocalTts(words, rate)
                    }
                } else {
                    ttsReady = false
                    pendingUtterance = null
                    tts = null
                }
            }
        }.also { engine ->
            engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    mainHandler.post { localSpeaking = true }
                }

                override fun onDone(utteranceId: String?) {
                    mainHandler.post { localSpeaking = false }
                }

                @Deprecated("Deprecated in Android SDK")
                override fun onError(utteranceId: String?) {
                    mainHandler.post { localSpeaking = false }
                }

                override fun onError(utteranceId: String?, errorCode: Int) {
                    mainHandler.post { localSpeaking = false }
                }
            })
        }
        tts = created
        return created
    }

    private fun preferredRate(): Float {
        val flags = FeatureFlags.get(appContext)
        if (flags.elderClearVoice()) return ELDER_CLEAR_VOICE_RATE
        return app?.voiceSettings?.state?.value?.speed ?: 1.0f
    }

    fun speak(text: String, forceRate: Float? = null) {
        val clean = FastSpeechChunker.stripMarkdown(text).trim()
        if (clean.isEmpty()) return
        val elderClear = FeatureFlags.get(appContext).elderClearVoice()
        val rate = (forceRate ?: preferredRate()).coerceIn(0.6f, 1.5f)
        tts?.stop()
        localSpeaking = false
        val mikaApp = app
        if (mikaApp != null && mikaApp.voiceSettings.state.value.enabled) {
            if (forceRate == null && elderClear) {
                val vs = mikaApp.voiceSettings.state.value
                val needsSync = kotlin.math.abs(vs.speed - ELDER_CLEAR_VOICE_RATE) > 0.001f ||
                    (vs.choice != null && kotlin.math.abs(vs.choice.speed - ELDER_CLEAR_VOICE_RATE) > 0.001f)
                if (needsSync) {
                    mikaApp.voiceSettings.setSpeed(ELDER_CLEAR_VOICE_RATE)
                }
            }
            scope.launch {
                var startedOrPlayed = false
                val watchJob = launch {
                    mikaApp.voicePlayer.state.collect { st ->
                        if (st is VoicePlayback.Loading || st is VoicePlayback.Playing) {
                            startedOrPlayed = true
                        }
                    }
                }
                val succeeded = try {
                    mikaApp.speak(clean)
                    true
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    false
                }
                watchJob.cancel()
                val endState = mikaApp.voicePlayer.state.value
                if (isActive && (!succeeded || !startedOrPlayed || endState is VoicePlayback.Error)) {
                    speakWithLocalTts(clean, rate)
                }
            }
        } else {
            speakWithLocalTts(clean, rate)
        }
    }

    private fun speakWithLocalTts(text: String, rate: Float) {
        val clean = FastSpeechChunker.stripMarkdown(text).trim()
        if (clean.isEmpty()) return
        val engine = ensureLocalTts()
        if (!ttsReady) {
            pendingUtterance = clean to rate
            return
        }
        engine.setSpeechRate(rate)
        val id = "vela-${UUID.randomUUID()}"
        val code = engine.speak(clean, TextToSpeech.QUEUE_FLUSH, null, id)
        if (code == TextToSpeech.SUCCESS) {
            localSpeaking = true
        }
    }

    private companion object {
        const val ELDER_CLEAR_VOICE_RATE = 0.85f
    }

    fun stop() {
        pendingUtterance = null
        runCatching { app?.voicePlayer?.stop() }
        runCatching { tts?.stop() }
        localSpeaking = false
    }

    internal fun shutdown() {
        pendingUtterance = null
        runCatching { tts?.stop() }
        runCatching { tts?.shutdown() }
        tts = null
        ttsReady = false
        localSpeaking = false
    }
}

@Composable
fun rememberVelaSpeaker(): VelaSpeaker {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val speaker = remember(context.applicationContext) { VelaSpeaker(context, scope) }
    DisposableEffect(speaker) {
        onDispose { speaker.shutdown() }
    }
    return speaker
}

/**
 * Hardware camera flash torch controller with live TorchCallback state and
 * automatic full-brightness white Screen Torch fallback for devices/emulators without flash.
 */
@Stable
class VelaTorchController internal constructor(
    private val context: Context,
) {
    private val cameraManager: CameraManager? = context.getSystemService(CameraManager::class.java)
    val flashCameraId: String? = resolveFlashCameraId(cameraManager)

    var hardwareTorchOn by mutableStateOf(false)
        private set

    var screenTorchOpen by mutableStateOf(false)
        private set

    val isAnyTorchOn: Boolean
        get() = hardwareTorchOn || screenTorchOpen

    private val callback = object : CameraManager.TorchCallback() {
        override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
            if (cameraId == flashCameraId) {
                hardwareTorchOn = enabled
            }
        }
    }

    internal fun register() {
        val cm = cameraManager ?: return
        if (flashCameraId == null) return
        runCatching { cm.registerTorchCallback(callback, Handler(Looper.getMainLooper())) }
    }

    internal fun unregister() {
        val cm = cameraManager ?: return
        runCatching { cm.unregisterTorchCallback(callback) }
    }

    fun toggle(speaker: VelaSpeaker? = null) {
        if (screenTorchOpen) {
            screenTorchOpen = false
            speaker?.speak("Đã tắt đèn màn hình.")
            return
        }
        val cm = cameraManager
        val id = flashCameraId
        if (cm != null && id != null) {
            val target = !hardwareTorchOn
            val ok = runCatching {
                cm.setTorchMode(id, target)
                hardwareTorchOn = target
            }.isSuccess
            if (ok) {
                speaker?.speak(if (target) "Đã bật đèn pin." else "Đã tắt đèn pin.")
                return
            }
        }
        screenTorchOpen = true
        speaker?.speak("Máy không có đèn flash sau. Vela đã bật đèn sáng toàn màn hình cho bạn.")
    }

    fun closeScreenTorch(speaker: VelaSpeaker? = null) {
        if (screenTorchOpen) {
            screenTorchOpen = false
            speaker?.speak("Đã tắt đèn màn hình.")
        }
    }

    private companion object {
        fun resolveFlashCameraId(cm: CameraManager?): String? {
            if (cm == null) return null
            return runCatching {
                val ids = cm.cameraIdList
                ids.firstOrNull { id ->
                    val chars = cm.getCameraCharacteristics(id)
                    val hasFlash = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                    val back = chars.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
                    hasFlash && back
                } ?: ids.firstOrNull { id ->
                    cm.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                }
            }.getOrNull()
        }
    }
}

@Composable
fun rememberVelaTorchController(): VelaTorchController {
    val context = LocalContext.current
    val controller = remember(context.applicationContext) { VelaTorchController(context) }
    DisposableEffect(controller) {
        controller.register()
        onDispose { controller.unregister() }
    }
    return controller
}

@Composable
fun VelaScreenTorchDialog(
    visible: Boolean,
    onDismiss: () -> Unit,
) {
    if (!visible) return
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        val view = LocalView.current
        DisposableEffect(view) {
            val dialogWindow = (view.parent as? DialogWindowProvider)?.window
            val activityWindow = (view.context as? Activity)?.window
            val prevDialogBrightness = dialogWindow?.attributes?.screenBrightness
            val prevActivityBrightness = activityWindow?.attributes?.screenBrightness

            dialogWindow?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            dialogWindow?.attributes = dialogWindow?.attributes?.apply {
                screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_FULL
            }
            activityWindow?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            activityWindow?.attributes = activityWindow?.attributes?.apply {
                screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_FULL
            }

            onDispose {
                dialogWindow?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                if (prevDialogBrightness != null) {
                    dialogWindow.attributes = dialogWindow.attributes.apply {
                        screenBrightness = prevDialogBrightness
                    }
                }
                activityWindow?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                if (prevActivityBrightness != null) {
                    activityWindow.attributes = activityWindow.attributes.apply {
                        screenBrightness = prevActivityBrightness
                    }
                }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .testTag("vela-screen-torch-dialog"),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.White)
                    .clickable(role = Role.Button, onClickLabel = "Chạm nền để tắt đèn màn hình", onClick = onDismiss),
            )
            Column(
                modifier = Modifier
                    .padding(28.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .clip(RoundedCornerShape(28.dp))
                    .background(Color(0xFF111315))
                    .padding(horizontal = 24.dp, vertical = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Icon(
                    imageVector = MikaIcons.Sun,
                    contentDescription = null,
                    modifier = Modifier.size(36.dp),
                    tint = Color(0xFFFF7038),
                )
                Text(
                    text = "Đèn sáng màn hình đang bật",
                    style = MikaType.Title.copy(fontSize = 20.sp, fontWeight = FontWeight.Bold),
                    color = Color(0xFFF4F5F7),
                    textAlign = TextAlign.Center,
                )
                Text(
                    text = "Màn hình đang ở độ sáng tối đa để soi đường trong tối. Chạm nút bên dưới để tắt.",
                    style = MikaType.Body,
                    color = Color(0xFFC4C7CF),
                    textAlign = TextAlign.Center,
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 64.dp)
                        .clip(CircleShape)
                        .background(Color(0xFFCC450E))
                        .clickable(role = Role.Button, onClick = onDismiss)
                        .padding(horizontal = 24.dp, vertical = 12.dp)
                        .testTag("vela-screen-torch-off"),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "Tắt đèn màn hình",
                        style = MikaType.BodyStrong.copy(fontSize = 17.sp),
                        color = Color.White,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

// ---------- Medicine & Alarm Helpers ----------

data class VelaAlarmPreset(
    val id: String,
    val title: String,
    val subtitle: String,
    val hour: Int? = null,
    val minute: Int? = null,
    val timerSeconds: Int? = null,
    val spokenConfirmation: String,
    val daily: Boolean = false,
)

val VelaDefaultAlarmPresets: List<VelaAlarmPreset> = listOf(
    VelaAlarmPreset(
        id = "med-morning",
        title = "7:00 sáng nhắc uống thuốc",
        subtitle = "Đặt báo thức hằng ngày buổi sáng",
        hour = 7,
        minute = 0,
        spokenConfirmation = "Đã đặt lịch nhắc uống thuốc lúc 7 giờ sáng.",
        daily = true,
    ),
    VelaAlarmPreset(
        id = "med-noon",
        title = "11:30 trưa",
        subtitle = "Nhắc uống thuốc hoặc nghỉ trưa",
        hour = 11,
        minute = 30,
        spokenConfirmation = "Đã đặt lịch nhắc lúc 11 giờ 30 phút trưa.",
    ),
    VelaAlarmPreset(
        id = "med-evening",
        title = "20:00 tối nhắc uống thuốc",
        subtitle = "Nhắc cữ thuốc tối trước khi nghỉ ngơi",
        hour = 20,
        minute = 0,
        spokenConfirmation = "Đã đặt lịch nhắc uống thuốc lúc 8 giờ tối.",
        daily = true,
    ),
    VelaAlarmPreset(
        id = "stove-15m",
        title = "Hẹn 15 phút tắt bếp",
        subtitle = "Đếm ngược 15 phút báo chuông ngay",
        timerSeconds = 15 * 60,
        spokenConfirmation = "Đã hẹn đếm ngược 15 phút nhắc kiểm tra và tắt bếp.",
    ),
)

fun dispatchVelaAlarm(
    context: Context,
    hour: Int,
    minute: Int,
    message: String,
    speaker: VelaSpeaker? = null,
    spokenText: String? = null,
    daily: Boolean = false,
): Boolean {
    val dailyDays = if (daily) {
        arrayListOf(
            Calendar.SUNDAY,
            Calendar.MONDAY,
            Calendar.TUESDAY,
            Calendar.WEDNESDAY,
            Calendar.THURSDAY,
            Calendar.FRIDAY,
            Calendar.SATURDAY,
        )
    } else {
        null
    }
    val silentIntent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
        putExtra(AlarmClock.EXTRA_HOUR, hour)
        putExtra(AlarmClock.EXTRA_MINUTES, minute)
        putExtra(AlarmClock.EXTRA_MESSAGE, message)
        putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        if (dailyDays != null) putExtra(AlarmClock.EXTRA_DAYS, dailyDays)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    val uiIntent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
        putExtra(AlarmClock.EXTRA_HOUR, hour)
        putExtra(AlarmClock.EXTRA_MINUTES, minute)
        putExtra(AlarmClock.EXTRA_MESSAGE, message)
        putExtra(AlarmClock.EXTRA_SKIP_UI, false)
        if (dailyDays != null) putExtra(AlarmClock.EXTRA_DAYS, dailyDays)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    val showAlarms = Intent(AlarmClock.ACTION_SHOW_ALARMS).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    val directSet = runCatching { context.startActivity(silentIntent) }.isSuccess ||
        runCatching { context.startActivity(uiIntent) }.isSuccess
    val openedClock = !directSet && runCatching { context.startActivity(showAlarms) }.isSuccess

    return when {
        directSet -> {
            val confirm = spokenText ?: String.format(Locale("vi", "VN"), "Đã đặt báo thức lúc %02d:%02d: %s.", hour, minute, message)
            Toast.makeText(context, confirm, Toast.LENGTH_SHORT).show()
            speaker?.speak(confirm)
            true
        }
        openedClock -> {
            val clockMsg = "Đã mở ứng dụng Đồng hồ, bạn hãy kiểm tra và bật giờ nhắc nhé."
            Toast.makeText(context, clockMsg, Toast.LENGTH_SHORT).show()
            speaker?.speak(clockMsg)
            true
        }
        else -> {
            val fallbackMsg = "Máy chưa cài ứng dụng Đồng hồ để nhận báo thức tự động."
            Toast.makeText(context, fallbackMsg, Toast.LENGTH_SHORT).show()
            speaker?.speak(fallbackMsg)
            false
        }
    }
}

fun dispatchVelaTimer(
    context: Context,
    seconds: Int,
    message: String,
    speaker: VelaSpeaker? = null,
    spokenText: String? = null,
): Boolean {
    val silentIntent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
        putExtra(AlarmClock.EXTRA_LENGTH, seconds)
        putExtra(AlarmClock.EXTRA_MESSAGE, message)
        putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    val uiIntent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
        putExtra(AlarmClock.EXTRA_LENGTH, seconds)
        putExtra(AlarmClock.EXTRA_MESSAGE, message)
        putExtra(AlarmClock.EXTRA_SKIP_UI, false)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    val showTimers = Intent(AlarmClock.ACTION_SHOW_TIMERS).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    val directSet = runCatching { context.startActivity(silentIntent) }.isSuccess ||
        runCatching { context.startActivity(uiIntent) }.isSuccess
    val openedTimers = !directSet && runCatching { context.startActivity(showTimers) }.isSuccess

    val minutes = (seconds / 60).coerceAtLeast(1)
    return when {
        directSet -> {
            val confirm = spokenText ?: "Đã hẹn giờ $minutes phút: $message."
            Toast.makeText(context, confirm, Toast.LENGTH_SHORT).show()
            speaker?.speak(confirm)
            true
        }
        openedTimers -> {
            val timerMsg = "Đã mở ứng dụng Đồng hồ, bạn hãy kiểm tra và bật bộ đếm giờ nhé."
            Toast.makeText(context, timerMsg, Toast.LENGTH_SHORT).show()
            speaker?.speak(timerMsg)
            true
        }
        else -> {
            val fallbackMsg = "Máy chưa cài bộ hẹn giờ tương thích."
            Toast.makeText(context, fallbackMsg, Toast.LENGTH_SHORT).show()
            speaker?.speak(fallbackMsg)
            false
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VelaMedicineAlarmSheet(
    onDismiss: () -> Unit,
    speaker: VelaSpeaker,
) {
    val context = LocalContext.current
    val c = MikaTheme.colors
    var lastTriggered by remember { mutableStateOf<String?>(null) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = if (c.isDark) Color(0xFF1A1D22) else c.surface,
        dragHandle = { VelaSheetDragHandle() },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp)
                .testTag("vela-medicine-alarm-sheet"),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .background(c.accentSoft, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(MikaIcons.Alarm, contentDescription = null, modifier = Modifier.size(20.dp), tint = c.accentVivid)
                    }
                    Column {
                        Text("Nhắc thuốc và Báo thức", style = MikaType.Title, color = c.ink)
                        Text("Chạm một lần để đặt ngay trong Đồng hồ máy", style = MikaType.Caption, color = c.ink2)
                    }
                }
                VelaSheetCloseButton(onClick = onDismiss)
            }

            if (lastTriggered != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(MikaShapes.Card)
                        .background(c.okSoft)
                        .border(1.dp, c.ok.copy(alpha = 0.5f), MikaShapes.Card)
                        .padding(horizontal = 14.dp, vertical = 12.dp)
                        .semantics { liveRegion = LiveRegionMode.Polite },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(MikaIcons.Check, contentDescription = null, modifier = Modifier.size(18.dp), tint = c.ok)
                    Text(
                        text = lastTriggered.orEmpty(),
                        style = MikaType.BodyStrong,
                        color = c.ink,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            VelaDefaultAlarmPresets.forEach { preset ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 64.dp)
                        .pressScale()
                        .velaElevatedCard(c, MikaShapes.Card)
                        .clip(MikaShapes.Card)
                        .clickable(role = Role.Button) {
                            val ok = if (preset.timerSeconds != null) {
                                dispatchVelaTimer(context, preset.timerSeconds, preset.title, speaker, preset.spokenConfirmation)
                            } else if (preset.hour != null && preset.minute != null) {
                                dispatchVelaAlarm(
                                    context = context,
                                    hour = preset.hour,
                                    minute = preset.minute,
                                    message = preset.title,
                                    speaker = speaker,
                                    spokenText = preset.spokenConfirmation,
                                    daily = preset.daily,
                                )
                            } else {
                                false
                            }
                            if (ok) {
                                lastTriggered = preset.spokenConfirmation
                            }
                        }
                        .padding(horizontal = 16.dp, vertical = 14.dp)
                        .testTag("vela-alarm-${preset.id}"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .background(c.fill, RoundedCornerShape(12.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = if (preset.timerSeconds != null) MikaIcons.Clock else MikaIcons.Alarm,
                            contentDescription = null,
                            modifier = Modifier.size(21.dp),
                            tint = c.accentVivid,
                        )
                    }
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(preset.title, style = MikaType.BodyStrong, color = c.ink)
                        Text(preset.subtitle, style = MikaType.Caption, color = c.ink2)
                    }
                    Text(
                        text = "Đặt ngay",
                        style = MikaType.Label.copy(fontWeight = FontWeight.SemiBold),
                        color = c.accentVivid,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                VelaCompactActionPill(
                    label = "Hẹn 5 phút",
                    icon = MikaIcons.Clock,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        val msg = "Đã hẹn 5 phút."
                        if (dispatchVelaTimer(context, 5 * 60, "Nhắc sau 5 phút", speaker, msg)) {
                            lastTriggered = msg
                        }
                    },
                )
                VelaCompactActionPill(
                    label = "Hẹn 30 phút",
                    icon = MikaIcons.Clock,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        val msg = "Đã hẹn 30 phút."
                        if (dispatchVelaTimer(context, 30 * 60, "Nhắc sau 30 phút", speaker, msg)) {
                            lastTriggered = msg
                        }
                    },
                )
            }

            Spacer(Modifier.height(8.dp))
        }
    }
}

// ---------- Family 1-Tap Call ----------

data class VelaFamilyContact(
    val name: String,
    val phone: String,
)

object VelaFamilyContactStore {
    private const val PREFS = "vela_family"
    private const val KEY_NAME = "contact_name"
    private const val KEY_PHONE = "contact_phone"

    fun load(context: Context): VelaFamilyContact? {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val phone = prefs.getString(KEY_PHONE, null)?.trim().orEmpty()
        if (phone.isEmpty()) return null
        val name = prefs.getString(KEY_NAME, null)?.trim().orEmpty().ifEmpty { "Người thân" }
        return VelaFamilyContact(name = name, phone = phone)
    }

    fun save(context: Context, name: String, phone: String): VelaFamilyContact? {
        val cleanedPhone = phone.filter { it.isDigit() || it == '+' || it == '*' || it == '#' }
        if (cleanedPhone.length < 3) return null
        val cleanedName = name.trim().ifEmpty { "Người thân" }
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_NAME, cleanedName)
            .putString(KEY_PHONE, cleanedPhone)
            .apply()
        return VelaFamilyContact(cleanedName, cleanedPhone)
    }

    fun clear(context: Context) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .apply()
    }
}

fun dialVelaFamilyContact(
    context: Context,
    contact: VelaFamilyContact,
    speaker: VelaSpeaker? = null,
): Boolean {
    val uri = Uri.fromParts("tel", contact.phone, null)
    val hasCallPerm = context.checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED
    val callIntent = Intent(Intent.ACTION_CALL, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    val dialIntent = Intent(Intent.ACTION_DIAL, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    val directCalled = hasCallPerm && runCatching { context.startActivity(callIntent) }.isSuccess
    val dialed = !directCalled && runCatching { context.startActivity(dialIntent) }.isSuccess

    return when {
        directCalled -> {
            speaker?.speak("Đang gọi cho ${contact.name}.")
            true
        }
        dialed -> {
            speaker?.speak("Đã mở màn hình quay số cho ${contact.name}. Bạn bấm nút gọi màu xanh để bắt đầu.")
            true
        }
        else -> {
            val msg = "Thiết bị này không có ứng dụng Điện thoại để quay số."
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            speaker?.speak(msg)
            false
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VelaFamilyCallSheet(
    onDismiss: () -> Unit,
    onSavedAndCalled: (VelaFamilyContact) -> Unit,
    speaker: VelaSpeaker,
) {
    val context = LocalContext.current
    val c = MikaTheme.colors
    val existing = remember(context) { VelaFamilyContactStore.load(context) }
    var name by remember(existing) { mutableStateOf(existing?.name.orEmpty()) }
    var phone by remember(existing) { mutableStateOf(existing?.phone.orEmpty()) }
    var errorText by remember { mutableStateOf<String?>(null) }

    // Phone row picker grants temporary URI read permission on the chosen phone record without needing READ_CONTACTS.
    val phoneRowPicker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val uri = result.data?.data ?: return@rememberLauncherForActivityResult
        runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                    ContactsContract.CommonDataKinds.Phone.NUMBER,
                ),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val pickedName = cursor.getString(0).orEmpty().trim()
                    val pickedNumber = cursor.getString(1).orEmpty().trim()
                    if (pickedName.isNotEmpty()) name = pickedName
                    if (pickedNumber.isNotEmpty()) {
                        phone = pickedNumber
                        errorText = null
                    }
                }
            }
        }
    }

    val contactPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickContact()) { contactUri ->
        if (contactUri == null) return@rememberLauncherForActivityResult
        var resolvedPhone = ""
        var resolvedName = ""
        runCatching {
            context.contentResolver.query(
                contactUri,
                arrayOf(ContactsContract.Contacts._ID, ContactsContract.Contacts.DISPLAY_NAME),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val contactId = cursor.getString(0)
                    resolvedName = cursor.getString(1).orEmpty().trim()
                    if (!contactId.isNullOrEmpty() &&
                        context.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED
                    ) {
                        context.contentResolver.query(
                            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                            arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER),
                            "${ContactsContract.CommonDataKinds.Phone.CONTACT_ID} = ?",
                            arrayOf(contactId),
                            null,
                        )?.use { pCursor ->
                            if (pCursor.moveToFirst()) {
                                resolvedPhone = pCursor.getString(0).orEmpty().trim()
                            }
                        }
                    }
                }
            }
        }
        if (resolvedName.isNotEmpty()) name = resolvedName
        if (resolvedPhone.isNotEmpty()) {
            phone = resolvedPhone
            errorText = null
        } else {
            errorText = "Bạn hãy nhập số điện thoại của ${resolvedName.ifEmpty { "người thân" }} vào ô bên dưới nhé."
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = if (c.isDark) Color(0xFF1A1D22) else c.surface,
        dragHandle = { VelaSheetDragHandle() },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp)
                .testTag("vela-family-call-sheet"),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .background(c.accentSoft, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(MikaIcons.Handset, contentDescription = null, modifier = Modifier.size(20.dp), tint = c.accentVivid)
                    }
                    Column {
                        Text("Gọi nhanh Người thân", style = MikaType.Title, color = c.ink)
                        Text("Lưu một lần để gọi ngay bằng một chạm", style = MikaType.Caption, color = c.ink2)
                    }
                }
                VelaSheetCloseButton(onClick = onDismiss)
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 54.dp)
                    .pressScale()
                    .velaElevatedCard(c, MikaShapes.Card)
                    .clip(MikaShapes.Card)
                    .clickable(role = Role.Button) {
                        val pickPhoneIntent = Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI)
                        if (runCatching { phoneRowPicker.launch(pickPhoneIntent) }.isFailure) {
                            runCatching { contactPicker.launch(null) }.onFailure {
                                errorText = "Không mở được Danh bạ, bạn hãy nhập số trực tiếp bên dưới."
                            }
                        }
                    }
                    .padding(horizontal = 16.dp, vertical = 12.dp)
                    .testTag("vela-family-pick-contact"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(MikaIcons.Person, contentDescription = null, modifier = Modifier.size(22.dp), tint = c.accentVivid)
                Text(
                    text = "Chọn số từ Danh bạ điện thoại",
                    style = MikaType.BodyStrong,
                    color = c.ink,
                    modifier = Modifier.weight(1f),
                )
                Icon(MikaIcons.Chevron, contentDescription = null, modifier = Modifier.size(16.dp), tint = c.ink3)
            }

            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Tên gọi thân thuộc (ví dụ: Con trai, Con gái)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("vela-family-name-input"),
                shape = MikaShapes.Card,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = c.accentVivid,
                    unfocusedBorderColor = c.glassEdge,
                    focusedTextColor = c.ink,
                    unfocusedTextColor = c.ink,
                ),
            )

            OutlinedTextField(
                value = phone,
                onValueChange = {
                    phone = it
                    if (errorText != null) errorText = null
                },
                label = { Text("Số điện thoại người thân") },
                isError = errorText != null,
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                modifier = Modifier.fillMaxWidth().testTag("vela-family-phone-input"),
                shape = MikaShapes.Card,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = c.accentVivid,
                    unfocusedBorderColor = c.glassEdge,
                    focusedTextColor = c.ink,
                    unfocusedTextColor = c.ink,
                ),
            )

            if (errorText != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(MikaShapes.Chip)
                        .background(c.badSoft)
                        .border(1.dp, c.bad, MikaShapes.Chip)
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                        .semantics { liveRegion = LiveRegionMode.Polite },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(MikaIcons.Exclaim, contentDescription = null, modifier = Modifier.size(16.dp), tint = c.bad)
                    Text(errorText.orEmpty(), style = MikaType.Caption, color = c.bad, modifier = Modifier.weight(1f))
                }
            }

            VelaEmberCtaPill(
                text = if (existing == null) "Lưu số và gọi ngay" else "Cập nhật và gọi ngay",
                leadingIcon = MikaIcons.Handset,
                onClick = {
                    val saved = VelaFamilyContactStore.save(context, name, phone)
                    if (saved == null) {
                        errorText = "Xin vui lòng nhập đúng số điện thoại người thân trước khi gọi."
                        speaker.speak("Bạn hãy nhập số điện thoại người thân trước khi bấm gọi nhé.")
                    } else {
                        dialVelaFamilyContact(context, saved, speaker)
                        onSavedAndCalled(saved)
                    }
                },
                modifier = Modifier.fillMaxWidth().testTag("vela-family-save-call"),
                enabled = true,
            )

            Spacer(Modifier.height(8.dp))
        }
    }
}

// ---------- Quick Vietnamese App & Media Launchers ----------

object VelaQuickLaunchers {
    fun openZalo(context: Context, speaker: VelaSpeaker? = null) {
        val launched = launchPackageOrUrl(
            context = context,
            packages = listOf("com.zing.zalo"),
            fallbackUrl = "https://chat.zalo.me",
        )
        if (launched) {
            speaker?.speak("Đang mở Zalo.")
        } else {
            speaker?.speak("Không mở được Zalo hoặc trình duyệt trên máy này.")
        }
    }

    fun openYouTube(context: Context, speaker: VelaSpeaker? = null) {
        val launched = launchPackageOrUrl(
            context = context,
            packages = listOf("com.google.android.youtube"),
            fallbackUrl = "https://m.youtube.com",
        )
        if (launched) {
            speaker?.speak("Đang mở YouTube xem nhạc và thời sự.")
        } else {
            speaker?.speak("Không mở được YouTube hoặc trình duyệt trên máy này.")
        }
    }

    fun openMaps(context: Context, speaker: VelaSpeaker? = null) {
        val mapsPkgIntent = context.packageManager.getLaunchIntentForPackage("com.google.android.apps.maps")
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val geoIntent = Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val launched = (mapsPkgIntent != null && runCatching { context.startActivity(mapsPkgIntent) }.isSuccess) ||
            runCatching { context.startActivity(geoIntent) }.isSuccess ||
            openWebFallback(context, "https://maps.google.com")
        if (launched) {
            speaker?.speak("Đang mở Bản đồ chỉ đường.")
        } else {
            speaker?.speak("Không mở được ứng dụng Bản đồ hoặc trình duyệt trên máy này.")
        }
    }

    fun openWifiSettings(context: Context, speaker: VelaSpeaker? = null) {
        val wifiIntent = Intent(Settings.ACTION_WIFI_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val settingsIntent = Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val launched = runCatching { context.startActivity(wifiIntent) }.isSuccess ||
            runCatching { context.startActivity(settingsIntent) }.isSuccess
        if (launched) {
            speaker?.speak("Đang mở Cài đặt mạng Wi-Fi.")
        } else {
            val msg = "Không mở được phần Cài đặt trên thiết bị này."
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            speaker?.speak(msg)
        }
    }

    private fun launchPackageOrUrl(context: Context, packages: List<String>, fallbackUrl: String): Boolean {
        val pm = context.packageManager
        for (pkg in packages) {
            val intent = pm.getLaunchIntentForPackage(pkg)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (intent != null && runCatching { context.startActivity(intent) }.isSuccess) {
                return true
            }
        }
        return openWebFallback(context, fallbackUrl)
    }

    private fun openWebFallback(context: Context, url: String): Boolean {
        val webIntent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (runCatching { context.startActivity(webIntent) }.isSuccess) {
            return true
        }
        Toast.makeText(context, "Không tìm thấy trình duyệt để mở $url", Toast.LENGTH_SHORT).show()
        return false
    }
}

// ---------- Elder Readability & Clear Slow Voice Controls ----------

private data class FontScaleOption(
    val label: String,
    val percentText: String,
    val scale: Float,
    val spokenLabel: String,
)

private val VelaFontOptions = listOf(
    FontScaleOption("Chữ Vừa", "100%", 1.0f, "Đã chuyển về cỡ chữ vừa."),
    FontScaleOption("Chữ To", "125%", 1.25f, "Đã chuyển sang cỡ chữ to dễ đọc."),
    FontScaleOption("Chữ Rất To", "145%", 1.45f, "Đã chuyển sang cỡ chữ rất to."),
)

@Composable
fun VelaElderReadabilityCard(
    speaker: VelaSpeaker,
    onScaleChanged: (Float) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val c = MikaTheme.colors
    val flags = remember(context) { FeatureFlags.get(context) }
    val app = context.applicationContext as? MikaApp

    var currentScale by remember { mutableFloatStateOf(flags.velaFontScale()) }
    var elderVoice by remember { mutableStateOf(flags.elderClearVoice()) }
    val voiceSettingsState = app?.voiceSettings?.state?.collectAsState()
    val liveSpeed = if (elderVoice) 0.85f else (voiceSettingsState?.value?.speed ?: 1.0f)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .velaElevatedCard(c, MikaShapes.Card)
            .padding(16.dp)
            .testTag("vela-elder-readability-card"),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(MikaIcons.Eye, contentDescription = null, modifier = Modifier.size(20.dp), tint = c.accentVivid)
            Column(modifier = Modifier.weight(1f)) {
                Text("Chữ to và Giọng đọc rõ ràng", style = MikaType.BodyStrong, color = c.ink)
                Text("Tối ưu cho cô chú lớn tuổi hoặc nhìn xa", style = MikaType.Caption, color = c.ink2)
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(c.fill)
                .padding(4.dp)
                .selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            VelaFontOptions.forEachIndexed { idx, opt ->
                val selected = kotlin.math.abs(currentScale - opt.scale) < 0.06f ||
                    (idx == 0 && VelaFontOptions.none { kotlin.math.abs(currentScale - it.scale) < 0.06f })
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 52.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(if (selected) c.activeSegment else Color.Transparent)
                        .then(
                            if (selected) Modifier.border(1.dp, c.accentVivid.copy(alpha = 0.65f), RoundedCornerShape(11.dp))
                            else Modifier,
                        )
                        .selectable(
                            selected = selected,
                            role = Role.RadioButton,
                            onClick = {
                                flags.setVelaFontScale(opt.scale)
                                currentScale = opt.scale
                                onScaleChanged(opt.scale)
                                speaker.speak(opt.spokenLabel)
                            },
                        )
                        .padding(horizontal = 6.dp, vertical = 8.dp)
                        .testTag("vela-font-scale-$idx"),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(
                        text = opt.label,
                        style = MikaType.Caption.copy(fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium),
                        color = if (selected) c.ink else c.ink2,
                        maxLines = 2,
                        textAlign = TextAlign.Center,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = opt.percentText,
                        style = MikaType.Micro,
                        color = if (selected) c.accentInk else c.ink3,
                        maxLines = 1,
                    )
                }
            }
        }

        val toggleSlowVoice: (Boolean) -> Unit = { enabled ->
            elderVoice = enabled
            flags.setElderClearVoice(enabled)
            if (enabled) {
                app?.voiceSettings?.setEnabled(true)
                app?.voiceSettings?.setSpeed(0.85f)
                app?.voiceSettings?.setAutoRead(true)
                speaker.speak(
                    text = "Đã bật chế độ đọc chậm, rõ ràng cho người lớn tuổi. Vela sẽ tự động đọc to câu trả lời.",
                    forceRate = 0.85f,
                )
            } else {
                app?.voiceSettings?.setSpeed(1.0f)
                speaker.speak(
                    text = "Đã chuyển về tốc độ đọc bình thường.",
                    forceRate = 1.0f,
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(c.fill)
                .toggleable(
                    value = elderVoice,
                    role = Role.Switch,
                    onValueChange = toggleSlowVoice,
                )
                .padding(horizontal = 14.dp, vertical = 10.dp)
                .testTag("vela-elder-clear-voice-toggle"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(MikaIcons.Sound, contentDescription = null, modifier = Modifier.size(20.dp), tint = if (elderVoice) c.accentVivid else c.ink2)
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Đọc chậm, rõ cho người lớn tuổi",
                    style = MikaType.BodyStrong,
                    color = c.ink,
                )
                Text(
                    text = if (elderVoice) "Đang bật tốc độ 0.85x và tự động đọc to" else "Tốc độ hiện tại ${formatSpeedLabel(liveSpeed)}",
                    style = MikaType.Caption,
                    color = c.ink2,
                )
            }
            MikaSwitch(
                checked = elderVoice,
                onCheckedChange = null,
            )
        }
    }
}

internal fun formatSpeedLabel(speed: Float): String =
    String.format(Locale.US, "%.2f", speed).trimEnd('0').trimEnd('.') + "x"

// ---------- Battery, Time & Clipboard Utilities ----------

fun readVelaTimeAndBatterySummary(context: Context): String {
    val now = LocalTime.now()
    val timePart = if (now.minute == 0) {
        "Bây giờ là ${now.hour} giờ đúng"
    } else {
        "Bây giờ là ${now.hour} giờ ${now.minute} phút"
    }

    val bm = context.getSystemService(BatteryManager::class.java)
    val sticky = runCatching { context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) }.getOrNull()
    val levelFromProp = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)?.takeIf { it in 1..100 }
    val levelFromIntent = sticky?.let { intent ->
        val lvl = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        if (lvl >= 0 && scale > 0) (lvl * 100) / scale else null
    }
    val percent = levelFromProp ?: levelFromIntent
    val status = sticky?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
    val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL

    val batteryPart = when {
        percent != null && charging -> "Pin điện thoại còn $percent phần trăm, đang cắm sạc."
        percent != null && percent <= 20 -> "Pin điện thoại còn $percent phần trăm, bạn nhớ sạc pin sớm nhé."
        percent != null -> "Pin điện thoại còn $percent phần trăm."
        else -> "Pin điện thoại đang hoạt động bình thường."
    }
    return "$timePart. $batteryPart"
}

fun readVelaClipboardText(context: Context): String? {
    val cm = context.getSystemService(ClipboardManager::class.java) ?: return null
    val clip = runCatching { cm.primaryClip }.getOrNull() ?: return null
    if (clip.itemCount <= 0) return null
    for (i in 0 until clip.itemCount) {
        val text = clip.getItemAt(i)?.coerceToText(context)?.toString()?.trim()
        if (!text.isNullOrEmpty()) return text
    }
    return null
}

// ---------- Shared Sheet Chrome ----------

@Composable
internal fun VelaSheetDragHandle() {
    val c = MikaTheme.colors
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 12.dp, bottom = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .width(36.dp)
                .height(4.dp)
                .clip(CircleShape)
                .background(c.accentVivid),
        )
    }
}

@Composable
internal fun VelaSheetCloseButton(
    onClick: () -> Unit,
    label: String = "Đóng",
) {
    val c = MikaTheme.colors
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .background(c.fill)
            .clickable(role = Role.Button, onClickLabel = label, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(MikaIcons.Close, contentDescription = label, modifier = Modifier.size(18.dp), tint = c.ink2)
    }
}

@Composable
internal fun VelaCompactActionPill(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = MikaTheme.colors
    Row(
        modifier = modifier
            .heightIn(min = 50.dp)
            .pressScale()
            .velaElevatedCard(c, RoundedCornerShape(14.dp))
            .clip(RoundedCornerShape(14.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp), tint = c.accentVivid)
        Text(
            text = label,
            style = MikaType.Label.copy(fontWeight = FontWeight.SemiBold),
            color = c.ink,
            maxLines = 2,
            textAlign = TextAlign.Center,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
