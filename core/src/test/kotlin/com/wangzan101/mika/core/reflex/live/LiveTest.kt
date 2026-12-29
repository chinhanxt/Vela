package com.wangzan101.mika.core.reflex.live

import com.wangzan101.mika.core.reflex.LunarDay
import com.wangzan101.mika.core.reflex.ReflexIntent
import com.wangzan101.mika.core.reflex.Ringer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

class LiveTest {
    private fun act(name: String, vararg a: Pair<String, Any>) =
        LiveCommands.action(name, JsonObject(a.associate { (k, v) -> k to if (v is Boolean) JsonPrimitive(v) else JsonPrimitive(v.toString()) }))
    private fun intent(name: String, vararg a: Pair<String, Any>) = (act(name, *a) as LiveAction.Do).intent

    @Test fun theServersMessagesAreUnderstood() {
        assertEquals(LiveEvent.Hello("s1", 24_000), LiveProtocol.read("""{"type":"hello","transport":"websocket","session_id":"s1","audio_params":{"sample_rate":24000}}"""))
        assertEquals(LiveEvent.Heard("gọi con"), LiveProtocol.read("""{"type":"stt","text":" gọi con "}"""))
        assertEquals(LiveEvent.SpeakStart, LiveProtocol.read("""{"type":"tts","state":"start"}"""))
        assertEquals(LiveEvent.SpeakStop, LiveProtocol.read("""{"type":"tts","state":"stop"}"""))
        assertEquals(LiveEvent.Sentence("Dạ, con gọi liền."), LiveProtocol.read("""{"type":"tts","state":"sentence_start","text":"😊Dạ, con gọi liền."}"""))
    }

    @Test fun announcementsFacesAndRubbishAreNotSpeech() {
        assertNull(LiveProtocol.read("""{"type":"tts","state":"sentence_start","text":"% goi_nguoi_than..."}"""))
        assertNull(LiveProtocol.read("""{"type":"tts","state":"sentence_start","text":"😊"}"""))
        assertNull(LiveProtocol.read("""{"type":"llm","emotion":"happy","text":"😊"}"""))
        assertNull(LiveProtocol.read("not json"))
        assertNull(LiveProtocol.read("[]"))
        assertNull(LiveProtocol.read("""{"type":"mcp","payload":{"jsonrpc":"2.0","method":"notifications/initialized"}}"""))
    }

    @Test fun aCallKeepsItsIdAndIsAnswered() {
        val call = LiveProtocol.read("""{"type":"mcp","payload":{"jsonrpc":"2.0","id":7,"method":"tools/call","params":{"name":"mo_video","arguments":{"noi_dung":"cải lương"}}}}""") as LiveEvent.Call
        assertEquals("mo_video", call.name)
        val back = Json.parseToJsonElement(LiveProtocol.result("s", call.id, "x".repeat(5_000), failed = true)).jsonObject["payload"]!!.jsonObject
        assertEquals("7", back["id"]!!.jsonPrimitive.content)
        val r = back["result"]!!.jsonObject
        assertEquals("true", r["isError"]!!.jsonPrimitive.content)
        assertEquals(2_200, r["content"]!!.jsonArray[0].jsonObject["text"]!!.jsonPrimitive.content.length)
        // a call without arguments is still a call
        assertEquals(JsonObject(emptyMap()), (LiveProtocol.read("""{"type":"mcp","payload":{"id":1,"method":"tools/call","params":{"name":"nghi"}}}""") as LiveEvent.Call).args)
    }

    @Test fun thePhoneTellsWhatItCanDo() {
        val ask = LiveProtocol.read("""{"type":"mcp","payload":{"id":2,"method":"tools/list","params":{}}}""") as LiveEvent.Ask
        val tools = Json.parseToJsonElement(LiveProtocol.answer("s", ask, LiveCommands.tools)).jsonObject["payload"]!!.jsonObject["result"]!!.jsonObject["tools"]!!.jsonArray
        assertEquals(LiveCommands.names, tools.map { it.jsonObject["name"]!!.jsonPrimitive.content })
        // read again before every answer: kept short
        assertTrue("${LiveCommands.tools.toString().length}", LiveCommands.tools.toString().length < 10_500)
        assertTrue("error" in LiveProtocol.answer("s", LiveEvent.Ask(JsonPrimitive(3), "resources/list"), LiveCommands.tools))
    }

