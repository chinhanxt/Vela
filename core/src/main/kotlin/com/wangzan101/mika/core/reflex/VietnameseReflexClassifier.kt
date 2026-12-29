package com.wangzan101.mika.core.reflex

import com.wangzan101.mika.core.reflex.ReflexIntent.BrightnessAction
import com.wangzan101.mika.core.reflex.ReflexIntent.ControlCommand
import com.wangzan101.mika.core.reflex.ReflexIntent.NavAction
import com.wangzan101.mika.core.reflex.ReflexIntent.SettingTarget
import com.wangzan101.mika.core.reflex.ReflexIntent.ToggleOp
import com.wangzan101.mika.core.reflex.ReflexIntent.VolumeAction

/**
 * Ultra-fast (< 0.3ms) rule-based System 1 Vietnamese Reflex classifier.
 *
 * Design principles:
 * - Zero false-positive hijacking of multi-step or reasoning queries: any hypothetical question ("nếu", "tại sao",
 *   "làm sao", "có nên"), chained instruction ("Mở Zalo nhắn cho Lan chiều nay...", "bật wifi rồi mở youtube"), or
 *   in-app work beyond one intent ("mở youtube tìm nhạc rồi chia sẻ cho con") returns `null` so System 2 handles it.
 * - Multi-part requests one Android intent can finish ("Mở YouTube tìm nhạc Bolero", "chỉ đường đến chợ Bến Thành",
 *   "dừng nhạc") are deep links, see [VietnameseDeepLinks].
 * - Dialect & diacritic agnostic: matches both accented Vietnamese and diacritic-stripped ASCII projection.
 */
object VietnameseReflexClassifier {
    private const val MAX_REFLEX_CHARS = 110

    // Hypothetical, explanatory, or troubleshooting questions always belong to System 2
    private val HYPOTHETICAL_OR_WHY = Regex(
        """(?<![\p{L}\p{N}])(?:nếu|giả sử|tại sao|vì sao|sao lại|làm sao|như thế nào|bằng cách nào|có nên|hướng dẫn|cách bật|cách tắt|cách mở|là gì|nghĩa là)(?![\p{L}\p{N}])""",
    )
    private val HYPOTHETICAL_ASCII = Regex(
        """\b(?:gia su|tai sao|vi sao|sao lai|lam sao|nhu the nao|bang cach nao|co nen|huong dan|cach bat|cach tat|cach mo|ngia la|nghia la)\b""",
    )

    // Chained multi-action connectors: "rồi <verb>", "xong <verb>", "sau đó <verb>", "và <verb>", "để <verb>"
    private val COMPOUND_CHAIN_ASCII = Regex(
        """\b(?:roi|xong|sau do|tiep theo|va|de)\s+(?:nhan|gui|goi|tim|kiem|tra|xem|coi|mua|dat|chup|quay|bat|tat|mo|dong|vao|doc|viet|hoi|bao|noi|chuyen|thanh toan|chi duong|phat|nghe)\b""",
    )

    // Secondary task verbs inside an OpenApp target ("Mở Zalo nhắn cho Lan", "Mở YouTube nghe nhạc", "Mở bản đồ chỉ đường...",
    // "Mở YouTube bật nhạc"): opening the app alone would only do half of what was asked, so the whole goes to System 2
    private val OPEN_APP_SECONDARY_TASK_ASCII = Regex(
        """\b(?:bat|mo|tat|choi|nhan|gui|goi|tim|kiem|tra cuu|dat|mua|chi duong|dan duong|di toi|di den|den|xem|coi|nghe|phat|bat bai|mo bai|chuyen|thanh toan|dang|viet|hoi|doc|tai|cai dat\s+\S+\s+cho)\b""",
    )

    // Foreign timezone queries ("ở Mỹ mấy giờ", "bên Nhật mấy giờ") -> System 2
    private val FOREIGN_PLACE_TIME_ASCII = Regex(
        """\b(?:o|ben|tai|gio)\s+(?:my|nhat|han|anh|phap|duc|uc|singapore|thai lan|trung quoc|canada|london|tokyo|new york|paris)\b""",
    )

