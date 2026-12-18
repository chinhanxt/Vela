package com.wangzan101.mika.setup.ui

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.wangzan101.mika.R
import com.wangzan101.mika.browser.ui.findActivity
import com.wangzan101.mika.setup.VelaPermissions
import com.wangzan101.mika.setup.VelaPermissions.Item
import com.wangzan101.mika.setup.VelaPermissionsState
import com.wangzan101.mika.ui.components.GroupCard
import com.wangzan101.mika.ui.components.ListRow
import com.wangzan101.mika.ui.components.MikaButton
import com.wangzan101.mika.ui.components.PageBackground
import com.wangzan101.mika.ui.components.TopBar
import com.wangzan101.mika.ui.theme.MikaIcons
import com.wangzan101.mika.ui.theme.MikaTheme

/**
 * 「Cho phép Vela」:Vela 要的全部权限列在一页,只有一个「同意」键。
 * 按下去先一次申请所有还没给的系统权限(系统一类一类弹窗);选过「不再询问」的带去应用信息页;
 * 都给了以后,操作手机还没开的再带去无障碍设置。回来时自动重看哪几项给了。
 */
@Composable
fun PermissionsScreen(
    /** 操作手机(无障碍)此刻开着没有;null 表示这台手机不支持操作手机,不列这一项。 */
    accessibilityOn: Boolean?,
    onOpenAccessibility: () -> Unit,
    onBack: () -> Unit,
    onDone: () -> Unit,
) {
    val context = LocalContext.current
    val state = remember { VelaPermissionsState(context) }
    val sdk = Build.VERSION.SDK_INT
    // 从系统设置回来时重看一遍
    var tick by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        tick++
        onPauseOrDispose {}
    }
    val has = remember(tick) { VelaPermissions.has(context) }
    val missing = remember(tick) { VelaPermissions.missing(sdk, has) }
    val a11yMissing = accessibilityOn == false
    val allSet = missing.isEmpty() && !a11yMissing

    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        tick++
        if (accessibilityOn == false) onOpenAccessibility()
    }
    val accept: () -> Unit = {
        val activity = context.findActivity()
        when (val next = VelaPermissions.next(missing, state.askedBefore()) { activity?.shouldShowRequestPermissionRationale(it) == true }) {
            is VelaPermissions.Next.Ask -> {
                state.markAsked(next.permissions)
                ask.launch(next.permissions.toTypedArray())
            }
            VelaPermissions.Next.OpenAppInfo -> runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
            VelaPermissions.Next.Nothing -> if (a11yMissing) onOpenAccessibility() else onDone()
        }
    }

    PageBackground {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.navigationBars)) {
            TopBar(stringResource(R.string.perm_title), MikaIcons.Back, onBack, stringResource(R.string.back))
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
                GroupCard {
                    VelaPermissions.items(sdk).forEachIndexed { i, item ->
                        PermissionRow(icon(item), stringResource(label(item)), VelaPermissions.granted(item, sdk, has), first = i == 0)
                    }
                    if (accessibilityOn != null) {
                        PermissionRow(MikaIcons.TouchControl, stringResource(R.string.perm_accessibility), accessibilityOn)
                    }
                }
            }
            MikaButton(
                stringResource(if (allSet) R.string.perm_done else R.string.perm_accept),
                onClick = if (allSet) onDone else accept,
                modifier = Modifier.fillMaxWidth().padding(16.dp).testTag("permissions-accept"),
            )
        }
    }
}

@Composable
private fun PermissionRow(icon: ImageVector, title: String, granted: Boolean, first: Boolean = false) {
    ListRow(icon, title, first = first, modifier = Modifier.testTag("permission-row")) {
        if (granted) Icon(MikaIcons.Check, null, Modifier.size(20.dp), tint = MikaTheme.colors.ok)
    }
}

private fun icon(item: Item): ImageVector = when (item) {
    Item.Mic -> MikaIcons.Mic
    Item.Notifications -> MikaIcons.Bell
    Item.Phone -> MikaIcons.Handset
    Item.Contacts -> MikaIcons.Person
    Item.CallLog -> MikaIcons.Clock
    Item.Sms -> MikaIcons.Message
    Item.Camera -> MikaIcons.Camera
    Item.Location -> MikaIcons.Globe
    Item.Calendar -> MikaIcons.Calendar
    Item.Media -> MikaIcons.Photos
}

private fun label(item: Item): Int = when (item) {
    Item.Mic -> R.string.perm_mic
    Item.Notifications -> R.string.perm_notifications
    Item.Phone -> R.string.perm_phone
    Item.Contacts -> R.string.perm_contacts
    Item.CallLog -> R.string.perm_call_log
    Item.Sms -> R.string.perm_sms
    Item.Camera -> R.string.perm_camera
    Item.Location -> R.string.perm_location
    Item.Calendar -> R.string.perm_calendar
    Item.Media -> R.string.perm_media
}

/** 设置首页那一行右边写的:「Đủ」或「Còn N」。 */
@Composable
fun permissionsSummary(accessibilityOn: Boolean?): Pair<String, Boolean> {
    val context = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        tick++
        onPauseOrDispose {}
    }
    val left = remember(tick, accessibilityOn) {
        val has = VelaPermissions.has(context)
        VelaPermissions.items(Build.VERSION.SDK_INT).count { !VelaPermissions.granted(it, Build.VERSION.SDK_INT, has) } +
            if (accessibilityOn == false) 1 else 0
    }
    return if (left == 0) stringResource(R.string.perm_all) to true else stringResource(R.string.perm_missing, left) to false
}