    @Test fun everyCommandLeadsSomewhere() {
        val sample = mapOf("ten" to "con gái", "noi_dung" to "mẹ ăn rồi", "hanh_dong" to "to_len", "phep_tinh" to "1+1", "cau_hoi" to "cái này là cái gì", "viec" to "tưới cây", "gio" to "07:30", "loai" to "gio", "ly_do" to "té ngã", "cai_gi" to "wifi", "phan_tram" to 50, "bat" to true, "app" to "shopee", "noi" to "chợ Bến Thành", "muc" to "to_hon", "buoc" to "mở Đồng hồ; bấm Hẹn giờ")
        for (n in LiveCommands.names) assertFalse(n, act(n, *sample.toList().toTypedArray()) is LiveAction.Refuse)
    }

    @Test fun missingOrStrangeInputIsRefusedNotGuessed() {
        assertTrue(act("goi_nguoi_than") is LiveAction.Refuse)
        assertTrue(act("mo_video", "noi_dung" to "  ") is LiveAction.Refuse)
        assertTrue(act("dieu_khien", "hanh_dong" to "xoa_het") is LiveAction.Refuse)
        assertTrue(act("nhac_viec", "viec" to "thuốc", "gio" to "tám giờ") is LiveAction.Refuse)
        assertTrue(act("nhac_viec", "viec" to "thuốc", "gio" to "25:00") is LiveAction.Refuse)
        assertTrue(act("rm_rf") is LiveAction.Refuse)
    }

    @Test fun callingGoesThroughThePhonesOwnRules() {
        assertTrue(intent("goi_nguoi_than", "ten" to "con") is ReflexIntent.CallFamily)
        assertEquals(ReflexIntent.ZaloChat("Lan", call = true, video = true), intent("goi_nguoi_than", "ten" to "Lan", "video" to true))
    }

    @Test fun childrenAreFoundAmongTheFamily() {
        val two = listOf("Lan (con gái)", "Tuấn")
        assertEquals("Lan (con gái)", LiveCommands.relative("con gái", two))
        assertEquals("Lan (con gái)", LiveCommands.relative("con", two))
        // two people and nothing says which of them is the son: nobody is rung by guess
        assertEquals("", LiveCommands.relative("con trai", two))
        assertEquals("Tuấn", LiveCommands.relative("con trai", listOf("Tuấn")))
        assertEquals("", LiveCommands.relative("con", emptyList()))
        for (name in listOf("Tuấn", "Lê Quang Con", "bác sĩ", "mẹ")) assertNull(name, LiveCommands.relative(name, two))
    }

    @Test fun aRefusalIsNoticed() = assertEquals(LiveEvent.Trouble("too long"), LiveProtocol.read("""{"type":"alert","status":"ERROR","message":"too long"}"""))

    @Test fun aMessageIsOnlyWrittenAndWaitsForAYes() {
        assertEquals(LiveAction.Do(ReflexIntent.ZaloSend("Lan", "mẹ ăn rồi"), awaits = true), act("nhan_tin", "ten" to "Lan", "noi_dung" to "mẹ ăn rồi"))
        assertEquals(ReflexIntent.SendDraft, intent("gui_tin"))
    }

    @Test fun anEmergencyAsksThePersonFirst() = assertEquals(ReflexIntent.Emergency("té ngã", explicit = false), intent("khan_cap", "ly_do" to "té ngã"))

