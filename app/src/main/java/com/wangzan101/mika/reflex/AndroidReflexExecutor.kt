package com.wangzan101.mika.reflex

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.app.Notification
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Path
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.AlarmClock
import android.provider.ContactsContract
import android.provider.Settings
import android.provider.Telephony
import android.view.KeyEvent
import com.wangzan101.mika.MikaApp
import com.wangzan101.mika.cap.phone.a11y.ScreenAccessibility
import com.wangzan101.mika.core.device.shell.PermissionCommands
import com.wangzan101.mika.core.reflex.ReflexIntent
import com.wangzan101.mika.core.reflex.ReflexIntent.BrightnessAction
import com.wangzan101.mika.core.reflex.ReflexIntent.ControlCommand
import com.wangzan101.mika.core.reflex.ReflexIntent.NavAction
import com.wangzan101.mika.core.reflex.ReflexIntent.SettingTarget
import com.wangzan101.mika.core.reflex.ReflexIntent.ToggleOp
import com.wangzan101.mika.core.reflex.ReflexIntent.VolumeAction
import com.wangzan101.mika.core.reflex.ReflexOutcome
import com.wangzan101.mika.core.reflex.ReflexPort
import com.wangzan101.mika.core.reflex.ScamSource
import com.wangzan101.mika.velahub.LocalVnScamDetector
import com.wangzan101.mika.velahub.RiskLevel
import com.wangzan101.mika.velahub.callscam.VelaCallScamGuardian
import com.wangzan101.mika.core.reflex.VietnameseNormalizer
import com.wangzan101.mika.task.TaskService
import com.wangzan101.mika.voice.VoicePlayback
import java.time.DayOfWeek
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Instant (< 50ms) Android executor for System 1 [ReflexIntent]s.
 * All Vietnamese replies are clean spoken prose with zero em-dashes.
 */
class AndroidReflexExecutor(private val app: MikaApp) : ReflexPort {
    @Volatile private var torchActive: Boolean = false
    @Volatile private var torchCallbackRegistered: Boolean = false
    @Volatile private var savedPreMuteVolume: Int = -1
    /** When a reflex last paused someone else's music ([SystemClock.elapsedRealtime]); a bare "tiếp tục" resumes it. */
    @Volatile private var mediaPausedAt: Long = 0L

    private val screenTools by lazy { ScreenTools(app) { runShellQuick(it) } }
    private val everyday by lazy { EverydayActions(app, ::findContactPhone) }

    private val starter = ActivityStarter { spec -> runCatching { app.startActivity(spec.toIntent()); true }.getOrDefault(false) }

    override suspend fun execute(intent: ReflexIntent): ReflexOutcome = execute(intent, voiceWasSpeaking = false)

    /**
     * [voiceWasSpeaking]: the phone's own voice was reading a reply when this came in (the caller has already cut it), so a
     * bare "dừng" was meant for Vela, not for the music.
     */
    suspend fun execute(intent: ReflexIntent, voiceWasSpeaking: Boolean): ReflexOutcome = when (intent) {
        ReflexIntent.QueryTime -> handleTime()
        ReflexIntent.QueryDate -> handleDate()
        ReflexIntent.QueryBattery -> handleBattery()
        ReflexIntent.QueryNetwork -> handleNetwork()
        is ReflexIntent.SetTorch -> handleTorch(intent)
        is ReflexIntent.AdjustVolume -> handleVolume(intent)
        is ReflexIntent.AdjustBrightness -> handleBrightness(intent)
        is ReflexIntent.ToggleSetting -> handleSetting(intent)
        is ReflexIntent.OpenApp -> handleOpenApp(intent)
        is ReflexIntent.SetAlarm -> handleSetAlarm(intent)
        is ReflexIntent.SetTimer -> handleSetTimer(intent)
        ReflexIntent.ShowAlarms -> handleShowAlarms()
        is ReflexIntent.QuickCall -> handleQuickCall(intent)
        ReflexIntent.ReadUnreadSms -> handleReadUnreadSms()
        ReflexIntent.ReadNotifications -> handleReadNotifications()
        is ReflexIntent.TaskControl -> handleTaskControl(intent, voiceWasSpeaking)
        is ReflexIntent.YouTubeSearch -> (if (DeepLinkPlans.wantsToListen(intent.query)) everyday.listen(intent.query) else null)
            ?: launchFirst(DeepLinkPlans.youTube(intent.query, youtubePackages()), starter)
        is ReflexIntent.PlayMusic -> (if (intent.query.isNotBlank()) everyday.listen(intent.query) else null) ?: launchFirst(DeepLinkPlans.music(intent.query, youtubePackages()), starter)
        is ReflexIntent.MapsQuery -> launchFirst(
            DeepLinkPlans.maps(
                intent.place,
                intent.directions,
                VietnameseAppCatalog.packagesFor("ban do").firstOrNull() ?: DeepLinkPlans.MAPS_PACKAGE,
            ),
            starter,
        )
        is ReflexIntent.WebSearch -> launchFirst(DeepLinkPlans.webSearch(intent.query), starter)
        is ReflexIntent.ZaloChat -> handleZalo(intent)
        is ReflexIntent.MediaControl -> pressMedia(intent.action)
        is ReflexIntent.CheckScam -> checkScam(intent.source)
        is ReflexIntent.ScamGuard -> scamGuard(intent.on)
        is ReflexIntent.ScreenTap, is ReflexIntent.TypeText, ReflexIntent.ReadScreen, ReflexIntent.LockScreen, ReflexIntent.TakeScreenshot,
        ReflexIntent.StorageLeft, ReflexIntent.OpenLastPhoto, is ReflexIntent.RingerMode, is ReflexIntent.LunarDate -> screenTools.run(intent)
        is ReflexIntent.ReplyMessage, is ReflexIntent.OpenMessage, ReflexIntent.WhoWrote, ReflexIntent.ClearNotifications, is ReflexIntent.AppSearch,
        is ReflexIntent.LookHelp, is ReflexIntent.Emergency, is ReflexIntent.CallFamily,
        is ReflexIntent.Weather, ReflexIntent.ReadNews, is ReflexIntent.OpenCamera, is ReflexIntent.ComposeSms,
        is ReflexIntent.ZaloRead, is ReflexIntent.ZaloSend, ReflexIntent.SendDraft -> everyday.run(intent)
        is ReflexIntent.MedicineRemind -> medicine(
            com.wangzan101.mika.velahub.meds.MedCare.add(app, intent.name, listOf(com.wangzan101.mika.core.reflex.MedSlot(intent.hour24, intent.minute))),
        )
        ReflexIntent.MedicineFromPhoto -> {
            // the camera screen reads the box, then offers the times
            com.wangzan101.mika.velahub.look.ui.LookActivity.open(app, com.wangzan101.mika.core.reflex.LookMode.Medicine, "", remind = true)
            ReflexOutcome.Handled("", "Nhắc thuốc: xem hộp thuốc", actionTag = "medicine")
        }
        ReflexIntent.MedicineList -> medicine(com.wangzan101.mika.velahub.meds.MedCare.list(app))
        ReflexIntent.MedicineStop -> medicine(com.wangzan101.mika.velahub.meds.MedCare.stop(app))
        ReflexIntent.MedicineTaken -> medicine(com.wangzan101.mika.velahub.meds.MedCare.taken(app, null))
        is ReflexIntent.Navigate -> navigate(intent.action, screenNavigator())
        is ReflexIntent.Calculate -> {
            // opening it again would replace the screen whose keys are about to be pressed
            if (intent.show && !screenTools.calculatorOpen()) VietnameseAppCatalog.launch(app, "máy tính")
            if (intent.keys.isNotEmpty() && (intent.show || screenTools.calculatorOpen())) screenTools.calculate(intent.keys)
            ReflexOutcome.Handled(spokenReply = sanitizeReply(intent.spoken), actionTag = "math")
        }
        is ReflexIntent.DirectAnswer -> ReflexOutcome.Handled(
            spokenReply = sanitizeReply(intent.answerVi),
            actionTag = intent.category,
        )
    }

