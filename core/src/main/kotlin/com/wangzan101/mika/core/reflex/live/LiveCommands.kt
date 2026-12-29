package com.wangzan101.mika.core.reflex.live

import com.wangzan101.mika.core.reflex.LunarDay
import com.wangzan101.mika.core.reflex.LunarDays
import com.wangzan101.mika.core.reflex.PressureRules
import com.wangzan101.mika.core.reflex.ReflexIntent
import com.wangzan101.mika.core.reflex.ReflexIntent.BrightnessAction
import com.wangzan101.mika.core.reflex.ReflexIntent.MediaAction
import com.wangzan101.mika.core.reflex.ReflexIntent.NavAction
import com.wangzan101.mika.core.reflex.ReflexIntent.SettingTarget
import com.wangzan101.mika.core.reflex.ReflexIntent.ToggleOp
import com.wangzan101.mika.core.reflex.ReflexIntent.VolumeAction
import com.wangzan101.mika.core.reflex.Ringer
import com.wangzan101.mika.core.reflex.ScamSource
import com.wangzan101.mika.core.reflex.SearchApp
import com.wangzan101.mika.core.reflex.VietnameseReflexClassifier
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.text.Normalizer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/** What one command of the live voice comes down to on this phone. */
sealed interface LiveAction {
    /** Done at once by the phone itself. [awaits]: an answer is expected next ("gửi đi"), so Vela keeps listening. */
    data class Do(val intent: ReflexIntent, val awaits: Boolean = false) : LiveAction
    data class CheckScam(val text: String) : LiveAction
    /** A pretended call by a swindler, to see what Vela does. */
    data object Drill : LiveAction
    /** Several steps in other apps: goes to Vela's own agent. */
    data class Task(val what: String) : LiveAction
    /** Fingers on the screen, step by step ([LiveSteps]). */
    /** [expect]: words the server says will stand on the screen when it is done; looked for before anybody claims so. */
    data class Hands(val steps: List<LiveStep>, val expect: String? = null) : LiveAction
    /** The camera opens; [Photo] then takes the picture and has it explained. */
    data class Camera(val question: String) : LiveAction
    data class Photo(val question: String) : LiveAction
    /** What is on the screen, for the server to decide by; not meant to be read out. */
    data object Look : LiveAction
    data class Remember(val what: String) : LiveAction
    data class Recall(val about: String) : LiveAction
    /** The list of things to buy and do: [add] or [done], or neither to hear it. */
    data class Todo(val add: String?, val done: String?) : LiveAction
    /** Bigger or smaller writing on the whole phone; [step] 0 is the usual size. */
    data class TextSize(val step: Int) : LiveAction
    /** A story or a newspaper article, read out by the phone's own voice: "truyen", "bao" or "doc_tiep". */
    data class Read(val kind: String, val name: String?) : LiveAction
    /** A reading of the blood pressure meter; without numbers the last ones are told. */
    data class Pressure(val sys: Int?, val dia: Int?, val pulse: Int?) : LiveAction
    /** A day that comes back every year by the moon. */
    data class Yearly(val day: LunarDay) : LiveAction
    data class YearlyOff(val name: String) : LiveAction
    /** Whether the page or chat that is open looks like a swindle. */
    data object CheckScreen : LiveAction
    /** Several answers of the phone after one another ("hôm nay có gì"). */
    data class Several(val intents: List<ReflexIntent>) : LiveAction
    data object Rest : LiveAction
    /** The command cannot be carried out as asked; [why] goes back to the server, which tells the person or asks again. */
    data class Refuse(val why: String) : LiveAction
}

/**
 * The few large commands the live voice may use. Few on purpose: every one is read again before each answer, and one that
 * does a whole thing ("mở cải lương") is quicker and surer than ten that press single buttons.
 */
object LiveCommands {
    private class Field(val name: String, val about: String, val needed: Boolean = false, val type: String = "string", val oneOf: List<String> = emptyList())
    private class Command(val name: String, val about: String, vararg val fields: Field)