    // Task control exact utterances
    private val STOP_EXACT = setOf(
        "dung", "dung lai", "ngung", "ngung lai", "thoi", "thoi dung", "thoi dung lai",
        "khoan", "khoan da", "tam dung", "stop",
    )
    private val CANCEL_EXACT = setOf(
        "huy", "huy bo", "huy di", "huy lenh", "huy tac vu", "bo qua di", "cancel",
    )
    private val RESUME_EXACT = setOf(
        "tiep tuc", "tiep tuc di", "lam tiep", "lam tiep di", "chay tiep",
    )

    // Screen navigation: the whole utterance must be the command ("quay lại bài hát trước" is not BACK).
    // Polite tails ("nhé", "giúp tôi") are already stripped by the normalizer; a bare trailing "đi"/"nào" is allowed here.
    private const val NAV_TAIL = """(?:\s+(?:di|nao))?"""
    private val NAV_BACK_ASCII = Regex("""^(?:quay lai|tro lai|lui lai)$NAV_TAIL$""")
    private val NAV_HOME_ASCII = Regex("""^(?:ve|ra|quay ve|tro ve)\s+(?:man hinh chinh|trang chu)$NAV_TAIL$""")
    private val NAV_RECENTS_ASCII = Regex(
        """^(?:mo|xem)\s+(?:cac\s+)?(?:ung dung|app)\s+(?:gan day|dang mo)$NAV_TAIL$""",
    )
    private val NAV_SCROLL_DOWN_ASCII = Regex(
        """^(?:(?:cuon|keo|luot)\s+xuong(?:\s+(?:nua|tiep|them))?|xuong (?:nua|tiep))$NAV_TAIL$""",
    )
    private val NAV_SCROLL_UP_ASCII = Regex(
        """^(?:(?:cuon|keo|luot)\s+len(?:\s+(?:nua|tiep|them|tren))?|len (?:tren|nua|tiep))$NAV_TAIL$""",
    )

    // Time & Date
    private val TIME_QUERY_ASCII = Regex(
        """^(?:(?:xem|kiem tra|cho biet)\s+)?(?:bay gio\s+|gio\s+|hien tai\s+)?(?:la\s+)?(?:may gio(?:\s+roi)?|xem gio|bao gio)(?:\s+bay gio|\s+roi|\s+vay)?$""",
    )
    private val DATE_QUERY_ASCII = Regex(
        """^(?:(?:xem|kiem tra|cho biet)\s+)?(?:hom nay|nay)\s+(?:la\s+)?(?:thu may|ngay may|ngay bao nhieu|mung may|thu may ngay may)(?:\s+roi|\s+vay)?$|^(?:xem ngay|xem lich)\s*(?:hom nay)?$""",
    )

    // Battery & Network
    private val BATTERY_QUERY_ASCII = Regex(
        """^(?:pin(?:\s+may|\s+dien thoai)?\s+(?:con\s+)?(?:bao nhieu(?:\s+phan tram)?(?:\s+roi)?|may phan tram|yeu chua|day chua)|con\s+(?:bao nhieu|may)\s+(?:phan tram\s+)?pin|may phan tram pin(?:\s+roi)?|(?:kiem tra|xem)\s+(?:dung luong\s+)?pin|dung luong pin|may con pin khong|dang sac pin(?:\s+khong)?)$""",
    )
    private val NETWORK_QUERY_ASCII = Regex(
        """^(?:kiem tra mang|xem ket noi mang|tinh trang mang|mang\s+(?:co\s+)?on khong|co mang khong|co wifi khong|wifi dang bat khong|dang ket noi\s+(?:mang|wifi)(?:\s+nao|\s+khong)?)$""",
    )

    // Torch / Flashlight
    private val TORCH_ON_ASCII = Regex(
        """^(?:(?:bat|mo|cham)\s+(?:den pin|den flash|flash)|(?:den pin|den flash)\s+(?:bat|len|sang len))$""",
    )
    private val TORCH_OFF_ASCII = Regex(
        """^(?:(?:tat|dong)\s+(?:den pin|den flash|flash)|(?:den pin|den flash)\s+tat)$""",
    )

