package com.wangzan101.mika.chat.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imeAnimationTarget
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wangzan101.mika.MikaApp
import com.wangzan101.mika.settings.FeatureFlags
import com.wangzan101.mika.settings.RecommendedTask
import com.wangzan101.mika.ui.components.VelaAcousticVoiceCore
import com.wangzan101.mika.ui.components.VelaMicroTickTelemetryCard
import com.wangzan101.mika.ui.components.VelaScenarioQuickSetupCard
import com.wangzan101.mika.ui.components.VelaSegmentOption
import com.wangzan101.mika.ui.components.VelaSegmentedPillBar
import com.wangzan101.mika.ui.components.VelaSetupStep
import com.wangzan101.mika.ui.components.pressScale
import com.wangzan101.mika.ui.components.velaElevatedCard
import com.wangzan101.mika.ui.theme.MikaIcons
import com.wangzan101.mika.ui.theme.MikaMotion
import com.wangzan101.mika.ui.theme.MikaShapes
import com.wangzan101.mika.ui.theme.MikaTheme
import com.wangzan101.mika.ui.theme.MikaType
import com.wangzan101.mika.velahub.callscam.VelaCallScamGuardian
import com.wangzan101.mika.velahub.ui.VelaCallScamSheet
import com.wangzan101.mika.velahub.ui.VelaElderReadabilityCard
import com.wangzan101.mika.velahub.ui.VelaFamilyCallSheet
import com.wangzan101.mika.velahub.ui.VelaFamilyContact
import com.wangzan101.mika.velahub.ui.VelaFamilyContactStore
import com.wangzan101.mika.velahub.ui.VelaHandsFreeScreen
import com.wangzan101.mika.velahub.ui.VelaMedicineAlarmSheet
import com.wangzan101.mika.velahub.ui.VelaQuickLaunchers
import com.wangzan101.mika.velahub.ui.VelaScamShieldSheet
import com.wangzan101.mika.velahub.ui.VelaScreenTorchDialog
import com.wangzan101.mika.velahub.ui.VelaSheetDragHandle
import com.wangzan101.mika.velahub.ui.VelaSkydiveScreen
import com.wangzan101.mika.velahub.ui.dialVelaFamilyContact
import com.wangzan101.mika.velahub.ui.dispatchVelaAlarm
import com.wangzan101.mika.velahub.ui.formatSpeedLabel
import com.wangzan101.mika.velahub.ui.rememberVelaSpeaker
import com.wangzan101.mika.velahub.ui.rememberVelaTorchController
import com.wangzan101.mika.voice.HoldToTalk
import com.wangzan101.mika.voice.model.SttSelectionController
import com.wangzan101.mika.voice.model.TtsSelectionController
import com.wangzan101.mika.voice.model.VoiceModelEnvironment
import com.wangzan101.mika.voice.ui.VoiceHold
import com.wangzan101.mika.voice.ui.voiceState
import java.time.LocalTime
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val VELA_HUB_PREFS = "vela_hub"
private const val KEY_HUB_MODE = "hub_mode"
private const val VOLUME_CHANGED_ACTION = "android.media.VOLUME_CHANGED_ACTION"

@Volatile
private var cachedHubMode: Int? = null

@Volatile
private var cachedFamilyContactLoaded: Boolean = false

@Volatile
private var cachedFamilyContact: VelaFamilyContact? = null

private data class VelaPromptSuggestion(
    val title: String,
    val subtitle: String,
    val prompt: String,
    val icon: ImageVector,
    val sendImmediately: Boolean = false,
)

private val VelaChatSuggestions = listOf(
    VelaPromptSuggestion(
        title = "Hỏi giờ và mức pin hiện tại",
        subtitle = "Phản xạ tức thì dưới 50 ms, không cần mạng",
        prompt = "Mấy giờ rồi",
        icon = MikaIcons.Clock,
        sendImmediately = true,
    ),
    VelaPromptSuggestion(
        title = "Đặt báo thức 7 giờ sáng uống thuốc",
        subtitle = "Tự đặt ngay vào ứng dụng Đồng hồ trên máy",
        prompt = "Đặt báo thức 7 giờ sáng",
        icon = MikaIcons.Alarm,
        sendImmediately = true,
    ),
    VelaPromptSuggestion(
        title = "Bật đèn pin chiếu sáng",
        subtitle = "Bật đèn sau máy hoặc đèn sáng màn hình",
        prompt = "Bật đèn pin",
        icon = MikaIcons.Sun,
        sendImmediately = true,
    ),
    VelaPromptSuggestion(
        title = "Mở YouTube xem tin tức thời sự",
        subtitle = "Mở nhanh ứng dụng hoặc trang web YouTube",
        prompt = "Mở YouTube",
        icon = MikaIcons.Play,
        sendImmediately = true,
    ),
)

