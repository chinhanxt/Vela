package com.wangzan101.mika.core.reflex.live

import com.wangzan101.mika.core.safety.gate.IrrevAction
import com.wangzan101.mika.core.screen.uistate.ScreenSnapshot
import com.wangzan101.mika.core.screen.uistate.UiElement
import com.wangzan101.mika.core.screen.uistate.UiStates
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveStepsTest {
    private var n = 0
    private fun e(name: String, top: Int = ++n * 40, click: Boolean = true, edit: Boolean = false, states: Set<String> = emptySet(), left: Int = 0, focus: Boolean = false, secret: Boolean = false, hint: String? = null) =
        UiElement("@e${++n}", "V", name, 0, 0, listOf(left, top, left + 100, top + 30), null, click, edit, false, focused = focus, states = states, secret = secret, placeholder = hint)
    private fun screen(vararg e: UiElement) = ScreenSnapshot("s", "app", e.toList(), 1080, 2340)
    private fun one(s: ScreenSnapshot, w: String, nth: Int? = null) = (LiveScreen.find(s, w, nth) as LiveScreen.Found.One).e.name

    @Test fun aWholeWayIsSaidInOneGo() = assertEquals(
        listOf(LiveStep.Open("Shopee"), LiveStep.Tap("Tìm kiếm"), LiveStep.Type("nồi cơm điện"), LiveStep.Enter, LiveStep.Scroll(true), LiveStep.Back),
        LiveSteps.parse("1. mở Shopee; bấm nút «Tìm kiếm»; gõ \"nồi cơm điện\"; enter; cuộn xuống; quay lại."),
    )

    @Test fun whichOneAndWhere() {
        assertEquals(listOf(LiveStep.Tap("Xem thêm", nth = 2), LiveStep.Tap("Nghe", nth = -1), LiveStep.Tap("Lan", hold = true)), LiveSteps.parse("chọn Xem thêm thứ hai; bấm vào Nghe cuối cùng; nhấn giữ Lan"))
        assertEquals(listOf(LiveStep.Type("chợ Bến Thành", "điểm đến")), LiveSteps.parse("gõ chợ Bến Thành vào ô điểm đến"))
        assertEquals(listOf(LiveStep.Tap("Chữ to"), LiveStep.Tap("Xong")), LiveSteps.parse("bấm Chữ to; bấm chữ «Xong»"))
        // "vào" may belong to what is written
        assertEquals(listOf(LiveStep.Type("đi vào nhà")), LiveSteps.parse("viết đi vào nhà"))
    }

    @Test fun aPartThatIsNoStepStopsAll() {
        assertNull(LiveSteps.parse("mở Zalo; làm gì đó hay hay"))
        assertNull(LiveSteps.parse(" ; "))
        assertNull(LiveSteps.parse("bấm"))
        assertNull(LiveSteps.parse(List(9) { "quay lại" }.joinToString(";")))
    }

    @Test fun theNearestWordsWin() {
        val s = screen(e("Tìm kiếm bằng giọng nói"), e("Tìm kiếm"), e("Lịch sử tìm kiếm"))
        assertEquals("Tìm kiếm", one(s, "tim kiem"))
        assertEquals("Nguyễn Văn Nam", one(screen(e("Nguyễn Văn Nam"), e("Nam Định")), "Văn Nam"))
        assertEquals(LiveScreen.Found.None, LiveScreen.find(s, "Thanh toán"))
        // said from memory, a word or two off
        val settings = screen(e("Màn hình khóa"), e("Màn hình & độ sáng"), e("Kích thước chữ"), e("Âm thanh & chạm"))
        assertEquals("Màn hình & độ sáng", one(settings, "Màn hình và độ sáng"))
        assertEquals("Kích thước chữ", one(settings, "Kích thước phông chữ"))
        assertEquals(LiveScreen.Found.None, LiveScreen.find(settings, "Màn hình chính"))
        // a long text that happens to hold the word is not hidden behind a disabled button of that name
        assertEquals("Gửi cho Lan", one(screen(e("Gửi", states = setOf(UiStates.DISABLED)), e("Gửi cho Lan")), "gửi"))
    }

    @Test fun twoAlikeAreNeverGuessed() {
        val s = screen(e("Mua", top = 100), e("Mua", top = 300), e("Mua", top = 500))
        assertEquals(3, (LiveScreen.find(s, "Mua") as LiveScreen.Found.Several).e.size)
        assertEquals(300, (LiveScreen.find(s, "Mua", 2) as LiveScreen.Found.One).e.bounds[1])
        assertEquals(500, (LiveScreen.find(s, "Mua", -1) as LiveScreen.Found.One).e.bounds[1])
        assertEquals(LiveScreen.Found.None, LiveScreen.find(s, "Mua", 4))
        // a caption inside its button is one place, and the button is what gets pressed
        assertTrue((LiveScreen.find(screen(e("Nghe", top = 100, click = false), e("Nghe", top = 100)), "Nghe") as LiveScreen.Found.One).e.clickable)
    }

    @Test fun theRightBox() {
        val from = e("", edit = true, hint = "Điểm đi"); val to = e("", edit = true, hint = "Điểm đến")
        assertEquals(LiveScreen.Found.One(to), LiveScreen.field(screen(from, to), "điểm đến"))
        assertTrue(LiveScreen.field(screen(from, to), null) is LiveScreen.Found.Several)
        val cursor = e("", edit = true, focus = true)
        assertEquals(LiveScreen.Found.One(cursor), LiveScreen.field(screen(from, cursor), null))
        assertEquals(LiveScreen.Found.None, LiveScreen.field(screen(e("Gửi")), null))
    }

    @Test fun theScreenInWords() {
        val s = screen(e("Trang chủ", top = 900, states = setOf(UiStates.SELECTED)), e("Tìm kiếm", top = 20, edit = true), e("1234", top = 60, edit = true, secret = true), e("Shorts", top = 900, left = 300))
        assertEquals("YouTube đang mở. Đang hiện: [ô nhập: Tìm kiếm] | (ô mật khẩu) | Trang chủ (đang chọn) | Shorts", LiveScreen.describe(s, "YouTube"))
        assertTrue(LiveScreen.describe(screen(*Array(200) { e("Dòng số $it") }), null).length < 700)
        assertEquals("Màn hình chưa có chữ nào đọc được.", LiveScreen.describe(screen(), null))
        // the battery line and the phone's own keys belong to no app
        assertEquals("Đang hiện: Báo thức", LiveScreen.describe(screen(e("Đang sạc pin, 100%", top = 5), e("Báo thức", top = 120), e("Màn hình chính", top = 960)), null))
    }

    @Test fun dangerousButtonsAreKnown() {
        fun d(name: String) = e(name).let { LiveScreen.danger(screen(it), it) }
        assertEquals(IrrevAction.pay, d("Thanh toán")); assertEquals(IrrevAction.pay, d("Chuyển tiền"))
        assertEquals(IrrevAction.order, d("Mua ngay")); assertEquals(IrrevAction.delete, d("Xóa"))
        assertEquals(IrrevAction.send, d("Gửi")); assertEquals(IrrevAction.send, d("Gọi video"))
        assertNull(d("Tìm kiếm")); assertNull(d("Hẹn giờ")); assertNull(d("Gửi hàng nhanh ở đâu"))
    }

    @Test fun onlyThePersonsOwnWordsAllowIt() {
        val ask = "Bác có muốn gửi không?"
        assertTrue(LiveScreen.allowed(IrrevAction.send, "Đồng ý, gửi đi con"))
        assertTrue(LiveScreen.allowed(IrrevAction.send, "gọi cho Lan giúp bác"))
        assertTrue(LiveScreen.allowed(IrrevAction.send, "ừ", ask))
        assertTrue(LiveScreen.allowed(IrrevAction.send, "có", ask))
        assertFalse(LiveScreen.allowed(IrrevAction.send, "ừ", "Con mở Zalo rồi."))
        assertFalse(LiveScreen.allowed(IrrevAction.send, "Zalo có gì mới", ask))
        assertFalse(LiveScreen.allowed(IrrevAction.send, "thôi đừng gửi", ask))
        assertFalse(LiveScreen.allowed(IrrevAction.send, "không, gửi sau", ask))
        // wanting to buy is not yet an order: Vela has to ask first
        assertFalse(LiveScreen.allowed(IrrevAction.order, "mua nồi cơm cho mẹ"))
        assertTrue(LiveScreen.allowed(IrrevAction.order, "ừ đặt đi", "Con đặt nồi cơm này nhé?"))
        // "cô Lan" is somebody, not a yes
        assertFalse(LiveScreen.allowed(IrrevAction.delete, "xem tin của cô Lan", ask))
        assertFalse(LiveScreen.allowed(IrrevAction.pay, "đồng ý trả tiền đi", "Con trả tiền nhé?"))
    }

    @Test fun enterInAMessageBoxIsSending() {
        assertTrue(LiveScreen.enterSends(screen(e("", edit = true, hint = "Tin nhắn"))))
        assertTrue(LiveScreen.enterSends(screen(e("chào con", edit = true, focus = true), e("Gửi"))))
        assertFalse(LiveScreen.enterSends(screen(e("", edit = true, hint = "Tìm kiếm"))))
        assertFalse(LiveScreen.enterSends(screen(e("Tìm kiếm"))))
    }

    @Test fun twinsAreToldApartByTheirNeighbours() {
        val a = e("Mua", top = 130); val b = e("Mua", top = 330)
        val s = screen(e("Nồi Sharp", top = 100), a, e("Nồi Cuckoo", top = 300), b)
        assertEquals("Nồi Sharp" to "Nồi Cuckoo", LiveScreen.near(s, a) to LiveScreen.near(s, b))
    }

    @Test fun whatEmptiesThePhoneIsNeverPressed() {
        listOf("Đặt lại cài đặt gốc", "Xóa tất cả dữ liệu (đặt lại về cài đặt gốc)", "Khôi phục cài đặt gốc", "Gỡ cài đặt", "Xoá tài khoản", "Chuyển tiền", "Factory reset", "Chế độ sửa chữa").forEach { assertTrue(it, LiveScreen.never(e(it))) }
        listOf("Cài đặt", "Màn hình", "Xóa", "Sao lưu và khôi phục", "Tài khoản", "Cỡ chữ", "Cài đặt bổ sung").forEach { assertFalse(it, LiveScreen.never(e(it))) }
    }

    @Test fun aRowIsReadOnce() {
        val row = e("Ngủ Luôn bật", top = 200).copy(bounds = listOf(0, 200, 900, 260))
        val s = screen(row, e("Ngủ", click = false).copy(bounds = listOf(10, 210, 100, 230)), e("Luôn bật", click = false).copy(bounds = listOf(700, 210, 800, 230)), e("Khác", top = 400, click = false))
        assertEquals("Đang hiện: Ngủ Luôn bật | Khác", LiveScreen.describe(s, null))
        // pressed is the very word, not the middle of the row around it
        assertEquals("Ngủ", one(s, "Ngủ"))
    }

    @Test fun goingBackIsTheSameHoweverItIsSaid() {
        assertEquals(listOf(LiveStep.Back, LiveStep.Back), LiveSteps.parse("bấm Quay lại; quay lại"))
        assertTrue(LiveScreen.inner(screen(e("Quay lại", top = 60), e("Màn hình khóa", top = 120))))
        assertFalse(LiveScreen.inner(screen(e("Cài đặt", top = 60), e("Wi-Fi", top = 320))))
    }

    @Test fun aTabThatIsOpenIsNotPressedAgain() {
        val tab = e("", top = 880, states = setOf(UiStates.SELECTED)); val label = e("Hẹn giờ", top = 885).copy(bounds = listOf(10, 885, 90, 905)); val other = e("Báo thức", top = 880, left = 300)
        val s = screen(tab, label, other)
        assertTrue(LiveScreen.already(s, label)); assertFalse(LiveScreen.already(s, other))
    }

    // ---------- more that a finger can do ----------

    private fun field(name: String, hint: Boolean = false, ph: String? = null, search: Boolean = false) =
        UiElement("@1", "EditText", name, 0, 0, listOf(50, 500, 950, 560), null, true, true, false, hint = hint, placeholder = ph, searchField = search)
    private fun row(name: String, y: Int) = UiElement("@$y", "Button", name, 500, y + 30, listOf(50, y, 950, y + 60), null, true, false, false)

    @Test fun wordsAlreadyWrittenAreSeen() {
        assertEquals("Chào Lan", LiveScreen.occupied(field("Chào Lan")))
        for (b in listOf(field(""), field("Tin nhắn", hint = true), field("Tin nhắn", ph = "Tin nhắn"), field("nồi cơm", search = true))) assertNull(LiveScreen.occupied(b))
    }

    @Test fun replaceAndAddAreSaidInWords() {
        assertEquals(listOf<LiveStep>(LiveStep.Type("Chào", "Tin nhắn", Fill.Append)), LiveSteps.parse("gõ thêm Chào vào ô Tin nhắn"))
        assertEquals(listOf<LiveStep>(LiveStep.Type("Chào", null, Fill.Replace)), LiveSteps.parse("gõ thay bằng Chào"))
        assertEquals(listOf<LiveStep>(LiveStep.Type("Chào", null, Fill.Empty)), LiveSteps.parse("gõ Chào"))
    }

    @Test fun showingComesLast() {
        assertEquals(listOf(LiveStep.Open("Đồng hồ"), LiveStep.Point("Hẹn giờ"), LiveStep.Point("Bắt đầu")), LiveSteps.parse("mở Đồng hồ; chỉ Hẹn giờ; chỉ nút Bắt đầu"))
        assertNull(LiveSteps.parse("chỉ Hẹn giờ; bấm Bắt đầu"))
    }

    @Test fun draggingIsNotScrolling() {
        assertEquals(listOf<LiveStep>(LiveStep.Drag("Âm lượng", dir = Side.Right)), LiveSteps.parse("kéo Âm lượng sang phải"))
        assertEquals(listOf<LiveStep>(LiveStep.Drag("Ảnh 1", to = "Album")), LiveSteps.parse("kéo Ảnh 1 tới Album"))
        assertEquals(listOf<LiveStep>(LiveStep.Drag("Zalo", to = "Gia đình", hold = true)), LiveSteps.parse("giữ rồi kéo Zalo tới Gia đình"))
        assertEquals(listOf<LiveStep>(LiveStep.Scroll(true)), LiveSteps.parse("kéo xuống"))
        assertEquals(listOf<LiveStep>(LiveStep.Scroll(true)), LiveSteps.parse("kéo màn hình xuống"))
    }

    @Test fun aTrackIsDraggedToItsEnd() {
        assertEquals((500 to 500) to (890 to 500), LiveScreen.dragPath(listOf(100, 480, 900, 520), null, Side.Right))
        assertEquals((450 to 450) to (450 to 800), LiveScreen.dragPath(listOf(400, 400, 500, 500), null, Side.Below))
        assertEquals((150 to 150) to (800 to 850), LiveScreen.dragPath(listOf(100, 100, 200, 200), listOf(700, 800, 900, 900), null))
    }

    @Test fun theOneAboveIsFoundByPlace() {
        val s = ScreenSnapshot("s", "", listOf(row("Một", 200), row("Hai", 300), row("Ba", 400)), 1080, 2400)
        val hai = listOf(50, 300, 950, 360)
        assertEquals("Một", (LiveScreen.beside(s, hai, Side.Above) as LiveScreen.Found.One).e.name)
        assertEquals("Ba", (LiveScreen.beside(s, hai, Side.Below) as LiveScreen.Found.One).e.name)
        assertEquals(LiveScreen.Found.None, LiveScreen.beside(s, hai, Side.Left))
        for (t in listOf("bấm cái ở trên kia", "bấm cái trên", "bấm cái phía trên")) assertEquals(listOf<LiveStep>(LiveStep.Beside(Side.Above)), LiveSteps.parse(t))
        assertEquals(listOf<LiveStep>(LiveStep.Beside(Side.Right)), LiveSteps.parse("bấm cái bên phải"))
        assertEquals(listOf<LiveStep>(LiveStep.Tap("Cái Bang")), LiveSteps.parse("bấm Cái Bang"))
    }

    @Test fun aPlainHeadlineIsNoSecondButton() {
        fun at(name: String, y: Int, click: Boolean) = UiElement("@$y", "V", name, 0, 0, listOf(50, y, 950, y + 60), null, click, false, false)
        assertEquals(800, one2(at("Hẹn giờ", 100, false), at("Hẹn giờ", 800, true)))
        // the words belong to a row that can be pressed as well: which one is meant has to be asked
        val row = UiElement("@r", "V", "", 0, 0, listOf(0, 90, 999, 200), null, true, false, false)
        assertTrue(LiveScreen.find(ScreenSnapshot("s", "", listOf(row, at("Hẹn giờ", 100, false), at("Hẹn giờ", 800, true)), 1080, 2400), "Hẹn giờ") is LiveScreen.Found.Several)
    }
    @Test fun theTabAlreadyChosenIsMeantNotTheHeadline() {
        fun at(name: String, y: Int, st: Set<String>) = UiElement("@$y", "V", name, 0, 0, listOf(50, y, 250, y + 60), null, false, false, false, states = st)
        assertEquals(800, one2(at("Hẹn giờ", 100, emptySet()), at("Hẹn giờ", 800, setOf(UiStates.SELECTED))))
    }
    private fun one2(vararg e: UiElement) = (LiveScreen.find(ScreenSnapshot("s", "", e.toList(), 1080, 2400), "Hẹn giờ") as LiveScreen.Found.One).e.bounds[1]

    @Test fun whatShouldAppearIsRecognised() {
        val s = ScreenSnapshot("s", "", listOf(row("Đặt giờ báo thức", 200), row("Bắt đầu", 300)), 1080, 2400)
        assertTrue(LiveScreen.shows(s, "bắt đầu"))
        assertTrue(LiveScreen.shows(s, "giờ báo thức"))
        assertFalse(LiveScreen.shows(s, "Đã gửi"))
    }

    private fun said(steps: String, heard: String, left: Boolean = false) = LiveSteps.asSaid(LiveSteps.parse(steps)!!, heard, left)

    @Test fun theSideThePersonNamedWins() {
        assertEquals(LiveSteps.parse("bấm cái trên"), said("bấm cái dưới", "Không phải, cái ở trên kia kìa"))
        assertEquals(LiveSteps.parse("bấm cái dưới"), said("bấm cái trên", "Không, bấm cái ở dưới cơ"))
        assertEquals(LiveSteps.parse("bấm cái bên phải"), said("bấm cái bên trái", "không, nút bên phải ấy"))
        assertEquals(LiveSteps.parse("bấm cái bên trái"), said("bấm cái bên trái", "không phải, cái bên trái"))
    }
    @Test fun nothingIsChangedWithoutOneClearSide() {
        assertEquals(LiveSteps.parse("bấm cái dưới"), said("bấm cái dưới", "không phải"))
        assertEquals(LiveSteps.parse("bấm cái dưới"), said("bấm cái dưới", "cái ở dưới cái ở trên ấy"))
        assertEquals(LiveSteps.parse("bấm Hẹn giờ"), said("bấm Hẹn giờ", "cái ở trên kia"))
        assertEquals(LiveSteps.parse("bấm cái dưới"), said("bấm cái dưới", "mở cái tin nhắn ở trên cùng rồi đọc cho mẹ nghe xem người ta nói gì"))
    }
    @Test fun goOnMeansTheRowThatWasLeft() {
        for (h in listOf("Làm tiếp đi con", "làm tiếp đi", "Ừ làm tiếp giúp mẹ", "tiếp tục đi con")) assertEquals(h, listOf<LiveStep>(LiveStep.GoOn), said("bấm Hẹn giờ; bấm Bắt đầu", h, left = true))
        assertEquals(LiveSteps.parse("bấm Hẹn giờ"), said("bấm Hẹn giờ", "làm tiếp đi con", left = false))
        assertEquals(LiveSteps.parse("bấm Hẹn giờ"), said("bấm Hẹn giờ", "làm tiếp cái hẹn giờ mười phút", left = true))
    }

    private fun wide(role: String, name: String) = UiElement("@1", role, name, 0, 0, listOf(20, 300, 980, 380), null, true, false, false)
    @Test fun aRowIsNotSweptAwayLikeASlider() {
        assertTrue(LiveScreen.sweeps(wide("ViewGroup", "Lan Mẹ ăn cơm chưa"), Side.Left))
        assertTrue(LiveScreen.sweeps(wide("Button", "Trượt để thanh toán"), Side.Right))
        assertFalse(LiveScreen.sweeps(wide("SeekBar", "Độ sáng"), Side.Left))
        assertFalse(LiveScreen.sweeps(wide("ViewGroup", "Lan"), Side.Above))
        // the name of a slider often stands on the frame around it
        val knob = UiElement("@2", "SeekBar", "", 0, 0, listOf(40, 310, 960, 370), null, false, false, false)
        assertFalse(LiveScreen.sweeps(wide("FrameLayout", "Display brightness"), Side.Left, listOf(knob)))
        assertTrue(LiveScreen.sweeps(wide("ViewGroup", "Lan"), Side.Left, listOf(knob.copy(bounds = listOf(40, 700, 960, 760)))))
        assertTrue(LiveScreen.slideToPay(wide("Button", "Trượt để thanh toán")))
        assertTrue(LiveScreen.slideToPay(wide("Button", "Vuốt để chuyển tiền")))
        assertFalse(LiveScreen.slideToPay(wide("SeekBar", "Độ sáng")))
    }
    @Test fun aLoudnessSliderGoesUpByAStepOnly() {
        val b = listOf(100, 300, 900, 380)
        assertEquals(890 to 340, LiveScreen.dragPath(b, null, Side.Right).second)
        assertEquals(650 to 340, LiveScreen.dragPath(b, null, Side.Right, gently = true).second)
        assertTrue(LiveScreen.loud("Âm lượng nội dung nghe nhìn"))
        assertFalse(LiveScreen.loud("Độ sáng"))
    }
}