    private val controls: Map<String, ReflexIntent> = linkedMapOf(
        "tam_dung" to ReflexIntent.MediaControl(MediaAction.PAUSE), "phat_tiep" to ReflexIntent.MediaControl(MediaAction.PLAY),
        "bai_ke" to ReflexIntent.MediaControl(MediaAction.NEXT), "bai_truoc" to ReflexIntent.MediaControl(MediaAction.PREVIOUS),
        "to_len" to ReflexIntent.AdjustVolume(VolumeAction.UP), "nho_lai" to ReflexIntent.AdjustVolume(VolumeAction.DOWN),
        "quay_lai" to ReflexIntent.Navigate(NavAction.BACK), "ve_man_hinh_chinh" to ReflexIntent.Navigate(NavAction.HOME),
        "keo_xuong" to ReflexIntent.Navigate(NavAction.SCROLL_DOWN), "keo_len" to ReflexIntent.Navigate(NavAction.SCROLL_UP),
        "to_het_co" to ReflexIntent.AdjustVolume(VolumeAction.MAX), "tat_tieng" to ReflexIntent.AdjustVolume(VolumeAction.MUTE), "mo_tieng" to ReflexIntent.AdjustVolume(VolumeAction.UNMUTE),
        "sang_hon" to ReflexIntent.AdjustBrightness(BrightnessAction.UP), "toi_bot" to ReflexIntent.AdjustBrightness(BrightnessAction.DOWN), "do_sang_tu_dong" to ReflexIntent.AdjustBrightness(BrightnessAction.AUTO),
        "chuong_im_lang" to ReflexIntent.RingerMode(Ringer.Silent), "chuong_rung" to ReflexIntent.RingerMode(Ringer.Vibrate), "chuong_binh_thuong" to ReflexIntent.RingerMode(Ringer.Normal),
        "khoa_may" to ReflexIntent.LockScreen, "chup_man_hinh" to ReflexIntent.TakeScreenshot, "ung_dung_gan_day" to ReflexIntent.Navigate(NavAction.RECENTS),
        "xoa_thong_bao" to ReflexIntent.ClearNotifications, "xem_bao_thuc" to ReflexIntent.ShowAlarms, "xem_anh_vua_chup" to ReflexIntent.OpenLastPhoto,
        "mo_may_anh" to ReflexIntent.OpenCamera(video = false, selfie = false), "chup_tu_suong" to ReflexIntent.OpenCamera(video = false, selfie = true), "quay_video" to ReflexIntent.OpenCamera(video = true, selfie = false),
        "bat_den_pin" to ReflexIntent.SetTorch(true), "tat_den_pin" to ReflexIntent.SetTorch(false),
    )
    private val medicine = linkedMapOf("xem_lich" to ReflexIntent.MedicineList, "da_uong_roi" to ReflexIntent.MedicineTaken, "tat_het_nhac" to ReflexIntent.MedicineStop, "dat_nhac_bang_anh_hop_thuoc" to ReflexIntent.MedicineFromPhoto)
    private val guard = linkedMapOf("kiem_tra" to null, "man_hinh" to LiveAction.CheckScreen, "dien_tap" to LiveAction.Drill, "bat_canh_gac" to LiveAction.Do(ReflexIntent.ScamGuard(true)), "tat_canh_gac" to LiveAction.Do(ReflexIntent.ScamGuard(false)))
    private const val TORCH = "den_pin"
    private val facts = listOf("gio", "ngay", "am_lich", "am_lich_ngay_mai", "pin", "mang", "bo_nho_trong", "thoi_tiet_hom_nay", "thoi_tiet_ngay_mai", "tin_tuc", "thong_bao", "hom_nay_co_gi")
    private val switches = linkedMapOf(
        "wifi" to SettingTarget.WIFI, "bluetooth" to SettingTarget.BLUETOOTH, "du_lieu_di_dong" to SettingTarget.MOBILE_DATA, "may_bay" to SettingTarget.AIRPLANE,
        "vi_tri" to SettingTarget.LOCATION, "khong_lam_phien" to SettingTarget.DND, "xoay_man_hinh" to SettingTarget.AUTO_ROTATE,
    )
    private val searches = linkedMapOf(
        "shopee" to SearchApp.Shopee, "lazada" to SearchApp.Lazada, "tiki" to SearchApp.Tiki, "tiktok" to SearchApp.TikTok, "facebook" to SearchApp.Facebook,
        "zing_mp3" to SearchApp.ZingMp3, "ch_play" to SearchApp.PlayStore,
    )

