package com.wangzan101.mika.settings.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.wangzan101.mika.MikaApp
import com.wangzan101.mika.R
import com.wangzan101.mika.settings.AccessibilityState
import com.wangzan101.mika.i18n.AppLanguage
import com.wangzan101.mika.settings.Prerequisites
import com.wangzan101.mika.settings.Problem
import com.wangzan101.mika.settings.SystemStatus
import com.wangzan101.mika.setup.ui.permissionsSummary
import com.wangzan101.mika.ui.components.AiryGroup
import com.wangzan101.mika.ui.components.AiryPage
import com.wangzan101.mika.ui.components.AiryRow
import com.wangzan101.mika.ui.components.AiryStatus
import com.wangzan101.mika.ui.components.AirySwitch
import com.wangzan101.mika.ui.components.AiryTrouble
import com.wangzan101.mika.velahub.callscam.VelaCallScamGuardian
import com.wangzan101.mika.velahub.family.FamilyInbox
import com.wangzan101.mika.velahub.live.ui.LiveBrain
import com.wangzan101.mika.velahub.orb.VelaDisplayPrefs
import com.wangzan101.mika.velahub.sos.EmergencyActivity
import com.wangzan101.mika.velahub.sos.EmergencyContacts
import com.wangzan101.mika.velahub.sos.FallWatch

/** What stands between Vela and its work. With its hands on the screen it needs no second helper, and the live voice brings its own brain. */
internal fun homeTrouble(check: Prerequisites.Check, handsOn: Boolean, live: Boolean): Problem? = check.problems.firstOrNull {
    it != Problem.FocusMayLeak && !(it is Problem.PhoneHelper && handsOn) && !(it == Problem.NoModel && live)
}

/**
 * The first page of the settings: only what the person or their family changes, in four short groups. Everything else,
 * with the search, is one line away at the bottom ("Dành cho người cài đặt"); nothing was taken out.
 */