    private fun medicine(reply: String) = ReflexOutcome.Handled(spokenReply = reply, actionTag = "medicine")

    /** The accessibility service as a [ScreenNavigator] on the main display; null while accessibility is off. */
    private fun screenNavigator(): ScreenNavigator? {
        val service = ScreenAccessibility.instance.value ?: return null
        val metrics = service.resources.displayMetrics
        return object : ScreenNavigator {
            override val width: Int = metrics.widthPixels
            override val height: Int = metrics.heightPixels
            override fun globalAction(action: Int): Boolean = service.performGlobalAction(action)
            override suspend fun swipe(swipe: Swipe, durationMs: Long): Boolean {
                val path = Path().apply {
                    moveTo(swipe.x, swipe.fromY)
                    lineTo(swipe.x, swipe.toY)
                }
                return service.gesture(displayId = 0, path = path, durationMs = durationMs)
            }
        }
    }

    private fun handleTime(): ReflexOutcome.Handled {
        val now = ZonedDateTime.now(effectiveZone())
        val h = now.hour
        val m = now.minute
        val timeWords = if (m == 0) "$h giờ đúng" else "$h giờ $m phút"
        val reply = sanitizeReply("Bây giờ là $timeWords.")
        return ReflexOutcome.Handled(spokenReply = reply, actionTag = "query_time")
    }

    private fun handleDate(): ReflexOutcome.Handled {
        val today = ZonedDateTime.now(effectiveZone()).toLocalDate()
        val dow = vietnameseDayOfWeek(today.dayOfWeek)
        val reply = sanitizeReply(
            "Hôm nay là $dow, ngày ${today.dayOfMonth} tháng ${today.monthValue} năm ${today.year}.",
        )
        return ReflexOutcome.Handled(spokenReply = reply, actionTag = "query_date")
    }