    private val all = listOf(
        Command("goi_nguoi_than", "Gọi điện cho người nhà hoặc người trong danh bạ.", Field("ten", "Tên hoặc vai vế, ví dụ: con, con gái, Lan", true), Field("video", "true là gọi có hình", type = "boolean")),
        Command("nhan_tin", "Soạn tin nhắn cho một người. Tin chưa gửi: đọc lại cho người dùng nghe và hỏi có gửi không.", Field("ten", "Tên hoặc vai vế", true), Field("noi_dung", "Lời nhắn", true), Field("qua", "Bỏ trống là Zalo", oneOf = listOf("zalo", "sms"))),
        Command("tra_loi_tin", "Trả lời người vừa nhắn tới. Tin chưa gửi: đọc lại và hỏi có gửi không.", Field("noi_dung", "Lời đáp", true), Field("ten", "Trả lời ai; bỏ trống là người vừa nhắn")),
        Command("gui_tin", "Gửi tin nhắn vừa soạn. Chỉ gọi khi người dùng vừa nói gửi đi hoặc đồng ý."),
        Command("doc_tin_nhan", "Đọc tin nhắn mới.", Field("ten", "Của ai; để trống là mới nhất"), Field("mo_len_xem", "true là mở khung chat lên", type = "boolean")),
        Command("mo_ung_dung", "Mở một ứng dụng trên điện thoại.", Field("ten", "Tên ứng dụng", true)),
        Command("mo_video", "Tìm và phát nhạc, cải lương, phim, video trên YouTube.", Field("noi_dung", "Muốn xem hay nghe gì", true), Field("bang_app_nhac", "true khi muốn nghe bằng ứng dụng nhạc", type = "boolean")),
        Command("dieu_khien", "Điều khiển nhanh: nhạc đang phát, tiếng và độ sáng tăng giảm một chút, điện thoại im lặng hoặc rung, khóa máy, chụp màn hình, mở máy ảnh, chụp tự sướng, quay phim, thông báo, báo thức, đèn pin, kéo màn hình.", Field("hanh_dong", "Hành động", true, oneOf = controls.keys.toList())),
        Command("chinh_muc", "Chỉnh âm lượng hoặc độ sáng tới đúng con số người dùng nói. Chỉ nói to lên, nhỏ lại thì dùng dieu_khien.", Field("cai_gi", "Cái gì", true, oneOf = listOf("am_luong", "do_sang")), Field("phan_tram", "0 đến 100", true, type = "integer")),
        Command("co_chu", "Chữ trên toàn điện thoại to lên hoặc nhỏ lại.", Field("muc", "Mức", true, oneOf = listOf("to_hon", "nho_hon", "binh_thuong"))),
        Command("bat_tat", "Bật hoặc tắt đèn pin, wifi, bluetooth hoặc cài đặt khác. Im lặng, rung thì dùng dieu_khien.", Field("cai_gi", "Đúng thứ người dùng nói", true, oneOf = listOf(TORCH) + switches.keys), Field("bat", "true là bật", true, type = "boolean")),
        Command("tim_trong_app", "Tìm một thứ trong Shopee, TikTok, Facebook, Zing MP3...", Field("app", "Ứng dụng", true, oneOf = searches.keys.toList()), Field("noi_dung", "Cần tìm gì", true)),
        Command("tim_web", "Tìm trên mạng và mở kết quả lên màn hình.", Field("noi_dung", "Cần tìm gì", true)),
        Command("chi_duong", "Mở bản đồ chỉ đường tới một nơi.", Field("noi", "Nơi muốn tới", true)),
        Command("tinh_toan", "Tính tiền, cộng trừ nhân chia.", Field("phep_tinh", "Phép tính bằng số, ví dụ 200000-3*45000", true), Field("hien_may_tinh", "true khi người dùng muốn mở máy tính lên xem", type = "boolean")),
        Command("nhin_giup", "Mở máy ảnh để xem thuốc, giấy tờ, hoá đơn, đồ vật trước mặt. Sau đó người dùng nói chụp. Không dùng để chụp người, quay phim.", Field("cau_hoi", "Người dùng muốn biết gì", true)),
        Command("chup_anh", "Chụp và xem ảnh khi máy ảnh đang mở và người dùng nói chụp đi, chụp lại, hoặc hỏi tiếp về thứ trong ảnh.", Field("cau_hoi", "Người dùng muốn biết gì")),
        Command("nhac_viec", "Đặt nhắc uống thuốc hằng ngày, báo thức nhắc việc, hoặc hẹn sau mấy phút.", Field("viec", "Tên thuốc hoặc việc cần nhắc", true), Field("gio", "Giờ dạng HH:MM, 24 giờ"), Field("sau_phut", "Thay cho gio khi nói 'mấy phút nữa'", type = "integer"), Field("la_thuoc", "true nếu là uống thuốc", type = "boolean"), Field("am_lich", "Ngày/tháng âm lịch, khi nhắc giỗ, sinh nhật hằng năm; ghi xoa để thôi nhắc")),
        Command("ghi_nho", "Nhớ lâu dài điều người dùng dặn, ví dụ chỗ để đồ. Không nhớ mật khẩu.", Field("noi_dung", "Điều cần nhớ, đủ ý", true)),
        Command("nho_lai", "Xem lại điều đã dặn nhớ.", Field("ve", "Về chuyện gì; để trống là tất cả")),
        Command("viec_can_lam", "Danh sách cần mua, cần làm. Để trống cả hai là đọc danh sách.", Field("them", "Thêm việc này"), Field("xong", "Đánh dấu xong việc này")),
        Command("xem_nhac_thuoc", "Lịch uống thuốc. Người dùng báo đã uống thuốc thì luôn gọi với da_uong_roi để ghi lại. Cũng để đọc lịch, tắt hết nhắc, hoặc đặt nhắc bằng cách chụp hộp thuốc.", Field("viec", "Bỏ trống là xem_lich", oneOf = medicine.keys.toList())),
        Command("xem_thong_tin", "Giờ, ngày, âm lịch, pin, mạng, bộ nhớ, thời tiết, tin tức, thông báo, hôm nay có gì.", Field("loai", "Loại", true, oneOf = facts), Field("noi", "Tỉnh thành, khi hỏi thời tiết nơi khác")),
        Command("doc_man_hinh", "Đọc to những gì đang hiện trên màn hình cho người dùng nghe."),
        Command("xem_man_hinh", "Xem màn hình đang có nút và chữ gì, để biết cần bấm gì."),
        Command("thao_tac", "Tự bấm trong ứng dụng bất kỳ. Gộp nhiều bước một lần, cách nhau bằng dấu chấm phẩy. Các bước: mở <ứng dụng>; bấm <chữ trên nút>; bấm <chữ> thứ hai; gõ <chữ> vào ô <tên ô> (ô có sẵn chữ thì gõ thay, gõ thêm); kéo <chữ> tới <chữ>; kéo <chữ> sang phải; enter; cuộn xuống; cuộn lên; quay lại; chờ. " +
            "Vừa bấm nhầm, cái ở trên kia: bấm cái trên (dưới, trái, phải). Họ muốn tự bấm, học cách làm: chỉ <chữ> để khoanh nút cho họ, đặt cuối cùng. Còn có: làm tiếp (việc vừa bị dừng); chỗ lúc nãy (app trước đó). " +
            "Ví dụ: mở Đồng hồ; bấm Hẹn giờ. Kết quả cho biết màn hình đang hiện gì để làm tiếp.", Field("buoc", "Các bước", true), Field("mong_doi", "Chữ sẽ hiện ra khi làm xong")),
        Command("kiem_tra_lua_dao", "Kiểm tra tin nhắn, lời người gọi, hoặc trang đang mở (man_hinh) có phải lừa đảo không; diễn tập một cuộc gọi lừa đảo; bật tắt canh gác.", Field("noi_dung", "Nội dung; để trống là tin nhắn mới nhất"), Field("viec", "Bỏ trống là kiem_tra", oneOf = guard.keys.toList())),
        Command("doc_truyen_bao", "Đọc to cả một truyện cổ tích hoặc bài báo; đọc tiếp chỗ đang dở.", Field("loai", "Loại", true, oneOf = listOf("truyen", "bao", "doc_tiep")), Field("ten", "Tên truyện, hoặc số thứ tự của tin vừa nghe")),
        Command("huyet_ap", "Ghi huyết áp người dùng vừa đo. Bỏ trống hết là xem lại các lần đo.", Field("tren", "Số trên", type = "integer"), Field("duoi", "Số dưới", type = "integer"), Field("mach", "Nhịp tim", type = "integer")),
        Command("khan_cap", "Người dùng gặp nguy hiểm, té ngã, đau ngực, khó thở: gọi người nhà.", Field("ly_do", "Chuyện gì xảy ra", true)),
        Command("lam_viec_khac", "Việc dài, phức tạp mà thao_tac làm không xong: giao cho Vela tự làm từ đầu đến cuối.", Field("viec", "Việc cần làm, đủ chi tiết", true)),
        Command("nghi", "Người dùng nói tạm biệt, cảm ơn thôi, hoặc bảo Vela nghỉ."),
    )