    // Volume
    private val VOLUME_PERCENT_ASCII = Regex(
        """^(?:dat|chinh|cho|tang|giam|mo|van)?\s*(?:am luong|loa|tieng|am thanh)\s*(?:len|xuong|o|muc|ve)?\s*(\d{1,3})\s*(?:%|phan tram)$""",
    )
    private val VOLUME_MUTE_ASCII = Regex(
        """^(?:tat\s+(?:tieng|am|am thanh|loa)|im lang|che do im lang)$""",
    )
    private val VOLUME_UNMUTE_ASCII = Regex(
        """^(?:(?:bat|mo)\s+(?:lai\s+)?(?:tieng|am thanh|loa))$""",
    )
    private val VOLUME_MAX_ASCII = Regex(
        """^(?:(?:tang|mo|cho|van)?\s*(?:am luong|loa|tieng)\s+(?:toi da|het co|max|cao nhat)|to het co|max am luong)$""",
    )
    private val VOLUME_UP_ASCII = Regex(
        """^(?:(?:tang|cho to|van to|mo to|to|lon)\s+(?:am luong|tieng|loa|am thanh)(?:\s+len)?|(?:am luong|tieng|loa)\s+(?:to len|lon len|tang len)|noi to len)$""",
    )
    private val VOLUME_DOWN_ASCII = Regex(
        """^(?:(?:giam|ha|bot|cho nho|van nho|mo nho|nho|be)\s+(?:am luong|tieng|loa|am thanh)(?:\s+xuong)?|(?:am luong|tieng|loa)\s+(?:nho xuong|be xuong|giam xuong)|noi nho xuong)$""",
    )

    // Brightness
    private val BRIGHTNESS_PERCENT_ASCII = Regex(
        """^(?:dat|chinh|cho|tang|giam)?\s*(?:do sang(?:\s+man hinh)?|man hinh\s+sang)\s*(?:len|xuong|o|muc|ve)?\s*(\d{1,3})\s*(?:%|phan tram)$""",
    )
    private val BRIGHTNESS_AUTO_ASCII = Regex(
        """^(?:(?:bat|chinh|dat)\s+)?do sang(?:\s+man hinh)?\s+tu dong$""",
    )
    private val BRIGHTNESS_MAX_ASCII = Regex(
        """^(?:(?:tang|chinh|dat)?\s*do sang(?:\s+man hinh)?\s+(?:toi da|het co|cao nhat)|man hinh sang het co|sang het co)$""",
    )
    private val BRIGHTNESS_MIN_ASCII = Regex(
        """^(?:(?:giam|ha|chinh|dat)?\s*do sang(?:\s+man hinh)?\s+(?:toi thieu|thap nhat)|man hinh toi het co)$""",
    )
    private val BRIGHTNESS_UP_ASCII = Regex(
        """^(?:(?:tang|them)\s+(?:do sang|anh sang|sang)(?:\s+man hinh)?(?:\s+len)?|cho man hinh sang len|man hinh toi qua)$""",
    )
    private val BRIGHTNESS_DOWN_ASCII = Regex(
        """^(?:(?:giam|ha|bot)\s+(?:do sang|anh sang|sang)(?:\s+man hinh)?(?:\s+xuong)?|cho man hinh toi xuong|man hinh choi qua|man hinh sang qua)$""",
    )

    // System Settings toggles & panels
    private val OPEN_SETTING_PANEL_ASCII = Regex(
        """^(?:mo|vao)\s+cai dat(?:\s+(.+))?$""",
    )
    private val TOGGLE_SETTING_ASCII = Regex(
        """^(bat|mo|tat|dong|ngat|khoa)\s+(.+)$""",
    )

    // Alarm & Timer
    private val SHOW_ALARMS_ASCII = Regex(
        """^(?:mo|xem|kiem tra)\s+(?:danh sach\s+)?bao thuc$""",
    )
    private val TIMER_COMMAND = Regex(
        """^(?:đặt hẹn giờ|hẹn giờ|bấm giờ|đếm ngược|báo thức sau|nhắc sau|dat hen gio|hen gio|bam gio|dem nguoc|bao thuc sau|nhac sau)\s+(.+)$""",
    )
    private val ALARM_COMMAND = Regex(
        """^(?:đặt báo thức|hẹn báo thức|báo thức|gọi dậy|đánh thức|hẹn giờ|dat bao thuc|hen bao thuc|bao thuc|goi day|danh thuc|hen gio)\s+(.+)$""",
    )