@Composable
internal fun SettingsHomeContent(
    status: SystemStatus,
    /** The model for typing and long work; null when none is set. */
    mainModel: String?,
    onBack: () -> Unit,
    onProblem: (Problem) -> Unit,
    onOpenBrain: () -> Unit,
    onOpenPermissions: (() -> Unit)? = null,
    language: AppLanguage = AppLanguage.System,
    onOpenLanguage: () -> Unit = {},
    onOpenPause: (() -> Unit)? = null,
    mikaPaused: Boolean = false,
    autonomous: Boolean = false,
    onAutonomous: (Boolean) -> Unit = {},
    onOpenSetup: () -> Unit = {},
    onOpenTrouble: () -> Unit = {},
    scrollState: ScrollState = rememberScrollState(),
) {
    val context = LocalContext.current
    val live = (context.applicationContext as? MikaApp)?.talk?.live?.settings
    val trouble = homeTrouble(Prerequisites.check(status, hasMainModel = mainModel != null), status.accessibility == AccessibilityState.On, live?.on == true)
    val guardian = remember(context) { VelaCallScamGuardian.get(context) }
    val guard by guardian.state.collectAsState()
    var checking by remember { mutableStateOf(false) }
    var calls by remember { mutableStateOf(false) }
    val spoken by remember(context) { VelaDisplayPrefs.hideAiText(context) }.collectAsState()
    var readOn by remember(context) { mutableStateOf(FamilyInbox.readsAloud(context)) }
    var tellOn by remember(context) { mutableStateOf(guardian.tellsFamily) }
    var fallOn by remember(context) { mutableStateOf(FallWatch.enabled(context)) }

    AiryPage(stringResource(R.string.settings_title), onBack, scrollState) {
        val copy = trouble?.let(StatusCopy::banner)
        if (trouble != null && copy != null) AiryTrouble(copy.title, copy.detail, copy.link, Modifier.testTag("settings-status")) { onProblem(trouble) }
        else AiryStatus(if (mikaPaused) "Vela đang tạm dừng" else "Vela sẵn sàng", Modifier.testTag("settings-status"))

        AiryGroup("Trò chuyện") {
            AiryRow("Bộ não và giọng nói", value = if (live?.on == true) LiveBrain.name(live) else mainModel ?: stringResource(R.string.settings_not_set),
                warn = live?.on != true && mainModel == null, onClick = onOpenBrain)
            // for people who cannot read, or whose eyes are bad
            AirySwitch("Chỉ nói, không hiện chữ", spoken, "Hợp với người mắt kém") { VelaDisplayPrefs.setHideAiText(context, it) }
        }

        AiryGroup("Gia đình") {
            val first = remember(status) { EmergencyContacts.effective(context).firstOrNull()?.name }
            AiryRow("Người thân", value = first ?: "Chưa có", warn = first == null) { EmergencyActivity.setup(context) }
            AirySwitch("Đọc tin nhắn cho nghe", readOn, "Người thân nhắn Zalo, Vela đọc to lên") { readOn = it; FamilyInbox.setReadsAloud(context, it) }
            AirySwitch("Báo con khi có cuộc gọi lừa đảo", tellOn, "Nhắn Zalo, không được thì nhắn SMS") { tellOn = it; guardian.tellsFamily = it }
            AirySwitch("Phát hiện ngã", fallOn, "Hỏi thăm trước, rồi gọi người thân") { fallOn = it; FallWatch.setEnabled(context, it) }
        }

        AiryGroup("An toàn") {
            AiryRow(stringResource(R.string.scam_check), modifier = Modifier.testTag("settings-scam-check")) { checking = true }
            AiryRow(stringResource(R.string.scam_calls), value = stringResource(if (guard.shieldEnabled) R.string.scam_on else R.string.scam_off), warn = !guard.shieldEnabled,
                modifier = Modifier.testTag("settings-scam-calls")) { calls = true }
            AirySwitch("Hỏi trước khi làm", !autonomous, "Trước khi gửi, xoá, đặt mua", Modifier.testTag("settings-autonomy-bar")) { onAutonomous(!it) }
        }

        AiryGroup("Điện thoại") {
            onOpenPermissions?.let { open ->
                val (text, ok) = permissionsSummary(if (status.sdkInt >= Prerequisites.MIN_SDK) status.accessibility == AccessibilityState.On else null)
                AiryRow("Quyền của Vela", value = text, warn = !ok, modifier = Modifier.testTag("settings-permissions"), onClick = open)
            }
            AiryRow("Cỡ chữ và ngôn ngữ", value = languageLabel(language), onClick = onOpenLanguage)
            AiryRow("Thêm nút Gọi Vela vào thanh kéo xuống") { com.wangzan101.mika.velahub.VelaTileService.offer(context) }
            onOpenPause?.let { AiryRow(stringResource(R.string.pause_title), value = if (mikaPaused) stringResource(R.string.pause_helper_paused) else null, warn = mikaPaused, onClick = it) }
        }

        AiryGroup("Khác") {
            AiryRow("Sổ ghi lỗi", quiet = true, onClick = onOpenTrouble)
            AiryRow(stringResource(R.string.settings_setup), quiet = true, modifier = Modifier.testTag("settings-setup"), onClick = onOpenSetup)
        }
    }

    if (checking) com.wangzan101.mika.velahub.ui.VelaScamShieldSheet(onDismiss = { checking = false }, onSwitchToCallShield = { checking = false; calls = true })
    if (calls) com.wangzan101.mika.velahub.ui.VelaCallScamSheet(onDismiss = { calls = false })
}

/** Which brain does what, and the voice: everything about talking in one place. */
@Composable
internal fun BrainContent(
    mainModel: String?,
    onBack: () -> Unit,
    onOpenModels: () -> Unit,
    onOpenListen: (() -> Unit)?,
    onOpenSpeak: (() -> Unit)?,
    scrollState: ScrollState = rememberScrollState(),
) = AiryPage("Bộ não và giọng nói", onBack, scrollState) {
    AiryGroup("Khi trò chuyện") { LiveBrain.Rows() }
    AiryGroup("Khi gõ chữ và việc dài") {
        AiryRow("Não phụ", value = mainModel ?: stringResource(R.string.settings_not_set), hint = "Cũng là dự phòng khi não chính mất kết nối", warn = mainModel == null, onClick = onOpenModels)
    }
    AiryGroup("Giọng trên máy") {
        onOpenListen?.let { AiryRow(stringResource(R.string.settings_listen), onClick = it) }
        onOpenSpeak?.let { AiryRow(stringResource(R.string.settings_speak), onClick = it) }
    }
}