    private fun handleBattery(): ReflexOutcome.Handled {
        val bm = app.getSystemService(BatteryManager::class.java)
        val sticky = runCatching { app.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) }.getOrNull()
        val propPct = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
        val pct = if (propPct in 1..100) {
            propPct
        } else {
            val level = sticky?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = sticky?.getIntExtra(BatteryManager.EXTRA_SCALE, 100)?.takeIf { it > 0 } ?: 100
            if (level >= 0) (level * 100) / scale else 100
        }
        val status = sticky?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val charging = bm?.isCharging == true ||
            status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
        val reply = when {
            status == BatteryManager.BATTERY_STATUS_FULL || (charging && pct >= 100) ->
                "Pin đã đầy $pct phần trăm."
            charging ->
                "Pin hiện còn $pct phần trăm và đang sạc."
            else ->
                "Pin hiện còn $pct phần trăm."
        }
        return ReflexOutcome.Handled(spokenReply = sanitizeReply(reply), actionTag = "query_battery")
    }

    private fun handleNetwork(): ReflexOutcome.Handled {
        val cm = app.getSystemService(ConnectivityManager::class.java)
        val caps = cm?.getNetworkCapabilities(cm.activeNetwork)
        val validated = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
        val reply = when {
            caps == null -> "Điện thoại hiện chưa kết nối mạng."
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ->
                if (validated) "Điện thoại đang kết nối Wi-Fi ổn định." else "Điện thoại đang kết nối Wi-Fi."
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ->
                if (validated) "Điện thoại đang dùng dữ liệu di động ổn định." else "Điện thoại đang bật dữ liệu di động."
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) ->
                "Điện thoại đang kết nối mạng có dây."
            else -> "Điện thoại đang có kết nối mạng."
        }
        return ReflexOutcome.Handled(spokenReply = sanitizeReply(reply), actionTag = "query_network")
    }

    private fun handleTorch(intent: ReflexIntent.SetTorch): ReflexOutcome.Handled {
        val cm = app.getSystemService(CameraManager::class.java)
            ?: return ReflexOutcome.Handled(
                spokenReply = "Thiết bị này không hỗ trợ điều khiển đèn pin.",
                actionTag = "torch_unavailable",
            )
        ensureTorchCallback(cm)
        val flashCameraId = runCatching {
            cm.cameraIdList.firstOrNull { id ->
                cm.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }
        }.getOrNull()

        if (flashCameraId == null) {
            val friendly = if (intent.enable) {
                "Thiết bị này không có đèn flash nên chưa bật được đèn pin."
            } else {
                "Thiết bị này không có đèn flash."
            }
            return ReflexOutcome.Handled(spokenReply = sanitizeReply(friendly), actionTag = "torch_no_flash")
        }

        val desired = if (intent.toggle) !torchActive else intent.enable
        return try {
            cm.setTorchMode(flashCameraId, desired)
            torchActive = desired
            val reply = if (desired) "Đã bật đèn pin." else "Đã tắt đèn pin."
            ReflexOutcome.Handled(spokenReply = reply, actionTag = if (desired) "torch_on" else "torch_off")
        } catch (_: Exception) {
            ReflexOutcome.Handled(
                spokenReply = "Hiện không thể điều khiển đèn pin vì máy ảnh đang bận.",
                actionTag = "torch_busy",
            )
        }
    }

    private fun ensureTorchCallback(cm: CameraManager) {
        if (torchCallbackRegistered) return
        synchronized(this) {
            if (torchCallbackRegistered) return
            runCatching {
                cm.registerTorchCallback(
                    object : CameraManager.TorchCallback() {
                        override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
                            torchActive = enabled
                        }
                    },
                    Handler(Looper.getMainLooper()),
                )
                torchCallbackRegistered = true
            }
        }
    }

    private fun handleVolume(intent: ReflexIntent.AdjustVolume): ReflexOutcome.Handled {
        val audio = app.getSystemService(AudioManager::class.java)
            ?: return ReflexOutcome.Handled("Không truy cập được âm lượng trên thiết bị.", actionTag = "volume_error")
        val stream = AudioManager.STREAM_MUSIC
        val max = audio.getStreamMaxVolume(stream).coerceAtLeast(1)
        val current = audio.getStreamVolume(stream)
        val step = (max / 5).coerceAtLeast(1)

        val reply = when (intent.action) {
            VolumeAction.MUTE -> {
                if (current > 0) savedPreMuteVolume = current
                runCatching { audio.setStreamVolume(stream, 0, AudioManager.FLAG_SHOW_UI) }
                "Đã tắt tiếng."
            }
            VolumeAction.UNMUTE -> {
                val target = when {
                    current > 0 -> current
                    savedPreMuteVolume > 0 -> savedPreMuteVolume
                    else -> (max / 2).coerceAtLeast(1)
                }
                runCatching { audio.setStreamVolume(stream, target, AudioManager.FLAG_SHOW_UI) }
                val pct = ((target * 100) / max).coerceIn(0, 100)
                "Đã bật lại tiếng, mức $pct phần trăm."
            }
            VolumeAction.MAX -> {
                runCatching { audio.setStreamVolume(stream, max, AudioManager.FLAG_SHOW_UI) }
                "Đã mở âm lượng tối đa."
            }
            VolumeAction.SET_PERCENT -> {
                val pct = (intent.percent ?: 50).coerceIn(0, 100)
                val target = ((pct * max + 50) / 100).coerceIn(0, max)
                runCatching { audio.setStreamVolume(stream, target, AudioManager.FLAG_SHOW_UI) }
                "Đã chỉnh âm lượng ở mức $pct phần trăm."
            }
            VolumeAction.UP -> {
                val target = (current + step).coerceAtMost(max)
                runCatching { audio.setStreamVolume(stream, target, AudioManager.FLAG_SHOW_UI) }
                val pct = ((target * 100) / max).coerceIn(0, 100)
                "Đã tăng âm lượng lên $pct phần trăm."
            }
            VolumeAction.DOWN -> {
                val target = (current - step).coerceAtLeast(0)
                runCatching { audio.setStreamVolume(stream, target, AudioManager.FLAG_SHOW_UI) }
                val pct = ((target * 100) / max).coerceIn(0, 100)
                "Đã giảm âm lượng xuống $pct phần trăm."
            }
        }
        return ReflexOutcome.Handled(spokenReply = sanitizeReply(reply), actionTag = "volume_${intent.action.name.lowercase()}")
    }

    private suspend fun handleBrightness(intent: ReflexIntent.AdjustBrightness): ReflexOutcome.Handled {
        val resolver = app.contentResolver
        if (intent.action == BrightnessAction.AUTO) {
            val wrote = writeSystemInt(Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC)
            return if (wrote) {
                ReflexOutcome.Handled("Đã bật độ sáng màn hình tự động.", actionTag = "brightness_auto")
            } else {
                openSettingsAction(Settings.ACTION_DISPLAY_SETTINGS)
                ReflexOutcome.Handled("Đã mở cài đặt màn hình để bạn bật độ sáng tự động.", actionTag = "brightness_panel")
            }
        }

        val current = runCatching { Settings.System.getInt(resolver, Settings.System.SCREEN_BRIGHTNESS, 128) }
            .getOrDefault(128).coerceIn(0, 255)
        val target255 = when (intent.action) {
            BrightnessAction.MAX -> 255
            BrightnessAction.MIN -> 15
            BrightnessAction.SET_PERCENT -> (((intent.percent ?: 50).coerceIn(0, 100) * 255 + 50) / 100).coerceIn(5, 255)
            BrightnessAction.UP -> (current + 55).coerceAtMost(255)
            BrightnessAction.DOWN -> (current - 55).coerceAtLeast(15)
            BrightnessAction.AUTO -> current
        }
        val pct = ((target255 * 100) / 255).coerceIn(0, 100)
        val wrote = writeBrightness(target255)
        return if (wrote) {
            ReflexOutcome.Handled(
                spokenReply = sanitizeReply("Đã chỉnh độ sáng màn hình ở mức $pct phần trăm."),
                actionTag = "brightness_${intent.action.name.lowercase()}",
            )
        } else {
            // allowed once on this page, after that "tăng độ sáng" just works
            val page = runCatching {
                app.startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, android.net.Uri.parse("package:${app.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }.isSuccess
            if (!page) openSettingsAction(Settings.ACTION_DISPLAY_SETTINGS)
            ReflexOutcome.Handled(
                spokenReply = if (page) "Vela cần được phép chỉnh độ sáng. Bật công tắc trên màn hình này một lần, rồi nói lại nhé."
                    else "Đã mở cài đặt màn hình để bạn chỉnh độ sáng.",
                actionTag = "brightness_panel",
            )
        }
    }

    private suspend fun writeBrightness(target255: Int): Boolean {
        if (Settings.System.canWrite(app)) {
            val ok = runCatching {
                Settings.System.putInt(
                    app.contentResolver,
                    Settings.System.SCREEN_BRIGHTNESS_MODE,
                    Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL,
                )
                Settings.System.putInt(app.contentResolver, Settings.System.SCREEN_BRIGHTNESS, target255)
            }.getOrDefault(false)
            if (ok) return true
        }
        return runShellQuick("settings put system screen_brightness_mode 0 && settings put system screen_brightness $target255")
    }

    private suspend fun writeSystemInt(key: String, value: Int): Boolean {
        if (Settings.System.canWrite(app)) {
            val ok = runCatching { Settings.System.putInt(app.contentResolver, key, value) }.getOrDefault(false)
            if (ok) return true
        }
        return runShellQuick("settings put system $key $value")
    }

    private suspend fun handleSetting(intent: ReflexIntent.ToggleSetting): ReflexOutcome.Handled {
        val label = settingLabelVn(intent.target)
        if (intent.op == ToggleOp.OPEN_PANEL || intent.target == SettingTarget.GENERAL_SETTINGS) {
            openSettingsForTarget(intent.target)
            val reply = if (intent.target == SettingTarget.GENERAL_SETTINGS) {
                "Đã mở Cài đặt."
            } else {
                "Đã mở cài đặt $label."
            }
            return ReflexOutcome.Handled(spokenReply = sanitizeReply(reply), actionTag = "settings_open_${intent.target.name.lowercase()}")
        }

        val on = intent.op == ToggleOp.ON
        val verbVn = if (on) "bật" else "tắt"

        // Direct Settings.System fast-path for auto-rotate when WRITE_SETTINGS is granted
        if (intent.target == SettingTarget.AUTO_ROTATE && Settings.System.canWrite(app)) {
            val ok = runCatching {
                Settings.System.putInt(app.contentResolver, Settings.System.ACCELEROMETER_ROTATION, if (on) 1 else 0)
            }.getOrDefault(false)
            if (ok) {
                return ReflexOutcome.Handled(
                    spokenReply = "Đã $verbVn $label.",
                    actionTag = "toggle_auto_rotate_${if (on) "on" else "off"}",
                )
            }
        }

        // Paired shell helper fast-path (`svc` / `cmd`)
        val commands = shellToggleCommands(intent.target, on)
        for (cmd in commands) {
            if (runShellQuick(cmd)) {
                return ReflexOutcome.Handled(
                    spokenReply = sanitizeReply("Đã $verbVn $label."),
                    actionTag = "toggle_${intent.target.name.lowercase()}_${if (on) "on" else "off"}",
                )
            }
        }

        // No helper: do it on the settings page itself, as a finger would
        when (SettingsSwitch.set(app, intent.target, on) { openSettingsForTarget(intent.target) }) {
            SettingsSwitch.Result.Already -> return ReflexOutcome.Handled(sanitizeReply("$label đang $verbVn sẵn rồi.".replaceFirstChar { it.titlecase() }), actionTag = "toggle_${intent.target.name.lowercase()}_already")
            SettingsSwitch.Result.Done -> return ReflexOutcome.Handled(sanitizeReply("Đã $verbVn $label."), actionTag = "toggle_${intent.target.name.lowercase()}_${if (on) "on" else "off"}")
            SettingsSwitch.Result.CouldNot -> Unit
        }

        // Unpaired fallback: open Android Settings.Panel or Settings.ACTION_* sheet immediately
        openSettingsForTarget(intent.target)
        return ReflexOutcome.Handled(
            spokenReply = sanitizeReply("Đã mở bảng cài đặt $label để bạn $verbVn."),
            actionTag = "panel_${intent.target.name.lowercase()}",
        )
    }

    private fun shellToggleCommands(target: SettingTarget, on: Boolean): List<String> {
        val en = if (on) "enable" else "disable"
        return when (target) {
            SettingTarget.WIFI -> listOf("svc wifi $en", "cmd wifi set-wifi-enabled ${if (on) "enabled" else "disabled"}")
            SettingTarget.BLUETOOTH -> listOf("cmd bluetooth_manager $en", "svc bluetooth $en")
            SettingTarget.MOBILE_DATA -> listOf("svc data $en")
            SettingTarget.AIRPLANE -> listOf("cmd connectivity airplane-mode $en")
            SettingTarget.LOCATION -> listOf("cmd location set-location-enabled $on")
            SettingTarget.DND -> listOf("cmd notification set_dnd ${if (on) "on" else "off"}")
            SettingTarget.AUTO_ROTATE -> listOf("settings put system accelerometer_rotation ${if (on) 1 else 0}")
            SettingTarget.GENERAL_SETTINGS -> emptyList()
        }
    }

    private fun openSettingsForTarget(target: SettingTarget) {
        val actions = when (target) {
            SettingTarget.WIFI -> listOf(Settings.Panel.ACTION_WIFI, Settings.ACTION_WIFI_SETTINGS)
            SettingTarget.BLUETOOTH -> listOf(Settings.ACTION_BLUETOOTH_SETTINGS)
            SettingTarget.MOBILE_DATA -> listOf(Settings.Panel.ACTION_INTERNET_CONNECTIVITY, Settings.ACTION_DATA_ROAMING_SETTINGS, Settings.ACTION_WIRELESS_SETTINGS)
            SettingTarget.AIRPLANE -> listOf(Settings.ACTION_AIRPLANE_MODE_SETTINGS, Settings.ACTION_WIRELESS_SETTINGS)
            SettingTarget.LOCATION -> listOf(Settings.ACTION_LOCATION_SOURCE_SETTINGS)
            SettingTarget.DND -> listOf(
                Settings.ACTION_ZEN_MODE_PRIORITY_SETTINGS,
                Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS,
                Settings.ACTION_SOUND_SETTINGS,
            )
            SettingTarget.AUTO_ROTATE -> listOf(Settings.ACTION_DISPLAY_SETTINGS)
            SettingTarget.GENERAL_SETTINGS -> listOf(Settings.ACTION_SETTINGS)
        }
        for (action in actions) {
            if (openSettingsAction(action)) return
        }
        openSettingsAction(Settings.ACTION_SETTINGS)
    }

    private fun openSettingsAction(action: String): Boolean = runCatching {
        app.startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    }.getOrDefault(false)

    private fun settingLabelVn(target: SettingTarget): String = when (target) {
        SettingTarget.WIFI -> "Wi-Fi"
        SettingTarget.BLUETOOTH -> "Bluetooth"
        SettingTarget.MOBILE_DATA -> "dữ liệu di động"
        SettingTarget.AIRPLANE -> "chế độ máy bay"
        SettingTarget.LOCATION -> "định vị"
        SettingTarget.DND -> "chế độ không làm phiền"
        SettingTarget.AUTO_ROTATE -> "tự động xoay màn hình"
        SettingTarget.GENERAL_SETTINGS -> "Cài đặt"
    }

    private fun handleOpenApp(intent: ReflexIntent.OpenApp): ReflexOutcome {
        return when (val result = VietnameseAppCatalog.launch(app, intent.rawTarget)) {
            is VietnameseAppCatalog.LaunchResult.OpenedApp -> ReflexOutcome.Handled(
                spokenReply = sanitizeReply("Đã mở ${result.displayName}."),
                actionTag = "open_app",
            )
            is VietnameseAppCatalog.LaunchResult.OpenedWebFallback -> ReflexOutcome.Handled(
                spokenReply = sanitizeReply("Đã mở ${result.displayName} trên trình duyệt."),
                actionTag = "open_app_web",
            )
            is VietnameseAppCatalog.LaunchResult.OpenedStoreFallback -> ReflexOutcome.Handled(
                spokenReply = sanitizeReply("Ứng dụng ${result.displayName} chưa được cài, đã mở trang tải về."),
                actionTag = "open_app_store",
            )
            is VietnameseAppCatalog.LaunchResult.NotFound -> ReflexOutcome.PassToSystem2
        }
    }

    private fun handleSetAlarm(intent: ReflexIntent.SetAlarm): ReflexOutcome.Handled {
        val timeText = if (intent.minute == 0) {
            "${intent.hour24} giờ đúng"
        } else {
            "${intent.hour24} giờ ${intent.minute} phút"
        }
        val alarmIntent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_HOUR, intent.hour24)
            putExtra(AlarmClock.EXTRA_MINUTES, intent.minute)
            putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            if (!intent.label.isNullOrBlank()) putExtra(AlarmClock.EXTRA_MESSAGE, intent.label)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val started = runCatching { app.startActivity(alarmIntent); true }.getOrElse {
            runCatching {
                app.startActivity(Intent(AlarmClock.ACTION_SHOW_ALARMS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                true
            }.getOrDefault(false)
        }
        val reply = if (started) {
            "Đã đặt báo thức lúc $timeText."
        } else {
            "Thiết bị chưa có ứng dụng Đồng hồ để đặt báo thức lúc $timeText."
        }
        return ReflexOutcome.Handled(spokenReply = sanitizeReply(reply), actionTag = "set_alarm")
    }

    private fun handleSetTimer(intent: ReflexIntent.SetTimer): ReflexOutcome.Handled {
        val durationVn = formatDurationVn(intent.durationSeconds)
        val timerIntent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
            putExtra(AlarmClock.EXTRA_LENGTH, intent.durationSeconds)
            putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            if (!intent.label.isNullOrBlank()) putExtra(AlarmClock.EXTRA_MESSAGE, intent.label)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val started = runCatching { app.startActivity(timerIntent); true }.getOrElse {
            runCatching {
                app.startActivity(Intent(AlarmClock.ACTION_SHOW_ALARMS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                true
            }.getOrDefault(false)
        }
        val reply = if (started) {
            "Đã đặt hẹn giờ $durationVn."
        } else {
            "Thiết bị chưa có ứng dụng Đồng hồ để hẹn giờ $durationVn."
        }
        return ReflexOutcome.Handled(spokenReply = sanitizeReply(reply), actionTag = "set_timer")
    }

    private fun handleShowAlarms(): ReflexOutcome.Handled {
        val opened = runCatching {
            app.startActivity(Intent(AlarmClock.ACTION_SHOW_ALARMS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        }.getOrDefault(false)
        val reply = if (opened) "Đã mở danh sách báo thức." else "Không tìm thấy ứng dụng Đồng hồ trên máy."
        return ReflexOutcome.Handled(spokenReply = reply, actionTag = "show_alarms")
    }

    private suspend fun handleQuickCall(intent: ReflexIntent.QuickCall): ReflexOutcome {
        val direct = intent.directDialNumber
        if (!direct.isNullOrBlank()) {
            val ok = openDialer(direct)
            return if (ok) {
                ReflexOutcome.Handled(
                    spokenReply = sanitizeReply("Đã mở màn hình gọi số $direct."),
                    actionTag = "quick_call_number",
                )
            } else {
                ReflexOutcome.PassToSystem2
            }
        }

        val contact = withContext(Dispatchers.IO) { findContactPhone(intent.targetNameOrNumber) }
        if (contact != null) {
            val (name, number) = contact
            if (openDialer(number)) {
                return ReflexOutcome.Handled(
                    spokenReply = sanitizeReply("Đã mở cuộc gọi cho $name, số $number."),
                    actionTag = "quick_call_contact",
                )
            }
        }
        return ReflexOutcome.PassToSystem2
    }

    private fun openDialer(phoneNumber: String): Boolean = runCatching {
        val dial = Intent(Intent.ACTION_DIAL, Uri.parse("tel:${Uri.encode(phoneNumber)}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        app.startActivity(dial)
        true
    }.getOrDefault(false)

    internal fun findContactPhone(rawQuery: String): Pair<String, String>? {
        if (app.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            return null
        }
        val queryNorm = VietnameseNormalizer.analyze(rawQuery)
        val queryLower = queryNorm.cleaned
        val queryAscii = queryNorm.ascii
        if (queryAscii.isEmpty()) return null

        val cols = arrayOf(
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER,
        )
        var exactMatch: Pair<String, String>? = null
        var partialMatch: Pair<String, String>? = null

        runCatching {
            app.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                cols,
                null,
                null,
                "${ContactsContract.CommonDataKinds.Phone.STARRED} DESC, ${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} ASC",
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    val name = cursor.getString(0)?.trim()?.takeIf { it.isNotEmpty() } ?: continue
                    val number = cursor.getString(1)?.trim()?.takeIf { it.isNotEmpty() } ?: continue
                    val nameLower = name.lowercase()
                    val nameAscii = VietnameseNormalizer.stripDiacritics(nameLower).trim()
                    if (nameLower == queryLower || nameAscii == queryAscii) {
                        exactMatch = name to number
                        break
                    }
                    if (partialMatch == null && (nameAscii.split(' ').contains(queryAscii) || nameAscii.contains(queryAscii))) {
                        partialMatch = name to number
                    }
                }
            }
        }
        return exactMatch ?: partialMatch
    }

    private suspend fun handleReadUnreadSms(): ReflexOutcome.Handled = withContext(Dispatchers.IO) {
        if (app.checkSelfPermission(Manifest.permission.READ_SMS) != PackageManager.PERMISSION_GRANTED) {
            VietnameseAppCatalog.launch(app, "tin nhắn")
            return@withContext ReflexOutcome.Handled(
                spokenReply = "Đã mở ứng dụng Tin nhắn để bạn xem tin mới.",
                actionTag = "read_sms_open_app",
            )
        }

        val unread = mutableListOf<Pair<String, String>>()
        var totalUnread = 0
        runCatching {
            app.contentResolver.query(
                Telephony.Sms.Inbox.CONTENT_URI,
                arrayOf(Telephony.Sms.ADDRESS, Telephony.Sms.BODY),
                "${Telephony.Sms.READ} = 0",
                null,
                "${Telephony.Sms.DATE} DESC",
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    totalUnread++
                    if (unread.size < 2) {
                        val sender = cursor.getString(0)?.trim().orEmpty().ifEmpty { "số lạ" }
                        val body = cursor.getString(1)?.trim().orEmpty().replace('\n', ' ')
                        unread += sender to clipWords(body, 90)
                    }
                }
            }
        }

        val reply = if (totalUnread == 0 || unread.isEmpty()) {
            "Hiện không có tin nhắn mới chưa đọc."
        } else {
            val details = unread.joinToString(". ") { (sender, body) -> "Từ $sender: $body" }
            "Bạn có $totalUnread tin nhắn chưa đọc. $details."
        }
        ReflexOutcome.Handled(spokenReply = sanitizeReply(reply), actionTag = "read_unread_sms")
    }

    private fun handleReadNotifications(): ReflexOutcome.Handled {
        val active = runCatching {
            (if (app.proactiveCreated) app.proactive.activeNotifications() else null)
                ?: com.wangzan101.mika.velahub.family.FamilyNoticeListener.active()
        }.getOrNull()

        if (active == null) {
            return ReflexOutcome.Handled(
                spokenReply = "Chưa bật quyền đọc thông báo. Bạn có thể vuốt thanh thông báo từ trên xuống để xem.",
                actionTag = "notifications_permission_needed",
            )
        }

        val items = active.asSequence()
            .filter { !it.isOngoing && it.packageName != app.packageName }
            .sortedByDescending { it.postTime }
            .mapNotNull { sbn ->
                val extras = sbn.notification.extras
                val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
                val text = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: extras.getCharSequence(Notification.EXTRA_TEXT))
                    ?.toString()?.trim()?.replace('\n', ' ').orEmpty()
                if (title.isEmpty() && text.isEmpty()) return@mapNotNull null
                val appName = runCatching {
                    app.packageManager.getApplicationLabel(app.packageManager.getApplicationInfo(sbn.packageName, 0)).toString()
                }.getOrDefault(sbn.packageName.substringAfterLast('.'))
                val summary = listOf(title, text).filter { it.isNotEmpty() }.joinToString(": ")
                "$appName, ${clipWords(summary, 80)}"
            }
            .distinct()
            .toList()

        val reply = if (items.isEmpty()) {
            "Hiện không có thông báo mới nào."
        } else {
            val top = items.take(2).joinToString(". ")
            "Bạn có ${items.size} thông báo mới. $top."
        }
        return ReflexOutcome.Handled(spokenReply = sanitizeReply(reply), actionTag = "read_notifications")
    }

    /** The offline scam check on the newest message, notification or copied text; the verdict is always spoken. */
    private suspend fun checkScam(source: ScamSource): ReflexOutcome.Handled {
        val text = when (source) {
            ScamSource.LastMessage -> withContext(Dispatchers.IO) { newestSms() }
            ScamSource.LastNotification -> newestNotification()
            ScamSource.Clipboard -> withContext(Dispatchers.Main) { copiedText() }
        }
        if (text == null) {
            val why = when (source) {
                ScamSource.LastMessage -> if (app.checkSelfPermission(Manifest.permission.READ_SMS) != PackageManager.PERMISSION_GRANTED)
                    "Vela chưa được phép đọc tin nhắn, nên chưa kiểm tra được. Bạn có thể dán tin nhắn vào mục Kiểm tra lừa đảo trong Cài đặt."
                else "Không thấy tin nhắn nào để kiểm tra."
                ScamSource.LastNotification -> "Không thấy thông báo nào để kiểm tra."
                ScamSource.Clipboard -> "Không thấy nội dung nào vừa sao chép. Bạn hãy sao chép tin nhắn hoặc đường link rồi hỏi lại."
            }
            return ReflexOutcome.Handled(spokenReply = why, actionTag = "scam_check_nothing")
        }
        val verdict = LocalVnScamDetector.analyze(text)
        val spoken = when (verdict.level) {
            RiskLevel.DANGER -> "Cảnh báo: ${verdict.spokenSummary}"
            RiskLevel.CAUTION -> "Cần cẩn thận: ${verdict.spokenSummary}"
            RiskLevel.SAFE -> verdict.spokenSummary
        }
        val shown = listOf(verdict.headline, verdict.reasons.joinToString("\n") { "• $it" }, verdict.advice).filter { it.isNotBlank() }.joinToString("\n")
        return ReflexOutcome.Handled(spokenReply = sanitizeReply(spoken), displayReply = shown, actionTag = "scam_check_${verdict.level.name.lowercase()}")
    }

    private fun scamGuard(on: Boolean?): ReflexOutcome.Handled {
        val guard = VelaCallScamGuardian.get(app)
        if (on != null) guard.setShieldEnabled(on)
        val enabled = on ?: guard.state.value.shieldEnabled
        val reply = when {
            on == true -> "Đã bật chống lừa đảo khi gọi. Vela sẽ nghe cùng và cảnh báo nếu thấy dấu hiệu lừa đảo."
            on == false -> "Đã tắt chống lừa đảo khi gọi."
            enabled -> "Chống lừa đảo khi gọi đang bật."
            else -> "Chống lừa đảo khi gọi đang tắt. Bạn có thể nói: bật chống lừa đảo."
        }
        return ReflexOutcome.Handled(spokenReply = reply, actionTag = "scam_guard")
    }

    private fun newestSms(): String? {
        if (app.checkSelfPermission(Manifest.permission.READ_SMS) != PackageManager.PERMISSION_GRANTED) return null
        return runCatching {
            app.contentResolver.query(Telephony.Sms.Inbox.CONTENT_URI, arrayOf(Telephony.Sms.ADDRESS, Telephony.Sms.BODY), null, null,
                "${Telephony.Sms.DATE} DESC")?.use { c -> if (c.moveToFirst()) listOfNotNull(c.getString(0), c.getString(1)).joinToString("\n") else null }
        }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    private fun newestNotification(): String? {
        val active = runCatching { (if (app.proactiveCreated) app.proactive.activeNotifications() else null)
                ?: com.wangzan101.mika.velahub.family.FamilyNoticeListener.active() }.getOrNull() ?: return null
        return active.asSequence()
            .filter { !it.isOngoing && it.packageName != app.packageName }
            .sortedByDescending { it.postTime }
            .mapNotNull { sbn ->
                val e = sbn.notification.extras
                listOfNotNull(e.getCharSequence(Notification.EXTRA_TITLE), e.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: e.getCharSequence(Notification.EXTRA_TEXT))
                    .joinToString("\n").takeIf { it.isNotBlank() }
            }.firstOrNull()
    }

    private fun copiedText(): String? = runCatching {
        app.getSystemService(android.content.ClipboardManager::class.java)?.primaryClip?.takeIf { it.itemCount > 0 }
            ?.getItemAt(0)?.coerceToText(app)?.toString()
    }.getOrNull()?.takeIf { it.isNotBlank() }

    private fun youtubePackages(): List<String> =
        VietnameseAppCatalog.packagesFor("youtube").ifEmpty { listOf(DeepLinkPlans.YOUTUBE_PACKAGE) }

    /** The Zalo chat with a contact or number; no number resolves -> the agent. Never dials anything itself. */
    private suspend fun handleZalo(intent: ReflexIntent.ZaloChat): ReflexOutcome {
        // Zalo driven on screen (finds the person by contact, chat list or search; presses call / video call)
        everyday.run(intent).let { if (it !is ReflexOutcome.PassToSystem2) return it }
        val (name, phone) = DeepLinkPlans.zaloPhone(intent.target)?.let { intent.target to it }
            ?: withContext(Dispatchers.IO) { findContactPhone(intent.target) }
                ?.let { (name, number) -> DeepLinkPlans.zaloPhone(number)?.let { name to it } }
            ?: return ReflexOutcome.PassToSystem2
        val packages = VietnameseAppCatalog.packagesFor("zalo").ifEmpty { listOf(DeepLinkPlans.ZALO_PACKAGE) }
        return launchFirst(DeepLinkPlans.zalo(phone, name, intent.call, packages), starter)
    }

    private fun mediaKeys(): MediaKeys? {
        val audio = app.getSystemService(AudioManager::class.java) ?: return null
        return object : MediaKeys {
            override val musicActive: Boolean get() = runCatching { audio.isMusicActive }.getOrDefault(false)
            override fun press(keyCode: Int): Boolean = runCatching {
                val now = SystemClock.uptimeMillis()
                audio.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0))
                audio.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0))
                true
            }.getOrDefault(false)
        }
    }

    private fun pressMedia(action: ReflexIntent.MediaAction, keys: MediaKeys? = mediaKeys()): ReflexOutcome {
        val outcome = mediaControl(action, keys)
        if (outcome is ReflexOutcome.Handled) {
            mediaPausedAt = if (action == ReflexIntent.MediaAction.PAUSE) SystemClock.elapsedRealtime() else 0L
        }
        return outcome
    }

    private fun handleTaskControl(intent: ReflexIntent.TaskControl, voiceWasSpeaking: Boolean): ReflexOutcome {
        return when (intent.command) {
            ControlCommand.STOP, ControlCommand.CANCEL -> {
                val velaSpeaking = voiceWasSpeaking ||
                    runCatching { app.voicePlayer.state.value.let { it is VoicePlayback.Playing || it is VoicePlayback.Loading } }
                        .getOrDefault(true)
                val runsNow = app.taskState.runs.value
                if (intent.command == ControlCommand.STOP) {
                    val keys = mediaKeys()
                    if (keys != null && bareStopPausesMedia(runsNow.size, velaSpeaking, keys.musicActive)) {
                        val paused = pressMedia(ReflexIntent.MediaAction.PAUSE, keys)
                        if (paused is ReflexOutcome.Handled) return paused
                    }
                }
                runCatching { app.voicePlayer.stop() }
                val activeRuns = app.taskState.runs.value
                activeRuns.forEach { run -> runCatching { TaskService.cancel(app, run.key) } }
                runCatching { TaskService.cancel(app) }
                val reply = when {
                    activeRuns.isNotEmpty() && intent.command == ControlCommand.CANCEL -> "Đã hủy tác vụ đang chạy."
                    activeRuns.isNotEmpty() -> "Đã dừng tác vụ đang chạy."
                    intent.command == ControlCommand.CANCEL -> "Đã hủy."
                    else -> "Đã dừng lại."
                }
                ReflexOutcome.Handled(spokenReply = reply, actionTag = "task_${intent.command.name.lowercase()}")
            }
            ControlCommand.RESUME -> {
                val activeRuns = app.taskState.runs.value
                if (bareResumePlaysMedia(activeRuns.size, mediaPausedAt, SystemClock.elapsedRealtime())) {
                    val played = pressMedia(ReflexIntent.MediaAction.PLAY)
                    if (played is ReflexOutcome.Handled) return played
                }
                activeRuns.forEach { run -> runCatching { TaskService.resume(app, run.key) } }
                runCatching { TaskService.resume(app) }
                val reply = if (activeRuns.isNotEmpty()) {
                    "Đã tiếp tục tác vụ."
                } else {
                    "Hiện không có tác vụ nào đang tạm dừng."
                }
                ReflexOutcome.Handled(spokenReply = reply, actionTag = "task_resume")
            }
        }
    }

    private suspend fun runShellQuick(command: String): Boolean = withContext(Dispatchers.IO) {
        val runner = runCatching { app.phone.shellManager.commandRunner }.getOrNull() ?: return@withContext false
        try {
            val out = withTimeoutOrNull(1_200L) {
                runner.exec(PermissionCommands.checked(command))
            } ?: return@withContext false
            PermissionCommands.exitCode(out) == 0
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
    }

    companion object {
        private val VIETNAM_ZONE: ZoneId = ZoneId.of("Asia/Ho_Chi_Minh")
        private val GENERIC_UTC_IDS = setOf("UTC", "GMT", "Etc/UTC", "Etc/GMT", "Z")

        internal fun effectiveZone(): ZoneId {
            val sys = ZoneId.systemDefault()
            return if (sys.id in GENERIC_UTC_IDS) VIETNAM_ZONE else sys
        }

        internal fun vietnameseDayOfWeek(day: DayOfWeek): String = when (day) {
            DayOfWeek.MONDAY -> "Thứ hai"
            DayOfWeek.TUESDAY -> "Thứ ba"
            DayOfWeek.WEDNESDAY -> "Thứ tư"
            DayOfWeek.THURSDAY -> "Thứ năm"
            DayOfWeek.FRIDAY -> "Thứ sáu"
            DayOfWeek.SATURDAY -> "Thứ bảy"
            DayOfWeek.SUNDAY -> "Chủ nhật"
        }

        internal fun formatDurationVn(totalSeconds: Int): String {
            val hours = totalSeconds / 3600
            val minutes = (totalSeconds % 3600) / 60
            val seconds = totalSeconds % 60
            val parts = buildList {
                if (hours > 0) add("$hours giờ")
                if (minutes > 0) add("$minutes phút")
                if (seconds > 0 || isEmpty()) add("$seconds giây")
            }
            return parts.joinToString(" ")
        }

        internal fun sanitizeReply(text: String): String =
            text.replace('\u2014', ',').replace('\u2013', '-').replace(" ,", ",").trim()

        private fun clipWords(text: String, maxChars: Int): String {
            val clean = text.trim()
            return if (clean.length <= maxChars) clean else clean.take(maxChars).trimEnd() + "..."
        }
    }
}

internal fun LaunchSpec.toIntent(): Intent = Intent(action).also { intent ->
    data?.let { intent.data = Uri.parse(it) }
    packageName?.let { intent.setPackage(it) }
    categories.forEach { intent.addCategory(it) }
    extras.forEach { (key, value) -> intent.putExtra(key, value) }
    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
}

/** One straight vertical swipe in screen pixels. */
internal data class Swipe(val x: Float, val fromY: Float, val toY: Float)

/** What a [ReflexIntent.Navigate] needs from the accessibility service (an interface so the decision is testable on the JVM). */
internal interface ScreenNavigator {
    val width: Int
    val height: Int
    fun globalAction(action: Int): Boolean
    suspend fun swipe(swipe: Swipe, durationMs: Long): Boolean
}

internal const val SCROLL_SWIPE_FRACTION = 0.55f
internal const val SCROLL_SWIPE_MS = 250L

/**
 * Swipe for one scroll step: vertical, through the middle of the screen, over [SCROLL_SWIPE_FRACTION] of its height.
 * [down] means "show what is below", so the finger moves up.
 */
internal fun scrollPath(width: Int, height: Int, down: Boolean): Swipe {
    val x = width / 2f
    val mid = height / 2f
    val half = height * SCROLL_SWIPE_FRACTION / 2f
    val low = (mid + half).coerceIn(0f, height.toFloat())
    val high = (mid - half).coerceIn(0f, height.toFloat())
    return if (down) Swipe(x, fromY = low, toY = high) else Swipe(x, fromY = high, toY = low)
}

/**
 * Do a navigation reflex right away. Nothing is spoken (like Skydive: it just acts); the chat shows a short note.
 * No accessibility, or the system refuses the action -> [ReflexOutcome.PassToSystem2].
 */
internal suspend fun navigate(action: NavAction, navigator: ScreenNavigator?): ReflexOutcome {
    if (navigator == null) return ReflexOutcome.PassToSystem2
    val done = when (action) {
        NavAction.BACK -> navigator.globalAction(AccessibilityService.GLOBAL_ACTION_BACK)
        NavAction.HOME -> navigator.globalAction(AccessibilityService.GLOBAL_ACTION_HOME)
        NavAction.RECENTS -> navigator.globalAction(AccessibilityService.GLOBAL_ACTION_RECENTS)
        NavAction.SCROLL_DOWN -> navigator.swipe(scrollPath(navigator.width, navigator.height, down = true), SCROLL_SWIPE_MS)
        NavAction.SCROLL_UP -> navigator.swipe(scrollPath(navigator.width, navigator.height, down = false), SCROLL_SWIPE_MS)
    }
    if (!done) return ReflexOutcome.PassToSystem2
    val (note, tag) = when (action) {
        NavAction.BACK -> "Đã quay lại." to "nav_back"
        NavAction.HOME -> "Đã về màn hình chính." to "nav_home"
        NavAction.RECENTS -> "Đã mở ứng dụng gần đây." to "nav_recents"
        NavAction.SCROLL_DOWN -> "Đã cuộn xuống." to "nav_scroll_down"
        NavAction.SCROLL_UP -> "Đã cuộn lên." to "nav_scroll_up"
    }
    return ReflexOutcome.Handled(spokenReply = "", displayReply = note, actionTag = tag)
}