    // Unread SMS & Notifications
    private val READ_SMS_ASCII = Regex(
        """^(?:doc|xem|kiem tra)\s+tin nhan(?:\s+moi|\s+chua doc|\s+sms)?$|^co tin nhan(?:\s+sms)?\s+moi(?:\s+khong|\s+chua)?$|^tin nhan(?:\s+chua doc|\s+moi)$""",
    )
    private val READ_NOTIFICATIONS_ASCII = Regex(
        """^(?:doc|xem|kiem tra)\s+thong bao(?:\s+moi)?$|^co thong bao(?:\s+gi)?(?:\s+moi)?(?:\s+khong|\s+chua)?$|^thong bao moi$""",
    )

    // Quick Call
    private val QUICK_CALL_CLEANED = Regex(
        """^(?:gọi điện thoại|gọi điện|gọi|quay số|bấm số|goi dien thoai|goi dien|goi|quay so|bam so)\s+(?:cho\s+|tới\s+|đến\s+|số\s+|toi\s+|den\s+|so\s+)?(.+)$""",
    )
    private val VOIP_OR_COMPLEX_CALL_ASCII = Regex(
        """\b(?:zalo|messenger|facebook|telegram|viber|whatsapp|facetime|video|noi|bao|nhan|hoi|rang)\b""",
    )
    private val PHONE_DIGITS = Regex("""^\+?[0-9][0-9\s.\-]{1,16}[0-9]$|^[0-9]{3,15}$""")

    // Open App
    private val OPEN_APP_CLEANED = Regex(
        """^(mở|vào|chạy|khởi động|bật|mo|vao|chay|khoi dong|bat)\s+(?:ứng dụng\s+|app\s+|phần mềm\s+|ung dung\s+|phan mem\s+)?(.+?)(?:\s+lên|\s+len)?$""",
    )

    // Known app targets allowed with "bật <app>" (so "bật quạt phòng khách" does not falsely trigger OpenApp)
    private val KNOWN_APP_ASCII = setOf(
        "zalo", "youtube", "grab", "xanh sm", "be", "momo", "vneid", "facebook", "messenger", "tiktok",
        "ban do", "google maps", "maps", "chrome", "trinh duyet", "may anh", "camera", "dien thoai",
        "tin nhan", "bao thuc", "dong ho", "cai dat", "danh ba", "lich", "may tinh", "thu vien", "anh",
        "zalopay", "shopee", "lazada", "tiki", "zing mp3", "vnexpress",
    )

    fun classify(userText: String): ReflexIntent? =
        VietnameseMedicineCommands.medicine(classifyRaw(userText) ?: withoutParticles(userText)?.let(::classifyRaw))

    /** What people put at the end of an order without meaning anything by it: "tắt đèn pin đi", "mở zalo coi con". */
    private val PARTICLES = Regex(
        """(?:\s+(?:đi|coi|nghen|nghe|hen|hén|nè|này|nhé|nha|nhá|với|cái|mà|nào|luôn|giúp|giùm|dùm|(?:con|cháu|em|vela)(?:\s+(?:ơi|nhé|nha|à|ạ))?))+[\s.!?,]*$""",
        RegexOption.IGNORE_CASE,
    )
    /** Here "đi" is the word itself: "chỉ đường đi", "mấy giờ xe đi". */
    private val REAL_GOING = Regex("""(?:đường|lối|chuyến|ngày|giờ|xe|tàu|bay|cách|muốn|phải|nên|để|hướng)\s+đi\b""", RegexOption.IGNORE_CASE)

    /** The order without its closing particles, tried only when the whole sentence meant nothing; null when there are none. */
    private fun withoutParticles(text: String): String? {
        val t = java.text.Normalizer.normalize(text.trim(), java.text.Normalizer.Form.NFC)
        if (REAL_GOING.containsMatchIn(t)) return null
        return PARTICLES.replace(t, "").trim().takeIf { it != t && it.contains(' ') }
    }