    @Test fun marketSums() {
        fun said(s: String, show: Boolean = false) = (intent("tinh_toan", "phep_tinh" to s, "hien_may_tinh" to show) as ReflexIntent.Calculate)
        assertEquals("Kết quả là 65.000.", said("200000-3*45000").spoken)
        assertEquals(ReflexIntent.Calculate("200000-3×45000", "Kết quả là 65.000.", true), said("200000 - 3*45000", true))
        assertEquals("Kết quả là 33,33.", said("100/3").spoken)
        assertEquals("Kết quả là 90.", said("(2+7)*10", true).spoken)
        assertFalse(said("(2+7)*10", true).show)
        for (bad in listOf("1/0", "2**3", "abc", "1+", "(1", "9".repeat(200))) assertTrue(bad, act("tinh_toan", "phep_tinh" to bad) is LiveAction.Refuse)
    }

    @Test fun medicineIsAReminderAndTheRestAnAlarm() {
        assertEquals(ReflexIntent.MedicineRemind(20, 0, "thuốc huyết áp"), intent("nhac_viec", "viec" to "thuốc huyết áp", "gio" to "20:00"))
        assertEquals(ReflexIntent.MedicineRemind(20, 0, "thuốc huyết áp"), intent("nhac_viec", "viec" to "uống thuốc huyết áp", "la_thuoc" to true, "gio" to "20:00"))
        assertEquals(ReflexIntent.SetAlarm(5, 30, "đi chợ"), intent("nhac_viec", "viec" to "đi chợ", "gio" to "5:30"))
    }

    @Test fun theServersAnswerSaysWhereToConnect() {
        assertEquals(LiveAccess.Ready("wss://a/x", "t"), LiveAccess.read("""{"mqtt":{},"websocket":{"url":"wss://a/x","token":"t"}}"""))
        assertEquals(LiveAccess.NeedsCode("123456"), LiveAccess.read("""{"websocket":{"url":"wss://a/x","token":"t"},"activation":{"code":"123456"}}"""))
        // our own server at home may be plain, anything outside must be encrypted
        assertEquals(LiveAccess.Ready("ws://192.168.1.5:8000/x", ""), LiveAccess.read("""{"websocket":{"url":"ws://192.168.1.5:8000/x"}}"""))
        assertEquals(LiveAccess.Unusable, LiveAccess.read("""{"websocket":{"url":"ws://example.com/x"}}"""))
        assertEquals(LiveAccess.Unusable, LiveAccess.read("""{"websocket":{"url":"ws://10.evil.com/x"}}"""))
        assertEquals(LiveAccess.Unusable, LiveAccess.read("<html>"))
        assertEquals("Bearer t", LiveAccess.header("t"))
        assertEquals("Bearer t", LiveAccess.header("Bearer t"))
    }

    @Test fun whatTheTypedCommandsCouldDoIsWithinReachOfTheVoice() {
        assertEquals(ReflexIntent.RingerMode(Ringer.Silent), intent("dieu_khien", "hanh_dong" to "chuong_im_lang"))
        assertEquals(ReflexIntent.LockScreen, intent("dieu_khien", "hanh_dong" to "khoa_may"))
        assertEquals(ReflexIntent.OpenCamera(video = false, selfie = true), intent("dieu_khien", "hanh_dong" to "chup_tu_suong"))
        assertEquals(ReflexIntent.MedicineTaken, intent("xem_nhac_thuoc", "viec" to "da_uong_roi"))
        assertEquals(ReflexIntent.MedicineList, intent("xem_nhac_thuoc"))
        assertEquals(ReflexIntent.StorageLeft, intent("xem_thong_tin", "loai" to "bo_nho_trong"))
        assertEquals(ReflexIntent.LunarDate(1), intent("xem_thong_tin", "loai" to "am_lich_ngay_mai"))
        assertEquals(ReflexIntent.ComposeSms("Lan", "mẹ tới rồi"), intent("nhan_tin", "ten" to "Lan", "noi_dung" to "mẹ tới rồi", "qua" to "sms"))
        assertEquals(ReflexIntent.OpenMessage(null), intent("doc_tin_nhan", "mo_len_xem" to true))
        assertEquals(LiveAction.Drill, act("kiem_tra_lua_dao", "viec" to "dien_tap"))
        assertEquals(ReflexIntent.ScamGuard(false), intent("kiem_tra_lua_dao", "viec" to "tat_canh_gac"))
        assertEquals(LiveAction.CheckScam("trúng thưởng"), act("kiem_tra_lua_dao", "viec" to "kiem_tra", "noi_dung" to "trúng thưởng"))
        // an answer to somebody is read back before it goes, like every message
        assertTrue((act("tra_loi_tin", "noi_dung" to "mẹ ăn rồi") as LiveAction.Do).awaits)
    }

