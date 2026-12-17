package com.wangzan101.mika.velahub.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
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
import com.wangzan101.mika.core.safety.callscam.*
import com.wangzan101.mika.ui.components.MikaSwitch
import com.wangzan101.mika.ui.components.VelaEmberCtaPill
import com.wangzan101.mika.ui.components.pressScale
import com.wangzan101.mika.ui.components.velaElevatedCard
import com.wangzan101.mika.ui.theme.MikaIcons
import com.wangzan101.mika.ui.theme.MikaShapes
import com.wangzan101.mika.ui.theme.MikaTheme
import com.wangzan101.mika.ui.theme.MikaType
import com.wangzan101.mika.velahub.callscam.CallGuardianUiState
import com.wangzan101.mika.velahub.callscam.VelaCallScamGuardian

/**
 * Live Call Scam Radar & Banking-During-Call Shield bottom sheet.
 * Protects SIM and VoIP calls against authority impersonation, isolation coercion,
 * screen-sharing / .apk sideloading, and banking app access while on a call.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun VelaCallScamSheet(
    onDismiss: () -> Unit,
    speaker: VelaSpeaker = rememberVelaSpeaker(),
    onOpenAiCallScreening: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val c = MikaTheme.colors
    val guardian = remember(context) { VelaCallScamGuardian.get(context) }
    val uiState: CallGuardianUiState by guardian.state.collectAsState()
    var showFamilySetup by remember { mutableStateOf(false) }

    val audioPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            guardian.startLiveRadar()
        } else {
            speaker.speak("Bạn hãy cấp quyền Micro để Vela nghe loa ngoài và phát hiện lừa đảo trong cuộc gọi.")
        }
    }

    DisposableEffect(Unit) {
        onDispose { speaker.stop() }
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
                .testTag("vela-call-scam-sheet"),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // 1. Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .background(c.accentSoft, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = MikaIcons.Handset,
                            contentDescription = null,
                            modifier = Modifier.size(22.dp),
                            tint = c.accentInk,
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Lá chắn Cuộc gọi Lừa đảo",
                            style = MikaType.Title,
                            color = c.ink,
                        )
                        Text(
                            text = "Bảo vệ trực tiếp cuộc gọi SIM, Zalo và khóa mở Ngân hàng khi đang nghe máy",
                            style = MikaType.Caption,
                            color = c.ink2,
                        )
                    }
                }
                VelaSheetCloseButton(onClick = onDismiss)
            }

            val assessment = uiState.assessment
            val renderVerdictCard: @Composable () -> Unit = {
                CallScamVerdictCard(
                    assessment = assessment,
                    onHangup = {
                        val ended = guardian.hangUpActiveCall()
                        if (ended || !uiState.activeCallDetected) {
                            guardian.dismissAlert()
                            speaker.speak(
                                if (ended) "Đã ngắt cuộc gọi."
                                else "Hãy bấm nút đỏ cúp máy ngay và tuyệt đối không chuyển tiền.",
                            )
                        } else {
                            speaker.speak("Hãy bấm nút đỏ kết thúc cuộc gọi ngay trong Zalo hoặc trình gọi điện!")
                        }
                    },
                    onCallFamily = {
                        val saved = VelaFamilyContactStore.load(context)
                        if (saved != null) {
                            dialVelaFamilyContact(context, saved, speaker)
                        } else {
                            showFamilySetup = true
                        }
                    },
                    onReplayAlert = {
                        val spoken = assessment.spokenAlertVi.ifBlank {
                            "${assessment.headlineVi}. ${assessment.warningVi}"
                        }
                        speaker.speak(spoken)
                    },
                )
            }

            // Panic UX: surface CAUTION/DANGER verdict immediately below the header without scrolling.
            if (assessment.level != CallRiskLevel.SAFE) {
                renderVerdictCard()
            }

            // 2. Always-On Background Protection Switch
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .velaElevatedCard(c, MikaShapes.Card)
                    .clip(MikaShapes.Card)
                    .toggleable(
                        value = uiState.shieldEnabled,
                        role = Role.Switch,
                        onValueChange = { guardian.setShieldEnabled(it) },
                    )
                    .padding(horizontal = 14.dp, vertical = 12.dp)
                    .testTag("vela-call-shield-toggle"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .background(if (uiState.shieldEnabled) c.accentSoft else c.fill, RoundedCornerShape(11.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = MikaIcons.Shield,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                        tint = if (uiState.shieldEnabled) c.accentInk else c.ink2,
                    )
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text(
                        text = "Tự động canh gác & Chặn mở Ngân hàng khi đang gọi",
                        style = MikaType.BodyStrong,
                        color = c.ink,
                    )
                    Text(
                        text = "Cảnh báo rung SOS ngay nếu kẻ gian dụ mở app Ngân hàng, VNeID hoặc cài tệp .apk trong lúc gọi",
                        style = MikaType.Caption,
                        color = c.ink2,
                    )
                }
                MikaSwitch(
                    checked = uiState.shieldEnabled,
                    onCheckedChange = null,
                )
            }

            // 3. Live Call Risk Gauge & Radar Control Card
            val visuals = callVerdictVisualsFor(assessment.level, c.isDark)
            val clampedScore = assessment.score.coerceIn(0, 100)
            val sourceText = buildString {
                val src = uiState.callSourceLabel.trim()
                val num = uiState.callerNumber?.trim().orEmpty()
                if (src.isNotEmpty()) append(src)
                if (num.isNotEmpty()) {
                    if (isNotEmpty()) append(" · ")
                    append(num)
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .velaElevatedCard(c, MikaShapes.Card)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = "Radar phân tích rủi ro cuộc gọi",
                            style = MikaType.BodyStrong,
                            color = c.ink,
                        )
                        Text(
                            text = sourceText.ifEmpty { "Sẵn sàng bảo vệ cuộc gọi đến & Zalo" },
                            style = MikaType.Caption,
                            color = c.ink2,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(visuals.badgeBg)
                            .border(1.dp, visuals.borderColor, RoundedCornerShape(12.dp))
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = visuals.icon,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp),
                            tint = visuals.accentFg,
                        )
                        Text(
                            text = "$clampedScore%",
                            style = MikaType.Title.copy(fontWeight = FontWeight.Bold),
                            color = visuals.accentFg,
                        )
                    }
                }

                // Risk Gauge Bar
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(10.dp)
                        .clip(CircleShape)
                        .background(c.fill),
                ) {
                    if (clampedScore > 0) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(fraction = clampedScore / 100f)
                                .fillMaxHeight()
                                .clip(CircleShape)
                                .background(visuals.borderColor),
                        )
                    }
                }

                if (assessment.tactics.isNotEmpty()) {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        assessment.tactics.forEach { tactic: CallScamTactic ->
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(visuals.badgeBg)
                                    .border(1.dp, visuals.borderColor, RoundedCornerShape(10.dp))
                                    .padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(
                                    imageVector = visuals.icon,
                                    contentDescription = null,
                                    modifier = Modifier.size(14.dp),
                                    tint = visuals.accentFg,
                                )
                                Text(
                                    text = tactic.titleVi,
                                    style = MikaType.Caption.copy(fontWeight = FontWeight.SemiBold),
                                    color = visuals.accentFg,
                                )
                            }
                        }
                    }
                }

                VelaEmberCtaPill(
                    text = if (uiState.radarListening) {
                        "Đang nghe bảo vệ · Chạm để dừng Radar"
                    } else {
                        "Bật Radar Nghe Bắt Lừa Đảo (Loa ngoài)"
                    },
                    leadingIcon = if (uiState.radarListening) MikaIcons.Stop else MikaIcons.Ripple,
                    onClick = {
                        if (uiState.radarListening) {
                            guardian.stopLiveRadar()
                        } else {
                            val granted = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
                                PackageManager.PERMISSION_GRANTED
                            if (granted) {
                                guardian.startLiveRadar()
                            } else {
                                audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth().testTag("vela-call-radar-btn"),
                    enabled = true,
                )

                val drillShape = RoundedCornerShape(14.dp)
                val drillEnabled = !uiState.simulationRunning
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 50.dp)
                        .pressScale(enabled = drillEnabled)
                        .clip(drillShape)
                        .background(if (drillEnabled) c.fill else c.fill.copy(alpha = 0.6f), drillShape)
                        .border(1.dp, c.glassEdge, drillShape)
                        .clickable(
                            enabled = drillEnabled,
                            role = Role.Button,
                            onClick = { guardian.runRealisticScamDrill() },
                        )
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                        .testTag("vela-call-drill-btn"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                ) {
                    Icon(
                        imageVector = MikaIcons.Play,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = if (drillEnabled) c.accentInk else c.ink3,
                    )
                    Text(
                        text = if (uiState.simulationRunning) {
                            "Đang diễn tập cuộc gọi lừa đảo..."
                        } else {
                            "Diễn tập thử cuộc gọi giả Công an & Zalo VNeID"
                        },
                        style = MikaType.BodyStrong,
                        color = if (drillEnabled) c.ink else c.ink3,
                        textAlign = TextAlign.Center,
                    )
                }
            }

            // 4. Live Rolling Call Transcript Box
            if (uiState.transcriptLines.isNotEmpty() || uiState.radarListening || uiState.simulationRunning) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(MikaShapes.Card)
                        .background(if (c.isDark) Color(0xFF16191E) else c.bg, MikaShapes.Card)
                        .border(1.dp, c.glassEdge, MikaShapes.Card)
                        .padding(14.dp)
                        .testTag("vela-call-transcript-box"),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = MikaIcons.Mic,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = c.accentInk,
                        )
                        Text(
                            text = "Lời thoại cuộc gọi theo thời gian thực",
                            style = MikaType.Label.copy(fontWeight = FontWeight.SemiBold),
                            color = c.ink2,
                        )
                    }
                    if (uiState.transcriptLines.isEmpty()) {
                        Text(
                            text = "Đang lắng nghe âm thanh từ loa ngoài hoặc cuộc gọi Zalo...",
                            style = MikaType.Caption,
                            color = c.ink3,
                        )
                    } else {
                        uiState.transcriptLines.forEach { line ->
                            Text(
                                text = line,
                                style = MikaType.Body.copy(lineHeight = 22.sp),
                                color = c.ink,
                            )
                        }
                    }
                }
            }

            // 5. High-Contrast Non-Color-Only Verdict & Emergency Action Card (SAFE transcript-only placement)
            if (assessment.level == CallRiskLevel.SAFE && uiState.transcriptLines.isNotEmpty()) {
                renderVerdictCard()
            }

            // 6. Optional AI Call Screening Entry
            if (onOpenAiCallScreening != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 54.dp)
                        .pressScale()
                        .velaElevatedCard(c, MikaShapes.Card)
                        .clip(MikaShapes.Card)
                        .clickable(role = Role.Button, onClick = onOpenAiCallScreening)
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                        .testTag("vela-call-ai-screening-btn"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .background(c.accentSoft, RoundedCornerShape(11.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = MikaIcons.Spark,
                            contentDescription = null,
                            modifier = Modifier.size(19.dp),
                            tint = c.accentInk,
                        )
                    }
                    Text(
                        text = "Nhờ Vela nghe máy lọc cuộc gọi lạ thay bạn",
                        style = MikaType.BodyStrong,
                        color = c.ink,
                        modifier = Modifier.weight(1f),
                    )
                    Icon(
                        imageVector = MikaIcons.Chevron,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = c.ink2,
                    )
                }
            }

            Spacer(Modifier.height(8.dp))
        }
    }

    if (showFamilySetup) {
        VelaFamilyCallSheet(
            onDismiss = { showFamilySetup = false },
            onSavedAndCalled = { showFamilySetup = false },
            speaker = speaker,
        )
    }
}

private data class CallVerdictVisuals(
    val icon: ImageVector,
    val badgeText: String,
    val containerBg: Color,
    val borderColor: Color,
    val badgeBg: Color,
    val accentFg: Color,
    val bodyFg: Color,
)

@Composable
private fun callVerdictVisualsFor(level: CallRiskLevel, isDark: Boolean): CallVerdictVisuals = when (level) {
    CallRiskLevel.DANGER -> if (isDark) {
        CallVerdictVisuals(
            icon = MikaIcons.Exclaim,
            badgeText = "NGUY HIỂM · CÚP MÁY NGAY",
            containerBg = Color(0xFF3A1618),
            borderColor = Color(0xFFFF6961),
            badgeBg = Color(0xFF5A1D20),
            accentFg = Color(0xFFFFB4AE),
            bodyFg = Color(0xFFF9ECEC),
        )
    } else {
        CallVerdictVisuals(
            icon = MikaIcons.Exclaim,
            badgeText = "NGUY HIỂM · CÚP MÁY NGAY",
            containerBg = Color(0xFFFFF1F0),
            borderColor = Color(0xFFC82820),
            badgeBg = Color(0xFFFCE0DE),
            accentFg = Color(0xFF9E1C15),
            bodyFg = Color(0xFF2B1110),
        )
    }

    CallRiskLevel.CAUTION -> if (isDark) {
        CallVerdictVisuals(
            icon = MikaIcons.Info,
            badgeText = "CẦN CẨN TRỌNG",
            containerBg = Color(0xFF35260E),
            borderColor = Color(0xFFFFB340),
            badgeBg = Color(0xFF4F3812),
            accentFg = Color(0xFFFFD580),
            bodyFg = Color(0xFFF9F2E4),
        )
    } else {
        CallVerdictVisuals(
            icon = MikaIcons.Info,
            badgeText = "CẦN CẨN TRỌNG",
            containerBg = Color(0xFFFFF8EB),
            borderColor = Color(0xFFB26500),
            badgeBg = Color(0xFFFCEAC8),
            accentFg = Color(0xFF7D4500),
            bodyFg = Color(0xFF2A1D08),
        )
    }

    CallRiskLevel.SAFE -> if (isDark) {
        CallVerdictVisuals(
            icon = MikaIcons.Shield,
            badgeText = "AN TOÀN SƠ BỘ",
            containerBg = Color(0xFF112E20),
            borderColor = Color(0xFF3CCF7A),
            badgeBg = Color(0xFF17422D),
            accentFg = Color(0xFF9EF0C0),
            bodyFg = Color(0xFFEAF9F0),
        )
    } else {
        CallVerdictVisuals(
            icon = MikaIcons.Shield,
            badgeText = "AN TOÀN SƠ BỘ",
            containerBg = Color(0xFFEEFBF3),
            borderColor = Color(0xFF1B8A4B),
            badgeBg = Color(0xFFD5F5E2),
            accentFg = Color(0xFF116334),
            bodyFg = Color(0xFF0F291A),
        )
    }
}

@Composable
private fun CallScamVerdictCard(
    assessment: CallScamAssessment,
    onHangup: () -> Unit,
    onCallFamily: () -> Unit,
    onReplayAlert: () -> Unit,
) {
    val c = MikaTheme.colors
    val v = callVerdictVisualsFor(assessment.level, c.isDark)
    val cardShape = RoundedCornerShape(20.dp)
    val stackVertically = LocalDensity.current.fontScale >= 1.25f || LocalConfiguration.current.screenWidthDp < 380

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(cardShape)
            .background(v.containerBg, cardShape)
            .border(1.5.dp, v.borderColor, cardShape)
            .padding(18.dp)
            .semantics { liveRegion = LiveRegionMode.Polite }
            .testTag("vela-call-verdict-${assessment.level.name.lowercase()}"),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(10.dp))
                .background(v.badgeBg)
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(v.icon, contentDescription = null, modifier = Modifier.size(18.dp), tint = v.accentFg)
            Text(
                text = v.badgeText,
                style = MikaType.Label.copy(fontWeight = FontWeight.Bold, letterSpacing = 0.3.sp),
                color = v.accentFg,
            )
        }

        Text(
            text = assessment.headlineVi,
            style = MikaType.Title.copy(fontSize = 19.sp, lineHeight = 25.sp, fontWeight = FontWeight.Bold),
            color = v.bodyFg,
        )

        if (assessment.warningVi.isNotBlank()) {
            Text(
                text = assessment.warningVi,
                style = MikaType.Body.copy(lineHeight = 22.sp),
                color = v.bodyFg,
            )
        }

        // Emergency Action Buttons (>= 52.dp, stacked vertically when fontScale >= 1.25f or narrow screen)
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            CallEmergencyActionButton(
                text = "CÚP MÁY NGAY",
                icon = MikaIcons.HangUp,
                onClick = onHangup,
                isPrimaryDanger = true,
                modifier = Modifier.fillMaxWidth().testTag("vela-call-hangup-btn"),
            )

            if (stackVertically) {
                CallEmergencyActionButton(
                    text = "Gọi kiểm chứng với Người thân",
                    icon = MikaIcons.Handset,
                    onClick = onCallFamily,
                    modifier = Modifier.fillMaxWidth().testTag("vela-call-family-btn"),
                )
                CallEmergencyActionButton(
                    text = "Đọc to lại cảnh báo",
                    icon = MikaIcons.Sound,
                    onClick = onReplayAlert,
                    modifier = Modifier.fillMaxWidth().testTag("vela-call-replay-btn"),
                )
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    CallEmergencyActionButton(
                        text = "Gọi kiểm chứng với Người thân",
                        icon = MikaIcons.Handset,
                        onClick = onCallFamily,
                        modifier = Modifier.weight(1f).testTag("vela-call-family-btn"),
                    )
                    CallEmergencyActionButton(
                        text = "Đọc to lại cảnh báo",
                        icon = MikaIcons.Sound,
                        onClick = onReplayAlert,
                        modifier = Modifier.weight(1f).testTag("vela-call-replay-btn"),
                    )
                }
            }
        }
    }
}

@Composable
private fun CallEmergencyActionButton(
    text: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isPrimaryDanger: Boolean = false,
) {
    val c = MikaTheme.colors
    val shape = RoundedCornerShape(14.dp)
    val bg = when {
        isPrimaryDanger -> Color(0xFFC82820)
        c.isDark -> Color(0xFF1A1D22)
        else -> Color.White
    }
    val fg = when {
        isPrimaryDanger -> Color.White
        c.isDark -> Color(0xFFF4F5F7)
        else -> Color(0xFF1C1C1E)
    }
    val borderColor = if (isPrimaryDanger) Color(0xFFFF6961) else c.glassEdge
    val iconTint = if (isPrimaryDanger) Color.White else c.accentInk

    Row(
        modifier = modifier
            .heightIn(min = 52.dp)
            .pressScale()
            .clip(shape)
            .background(bg, shape)
            .border(1.dp, borderColor, shape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp), tint = iconTint)
        Text(
            text = text,
            style = MikaType.Label.copy(fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold),
            color = fg,
            maxLines = 2,
            textAlign = TextAlign.Center,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