    private fun classifyRaw(userText: String): ReflexIntent? {
        if (userText.isBlank()) return null
        val norm = VietnameseNormalizer.analyze(userText)
        val cleaned = norm.cleaned
        val ascii = norm.ascii
        if (cleaned.isEmpty() || cleaned.length > MAX_REFLEX_CHARS) return null

        // 1. Task control checks run first on exact short phrases ("dừng lại", "hủy", "tiếp tục")
        matchTaskControl(ascii)?.let { return it }

        // 2. Explicit web searches ("tra google tại sao trời mưa") ask for a search page even when the query is a question
        VietnameseDeepLinks.matchWebSearch(cleaned, ascii)?.let { return it }

        // 2a. Emergency ("cứu tôi", "tôi bị ngã"): exclamations, checked before anything that could swallow them
        VietnameseCareCommands.matchFamilyCall(norm.original, ascii)?.let { return it }
        // "mua ba ký cam mỗi ký 45 nghìn, đưa 200 nghìn thối lại bao nhiêu", "mở máy tính tính giúp 12 nhân 15"
        EverydaySums.match(norm.original)?.let { return it }
        if (EverydaySums.opensOnly(norm.original)) {
            return if (EverydaySums.unfinished(norm.original)) ReflexIntent.Calculate("", "Vâng, bác đọc phép tính đi ạ.", show = true)
            else ReflexIntent.OpenApp("máy tính", "may tinh")
        }
        // tools over any app and small answers (lịch âm, phép tính): often asked as questions, so before the question guard
        VietnameseToolCommands.match(norm.original, ascii)?.let { return it }
        // medicine reminders that ask back ("nhắc tôi uống thuốc này", "tôi uống thuốc rồi"): before "thuốc này" is a photo question
        VietnameseMedicineCommands.match(ascii)?.let { return it }
        VietnameseCareCommands.matchEmergency(norm.original, ascii)?.let { return it }

        // 2b. Scam checks and the call guard switch: worded as questions, so before the question guard
        VietnameseScamCommands.match(ascii)?.let { return it }

        // 2c. Weather is asked as a question ("hôm nay trời có mưa không"), so before the question guard
        VietnameseEverydayCommands.matchWeather(cleaned, ascii)?.let { return it }

        // 2c'. "Có ai nhắn tin không" is asked as a question too
        VietnameseAppCommands.match(cleaned, ascii)?.takeIf { it is ReflexIntent.WhoWrote || it is ReflexIntent.ReplyMessage }?.let { return it }

        // 2d. "Nhìn giúp tôi" / "thuốc này là thuốc gì": a photo explained aloud; usually asked as a question
        VietnameseCareCommands.matchLook(norm.original, cleaned, ascii)?.let { return it }

        // 3. Hypothetical / reasoning guardrail -> hand off to System 2
        if (isHypothetical(cleaned, ascii)) return null

        // 4. One-intent deep links and media keys ("mở youtube tìm nhạc Sơn Tùng", "chỉ đường đến…", "dừng nhạc").
        //    Before the chain guard: they accept "mở X rồi/và <one search>" and reject any further action themselves.
        VietnameseDeepLinks.matchMediaControl(ascii)?.let { return it }
        VietnameseDeepLinks.match(cleaned, ascii)?.let { return it }

        // 4b. Everyday requests (reminders, bare alarms, camera, news, SMS, Zalo read/send): anchored patterns whose free
        //     text (a reminder label, a message body) may itself contain "rồi"/"và", so before the chain guard
        VietnameseAppCommands.match(cleaned, ascii)?.let { return it }
        VietnameseEverydayCommands.match(cleaned, ascii)?.let { return it }

        // 5. Global compound / multi-step guardrail -> hand off to System 2
        if (isCompoundOrComplex(cleaned, ascii)) return null

        // 6. Screen navigation (before OpenApp so "mở ứng dụng gần đây" is RECENTS, not an app named "gần đây")
        matchNavigation(ascii)?.let { return it }

        // 3b. Time & Date
        if (TIME_QUERY_ASCII.matches(ascii) && !FOREIGN_PLACE_TIME_ASCII.containsMatchIn(ascii)) {
            return ReflexIntent.QueryTime
        }
        if (DATE_QUERY_ASCII.matches(ascii) && !ascii.contains("am lich") && !ascii.contains("lich am")) {
            return ReflexIntent.QueryDate
        }

        // 4. Battery & Network
        if (BATTERY_QUERY_ASCII.matches(ascii)) return ReflexIntent.QueryBattery
        if (NETWORK_QUERY_ASCII.matches(ascii)) return ReflexIntent.QueryNetwork

        // 5. Torch / Flashlight
        if (TORCH_ON_ASCII.matches(ascii)) return ReflexIntent.SetTorch(enable = true)
        if (TORCH_OFF_ASCII.matches(ascii)) return ReflexIntent.SetTorch(enable = false)

        // 6. Volume & Brightness
        matchVolume(ascii)?.let { return it }
        matchBrightness(ascii)?.let { return it }

        // 7. Read Unread SMS & Notifications
        if (READ_SMS_ASCII.matches(ascii)) return ReflexIntent.ReadUnreadSms
        if (READ_NOTIFICATIONS_ASCII.matches(ascii)) return ReflexIntent.ReadNotifications

        // 8. Alarm & Timer (before generic OpenApp so "mở báo thức" / "đặt báo thức 6 rưỡi sáng" hits Alarm)
        matchAlarmOrTimer(cleaned, ascii)?.let { return it }

        // 9. System Settings toggles & panels
        matchSystemSetting(ascii)?.let { return it }

        // 10. Quick Call
        matchQuickCall(cleaned, ascii)?.let { return it }

        // 11. Open App (strict single-intent check; any extra instructions pass to System 2)
        matchOpenApp(cleaned, ascii)?.let { return it }

        // 12. System 1.5 instant math, spoken money, traditional unit conversions, and relative solar dates
        VietnameseLunarAndMath.tryClassify(cleaned, ascii, original = norm.original)?.let { return it }

        return null
    }