    @Test fun theTorchIsFoundWhereverABrainLooksForIt() {
        assertEquals(ReflexIntent.SetTorch(true), intent("bat_tat", "cai_gi" to "den_pin", "bat" to true))
        assertEquals(ReflexIntent.SetTorch(false), intent("bat_tat", "cai_gi" to "den_pin", "bat" to false))
        assertEquals(ReflexIntent.SetTorch(true), intent("dieu_khien", "hanh_dong" to "bat_den_pin"))
        // left out of the switches, "bật đèn pin" was answered by turning Bluetooth on
        assertTrue("\"den_pin\"" in LiveCommands.tools.first { it.jsonObject["name"]!!.jsonPrimitive.content == "bat_tat" }.toString())
    }

    @Test fun moreOfThePhoneIsWithinReach() {
        assertEquals(ReflexIntent.AdjustVolume(ReflexIntent.VolumeAction.SET_PERCENT, 100), intent("chinh_muc", "cai_gi" to "am_luong", "phan_tram" to 140))
        assertEquals(ReflexIntent.ToggleSetting(ReflexIntent.SettingTarget.BLUETOOTH, ReflexIntent.ToggleOp.OFF), intent("bat_tat", "cai_gi" to "bluetooth", "bat" to false))
        assertEquals(ReflexIntent.SetTimer(600, "tắt bếp"), intent("nhac_viec", "viec" to "tắt bếp", "sau_phut" to 10))
        assertTrue(act("nhac_viec", "viec" to "tắt bếp", "sau_phut" to 0) is LiveAction.Refuse)
        assertTrue(act("nhac_viec", "viec" to "tắt bếp") is LiveAction.Refuse)
        assertEquals(LiveAction.Todo("mua trứng", null), act("viec_can_lam", "them" to "mua trứng"))
        assertEquals(LiveAction.Todo(null, null), act("viec_can_lam"))
        // a password said aloud is not written down anywhere
        assertTrue(act("ghi_nho", "noi_dung" to "mật khẩu ngân hàng là 1234") is LiveAction.Refuse)
        assertEquals(LiveAction.Remember("chìa khóa ở ngăn kéo"), act("ghi_nho", "noi_dung" to "chìa khóa ở ngăn kéo"))
    }

    @Test fun theListKeepsItsOwnWords() {
        val a = LiveList.change(emptyList(), "mua trứng", null)
        assertEquals(listOf("mua trứng"), a.items)
        val b = LiveList.change(a.items, "mua thuốc huyết áp", null)
        assertEquals(b.items, LiveList.change(b.items, "Mua trứng", null).items)
        assertEquals(listOf("mua thuốc huyết áp"), LiveList.change(b.items, null, "trứng").items)
        // "mua" fits both: asked, not guessed
        assertTrue(LiveList.change(b.items, null, "mua").failed)
        assertTrue(LiveList.change(b.items, null, "tưới cây").failed)
        assertTrue("Còn 2 việc" in LiveList.change(b.items, null, null).told)
    }

    @Test fun whatWasToldIsFoundByItsWords() {
        val kept = listOf("Chìa khóa tủ ở ngăn kéo bếp", "Sổ khám bệnh trong túi xanh", "Con gái sinh ngày 5 tháng 8")
        assertEquals(listOf(kept[0]), LiveList.matching(kept, "chìa khoá để đâu"))
        assertEquals(kept, LiveList.matching(kept, ""))
        assertEquals(emptyList<String>(), LiveList.matching(kept, "xe máy"))
    }

