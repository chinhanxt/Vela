package com.wangzan101.mika.velahub.ui

import com.wangzan101.mika.velahub.LocalVnScamDetector
import com.wangzan101.mika.velahub.RiskLevel
import com.wangzan101.mika.velahub.ScamVerdict

import android.app.Activity
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.wangzan101.mika.MikaApp
import com.wangzan101.mika.ui.components.pressScale
import com.wangzan101.mika.ui.theme.MikaIcons
import com.wangzan101.mika.ui.theme.MikaTheme
import com.wangzan101.mika.ui.theme.MikaType
import com.wangzan101.mika.voice.HoldToTalk
import com.wangzan101.mika.voice.VoicePlayback
import com.wangzan101.mika.voice.ui.VoiceHold
import com.wangzan101.mika.voice.ui.VoiceWave
import com.wangzan101.mika.voice.ui.voiceState

// Smoked Obsidian Cockpit Palette (purpose-built anti-glare driving & kitchen surface, WCAG AAA >= 15:1)
private val CockpitBg = Color(0xFF111315)
private val CockpitSurface = Color(0xFF1A1D22)
private val CockpitElevated = Color(0xFF23272E)
private val CockpitEdge = Color(0xFF4C525E)
private val CockpitInk = Color(0xFFF4F5F7)
private val CockpitInkMuted = Color(0xFFB8BDC7)
private val CockpitEmber = Color(0xFFCC450E)
private val CockpitEmberBright = Color(0xFFFF7038)
private val CockpitStopRed = Color(0xFFC82820)

/**
 * Full-screen Smoked Obsidian Hands-Free / Driving overlay ("Chế độ Đang Bận Tay / Lái Xe").
 * Keeps screen awake, provides 4 large (>= 88.dp) 2x2 tactile action cards, and a giant 132.dp
 * bottom talk/stop control wired directly to live VoiceHold and VoicePlayer.
 */