    private fun isHypothetical(cleaned: String, ascii: String): Boolean =
        HYPOTHETICAL_OR_WHY.containsMatchIn(cleaned) || HYPOTHETICAL_ASCII.containsMatchIn(ascii)

    internal fun isCompoundOrComplex(cleaned: String, ascii: String): Boolean {
        if (isHypothetical(cleaned, ascii)) return true
        if (COMPOUND_CHAIN_ASCII.containsMatchIn(ascii)) return true
        if (cleaned.contains('\n')) return true
        return false
    }

    private fun matchTaskControl(ascii: String): ReflexIntent.TaskControl? = when (ascii) {
        in STOP_EXACT -> ReflexIntent.TaskControl(ControlCommand.STOP)
        in CANCEL_EXACT -> ReflexIntent.TaskControl(ControlCommand.CANCEL)
        in RESUME_EXACT -> ReflexIntent.TaskControl(ControlCommand.RESUME)
        else -> null
    }

    private fun matchNavigation(ascii: String): ReflexIntent.Navigate? {
        val action = when {
            NAV_BACK_ASCII.matches(ascii) -> NavAction.BACK
            NAV_HOME_ASCII.matches(ascii) -> NavAction.HOME
            NAV_RECENTS_ASCII.matches(ascii) -> NavAction.RECENTS
            NAV_SCROLL_DOWN_ASCII.matches(ascii) -> NavAction.SCROLL_DOWN
            NAV_SCROLL_UP_ASCII.matches(ascii) -> NavAction.SCROLL_UP
            else -> return null
        }
        return ReflexIntent.Navigate(action)
    }

    private fun matchVolume(ascii: String): ReflexIntent.AdjustVolume? {
        VOLUME_PERCENT_ASCII.matchEntire(ascii)?.let { m ->
            val pct = m.groupValues[1].toIntOrNull()?.coerceIn(0, 100) ?: return null
            return ReflexIntent.AdjustVolume(VolumeAction.SET_PERCENT, pct)
        }
        if (VOLUME_MUTE_ASCII.matches(ascii)) return ReflexIntent.AdjustVolume(VolumeAction.MUTE)
        if (VOLUME_UNMUTE_ASCII.matches(ascii)) return ReflexIntent.AdjustVolume(VolumeAction.UNMUTE)
        if (VOLUME_MAX_ASCII.matches(ascii)) return ReflexIntent.AdjustVolume(VolumeAction.MAX)
        if (VOLUME_UP_ASCII.matches(ascii)) return ReflexIntent.AdjustVolume(VolumeAction.UP)
        if (VOLUME_DOWN_ASCII.matches(ascii)) return ReflexIntent.AdjustVolume(VolumeAction.DOWN)
        return null
    }

