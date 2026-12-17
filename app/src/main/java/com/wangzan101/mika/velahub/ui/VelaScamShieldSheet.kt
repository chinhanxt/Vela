package com.wangzan101.mika.velahub.ui

import com.wangzan101.mika.velahub.LocalVnScamDetector
import com.wangzan101.mika.velahub.RiskLevel
import com.wangzan101.mika.velahub.ScamVerdict

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wangzan101.mika.ui.components.VelaEmberCtaPill
import com.wangzan101.mika.ui.components.pressScale
import com.wangzan101.mika.ui.components.velaElevatedCard
import com.wangzan101.mika.ui.theme.MikaIcons
import com.wangzan101.mika.ui.theme.MikaShapes
import com.wangzan101.mika.ui.theme.MikaTheme
import com.wangzan101.mika.ui.theme.MikaType

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VelaScamShieldSheet(
    onDismiss: () -> Unit,
    initialText: String = "",
    speaker: VelaSpeaker = rememberVelaSpeaker(),
    onAskAi: ((String) -> Unit)? = null,
    onSwitchToCallShield: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val c = MikaTheme.colors
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current

    var inputText by remember(initialText) { mutableStateOf(initialText.trim()) }
    var verdict by remember { mutableStateOf<ScamVerdict?>(null) }
    var clipboardNotice by remember { mutableStateOf<String?>(null) }
    var showFamilySetup by remember { mutableStateOf(false) }

    fun runCheck(target: String, speakAloud: Boolean = true) {
        val cleaned = target.trim()
        if (cleaned.isEmpty()) {
            clipboardNotice = "Bạn hãy dán hoặc gõ nội dung tin nhắn cần kiểm tra vào ô bên dưới."
            if (speakAloud) speaker.speak(clipboardNotice.orEmpty())
            return
        }
        clipboardNotice = null
        val result = LocalVnScamDetector.analyze(cleaned)
        verdict = result
        focusManager.clearFocus()
        keyboard?.hide()
        if (speakAloud) {
            speaker.speak(result.spokenSummary)
        }
    }

    LaunchedEffect(initialText) {
        if (initialText.isNotBlank()) {
            runCheck(initialText, speakAloud = true)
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
                .testTag("vela-scam-shield-sheet"),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Header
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
                        Icon(MikaIcons.Shield, contentDescription = null, modifier = Modifier.size(22.dp), tint = c.accentVivid)
                    }
                    Column {
                        Text("Lá chắn Chống Lừa Đảo", style = MikaType.Title, color = c.ink)
                        Text("Kiểm tra tức thì trên máy, không gửi tin đi đâu", style = MikaType.Caption, color = c.ink2)
                    }
                }
                VelaSheetCloseButton(onClick = onDismiss)
            }

            if (onSwitchToCallShield != null) {
                val bannerShape = RoundedCornerShape(16.dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 54.dp)
                        .pressScale()
                        .clip(bannerShape)
                        .background(if (c.isDark) Color(0xFF23272E) else c.surfaceElevated, bannerShape)
                        .border(1.dp, c.accentInk.copy(alpha = 0.75f), bannerShape)
                        .clickable(role = Role.Button, onClick = onSwitchToCallShield)
                        .padding(horizontal = 14.dp, vertical = 12.dp)
                        .testTag("vela-switch-to-call-shield"),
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
                            imageVector = MikaIcons.Handset,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                            tint = c.accentInk,
                        )
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = "Đang nhận Cuộc gọi nghi lừa đảo?",
                            style = MikaType.BodyStrong,
                            color = c.ink,
                        )
                        Text(
                            text = "Mở Radar bảo vệ cuộc gọi Công an giả, Zalo chia sẻ màn hình",
                            style = MikaType.Caption,
                            color = c.ink2,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(
                        text = "Mở ngay",
                        style = MikaType.Label.copy(fontWeight = FontWeight.Bold),
                        color = c.accentInk,
                    )
                }
            }

            // 1-Tap Clipboard Paste & Check CTA
            VelaEmberCtaPill(
                text = "Dán và kiểm tra tin vừa sao chép",
                leadingIcon = MikaIcons.Copy,
                onClick = {
                    val pasted = readVelaClipboardText(context)
                    if (pasted.isNullOrBlank()) {
                        clipboardNotice = "Bộ nhớ tạm hiện đang trống. Bạn hãy sao chép tin nhắn lạ từ Zalo hoặc Tin nhắn rồi bấm lại, hoặc gõ vào ô dưới đây."
                        speaker.speak("Bộ nhớ tạm đang trống. Bạn hãy sao chép tin nhắn lạ rồi bấm lại nhé.")
                    } else {
                        inputText = pasted
                        runCheck(pasted, speakAloud = true)
                    }
                },
                modifier = Modifier.fillMaxWidth().testTag("vela-scam-paste-check"),
                enabled = true,
            )

            if (clipboardNotice != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(MikaShapes.Card)
                        .background(c.warnSoft)
                        .border(1.dp, c.warnSolid.copy(alpha = 0.5f), MikaShapes.Card)
                        .padding(horizontal = 14.dp, vertical = 11.dp)
                        .semantics { liveRegion = LiveRegionMode.Polite },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(MikaIcons.Info, contentDescription = null, modifier = Modifier.size(18.dp), tint = c.warn)
                    Text(
                        text = clipboardNotice.orEmpty(),
                        style = MikaType.Caption,
                        color = c.ink,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            // Input Box + Manual Check / Clear Row
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .velaElevatedCard(c, MikaShapes.Card)
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = inputText,
                    onValueChange = {
                        inputText = it
                        if (clipboardNotice != null) clipboardNotice = null
                    },
                    placeholder = {
                        Text(
                            "Dán tin nhắn SMS, Zalo, đường dẫn lạ hoặc yêu cầu chuyển khoản vào đây...",
                            style = MikaType.Body,
                            color = c.ink3,
                        )
                    },
                    minLines = 3,
                    maxLines = 6,
                    modifier = Modifier.fillMaxWidth().testTag("vela-scam-input"),
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = c.accentVivid,
                        unfocusedBorderColor = c.ink3.copy(alpha = 0.65f),
                        focusedTextColor = c.ink,
                        unfocusedTextColor = c.ink,
                        focusedContainerColor = if (c.isDark) Color(0xFF16191E) else c.bg,
                        unfocusedContainerColor = if (c.isDark) Color(0xFF16191E) else c.bg,
                    ),
                )

                val stackActions = LocalDensity.current.fontScale >= 1.3f
                val clearAction: @Composable (Modifier) -> Unit = { btnModifier ->
                    Row(
                        modifier = btnModifier
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(c.fill)
                            .clickable(role = Role.Button) {
                                inputText = ""
                                verdict = null
                                clipboardNotice = null
                                speaker.stop()
                            }
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                            .testTag("vela-scam-clear"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                    ) {
                        Icon(MikaIcons.Trash, contentDescription = null, modifier = Modifier.size(16.dp), tint = c.ink2)
                        Text("Xóa chữ", style = MikaType.Label, color = c.ink2)
                    }
                }
                val runCheckAction: @Composable (Modifier) -> Unit = { btnModifier ->
                    Row(
                        modifier = btnModifier
                            .heightIn(min = 48.dp)
                            .pressScale(enabled = inputText.isNotBlank())
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (inputText.isNotBlank()) c.activeSegment else c.fill)
                            .border(
                                width = 1.dp,
                                color = if (inputText.isNotBlank()) c.accentVivid.copy(alpha = 0.7f) else c.glassEdge,
                                shape = RoundedCornerShape(12.dp),
                            )
                            .clickable(
                                enabled = inputText.isNotBlank(),
                                role = Role.Button,
                                onClick = { runCheck(inputText, speakAloud = true) },
                            )
                            .padding(horizontal = 16.dp, vertical = 10.dp)
                            .testTag("vela-scam-run-check"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    ) {
                        Icon(
                            imageVector = MikaIcons.Search,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            tint = if (inputText.isNotBlank()) c.accentVivid else c.ink3,
                        )
                        Text(
                            text = "Kiểm tra nội dung này",
                            style = MikaType.BodyStrong,
                            color = if (inputText.isNotBlank()) c.ink else c.ink3,
                            textAlign = TextAlign.Center,
                        )
                    }
                }

                if (stackActions) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (inputText.isNotEmpty()) {
                            clearAction(Modifier.fillMaxWidth())
                        }
                        runCheckAction(Modifier.fillMaxWidth())
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (inputText.isNotEmpty()) {
                            clearAction(Modifier)
                        }
                        runCheckAction(Modifier.weight(1f))
                    }
                }
            }

            // Verdict Banner or Empty Explanation State (Antislop R-27 + Non-Color-Only Status)
            val currentVerdict = verdict
            if (currentVerdict == null) {
                ScamShieldEmptyGuide()
            } else {
                ScamVerdictBanner(
                    verdict = currentVerdict,
                    onReplayVoice = { speaker.speak(currentVerdict.spokenSummary) },
                    onAskAi = onAskAi?.let { ask ->
                        {
                            val prompt = "Hãy phân tích thật kỹ và dễ hiểu giúp tôi xem tin nhắn sau có phải lừa đảo tại Việt Nam không, và tôi nên xử lý thế nào:\n\n\"${inputText.trim()}\""
                            speaker.stop()
                            onDismiss()
                            ask(prompt)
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
                )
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

@Composable
private fun ScamShieldEmptyGuide() {
    val c = MikaTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .velaElevatedCard(c, MikaShapes.Card)
            .padding(16.dp)
            .testTag("vela-scam-empty-guide"),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(MikaIcons.Info, contentDescription = null, modifier = Modifier.size(18.dp), tint = c.accentVivid)
            Text(
                text = "Vela nhận diện ngay 6 bẫy lừa đảo phổ biến",
                style = MikaType.BodyStrong,
                color = c.ink,
            )
        }
        Text(
            text = "1. Giả Công an, Viện kiểm sát, Tòa án dọa bắt giữ hoặc rửa tiền.\n" +
                "2. Giả VNeID, Thuế, Điện lực EVN gửi link lạ hoặc tệp cài đặt .apk.\n" +
                "3. Báo khóa tài khoản ngân hàng, sinh trắc học giả để lấy mã OTP.\n" +
                "4. Giả người thân cấp cứu, mượn tiền gấp vào tài khoản lạ.\n" +
                "5. Trúng thưởng đóng phí trước hoặc cộng tác viên chốt đơn hoàn tiền.\n" +
                "6. Đường dẫn rút gọn, địa chỉ IP hoặc tên miền nhái ngân hàng.",
            style = MikaType.Caption.copy(lineHeight = 20.sp),
            color = c.ink2,
        )
    }
}

private data class VerdictVisuals(
    val icon: ImageVector,
    val badgeText: String,
    val containerBg: Color,
    val borderColor: Color,
    val badgeBg: Color,
    val accentFg: Color,
    val bodyFg: Color,
)

@Composable
private fun verdictVisualsFor(level: RiskLevel, isDark: Boolean): VerdictVisuals = when (level) {
    RiskLevel.DANGER -> if (isDark) {
        VerdictVisuals(
            icon = MikaIcons.Exclaim,
            badgeText = "NGUY HIỂM · CẢNH BÁO LỪA ĐẢO",
            containerBg = Color(0xFF3A1618),
            borderColor = Color(0xFFFF6961),
            badgeBg = Color(0xFF5A1D20),
            accentFg = Color(0xFFFFB4AE),
            bodyFg = Color(0xFFF9ECEC),
        )
    } else {
        VerdictVisuals(
            icon = MikaIcons.Exclaim,
            badgeText = "NGUY HIỂM · CẢNH BÁO LỪA ĐẢO",
            containerBg = Color(0xFFFFF1F0),
            borderColor = Color(0xFFC82820),
            badgeBg = Color(0xFFFCE0DE),
            accentFg = Color(0xFF9E1C15),
            bodyFg = Color(0xFF2B1110),
        )
    }

    RiskLevel.CAUTION -> if (isDark) {
        VerdictVisuals(
            icon = MikaIcons.Info,
            badgeText = "CẦN CẨN TRỌNG · KIỂM TRA KỸ",
            containerBg = Color(0xFF35260E),
            borderColor = Color(0xFFFFB340),
            badgeBg = Color(0xFF4F3812),
            accentFg = Color(0xFFFFD580),
            bodyFg = Color(0xFFF9F2E4),
        )
    } else {
        VerdictVisuals(
            icon = MikaIcons.Info,
            badgeText = "CẦN CẨN TRỌNG · KIỂM TRA KỸ",
            containerBg = Color(0xFFFFF8EB),
            borderColor = Color(0xFFB26500),
            badgeBg = Color(0xFFFCEAC8),
            accentFg = Color(0xFF7D4500),
            bodyFg = Color(0xFF2A1D08),
        )
    }

    RiskLevel.SAFE -> if (isDark) {
        VerdictVisuals(
            icon = MikaIcons.Shield,
            badgeText = "AN TOÀN SƠ BỘ · CHƯA THẤY BẪY LỪA",
            containerBg = Color(0xFF112E20),
            borderColor = Color(0xFF3CCF7A),
            badgeBg = Color(0xFF17422D),
            accentFg = Color(0xFF9EF0C0),
            bodyFg = Color(0xFFEAF9F0),
        )
    } else {
        VerdictVisuals(
            icon = MikaIcons.Shield,
            badgeText = "AN TOÀN SƠ BỘ · CHƯA THẤY BẪY LỪA",
            containerBg = Color(0xFFEEFBF3),
            borderColor = Color(0xFF1B8A4B),
            badgeBg = Color(0xFFD5F5E2),
            accentFg = Color(0xFF116334),
            bodyFg = Color(0xFF0F291A),
        )
    }
}

@Composable
private fun ScamVerdictBanner(
    verdict: ScamVerdict,
    onReplayVoice: () -> Unit,
    onAskAi: (() -> Unit)?,
    onCallFamily: () -> Unit,
) {
    val c = MikaTheme.colors
    val v = verdictVisualsFor(verdict.level, c.isDark)
    val cardShape = RoundedCornerShape(20.dp)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(cardShape)
            .background(v.containerBg, cardShape)
            .border(1.5.dp, v.borderColor, cardShape)
            .padding(18.dp)
            .semantics { liveRegion = LiveRegionMode.Polite }
            .testTag("vela-scam-verdict-${verdict.level.name.lowercase()}"),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Paired Icon + Status Badge (Non-color-only signal)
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

        // Bold Vietnamese Headline
        Text(
            text = verdict.headline,
            style = MikaType.Title.copy(fontSize = 19.sp, lineHeight = 25.sp, fontWeight = FontWeight.Bold),
            color = v.bodyFg,
        )

        // Bullet Reasons
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            verdict.reasons.forEach { reason ->
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Text("•", style = MikaType.BodyStrong, color = v.accentFg, modifier = Modifier.clearAndSetSemantics {})
                    Text(
                        text = reason,
                        style = MikaType.Body.copy(lineHeight = 22.sp),
                        color = v.bodyFg,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        // Advice Callout
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(v.badgeBg.copy(alpha = 0.8f))
                .padding(13.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = "Lời khuyên an toàn:",
                style = MikaType.Label.copy(fontWeight = FontWeight.Bold),
                color = v.accentFg,
            )
            Text(
                text = verdict.advice,
                style = MikaType.Body.copy(lineHeight = 22.sp),
                color = v.bodyFg,
            )
        }

        // Action Buttons (all >= 50.dp touch height)
        val stackVerdictActions = LocalDensity.current.fontScale >= 1.3f
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (stackVerdictActions) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    VerdictActionButton(
                        text = "Đọc lại cảnh báo",
                        icon = MikaIcons.Sound,
                        onClick = onReplayVoice,
                        modifier = Modifier.fillMaxWidth().testTag("vela-scam-replay-voice"),
                    )
                    VerdictActionButton(
                        text = "Gọi hỏi người thân",
                        icon = MikaIcons.Handset,
                        onClick = onCallFamily,
                        modifier = Modifier.fillMaxWidth().testTag("vela-scam-call-family"),
                    )
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    VerdictActionButton(
                        text = "Đọc lại cảnh báo",
                        icon = MikaIcons.Sound,
                        onClick = onReplayVoice,
                        modifier = Modifier.weight(1f).testTag("vela-scam-replay-voice"),
                    )
                    VerdictActionButton(
                        text = "Gọi hỏi người thân",
                        icon = MikaIcons.Handset,
                        onClick = onCallFamily,
                        modifier = Modifier.weight(1f).testTag("vela-scam-call-family"),
                    )
                }
            }

            if (onAskAi != null) {
                VerdictActionButton(
                    text = "Nhờ AI phân tích sâu hơn",
                    icon = MikaIcons.Chats,
                    onClick = onAskAi,
                    highlighted = true,
                    modifier = Modifier.fillMaxWidth().testTag("vela-scam-ask-ai"),
                )
            }
        }
    }
}

@Composable
private fun VerdictActionButton(
    text: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    highlighted: Boolean = false,
) {
    val c = MikaTheme.colors
    val shape = RoundedCornerShape(14.dp)
    val bg = when {
        highlighted -> c.accent
        c.isDark -> Color(0xFF1A1D22)
        else -> Color.White
    }
    val fg = when {
        highlighted -> c.onAccent
        c.isDark -> Color(0xFFF4F5F7)
        else -> Color(0xFF1C1C1E)
    }
    Row(
        modifier = modifier
            .heightIn(min = 50.dp)
            .pressScale()
            .clip(shape)
            .background(bg, shape)
            .border(1.dp, if (highlighted) c.accent else c.glassEdge, shape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp), tint = if (highlighted) c.onAccent else c.accentVivid)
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