/**
 * Vela Smoked Obsidian Tactile Voice Hub: replaces the legacy 60fps idle nebula with a grounded,
 * elder-friendly and hands-free Vietnamese home screen built around real device controls.
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
internal fun EmptyState(
    conversation: String?,
    modifier: Modifier = Modifier,
    reduceMotion: Boolean = false,
    fieldFocused: Boolean = false,
    onPick: (RecommendedTask) -> Unit,
    voiceHold: VoiceHold? = null,
    isSpeaking: Boolean = false,
    onStopSpeaking: () -> Unit = {},
    onOpenVoiceSettings: () -> Unit = {},
    onSendDirect: ((String) -> Unit)? = null,
) {
    val baseDensity = LocalDensity.current
    val context = LocalContext.current
    val appContext = context.applicationContext
    val app = appContext as? MikaApp
    val flags = remember(context) { FeatureFlags.get(context) }
    val coroutineScope = rememberCoroutineScope()

    var selectedSegment by rememberSaveable { mutableIntStateOf((cachedHubMode ?: 0).coerceIn(0, 1)) }
    var userChangedSegment by remember { mutableStateOf(false) }

    var showScamShield by rememberSaveable { mutableStateOf(false) }
    var showCallScamShield by remember { mutableStateOf(false) }
    var showSkydive by remember { mutableStateOf(false) }
    var showHandsFree by rememberSaveable { mutableStateOf(false) }
    var showMedicineAlarm by rememberSaveable { mutableStateOf(false) }
    var showFamilyCall by rememberSaveable { mutableStateOf(false) }
    var showNightScenario by rememberSaveable { mutableStateOf(false) }

    var familyContact by remember { mutableStateOf(cachedFamilyContact) }

    LaunchedEffect(appContext) {
        withContext(Dispatchers.IO) {
            VelaCallScamGuardian.get(appContext)
            if (cachedHubMode == null) {
                val mode = appContext
                    .getSharedPreferences(VELA_HUB_PREFS, Context.MODE_PRIVATE)
                    .getInt(KEY_HUB_MODE, 0)
                    .coerceIn(0, 1)
                cachedHubMode = mode
                withContext(Dispatchers.Main) {
                    if (!userChangedSegment) {
                        selectedSegment = mode
                    }
                }
            }
            if (!cachedFamilyContactLoaded) {
                val loaded = VelaFamilyContactStore.load(appContext)
                cachedFamilyContact = loaded
                cachedFamilyContactLoaded = true
                withContext(Dispatchers.Main) {
                    familyContact = loaded
                }
            }
        }
    }

    fun selectHubMode(idx: Int) {
        val clamped = idx.coerceIn(0, 1)
        userChangedSegment = true
        selectedSegment = clamped
        cachedHubMode = clamped
        coroutineScope.launch(Dispatchers.IO) {
            appContext
                .getSharedPreferences(VELA_HUB_PREFS, Context.MODE_PRIVATE)
                .edit()
                .putInt(KEY_HUB_MODE, clamped)
                .apply()
        }
    }

    val speaker = rememberVelaSpeaker()
    val torch = rememberVelaTorchController()

    fun refreshFamilyContactAsync() {
        coroutineScope.launch {
            val loaded = withContext(Dispatchers.IO) {
                VelaFamilyContactStore.load(appContext)
            }
            cachedFamilyContact = loaded
            cachedFamilyContactLoaded = true
            familyContact = loaded
        }
    }

    fun handleFamilyCallClick() {
        val current = familyContact
        if (cachedFamilyContactLoaded && current != null) {
            dialVelaFamilyContact(context, current, speaker)
            return
        }
        coroutineScope.launch {
            val saved = withContext(Dispatchers.IO) {
                VelaFamilyContactStore.load(appContext)
            }
            cachedFamilyContact = saved
            cachedFamilyContactLoaded = true
            familyContact = saved
            if (saved != null) dialVelaFamilyContact(context, saved, speaker)
            else showFamilyCall = true
        }
    }

    // Live AudioManager.STREAM_MUSIC binding for the 64.dp tactile fill-bar volume slider
    val audioManager = remember(context) { context.getSystemService(AudioManager::class.java) }
    val maxMusicVol = remember(audioManager) { (audioManager?.getStreamMaxVolume(AudioManager.STREAM_MUSIC) ?: 15).coerceAtLeast(1) }
    fun readCurrentVolumePercent(): Int {
        val cur = audioManager?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: (maxMusicVol / 2)
        return ((cur * 100f) / maxMusicVol).roundToInt().coerceIn(0, 100)
    }
    var volumePercent by remember { mutableIntStateOf(readCurrentVolumePercent()) }

    DisposableEffect(context, audioManager) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                volumePercent = readCurrentVolumePercent()
            }
        }
        runCatching {
            context.registerReceiver(receiver, IntentFilter(VOLUME_CHANGED_ACTION))
        }
        onDispose {
            runCatching { context.unregisterReceiver(receiver) }
        }
    }

    fun applyVolumePercent(targetPercent: Int) {
        val clamped = targetPercent.coerceIn(0, 100)
        volumePercent = clamped
        val targetIndex = ((clamped / 100f) * maxMusicVol).roundToInt().coerceIn(0, maxMusicVol)
        runCatching { audioManager?.setStreamVolume(AudioManager.STREAM_MUSIC, targetIndex, 0) }
    }

    // Live VoiceHold & TTS status
    val holdState = voiceState(voiceHold)
    val listeningState = holdState as? HoldToTalk.State.Listening
    val isListening = listeningState != null
    val isConverting = holdState is HoldToTalk.State.Converting
    val activeSpeaking = isSpeaking || speaker.localSpeaking

    val voiceStatusLabel = when {
        listeningState != null -> {
            val heard = (listeningState.stable + listeningState.tail).trim()
            heard.ifEmpty { "Đang nghe bạn nói... Nói xong tự gửi" }
        }
        isConverting -> "Đang nhận diện câu nói tiếng Việt..."
        activeSpeaking -> "Vela đang đọc câu trả lời · Chạm để dừng"
        else -> "Chạm nút nguồn để nói chuyện tiếng Việt"
    }

    // Live Voice Telemetry from VoiceModelEnvironment + VoiceSettings
    val voiceSettingsState = app?.voiceSettings?.state?.collectAsState()
    val voiceSpeed = voiceSettingsState?.value?.speed ?: if (flags.elderClearVoice()) 0.85f else 1.0f
    val autoReadEnabled = voiceSettingsState?.value?.autoRead == true
    val voiceEnv = remember(context) { runCatching { VoiceModelEnvironment.get(context) }.getOrNull() }
    val catalogState = voiceEnv?.catalog?.state?.collectAsState()
    val activeVoiceLabel = remember(catalogState?.value, voiceSettingsState?.value) {
        val snap = catalogState?.value
        if (snap != null && snap.error == null) {
            val sttRef = (snap.selections.stt as? com.wangzan101.mika.voice.model.SttSelection.Model)?.ref
            val ttsRef = snap.selections.tts
            val sttName = sttRef?.let { ref ->
                snap.models.firstOrNull { it.serviceId == ref.serviceId && it.id == ref.modelId }
                    ?.takeIf { it.id != SttSelectionController.SYSTEM_STT_MODEL.id }
                    ?.displayName
            }
            val ttsName = ttsRef?.let { ref ->
                snap.models.firstOrNull { it.serviceId == ref.serviceId && it.id == ref.modelId }
                    ?.takeIf { it.id != TtsSelectionController.SYSTEM_TTS_MODEL.id }
                    ?.displayName
            }
            when {
                !sttName.isNullOrBlank() && !ttsName.isNullOrBlank() -> "$sttName · $ttsName"
                !ttsName.isNullOrBlank() -> ttsName
                !sttName.isNullOrBlank() -> "$sttName · Đọc máy"
                else -> "Giọng đọc máy"
            }
        } else {
            voiceSettingsState?.value?.choice?.model?.takeIf { it.isNotBlank() } ?: "Giọng đọc máy"
        }
    }

    val imeTarget = WindowInsets.imeAnimationTarget
    val keyboardStaying by remember(imeTarget, baseDensity) {
        derivedStateOf { imeTarget.getBottom(baseDensity) > 0 }
    }
    val keyboardActive = fieldFocused && keyboardStaying
    val contentAlpha = animateFloatAsState(
        targetValue = if (keyboardActive) 0.45f else 1f,
        animationSpec = if (reduceMotion) snap() else tween(260, easing = MikaMotion.Decelerate),
        label = "hub-keyboard-dim",
    )

    val hour = remember(conversation) { LocalTime.now().hour }
    val segmentOptions = remember {
        listOf(
            VelaSegmentOption("Đơn giản", MikaIcons.Heart, "vela-mode-simple"),
            VelaSegmentOption("Trò chuyện", MikaIcons.Chats, "vela-mode-chat"),
            VelaSegmentOption("Rảnh tay", MikaIcons.Handset, "vela-mode-handsfree"),
        )
    }

    val c = MikaTheme.colors
    Box(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer { alpha = contentAlpha.value }
            .testTag("vela-voice-hub"),
        contentAlignment = Alignment.TopCenter,
    ) {
        Box(
            modifier = Modifier
                .widthIn(max = 580.dp)
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            val narrowColumns = LocalConfiguration.current.screenWidthDp < 360 || LocalDensity.current.fontScale >= 1.3f

            Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    // 1. Top Segmented Mode Bar: Đơn giản | Trò chuyện | Rảnh tay
                    VelaSegmentedPillBar(
                        options = segmentOptions,
                        selectedIndex = selectedSegment,
                        onSelect = { idx ->
                            if (idx == 2) {
                                showHandsFree = true
                            } else {
                                selectHubMode(idx)
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )

                    // Greeting Header
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = ChatCopy.greeting(hour),
                            style = EmptyGreeting,
                            color = c.ink,
                            textAlign = TextAlign.Center,
                        )
                        Text(
                            text = if (selectedSegment == 0) {
                                "Trợ lý giọng nói tiếng Việt rõ ràng, an toàn cho cả gia đình"
                            } else {
                                "Ra lệnh giọng nói tức thì hoặc giao việc cho Vela xử lý"
                            },
                            modifier = Modifier.padding(top = 4.dp),
                            style = MikaType.Caption,
                            color = c.ink2,
                            textAlign = TextAlign.Center,
                        )
                    }

                    // 2. Hero Acoustic Voice Core (64.dp mic power button + 64.dp live volume fill slider)
                    VelaAcousticVoiceCore(
                        listening = isListening,
                        speaking = activeSpeaking,
                        statusLabel = voiceStatusLabel,
                        volumePercent = volumePercent,
                        onToggleListen = {
                            when {
                                activeSpeaking -> {
                                    onStopSpeaking()
                                    speaker.stop()
                                }
                                voiceHold != null -> {
                                    voiceHold.onMicTap()
                                }
                                else -> {
                                    speaker.speak("Bạn hãy chọn dịch vụ nhận giọng nói trong phần Cài đặt để bắt đầu nói chuyện.")
                                    onOpenVoiceSettings()
                                }
                            }
                        },
                        onVolumeChange = { pct -> applyVolumePercent(pct) },
                        modifier = Modifier.fillMaxWidth().testTag("vela-acoustic-core"),
                    )

                    if (selectedSegment == 0) {
                        // Priority Cards surfaced directly below the voice core in Đơn giản mode
                        VelaPriorityFeatureCard(
                            icon = MikaIcons.Handset,
                            title = "Chống Lừa đảo Cuộc gọi & Zalo",
                            subtitle = "Bắt bài giả Công an, ép giữ bí mật, chia sẻ màn hình VNeID, khóa mở Ngân hàng khi đang gọi",
                            tag = "vela-card-call-scam",
                            onClick = { showCallScamShield = true },
                        )

                        VelaPriorityFeatureCard(
                            icon = MikaIcons.TouchControl,
                            title = "Vela Skydive · Cầm tay Chỉ việc",
                            subtitle = "Nhìn màn hình trực tiếp 60fps, khoanh vòng chỉ nút bấm hoặc làm thay vừa nói vừa chạy",
                            tag = "vela-card-skydive",
                            onClick = { showSkydive = true },
                        )
                    }

                    // 3. 2-Column Micro-Tick Telemetry Row (Real live system state)
                    val friendlyVoiceSubtitle = if (selectedSegment == 0 && activeVoiceLabel.contains("PhoWhisper")) {
                        "Nghe & đọc rõ tiếng Việt"
                    } else {
                        activeVoiceLabel
                    }
                    if (narrowColumns) {
                        VelaMicroTickTelemetryCard(
                            icon = MikaIcons.Clock,
                            title = "Phản xạ Việt",
                            subtitle = "Trả lời tức thì",
                            progress = 0.94f,
                            minLabel = "Tại máy",
                            valueLabel = "Sẵn sàng",
                            onExpand = { selectHubMode(1) },
                            expandLabel = "Xem câu lệnh phản xạ tiếng Việt",
                            modifier = Modifier.fillMaxWidth().testTag("vela-telemetry-reflex"),
                        )
                        VelaMicroTickTelemetryCard(
                            icon = MikaIcons.Sound,
                            title = "Giọng nói Việt",
                            subtitle = friendlyVoiceSubtitle,
                            progress = (voiceSpeed / 1.4f).coerceIn(0.25f, 1f),
                            minLabel = if (autoReadEnabled) "Tự đọc: Bật" else "Tự đọc: Tắt",
                            valueLabel = formatSpeedLabel(voiceSpeed),
                            onExpand = onOpenVoiceSettings,
                            expandLabel = "Mở cài đặt giọng nói",
                            modifier = Modifier.fillMaxWidth().testTag("vela-telemetry-voice"),
                        )
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            VelaMicroTickTelemetryCard(
                                icon = MikaIcons.Clock,
                                title = "Phản xạ Việt",
                                subtitle = "Trả lời tức thì",
                                progress = 0.94f,
                                minLabel = "Tại máy",
                                valueLabel = "Sẵn sàng",
                                onExpand = { selectHubMode(1) },
                                expandLabel = "Xem câu lệnh phản xạ tiếng Việt",
                                modifier = Modifier.weight(1f).testTag("vela-telemetry-reflex"),
                            )
                            VelaMicroTickTelemetryCard(
                                icon = MikaIcons.Sound,
                                title = "Giọng nói Việt",
                                subtitle = friendlyVoiceSubtitle,
                                progress = (voiceSpeed / 1.4f).coerceIn(0.25f, 1f),
                                minLabel = if (autoReadEnabled) "Tự đọc: Bật" else "Tự đọc: Tắt",
                                valueLabel = formatSpeedLabel(voiceSpeed),
                                onExpand = onOpenVoiceSettings,
                                expandLabel = "Mở cài đặt giọng nói",
                                modifier = Modifier.weight(1f).testTag("vela-telemetry-voice"),
                            )
                        }
                    }

                    if (selectedSegment == 0) {
                        // --- ĐƠN GIẢN (ELDER & NON-TECH-SAVVY HOME) ---
                        // Flagship Full-Width Card: Anti-Scam Shield (hierarchical emphasis per Antislop R-14)
                        VelaFlagshipScamCard(
                            onClick = { showScamShield = true },
                        )

                        // 2x2 Tactile Daily Life Cards
                        if (narrowColumns) {
                            VelaLifeActionCard(
                                icon = MikaIcons.Handset,
                                title = "Lái xe Rảnh tay",
                                subtitle = "Màn hình luôn sáng, nút chữ lớn",
                                tag = "vela-card-handsfree",
                                onClick = { showHandsFree = true },
                            )
                            VelaLifeActionCard(
                                icon = MikaIcons.Alarm,
                                title = "Nhắc thuốc & Bếp",
                                subtitle = "7:00, 11:30, 20:00, 15 phút",
                                tag = "vela-card-alarm",
                                onClick = { showMedicineAlarm = true },
                            )
                            VelaLifeActionCard(
                                icon = MikaIcons.Person,
                                title = "Gọi người thân",
                                subtitle = familyContact?.let { "${it.name} · Chạm để gọi" } ?: "Lưu số gọi 1 chạm",
                                tag = "vela-card-family",
                                trailingActionLabel = if (familyContact != null) "Đổi" else null,
                                onTrailingAction = if (familyContact != null) ({ showFamilyCall = true }) else null,
                                onClick = { handleFamilyCallClick() },
                            )
                            VelaLifeActionCard(
                                icon = MikaIcons.Sun,
                                title = if (torch.isAnyTorchOn) "Tắt Đèn pin" else "Bật Đèn pin",
                                subtitle = if (torch.isAnyTorchOn) "Đèn đang chiếu sáng" else "Đèn sau hoặc màn hình",
                                tag = "vela-card-torch",
                                active = torch.isAnyTorchOn,
                                onClick = { torch.toggle(speaker) },
                            )
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                VelaLifeActionCard(
                                    icon = MikaIcons.Handset,
                                    title = "Lái xe Rảnh tay",
                                    subtitle = "Luôn sáng, nút chữ lớn",
                                    tag = "vela-card-handsfree",
                                    onClick = { showHandsFree = true },
                                    modifier = Modifier.weight(1f),
                                )
                                VelaLifeActionCard(
                                    icon = MikaIcons.Alarm,
                                    title = "Nhắc thuốc & Bếp",
                                    subtitle = "7:00 · 11:30 · 20:00",
                                    tag = "vela-card-alarm",
                                    onClick = { showMedicineAlarm = true },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                VelaLifeActionCard(
                                    icon = MikaIcons.Person,
                                    title = "Gọi người thân",
                                    subtitle = familyContact?.name ?: "Lưu số gọi 1 chạm",
                                    tag = "vela-card-family",
                                    trailingActionLabel = if (familyContact != null) "Đổi" else null,
                                    onTrailingAction = if (familyContact != null) ({ showFamilyCall = true }) else null,
                                    onClick = { handleFamilyCallClick() },
                                    modifier = Modifier.weight(1f),
                                )
                                VelaLifeActionCard(
                                    icon = MikaIcons.Sun,
                                    title = if (torch.isAnyTorchOn) "Tắt Đèn pin" else "Bật Đèn pin",
                                    subtitle = if (torch.isAnyTorchOn) "Đang chiếu sáng" else "Đèn flash / màn hình",
                                    tag = "vela-card-torch",
                                    active = torch.isAnyTorchOn,
                                    onClick = { torch.toggle(speaker) },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }

                        // Quick Vietnamese App & Media Launchers
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .velaElevatedCard(c, MikaShapes.Card)
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = "Mở nhanh ứng dụng quen thuộc",
                                style = MikaType.Label.copy(fontWeight = FontWeight.SemiBold),
                                color = c.ink2,
                            )
                            if (narrowColumns) {
                                VelaQuickAppChip(
                                    label = "Zalo",
                                    icon = MikaIcons.Message,
                                    tag = "vela-launch-zalo",
                                    modifier = Modifier.fillMaxWidth(),
                                    onClick = { VelaQuickLaunchers.openZalo(context, speaker) },
                                )
                                VelaQuickAppChip(
                                    label = "YouTube",
                                    icon = MikaIcons.Play,
                                    tag = "vela-launch-youtube",
                                    modifier = Modifier.fillMaxWidth(),
                                    onClick = { VelaQuickLaunchers.openYouTube(context, speaker) },
                                )
                                VelaQuickAppChip(
                                    label = "Bản đồ",
                                    icon = MikaIcons.Route,
                                    tag = "vela-launch-maps",
                                    modifier = Modifier.fillMaxWidth(),
                                    onClick = { VelaQuickLaunchers.openMaps(context, speaker) },
                                )
                                VelaQuickAppChip(
                                    label = "Wi-Fi",
                                    icon = MikaIcons.Globe,
                                    tag = "vela-launch-wifi",
                                    modifier = Modifier.fillMaxWidth(),
                                    onClick = { VelaQuickLaunchers.openWifiSettings(context, speaker) },
                                )
                            } else {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    VelaQuickAppChip(
                                        label = "Zalo",
                                        icon = MikaIcons.Message,
                                        tag = "vela-launch-zalo",
                                        modifier = Modifier.weight(1f),
                                        onClick = { VelaQuickLaunchers.openZalo(context, speaker) },
                                    )
                                    VelaQuickAppChip(
                                        label = "YouTube",
                                        icon = MikaIcons.Play,
                                        tag = "vela-launch-youtube",
                                        modifier = Modifier.weight(1f),
                                        onClick = { VelaQuickLaunchers.openYouTube(context, speaker) },
                                    )
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    VelaQuickAppChip(
                                        label = "Bản đồ",
                                        icon = MikaIcons.Route,
                                        tag = "vela-launch-maps",
                                        modifier = Modifier.weight(1f),
                                        onClick = { VelaQuickLaunchers.openMaps(context, speaker) },
                                    )
                                    VelaQuickAppChip(
                                        label = "Wi-Fi",
                                        icon = MikaIcons.Globe,
                                        tag = "vela-launch-wifi",
                                        modifier = Modifier.weight(1f),
                                        onClick = { VelaQuickLaunchers.openWifiSettings(context, speaker) },
                                    )
                                }
                            }
                        }

                        // Elder Readability & Clear Voice Card
                        VelaElderReadabilityCard(
                            speaker = speaker,
                        )

                        // Night Scenario Trigger Card -> Opens VelaScenarioQuickSetupCard Sheet
                        VelaScenarioEntryCard(
                            onClick = { showNightScenario = true },
                        )
                    } else {
                        // --- TRÒ CHUYỆN (COMPACT CONVERSATIONAL STAGE + VIETNAMESE SUGGESTIONS) ---
                        if (narrowColumns) {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                VelaQuickAppChip(
                                    label = "Kiểm tra lừa đảo",
                                    icon = MikaIcons.Shield,
                                    tag = "vela-chat-scam-btn",
                                    modifier = Modifier.fillMaxWidth(),
                                    onClick = { showScamShield = true },
                                )
                                VelaQuickAppChip(
                                    label = "Chống gọi & Zalo",
                                    icon = MikaIcons.Handset,
                                    tag = "vela-chat-call-scam-btn",
                                    modifier = Modifier.fillMaxWidth(),
                                    onClick = { showCallScamShield = true },
                                )
                                VelaQuickAppChip(
                                    label = "Skydive · Chỉ dẫn",
                                    icon = MikaIcons.TouchControl,
                                    tag = "vela-chat-skydive-btn",
                                    modifier = Modifier.fillMaxWidth(),
                                    onClick = { showSkydive = true },
                                )
                                VelaQuickAppChip(
                                    label = "Chế độ Buổi tối",
                                    icon = MikaIcons.Moon,
                                    tag = "vela-chat-night-btn",
                                    modifier = Modifier.fillMaxWidth(),
                                    onClick = { showNightScenario = true },
                                )
                            }
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                VelaQuickAppChip(
                                    label = "Kiểm tra lừa đảo",
                                    icon = MikaIcons.Shield,
                                    tag = "vela-chat-scam-btn",
                                    modifier = Modifier.weight(1f),
                                    onClick = { showScamShield = true },
                                )
                                VelaQuickAppChip(
                                    label = "Chống gọi & Zalo",
                                    icon = MikaIcons.Handset,
                                    tag = "vela-chat-call-scam-btn",
                                    modifier = Modifier.weight(1f),
                                    onClick = { showCallScamShield = true },
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                VelaQuickAppChip(
                                    label = "Skydive · Chỉ dẫn",
                                    icon = MikaIcons.TouchControl,
                                    tag = "vela-chat-skydive-btn",
                                    modifier = Modifier.weight(1f),
                                    onClick = { showSkydive = true },
                                )
                                VelaQuickAppChip(
                                    label = "Chế độ Buổi tối",
                                    icon = MikaIcons.Moon,
                                    tag = "vela-chat-night-btn",
                                    modifier = Modifier.weight(1f),
                                    onClick = { showNightScenario = true },
                                )
                            }
                        }

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .velaElevatedCard(c, MikaShapes.Card)
                                .padding(vertical = 6.dp),
                        ) {
                            Text(
                                text = "Câu lệnh tiếng Việt gợi ý",
                                style = MikaType.Label.copy(fontWeight = FontWeight.SemiBold),
                                color = c.ink2,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                            )
                            VelaChatSuggestions.forEachIndexed { index, item ->
                                if (index > 0) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(start = 52.dp)
                                            .height(0.5.dp)
                                            .background(c.hair),
                                    )
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 56.dp)
                                        .clickable(role = Role.Button) {
                                            if (item.sendImmediately && onSendDirect != null) {
                                                onSendDirect(item.prompt)
                                            } else {
                                                onPick(RecommendedTask(id = "vela-sug-$index", title = item.title, prompt = item.prompt))
                                            }
                                        }
                                        .padding(horizontal = 16.dp, vertical = 10.dp)
                                        .testTag("vela-suggestion-$index"),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(34.dp)
                                            .background(c.fill, RoundedCornerShape(10.dp)),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(item.icon, contentDescription = null, modifier = Modifier.size(18.dp), tint = c.ink2)
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(item.title, style = MikaType.BodyStrong, color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(item.subtitle, style = MikaType.Caption, color = c.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    Icon(MikaIcons.Chevron, contentDescription = null, modifier = Modifier.size(16.dp), tint = c.ink3)
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                }
            }
        }

    // --- Interactive Overlays & Bottom Sheets ---
    VelaScreenTorchDialog(
        visible = torch.screenTorchOpen,
        onDismiss = { torch.closeScreenTorch(speaker) },
    )

    if (showScamShield) {
        VelaScamShieldSheet(
            onDismiss = {
                showScamShield = false
                refreshFamilyContactAsync()
            },
            speaker = speaker,
            onAskAi = onSendDirect ?: { prompt ->
                onPick(RecommendedTask(id = "scam-deep", title = "Phân tích lừa đảo", prompt = prompt))
            },
            onSwitchToCallShield = {
                showScamShield = false
                showCallScamShield = true
            },
        )
    }

    if (showCallScamShield) {
        VelaCallScamSheet(
            onDismiss = {
                showCallScamShield = false
                refreshFamilyContactAsync()
            },
            speaker = speaker,
        )
    }

    VelaSkydiveScreen(
        visible = showSkydive,
        onDismiss = { showSkydive = false },
        speaker = speaker,
    )

    VelaHandsFreeScreen(
        visible = showHandsFree,
        onDismiss = {
            showHandsFree = false
            refreshFamilyContactAsync()
        },
        voiceHold = voiceHold,
        speaker = speaker,
        onOpenScamShield = {
            showHandsFree = false
            showScamShield = true
        },
        onOpenVoiceSettings = onOpenVoiceSettings,
    )

    if (showMedicineAlarm) {
        VelaMedicineAlarmSheet(
            onDismiss = { showMedicineAlarm = false },
            speaker = speaker,
        )
    }

    if (showFamilyCall) {
        VelaFamilyCallSheet(
            onDismiss = { showFamilyCall = false },
            onSavedAndCalled = { saved ->
                cachedFamilyContact = saved
                cachedFamilyContactLoaded = true
                familyContact = saved
                showFamilyCall = false
            },
            speaker = speaker,
        )
    }

    if (showNightScenario) {
        val c = MikaTheme.colors
        ModalBottomSheet(
            onDismissRequest = { showNightScenario = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = if (c.isDark) Color(0xFF1A1D22) else c.surface,
            dragHandle = { VelaSheetDragHandle() },
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
                    .testTag("vela-night-scenario-sheet"),
            ) {
                VelaScenarioQuickSetupCard(
                    heroIcon = MikaIcons.Moon,
                    title = "Tối Ưu Điện Thoại Buổi Tối",
                    description = "Chế độ buổi tối giúp hạ âm lượng dịu nhẹ cho giấc ngủ, bật sẵn giọng đọc chậm rõ ràng và đặt chuông nhắc uống thuốc lúc 7 giờ sáng mai.",
                    setupHeading = "Thiết lập đề xuất:",
                    steps = listOf(
                        VelaSetupStep(
                            icon = MikaIcons.Sound,
                            text = "Đưa âm lượng loa về mức êm dịu 25% để tránh giật mình ban đêm",
                        ),
                        VelaSetupStep(
                            icon = MikaIcons.Eye,
                            text = "Bật giọng đọc chậm 0.85x và tự động đọc to thông báo quan trọng",
                        ),
                        VelaSetupStep(
                            icon = MikaIcons.Alarm,
                            text = "Đặt sẵn lịch nhắc 7:00 sáng mai trong ứng dụng Đồng hồ",
                        ),
                    ),
                    ctaText = "Bật chế độ",
                    onActivate = {
                        applyVolumePercent(25)
                        flags.setElderClearVoice(true)
                        app?.voiceSettings?.setEnabled(true)
                        app?.voiceSettings?.setSpeed(0.85f)
                        app?.voiceSettings?.setAutoRead(true)
                        dispatchVelaAlarm(
                            context = context,
                            hour = 7,
                            minute = 0,
                            message = "Chào buổi sáng và nhắc uống thuốc",
                            speaker = null,
                        )
                        showNightScenario = false
                        speaker.speak(
                            text = "Đã bật chế độ buổi tối, hạ âm lượng về 25 phần trăm và đặt nhắc 7 giờ sáng mai.",
                            forceRate = 0.85f,
                        )
                    },
                    onClose = { showNightScenario = false },
                    closeLabel = "Đóng chế độ buổi tối",
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun VelaFlagshipScamCard(
    onClick: () -> Unit,
) {
    VelaPriorityFeatureCard(
        icon = MikaIcons.Shield,
        title = "Kiểm tra Tin nhắn Lừa đảo",
        subtitle = "Dán 1 chạm phát hiện Công an giả, VNeID, link .apk, khóa thẻ OTP",
        tag = "vela-card-scam-shield",
        onClick = onClick,
    )
}

@Composable
private fun VelaPriorityFeatureCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    tag: String,
    onClick: () -> Unit,
) {
    val c = MikaTheme.colors
    val shape = RoundedCornerShape(22.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 76.dp)
            .pressScale()
            .velaElevatedCard(c, shape)
            .border(1.dp, c.accentVivid.copy(alpha = 0.45f), shape)
            .clip(shape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .background(c.accentSoft, RoundedCornerShape(15.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(25.dp), tint = c.accentInk)
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = title,
                style = MikaType.BodyStrong.copy(fontSize = 16.5.sp, fontWeight = FontWeight.Bold),
                color = c.ink,
            )
            Text(
                text = subtitle,
                style = MikaType.Caption,
                color = c.ink2,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(MikaIcons.Chevron, contentDescription = null, modifier = Modifier.size(18.dp), tint = c.ink2)
    }
}

@Composable
private fun VelaLifeActionCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    tag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    trailingActionLabel: String? = null,
    onTrailingAction: (() -> Unit)? = null,
) {
    val c = MikaTheme.colors
    val shape = RoundedCornerShape(18.dp)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 84.dp)
            .pressScale()
            .velaElevatedCard(c, shape)
            .then(
                if (active) Modifier.border(1.5.dp, c.accentVivid, shape) else Modifier,
            )
            .clip(shape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .testTag(tag),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .background(if (active) c.accent else c.fill, RoundedCornerShape(11.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier.size(19.dp),
                    tint = if (active) c.onAccent else c.ink2,
                )
            }
            if (trailingActionLabel != null && onTrailingAction != null) {
                Box(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .heightIn(min = 32.dp)
                        .clip(CircleShape)
                        .background(c.fill)
                        .clickable(role = Role.Button, onClick = onTrailingAction)
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(trailingActionLabel, style = MikaType.Micro.copy(fontWeight = FontWeight.SemiBold), color = c.ink2)
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = MikaType.BodyStrong,
                color = c.ink,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                style = MikaType.Caption,
                color = c.ink2,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun VelaQuickAppChip(
    label: String,
    icon: ImageVector,
    tag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = MikaTheme.colors
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier = modifier
            .heightIn(min = 50.dp)
            .pressScale()
            .clip(shape)
            .background(c.fill, shape)
            .border(0.5.dp, c.glassEdge, shape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp), tint = c.ink2)
        Text(
            text = label,
            style = MikaType.Label.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
            color = c.ink,
            maxLines = if (LocalDensity.current.fontScale >= 1.25f) 2 else 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun VelaScenarioEntryCard(
    onClick: () -> Unit,
) {
    val c = MikaTheme.colors
    val shape = RoundedCornerShape(18.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 68.dp)
            .pressScale()
            .velaElevatedCard(c, shape)
            .clip(shape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 13.dp)
            .testTag("vela-card-night-scenario"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .background(c.fill, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(MikaIcons.Moon, contentDescription = null, modifier = Modifier.size(20.dp), tint = c.ink2)
        }
        Column(modifier = Modifier.weight(1f)) {
            Text("Chế độ An Tâm Buổi Tối", style = MikaType.BodyStrong, color = c.ink)
            Text("Hạ âm lượng êm dịu, bật đọc chậm và hẹn 7:00 sáng", style = MikaType.Caption, color = c.ink2, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Text(
            text = "Thiết lập",
            style = MikaType.Label.copy(fontWeight = FontWeight.SemiBold),
            color = c.accentInk,
        )
    }
}