    private fun matchBrightness(ascii: String): ReflexIntent.AdjustBrightness? {
        BRIGHTNESS_PERCENT_ASCII.matchEntire(ascii)?.let { m ->
            val pct = m.groupValues[1].toIntOrNull()?.coerceIn(0, 100) ?: return null
            return ReflexIntent.AdjustBrightness(BrightnessAction.SET_PERCENT, pct)
        }
        if (BRIGHTNESS_AUTO_ASCII.matches(ascii)) return ReflexIntent.AdjustBrightness(BrightnessAction.AUTO)
        if (BRIGHTNESS_MAX_ASCII.matches(ascii)) return ReflexIntent.AdjustBrightness(BrightnessAction.MAX)
        if (BRIGHTNESS_MIN_ASCII.matches(ascii)) return ReflexIntent.AdjustBrightness(BrightnessAction.MIN)
        if (BRIGHTNESS_UP_ASCII.matches(ascii)) return ReflexIntent.AdjustBrightness(BrightnessAction.UP)
        if (BRIGHTNESS_DOWN_ASCII.matches(ascii)) return ReflexIntent.AdjustBrightness(BrightnessAction.DOWN)
        return null
    }

    private fun matchAlarmOrTimer(cleaned: String, ascii: String): ReflexIntent? {
        if (SHOW_ALARMS_ASCII.matches(ascii)) return ReflexIntent.ShowAlarms

        // Timer first when phrased as a countdown duration ("hẹn giờ 5 phút", "đếm ngược 45 giây", "báo thức sau 10 phút")
        TIMER_COMMAND.matchEntire(cleaned)?.let { m ->
            val tail = m.groupValues[1].trim()
            val seconds = VietnameseTimeParser.parseDurationSeconds(tail)
            if (seconds != null) {
                return ReflexIntent.SetTimer(seconds, extractTimerOrAlarmLabel(tail))
            }
        }

        // Clock alarm ("đặt báo thức 6 rưỡi sáng", "báo thức 7 giờ kém 15", "hẹn giờ lúc 6h30 sáng")
        ALARM_COMMAND.matchEntire(cleaned)?.let { m ->
            val tail = m.groupValues[1].trim()
            val parsedTime = VietnameseTimeParser.parseClockTime(tail)
            if (parsedTime != null) {
                return ReflexIntent.SetAlarm(parsedTime.hour24, parsedTime.minute, extractTimerOrAlarmLabel(tail))
            }
            // Fallback: "đặt báo thức 10 phút nữa" -> timer!
            if (ascii.contains("nua") || ascii.contains("sau")) {
                VietnameseTimeParser.parseDurationSeconds(tail)?.let { secs ->
                    return ReflexIntent.SetTimer(secs, null)
                }
            }
        }
        return null
    }

    private fun extractTimerOrAlarmLabel(tail: String): String? {
        val labelMatch = Regex("""(?<![\p{L}\p{N}])(?:nhãn|nhan|tên|ten|ghi chú|ghi chu)\s+(.+)$""").find(tail)
        return labelMatch?.groupValues?.get(1)?.trim()?.takeIf { it.isNotEmpty() }
    }

    private fun matchSystemSetting(ascii: String): ReflexIntent.ToggleSetting? {
        OPEN_SETTING_PANEL_ASCII.matchEntire(ascii)?.let { m ->
            val sub = m.groupValues[1].trim()
            if (sub.isEmpty()) return ReflexIntent.ToggleSetting(SettingTarget.GENERAL_SETTINGS, ToggleOp.OPEN_PANEL)
            val target = resolveSettingTarget(sub) ?: return null
            return ReflexIntent.ToggleSetting(target, ToggleOp.OPEN_PANEL)
        }

        val m = TOGGLE_SETTING_ASCII.matchEntire(ascii) ?: return null
        val verb = m.groupValues[1]
        val rest = m.groupValues[2].trim()
        val target = resolveSettingTarget(rest) ?: return null
        if (target == SettingTarget.GENERAL_SETTINGS) {
            return if (verb == "mo") ReflexIntent.ToggleSetting(SettingTarget.GENERAL_SETTINGS, ToggleOp.OPEN_PANEL) else null
        }
        val op = when (verb) {
            "bat", "mo" -> if (target == SettingTarget.AUTO_ROTATE && rest.startsWith("khoa")) ToggleOp.OFF else ToggleOp.ON
            "tat", "dong", "ngat", "khoa" -> ToggleOp.OFF
            else -> return null
        }
        return ReflexIntent.ToggleSetting(target, op)
    }