    val names: List<String> get() = all.map { it.name }

    /** The commands as the server wants them described. */
    val tools: JsonArray by lazy {
        buildJsonArray {
            for (c in all) add(buildJsonObject {
                put("name", c.name); put("description", c.about)
                putJsonObject("inputSchema") {
                    put("type", "object")
                    putJsonObject("properties") {
                        for (f in c.fields) putJsonObject(f.name) {
                            put("type", f.type); put("description", f.about)
                            if (f.oneOf.isNotEmpty()) putJsonArray("enum") { f.oneOf.forEach { add(it) } }
                        }
                    }
                    putJsonArray("required") { c.fields.filter { it.needed }.forEach { add(it.name) } }
                }
            })
        }
    }

    fun action(name: String, args: JsonObject): LiveAction {
        val command = all.firstOrNull { it.name == name } ?: return LiveAction.Refuse("Không có lệnh này.")
        fun text(key: String) = (args[key] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
        fun flag(key: String) = (args[key] as? JsonPrimitive)?.booleanOrNull == true
        command.fields.firstOrNull { it.needed && text(it.name).isEmpty() }?.let { return LiveAction.Refuse("Thiếu ${it.name}, hỏi lại người dùng.") }
        return when (name) {
            "goi_nguoi_than" -> call(text("ten"), flag("video"))
            "nhan_tin" -> LiveAction.Do(if (text("qua") == "sms") ReflexIntent.ComposeSms(text("ten"), text("noi_dung")) else ReflexIntent.ZaloSend(text("ten"), text("noi_dung")), awaits = true)
            "tra_loi_tin" -> LiveAction.Do(ReflexIntent.ReplyMessage(text("ten").ifEmpty { null }, text("noi_dung")), awaits = true)
            "gui_tin" -> LiveAction.Do(ReflexIntent.SendDraft)
            "doc_tin_nhan" -> if (flag("mo_len_xem")) LiveAction.Do(ReflexIntent.OpenMessage(text("ten").ifEmpty { null })) else LiveAction.Do(text("ten").let { if (it.isEmpty()) ReflexIntent.WhoWrote else ReflexIntent.ZaloRead(it) }, awaits = true)
            "mo_ung_dung" -> LiveAction.Do((VietnameseReflexClassifier.classify("mở ${text("ten")}") as? ReflexIntent.OpenApp) ?: ReflexIntent.OpenApp(text("ten"), text("ten").lowercase()))
            "mo_video" -> LiveAction.Do(if (flag("bang_app_nhac")) ReflexIntent.PlayMusic(text("noi_dung")) else ReflexIntent.YouTubeSearch(text("noi_dung")))
            "dieu_khien" -> controls[text("hanh_dong")]?.let { LiveAction.Do(it) } ?: LiveAction.Refuse("Không có hành động này.")
            "tinh_toan" -> sum(text("phep_tinh"), flag("hien_may_tinh"))
            "chinh_muc" -> text("phan_tram").toDoubleOrNull()?.toInt()?.coerceIn(0, 100)?.let { n ->
                LiveAction.Do(if (text("cai_gi") == "do_sang") ReflexIntent.AdjustBrightness(BrightnessAction.SET_PERCENT, n) else ReflexIntent.AdjustVolume(VolumeAction.SET_PERCENT, n))
            } ?: LiveAction.Refuse("Chưa rõ mức nào, hỏi lại.")
            "co_chu" -> when (text("muc")) { "to_hon" -> LiveAction.TextSize(1); "nho_hon" -> LiveAction.TextSize(-1); "binh_thuong" -> LiveAction.TextSize(0); else -> LiveAction.Refuse("Hỏi lại muốn chữ to hơn hay nhỏ hơn.") }
            "bat_tat" -> if (text("cai_gi") == TORCH) LiveAction.Do(ReflexIntent.SetTorch(flag("bat"))) else switches[text("cai_gi")]?.let { LiveAction.Do(ReflexIntent.ToggleSetting(it, if (flag("bat")) ToggleOp.ON else ToggleOp.OFF)) } ?: LiveAction.Refuse("Không có cài đặt này.")
            "tim_trong_app" -> searches[text("app")]?.let { LiveAction.Do(ReflexIntent.AppSearch(it, text("noi_dung"))) } ?: LiveAction.Refuse("Chưa tìm được trong ứng dụng này, dùng thao_tac.")
            "tim_web" -> LiveAction.Do(ReflexIntent.WebSearch(text("noi_dung")))
            "chi_duong" -> LiveAction.Do(ReflexIntent.MapsQuery(text("noi"), directions = true))
            "xem_man_hinh" -> LiveAction.Look
            "thao_tac" -> LiveSteps.parse(text("buoc"))?.let { LiveAction.Hands(it, text("mong_doi").ifEmpty { null }) } ?: LiveAction.Refuse("Có bước không hiểu, hoặc quá ${LiveSteps.MOST} bước. Viết lại theo mẫu: mở Đồng hồ; bấm Hẹn giờ.")
            "ghi_nho" -> if (SECRET.containsMatchIn(LiveSteps.fold(text("noi_dung")))) LiveAction.Refuse("Không ghi nhớ mật khẩu hay mã. Khuyên người dùng giữ kín.") else LiveAction.Remember(text("noi_dung"))
            "nho_lai" -> LiveAction.Recall(text("ve"))
            "viec_can_lam" -> LiveAction.Todo(text("them").ifEmpty { null }, text("xong").ifEmpty { null })
            "nhin_giup" -> LiveAction.Camera(text("cau_hoi"))
            "chup_anh" -> LiveAction.Photo(text("cau_hoi"))
            "doc_truyen_bao" -> LiveAction.Read(text("loai").ifEmpty { "truyen" }, text("ten").ifEmpty { null })
            "huyet_ap" -> {
                val (sys, dia, pulse) = listOf("tren", "duoi", "mach").map { text(it).toDoubleOrNull()?.toInt() }
                if (sys == null && dia == null) LiveAction.Pressure(null, null, null)
                else if (sys == null || dia == null || !PressureRules.plausible(sys, dia)) LiveAction.Refuse("Chưa ghi: số này không giống máy đo huyết áp. Hỏi lại số trên và số dưới.")
                else LiveAction.Pressure(sys, dia, pulse?.takeIf { it in 30..220 })
            }
            "nhac_viec" -> if (LiveSteps.fold(text("am_lich")) in setOf("xoa", "bo", "tat")) LiveAction.YearlyOff(LunarDays.name(text("viec"))) else if (text("am_lich").isNotEmpty()) LunarDays.read(text("am_lich"))?.let { (d, m) -> LiveAction.Yearly(LunarDay(LunarDays.name(text("viec")), d, m)) } ?: LiveAction.Refuse("Hỏi lại ngày mấy tháng mấy âm lịch.") else remind(text("viec"), text("gio"), text("sau_phut").toDoubleOrNull()?.toInt(), flag("la_thuoc"))
            "xem_nhac_thuoc" -> LiveAction.Do(medicine[text("viec")] ?: ReflexIntent.MedicineList)
            "xem_thong_tin" -> fact(text("loai"), text("noi").ifEmpty { null })
            "doc_man_hinh" -> LiveAction.Do(ReflexIntent.ReadScreen)
            "kiem_tra_lua_dao" -> guard[text("viec")] ?: text("noi_dung").let { if (it.isEmpty()) LiveAction.Do(ReflexIntent.CheckScam(ScamSource.LastMessage)) else LiveAction.CheckScam(it) }
            // never dialled on the server's word alone: Vela asks the person first, and calls when nobody answers
            "khan_cap" -> LiveAction.Do(ReflexIntent.Emergency(text("ly_do"), explicit = false))
            "lam_viec_khac" -> LiveAction.Task(text("viec"))
            "nghi" -> LiveAction.Rest
            else -> LiveAction.Refuse("Không có lệnh này.")
        }
    }

    /**
     * Who "con", "con gái", "cháu" is among the people entered as family ([family], first one first). Null when [said] is an
     * ordinary name; empty when it could be any of several, so that nobody is rung or written to by guess.
     */
    fun relative(said: String, family: List<String>): String? {
        fun words(s: String) = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(MARKS, "").replace('đ', 'd').split(OTHER).filter(String::isNotEmpty)
        val want = words(said)
        if (want.isEmpty() || !KIN.matches(want.joinToString(" "))) return null
        family.firstOrNull { words(it).containsAll(want) }?.let { return it }
        return if (family.size == 1 || want.size == 1 || want[0] == "nguoi") family.firstOrNull().orEmpty() else ""
    }

    private val MARKS = Regex("\\p{InCombiningDiacriticalMarks}+")
    private val OTHER = Regex("[^a-z0-9]+")
    private val KIN = Regex("(con|chau)( (gai|trai|dau|re|ut|lon|noi|ngoai|cai|toi|tui|me|ba|bac))?|nguoi nha|nguoi than")

    /** The phone's own rules know who "con", "con gái", "thằng Tuấn" is and whom to ring first. */
    private fun call(who: String, video: Boolean): LiveAction {
        if (video) return LiveAction.Do(ReflexIntent.ZaloChat(who, call = true, video = true))
        return when (val i = VietnameseReflexClassifier.classify("gọi điện cho $who")) {
            is ReflexIntent.CallFamily, is ReflexIntent.QuickCall, is ReflexIntent.ZaloChat -> LiveAction.Do(i)
            else -> LiveAction.Do(ReflexIntent.ZaloChat(who, call = true))
        }
    }

    private val SECRET = Regex("\\b(mat khau|otp|ma pin|ma xac nhan|ma xac thuc|so the)\\b")

    private fun remind(what: String, at: String, inMinutes: Int?, medicine: Boolean): LiveAction {
        if (at.isEmpty() && inMinutes != null) {
            return if (inMinutes in 1..24 * 60) LiveAction.Do(ReflexIntent.SetTimer(inMinutes * 60, what)) else LiveAction.Refuse("Số phút không hợp lý, hỏi lại.")
        }
        val (h, m) = Regex("^(\\d{1,2})[:hg](\\d{2})$").find(at)?.destructured?.let { (a, b) -> a.toInt() to b.toInt() } ?: return LiveAction.Refuse("Chưa rõ giờ, hỏi lại mấy giờ.")
        if (h > 23 || m > 59) return LiveAction.Refuse("Giờ không đúng, hỏi lại mấy giờ.")
        // "uống thuốc huyết áp" is the medicine "thuốc huyết áp": the reminder says "uống" by itself
        val drug = what.replace(Regex("^uống\\s+", RegexOption.IGNORE_CASE), "").takeIf { it.isNotEmpty() && (medicine || it.startsWith("thuốc", true)) }
        return LiveAction.Do(if (drug != null || medicine) ReflexIntent.MedicineRemind(h, m, drug ?: what) else ReflexIntent.SetAlarm(h, m, what))
    }

    private fun fact(kind: String, place: String?): LiveAction = when (kind) {
        "gio" -> LiveAction.Do(ReflexIntent.QueryTime)
        "ngay" -> LiveAction.Do(ReflexIntent.QueryDate)
        "am_lich" -> LiveAction.Do(ReflexIntent.LunarDate(0))
        "am_lich_ngay_mai" -> LiveAction.Do(ReflexIntent.LunarDate(1))
        "mang" -> LiveAction.Do(ReflexIntent.QueryNetwork)
        "bo_nho_trong" -> LiveAction.Do(ReflexIntent.StorageLeft)
        "pin" -> LiveAction.Do(ReflexIntent.QueryBattery)
        "thoi_tiet_hom_nay" -> LiveAction.Do(ReflexIntent.Weather(place, 0))
        "thoi_tiet_ngay_mai" -> LiveAction.Do(ReflexIntent.Weather(place, 1))
        "tin_tuc" -> LiveAction.Do(ReflexIntent.ReadNews)
        "thong_bao" -> LiveAction.Do(ReflexIntent.ReadNotifications)
        "hom_nay_co_gi" -> LiveAction.Several(listOf(ReflexIntent.QueryDate, ReflexIntent.LunarDate(0), ReflexIntent.Weather(place, 0), ReflexIntent.MedicineList, ReflexIntent.WhoWrote))
        else -> LiveAction.Refuse("Không có loại này.")
    }

    private fun sum(written: String, show: Boolean): LiveAction {
        val clean = written.replace(" ", "").replace('×', '*').replace('x', '*').replace(':', '/').replace('÷', '/').replace('−', '-')
        val value = Sum(clean).value() ?: return LiveAction.Refuse("Không tính được phép này, hỏi lại con số.")
        val said = DecimalFormat("#,##0.##", DecimalFormatSymbols().apply { groupingSeparator = '.'; decimalSeparator = ',' }).format(value)
        // the phone's calculator is only pressed for sums it reads the same way
        val keys = if (clean.any { it == '(' || it == ')' }) "" else clean.replace('*', '×').replace('/', '÷')
        return LiveAction.Do(ReflexIntent.Calculate(keys, "Kết quả là $said.", show && keys.isNotEmpty()))
    }

    /** + - * / and brackets on plain numbers; null for anything else. */
    private class Sum(private val s: String) {
        private var i = 0
        fun value(): BigDecimal? = if (s.length !in 1..80) null else runCatching { plus().takeIf { i == s.length } }.getOrNull()
        private fun plus(): BigDecimal {
            var a = times()
            while (i < s.length && s[i] in "+-") { val op = s[i++]; val b = times(); a = if (op == '+') a + b else a - b }
            return a
        }
        private fun times(): BigDecimal {
            var a = one()
            while (i < s.length && s[i] in "*/") { val op = s[i++]; val b = one(); a = if (op == '*') a * b else a.divide(b, 6, RoundingMode.HALF_UP) }
            return a
        }
        private fun one(): BigDecimal {
            if (s[i] == '-') { i++; return one().negate() }
            if (s[i] == '(') { i++; return plus().also { require(s[i++] == ')') } }
            val from = i
            while (i < s.length && (s[i].isDigit() || s[i] == '.')) i++
            return BigDecimal(s.substring(from, i))
        }
    }
}