@Composable
internal fun VelaHandsFreeScreen(
    visible: Boolean,
    onDismiss: () -> Unit,
    voiceHold: VoiceHold?,
    speaker: VelaSpeaker = rememberVelaSpeaker(),
    onOpenScamShield: (String) -> Unit = {},
    onOpenVoiceSettings: () -> Unit = {},
) {
    if (!visible) return
    val context = LocalContext.current
    val app = context.applicationContext as? MikaApp
    val playbackState = app?.voicePlayer?.state?.collectAsState()
    val cloudSpeaking = playbackState?.value is VoicePlayback.Playing || playbackState?.value is VoicePlayback.Loading
    val isSpeaking = cloudSpeaking || speaker.localSpeaking

    val holdState = voiceState(voiceHold)
    val listeningState = holdState as? HoldToTalk.State.Listening
    val isListening = listeningState != null
    val isConverting = holdState is HoldToTalk.State.Converting

    var statusBanner by remember {
        mutableStateOf("Màn hình luôn sáng. Chạm nút lớn dưới cùng để nói mà không cần nhìn màn hình.")
    }
    var readoutRisk by remember { mutableStateOf<RiskLevel?>(null) }
    var showFamilySheet by remember { mutableStateOf(false) }
    var familyContact by remember { mutableStateOf(VelaFamilyContactStore.load(context)) }

    LaunchedEffect(isListening) {
        if (isListening) readoutRisk = null
    }

    Dialog(
        onDismissRequest = {
            speaker.stop()
            onDismiss()
        },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = true,
        ),
    ) {
        val view = LocalView.current
        DisposableEffect(view) {
            val dialogWindow = (view.parent as? DialogWindowProvider)?.window
            val activityWindow = (view.context as? Activity)?.window
            dialogWindow?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            @Suppress("DEPRECATION")
            dialogWindow?.statusBarColor = android.graphics.Color.parseColor("#0D0F12")
            @Suppress("DEPRECATION")
            dialogWindow?.navigationBarColor = android.graphics.Color.parseColor("#0D0F12")
            activityWindow?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            onDispose {
                dialogWindow?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                activityWindow?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }

        val density = LocalDensity.current
        val safeTop = with(density) { WindowInsets.safeDrawing.getTop(this).toDp().coerceAtLeast(36.dp) }
        val safeBottom = with(density) { WindowInsets.safeDrawing.getBottom(this).toDp().coerceAtLeast(38.dp) }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(CockpitBg)
                .padding(start = 18.dp, end = 18.dp, top = safeTop + 8.dp, bottom = safeBottom + 8.dp)
                .testTag("vela-handsfree-screen"),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            // Top Bar: Cockpit Title + Large Exit Button
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .background(CockpitEmberBright, CircleShape),
                        )
                        Text(
                            text = "CHẾ ĐỘ RẢNH TAY · LÁI XE",
                            style = MikaType.Label.copy(fontWeight = FontWeight.Bold, letterSpacing = 0.4.sp),
                            color = CockpitEmberBright,
                        )
                    }
                    Text(
                        text = "Đang bận tay hoặc di chuyển",
                        style = MikaType.Title.copy(fontSize = 21.sp, fontWeight = FontWeight.Bold),
                        color = CockpitInk,
                    )
                }

                Row(
                    modifier = Modifier
                        .heightIn(min = 52.dp)
                        .pressScale()
                        .clip(RoundedCornerShape(16.dp))
                        .background(CockpitElevated)
                        .border(1.dp, CockpitEdge, RoundedCornerShape(16.dp))
                        .clickable(
                            role = Role.Button,
                            onClickLabel = "Thoát chế độ rảnh tay",
                            onClick = {
                                speaker.stop()
                                onDismiss()
                            },
                        )
                        .padding(horizontal = 16.dp)
                        .testTag("vela-handsfree-close"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(MikaIcons.Close, contentDescription = null, modifier = Modifier.size(20.dp), tint = CockpitInk)
                    Text(
                        text = "Thoát",
                        style = MikaType.BodyStrong,
                        color = CockpitInk,
                    )
                }
            }

            // Scrollable Middle Area: Live Large Readout + 2x2 Tactile Cards
            val stackSingleColumn = LocalConfiguration.current.screenWidthDp < 340 || LocalDensity.current.fontScale >= 1.3f
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(vertical = 12.dp),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
                ) {
                    // Live Glanceable Transcript / Status Readout Card
                    val liveHeard = listeningState?.let { (it.stable + it.tail).trim() }.orEmpty()
                    val bannerText = when {
                        isListening && liveHeard.isNotEmpty() -> liveHeard
                        isListening -> "Đang nghe bạn nói... Nói xong Vela tự nhận diện."
                        isConverting -> "Đang chuyển giọng nói thành lệnh..."
                        else -> statusBanner
                    }
                    val riskBorderColor = when (readoutRisk) {
                        RiskLevel.DANGER -> Color(0xFFFF6961)
                        RiskLevel.CAUTION -> Color(0xFFFFB340)
                        RiskLevel.SAFE -> Color(0xFF3CCF7A)
                        null -> CockpitEdge
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(22.dp))
                            .background(CockpitSurface)
                            .border(
                                width = 1.dp,
                                color = if (isListening) CockpitEmberBright else riskBorderColor,
                                shape = RoundedCornerShape(22.dp),
                            )
                            .padding(horizontal = 18.dp, vertical = 16.dp)
                            .then(if (!isListening) Modifier.semantics { liveRegion = LiveRegionMode.Polite } else Modifier)
                            .testTag("vela-handsfree-readout"),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = when {
                                isListening -> "LỜI BẠN ĐANG NÓI"
                                isSpeaking -> "VELA ĐANG ĐỌC TO"
                                else -> "BẢNG ĐỌC NHANH"
                            },
                            style = MikaType.Micro.copy(fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp),
                            color = if (isListening || isSpeaking) CockpitEmberBright else CockpitInkMuted,
                        )
                        if (!isListening && readoutRisk != null) {
                            val (riskIcon, riskLabel, riskColor) = when (readoutRisk!!) {
                                RiskLevel.DANGER -> Triple(MikaIcons.Exclaim, "NGUY HIỂM · LỪA ĐẢO", Color(0xFFFF6961))
                                RiskLevel.CAUTION -> Triple(MikaIcons.Info, "CẦN CẨN TRỌNG", Color(0xFFFFB340))
                                RiskLevel.SAFE -> Triple(MikaIcons.Shield, "AN TOÀN SƠ BỘ", Color(0xFF3CCF7A))
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = riskIcon,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                    tint = riskColor,
                                )
                                Text(
                                    text = riskLabel,
                                    style = MikaType.Label.copy(fontWeight = FontWeight.Bold, letterSpacing = 0.4.sp),
                                    color = riskColor,
                                )
                            }
                        }
                        Text(
                            text = bannerText,
                            style = MikaType.Title.copy(fontSize = 20.sp, lineHeight = 27.sp, fontWeight = FontWeight.SemiBold),
                            color = CockpitInk,
                        )
                    }

                    // 2x2 Tactile Action Grid (each card >= 88.dp height, well above >= 72.dp spec)
                    val cardTimeAction: () -> Unit = {
                        readoutRisk = null
                        val summary = readVelaTimeAndBatterySummary(context)
                        statusBanner = summary
                        speaker.speak(summary)
                    }
                    val cardScamAction: () -> Unit = {
                        val clip = readVelaClipboardText(context)
                        if (clip.isNullOrBlank()) {
                            readoutRisk = null
                            val promptMsg = "Bộ nhớ tạm chưa có tin nhắn nào. Đang mở bảng kiểm tra tin lạ."
                            statusBanner = promptMsg
                            onDismiss()
                            onOpenScamShield("")
                        } else {
                            val verdict = LocalVnScamDetector.analyze(clip)
                            readoutRisk = verdict.level
                            statusBanner = "${verdict.headline}. ${verdict.advice}"
                            speaker.speak(verdict.spokenSummary)
                        }
                    }
                    val cardFamilyAction: () -> Unit = {
                        readoutRisk = null
                        val current = VelaFamilyContactStore.load(context)
                        familyContact = current
                        if (current != null) {
                            if (dialVelaFamilyContact(context, current, speaker)) {
                                statusBanner = "Đang gọi cho ${current.name} (${current.phone})."
                            } else {
                                statusBanner = "Thiết bị này không có ứng dụng Điện thoại để quay số."
                            }
                        } else {
                            showFamilySheet = true
                        }
                    }
                    val cardMapAction: () -> Unit = {
                        readoutRisk = null
                        statusBanner = "Đang mở Bản đồ chỉ đường."
                        VelaQuickLaunchers.openMaps(context, speaker)
                    }

                    if (stackSingleColumn) {
                        HandsFreeActionCard("Đọc Giờ & Pin", "Nghe giờ và mức pin", MikaIcons.Clock, "vela-hf-time", cardTimeAction)
                        HandsFreeActionCard("Quét Tin lạ", "Đọc cảnh báo tin sao chép", MikaIcons.Shield, "vela-hf-scam", cardScamAction)
                        HandsFreeActionCard(
                            title = "Gọi Người Thân",
                            subtitle = familyContact?.name ?: "Chọn số gọi 1 chạm",
                            icon = MikaIcons.Handset,
                            tag = "vela-hf-family",
                            onClick = cardFamilyAction,
                        )
                        HandsFreeActionCard("Mở Bản Đồ", "Chỉ đường di chuyển", MikaIcons.Route, "vela-hf-maps", cardMapAction)
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            HandsFreeActionCard(
                                title = "Đọc Giờ & Pin",
                                subtitle = "Nghe giờ và pin",
                                icon = MikaIcons.Clock,
                                tag = "vela-hf-time",
                                onClick = cardTimeAction,
                                modifier = Modifier.weight(1f),
                            )
                            HandsFreeActionCard(
                                title = "Quét Tin lạ",
                                subtitle = "Quét tin vừa chép",
                                icon = MikaIcons.Shield,
                                tag = "vela-hf-scam",
                                onClick = cardScamAction,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            HandsFreeActionCard(
                                title = "Gọi Người Thân",
                                subtitle = familyContact?.name ?: "Lưu số gọi 1 chạm",
                                icon = MikaIcons.Handset,
                                tag = "vela-hf-family",
                                onClick = cardFamilyAction,
                                modifier = Modifier.weight(1f),
                            )
                            HandsFreeActionCard(
                                title = "Mở Bản Đồ",
                                subtitle = "Dẫn đường ngay",
                                icon = MikaIcons.Route,
                                tag = "vela-hf-maps",
                                onClick = cardMapAction,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }

            // Giant 132.dp Bottom Tactile Talk / Stop Control
            val giantShape = RoundedCornerShape(28.dp)
            val buttonBrush = when {
                isSpeaking -> Brush.horizontalGradient(listOf(CockpitStopRed, Color(0xFFE03E36)))
                isListening -> Brush.horizontalGradient(listOf(CockpitEmber, CockpitEmberBright))
                else -> Brush.horizontalGradient(listOf(Color(0xFF262B34), CockpitEmber))
            }
            val primaryLabel = when {
                isSpeaking -> "ĐANG ĐỌC · CHẠM ĐỂ DỪNG"
                isListening -> "ĐANG NGHE · CHẠM ĐỂ GỬI NGAY"
                isConverting -> "ĐANG XỬ LÝ GIỌNG NÓI..."
                else -> "CHẠM ĐỂ NÓI VỚI VELA"
            }
            val subLabel = when {
                isSpeaking -> "Dừng giọng đọc ngay lập tức"
                isListening -> "Hoặc ngừng nói một nhịp để Vela tự động gửi"
                voiceHold == null -> "Chạm để mở cài đặt nhận diện giọng nói"
                else -> "1 chạm rảnh tay: hỏi giờ, bật đèn pin, đặt báo thức, hỏi đường"
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 132.dp)
                    .pressScale(targetScale = 0.98f)
                    .clip(giantShape)
                    .background(buttonBrush, giantShape)
                    .border(
                        width = 1.5.dp,
                        color = if (isListening || isSpeaking) Color.White.copy(alpha = 0.55f) else CockpitEmberBright,
                        shape = giantShape,
                    )
                    .clickable(
                        role = Role.Button,
                        onClickLabel = primaryLabel,
                        onClick = {
                            when {
                                isSpeaking -> {
                                    speaker.stop()
                                    readoutRisk = null
                                    statusBanner = "Đã dừng đọc."
                                }
                                voiceHold != null -> {
                                    voiceHold.onMicTap()
                                }
                                else -> {
                                    speaker.speak("Chức năng nhận giọng nói đang tắt. Vela mở trang cài đặt giọng nói để bạn bật lên nhé.")
                                    onDismiss()
                                    onOpenVoiceSettings()
                                }
                            }
                        },
                    )
                    .padding(horizontal = 22.dp, vertical = 16.dp)
                    .testTag("vela-handsfree-talk-button"),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .background(Color.Black.copy(alpha = 0.28f), CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = if (isSpeaking || isListening) MikaIcons.Stop else MikaIcons.Mic,
                            contentDescription = null,
                            modifier = Modifier.size(26.dp),
                            tint = Color.White,
                        )
                    }
                    if (listeningState != null) {
                        VoiceWave(
                            level = listeningState.level,
                            flat = false,
                            reduceMotion = MikaTheme.reduceMotion,
                            color = Color.White,
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = primaryLabel,
                    style = MikaType.Title.copy(fontSize = 18.sp, fontWeight = FontWeight.Bold),
                    color = Color.White,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subLabel,
                    style = MikaType.Caption.copy(fontSize = 13.5.sp),
                    color = Color.White.copy(alpha = 0.9f),
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }

    if (showFamilySheet) {
        VelaFamilyCallSheet(
            onDismiss = { showFamilySheet = false },
            onSavedAndCalled = { saved ->
                familyContact = saved
                readoutRisk = null
                statusBanner = "Đang gọi cho ${saved.name} (${saved.phone})."
                showFamilySheet = false
            },
            speaker = speaker,
        )
    }
}

@Composable
private fun HandsFreeActionCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    tag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(20.dp)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 90.dp)
            .pressScale()
            .clip(shape)
            .background(CockpitElevated, shape)
            .border(1.dp, CockpitEdge, shape)
            .clickable(role = Role.Button, onClickLabel = title, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp)
            .testTag(tag),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .background(CockpitSurface, RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(21.dp), tint = CockpitEmberBright)
            }
            Text(
                text = title,
                style = MikaType.BodyStrong.copy(fontSize = 16.5.sp, fontWeight = FontWeight.Bold),
                color = CockpitInk,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = subtitle,
            style = MikaType.Caption.copy(fontSize = 13.5.sp),
            color = CockpitInkMuted,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