    private fun resolveSettingTarget(asciiTarget: String): SettingTarget? = when (asciiTarget) {
        "wifi", "mang wifi", "ket noi wifi" -> SettingTarget.WIFI
        "bluetooth", "ket noi bluetooth" -> SettingTarget.BLUETOOTH
        "du lieu di dong", "mang di dong", "4g", "5g", "3g", "mang 4g", "mang 5g", "data" -> SettingTarget.MOBILE_DATA
        "che do may bay", "che do bay", "may bay" -> SettingTarget.AIRPLANE
        "dinh vi", "vi tri", "gps" -> SettingTarget.LOCATION
        "khong lam phien", "che do khong lam phien", "dnd" -> SettingTarget.DND
        "xoay man hinh", "tu dong xoay", "tu xoay man hinh", "tu dong xoay man hinh" -> SettingTarget.AUTO_ROTATE
        "cai dat", "cai dat chung", "he thong" -> SettingTarget.GENERAL_SETTINGS
        else -> null
    }

    private fun matchQuickCall(cleaned: String, ascii: String): ReflexIntent.QuickCall? {
        val m = QUICK_CALL_CLEANED.matchEntire(cleaned) ?: return null
        val rawTarget = m.groupValues[1].trim()
        if (rawTarget.isEmpty()) return null
        val targetAscii = VietnameseNormalizer.stripDiacritics(rawTarget)
        if (VOIP_OR_COMPLEX_CALL_ASCII.containsMatchIn(targetAscii)) return null

        val compactDigits = rawTarget.replace(Regex("""[\s.\-]"""), "")
        if (PHONE_DIGITS.matches(rawTarget) && compactDigits.length in 3..15) {
            return ReflexIntent.QuickCall(rawTarget, directDialNumber = compactDigits)
        }
        // Vietnam emergency shortcodes spoken by name
        when (targetAscii) {
            "cap cuu", "xe cap cuu", "115" -> return ReflexIntent.QuickCall(rawTarget, directDialNumber = "115")
            "cuu hoa", "chua chay", "114" -> return ReflexIntent.QuickCall(rawTarget, directDialNumber = "114")
            "cong an", "canh sat", "113" -> return ReflexIntent.QuickCall(rawTarget, directDialNumber = "113")
        }
        if (rawTarget.split(' ').size > 5) return null
        return ReflexIntent.QuickCall(rawTarget, directDialNumber = null)
    }

    private fun matchOpenApp(cleaned: String, ascii: String): ReflexIntent.OpenApp? {
        val m = OPEN_APP_CLEANED.matchEntire(cleaned) ?: return null
        val verbAscii = VietnameseNormalizer.stripDiacritics(m.groupValues[1])
        val rawTarget = m.groupValues[2].trim()
        if (rawTarget.isEmpty()) return null
        val targetAscii = VietnameseNormalizer.stripDiacritics(rawTarget).trim()

        // Guardrail: reject URLs, multi-clause phrases, or secondary task instructions ("Mở Zalo nhắn cho Lan...")
        if (rawTarget.contains("://") || rawTarget.contains('.')) return null
        if (OPEN_APP_SECONDARY_TASK_ASCII.containsMatchIn(targetAscii)) return null
        val words = targetAscii.split(' ').filter { it.isNotBlank() }
        if (words.isEmpty() || words.size > 4) return null

        // "bật <target>" only matches known app aliases, never arbitrary physical appliances
        if (verbAscii == "bat" && targetAscii !in KNOWN_APP_ASCII) return null

        return ReflexIntent.OpenApp(rawTarget = rawTarget, normalizedTarget = targetAscii)
    }
}