    @Test fun aPictureIsTakenOnlyWhenTheCameraWasAskedFor() {
        assertEquals(LiveAction.Camera("thuốc này là gì"), act("nhin_giup", "cau_hoi" to "thuốc này là gì"))
        assertEquals(LiveAction.Photo(""), act("chup_anh"))
    }

    @Test fun picturesNeverGoOverAnOpenLine() {
        fun ask(url: String) = (LiveProtocol.read("""{"type":"mcp","payload":{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"capabilities":{"vision":{"url":"$url","token":"t"}}}}}""") as LiveEvent.Ask).vision
        assertEquals(LiveVision("https://api.xiaozhi.me/vision/explain", "t"), ask("http://api.xiaozhi.me/vision/explain"))
        assertEquals("http://192.168.1.5:8003/vision", ask("http://192.168.1.5:8003/vision")?.url)
        assertEquals(null, ask("ftp://x"))
        assertEquals(null, (LiveProtocol.read("""{"type":"mcp","payload":{"jsonrpc":"2.0","id":2,"method":"tools/list","params":{}}}""") as LiveEvent.Ask).vision)
    }

    @Test fun aPictureInWords() {
        assertEquals(null, LiveSight.told(null, listOf(" "), null))
        val t = LiveSight.told("药盒 Amlodipin 5 mg", listOf("Amlodipin 5 mg", "HSD: 10/2028", "HSD: 10/2028"), "giống giấy báo trúng thưởng giả")!!
        assertTrue(t.startsWith("CẢNH BÁO"))
        assertTrue("Amlodipin 5 mg | HSD: 10/2028" in t)
        assertTrue("không khuyên thêm bớt liều" in t)
        assertTrue(LiveSight.question("thuốc này là gì").endsWith("Người xem hỏi: thuốc này là gì"))
    }

    /** Without a choice of its own "mở máy ảnh" was given the nearest one: the torch. */
    @Test fun theCameraHasItsOwnChoice() {
        assertEquals(ReflexIntent.OpenCamera(video = false, selfie = false), intent("dieu_khien", "hanh_dong" to "mo_may_anh"))
        assertEquals(ReflexIntent.OpenCamera(video = false, selfie = true), intent("dieu_khien", "hanh_dong" to "chup_tu_suong"))
    }

    private fun does(name: String, vararg a: Pair<String, String>) = LiveCommands.action(name, buildJsonObject { a.forEach { (k, v) -> put(k, v) } })

    @Test fun theNewErrands() {
        assertEquals(LiveAction.Read("truyen", "Cây khế"), does("doc_truyen_bao", "loai" to "truyen", "ten" to "Cây khế"))
        assertEquals(LiveAction.Read("doc_tiep", null), does("doc_truyen_bao", "loai" to "doc_tiep"))
        assertEquals(LiveAction.Pressure(130, 80, 72), does("huyet_ap", "tren" to "130", "duoi" to "80", "mach" to "72"))
        assertEquals(LiveAction.Pressure(null, null, null), does("huyet_ap"))
        assertTrue("numbers no meter shows", does("huyet_ap", "tren" to "80", "duoi" to "130") is LiveAction.Refuse)
        assertTrue("half a reading", does("huyet_ap", "tren" to "130") is LiveAction.Refuse)
        assertEquals(LiveAction.Yearly(LunarDay("giỗ ông nội", 12, 12)), does("nhac_viec", "viec" to "giỗ ông nội", "am_lich" to "12/12"))
        assertTrue(does("nhac_viec", "viec" to "giỗ ông nội", "am_lich" to "ngày rằm") is LiveAction.Refuse)
        assertEquals(LiveAction.CheckScreen, does("kiem_tra_lua_dao", "viec" to "man_hinh"))
    }
}
