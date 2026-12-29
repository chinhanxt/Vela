package com.wangzan101.mika.velahub.orb

import com.wangzan101.mika.core.reflex.live.LiveStep
import com.wangzan101.mika.velahub.live.LiveHands
import com.wangzan101.mika.chat.ui.Exchange
import com.wangzan101.mika.chat.ui.ExchangeStatus
import com.wangzan101.mika.voice.HoldToTalk
import com.wangzan101.mika.velahub.live.LivePhase
import com.wangzan101.mika.velahub.live.LiveView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VelaOrbLogicTest {
    // ---------- spoken yes and no ----------

    @Test fun `only a whole clear phrase is a yes`() {
        listOf("Đồng ý", "tôi đồng ý nhé", "Xác nhận.", "Vâng, đồng ý ạ", "đồngí?").forEach { assertEquals(it, Consent.Yes, SpokenReply.consent(it)) }
        listOf("có", "ừ", "được", "dạ vâng", "ok", "응").forEach { assertEquals(it, Consent.Likely, SpokenReply.consent(it)) }
        listOf("ừm", "", "đồng ý là gì", "con đồng ý với mẹ hôm qua", "có ai ở đó", "bản tin thời tiết", "chùa một cột", "hôm nay trời không mưa nên mọi người đi chơi rất đông").forEach { assertEquals(it, Consent.Unclear, SpokenReply.consent(it)) }
    }

    @Test fun `any refusal wins over a yes`() {
        listOf("không", "Không đồng ý", "khoan đã", "thôi đừng", "Dừng lại", "chưa đồng ý", "huỷ đi").forEach {
            assertEquals(it, Consent.No, SpokenReply.consent(it))
        }
    }

    @Test fun `only words that begin with the name steer running work`() {
        assertEquals("gọi cho Hoa thôi", SpokenReply.addressed("Vela ơi, gọi cho Hoa thôi"))
        assertEquals("", SpokenReply.addressed("Vela ơi"))
        assertNull(SpokenReply.addressed("bà ơi ra ăn cơm"))
        assertNull(SpokenReply.addressed("tôi đang dùng Vela"))
    }

    @Test fun `thôi stops only when it leads`() {
        listOf("thôi", "thôi nhé", "ừ thôi", "Thôi, khỏi làm", "dừng lại", "dừngลาย", "hủy đi", "xem thôi dừng lại", "ngừng lại", "dừng lại đi Vela ơi nhé", "Vela ơi thôi đừng làm nữa").forEach { assertTrue(it, SpokenReply.stops(it)) }
        listOf("xem pin thôi nhé", "một cái thôi", "thời tiết hôm nay", "mở cài đặt rồi xem pin giúp tôi", "xem pin rồi dừng ở trang đó nhé").forEach { assertFalse(it, SpokenReply.stops(it)) }
    }

    @Test fun `a word that ends in another script still counts`() {
        assertEquals("dừng", SpokenReply.readable("dừngลาย"))
        assertEquals("dừng", SpokenReply.readable("dừngใหม่"))
        assertEquals("đồng ý nhé", SpokenReply.readable("đồng ý ใหม่ nhé"))
        assertEquals(Consent.No, SpokenReply.consent("khôngใหม่"))
        assertEquals(Consent.Unclear, SpokenReply.consent("หนุ่ม ý"))
        assertEquals("xem pin", SpokenReply.addressed("Vela ơi, xem pinปี"))
        assertEquals("dừng", SpokenReply.readable("dừngึลาย"))
        assertEquals("xem pin thôi nhé", SpokenReply.addressed("về lạ ơi xem pin thôi nhé"))
        assertEquals(null, SpokenReply.addressed("về là được rồi"))
        assertEquals(null, SpokenReply.addressed("về lại nhà ơi"))
        // how the home server's PhoWhisper writes the name
        assertEquals("", SpokenReply.addressed("vez la hơi."))
        assertEquals("xem pin giúp tôi", SpokenReply.addressed("V la ơi xem pin giúp tôi."))
        assertEquals(null, SpokenReply.addressed("về là hơi xa"))
    }

    @Test fun `a confirmation names each button once and in order`() {
        val parts = VelaTalk.questionOf(VelaNeed.Confirm("k", "run", "Gọi cho Lan? $ASK_CONSENT", 7))
        assertEquals(listOf(null, true, false), parts.map { it.button })
        assertEquals("Gọi cho Lan?", parts.first().text)
    }

    @Test fun `long answers are said in pieces and short ones are joined`() {
        val long = "Hôm nay trời nắng nhẹ, nhiệt độ cao nhất là ba mươi độ. Chiều có mưa. Bác nhớ mang ô."
        assertEquals(2, VelaTalk.sentences(long).size)
        assertEquals(long, VelaTalk.sentences(long).joinToString(" "))
    }

    @Test fun `closing and settings need the whole phrase`() {
        assertEquals(ScreenCommand.Close, SpokenReply.command("Tạm biệt Vela"))
        assertEquals(ScreenCommand.OpenSettings, SpokenReply.command("mở cài đặt Vela"))
        assertNull(SpokenReply.command("mở cài đặt wifi"))
        assertNull(SpokenReply.command("xong rồi"))
        assertNull(SpokenReply.command("đóng lại cửa sổ này"))
    }

    @Test fun `done and carry on resume a paused step`() {
        listOf("xong rồi", "Tôi làm xong rồi", "làm tiếp đi", "tiếp tục nhé").forEach { assertTrue(it, SpokenReply.goesOn(it)) }
        listOf("chưa xong", "xong việc này thì gọi mẹ").forEach { assertFalse(it, SpokenReply.goesOn(it)) }
    }

    // ---------- what the screen shows ----------

    private fun turn(status: ExchangeStatus, draft: String? = null, desk: String? = null) =
        Exchange(goal = "Mấy giờ rồi", steps = emptyList(), status = status, live = false, runId = "r1", draft = draft, deskReply = desk)

    private val listening = HoldToTalk.State.Listening("Gọi cho", " con", .4f, 900, cancelArmed = false, live = true)
    private val confirm = VelaNeed.Confirm("k", "run", "Có đồng ý không?", 7)

    @Test fun `an untouched screen is empty`() {
        val s = velaScene(VelaMoment())
        assertEquals(OrbMood.Idle, s.mood)
        assertEquals("", s.caption)
        assertEquals("Hỏi Vela", s.label)
    }

    @Test fun `live speech comes before everything else`() {
        val s = velaScene(VelaMoment(voice = listening, speaking = true, need = confirm, acting = "x"))
        assertEquals(OrbMood.Listening, s.mood)
        assertEquals("Gọi cho", s.caption)
        assertEquals(" con", s.tail)
    }

    @Test fun `a question to the person is never hidden behind progress`() {
        val s = velaScene(VelaMoment(need = confirm, acting = "Đang mở Zalo", last = turn(ExchangeStatus.Working)))
        assertEquals(OrbMood.NeedsYou, s.mood)
        assertEquals("Có đồng ý không?", s.caption)
    }

    @Test fun `while thinking the heard words stay readable`() {
        val s = velaScene(VelaMoment(last = turn(ExchangeStatus.Working)))
        assertEquals(OrbMood.Thinking, s.mood)
        assertEquals("Mấy giờ rồi", s.caption)
    }

    @Test fun `a streaming answer keeps one key so it grows in place`() {
        val a = velaScene(VelaMoment(last = turn(ExchangeStatus.Working, draft = "Bây giờ")))
        val b = velaScene(VelaMoment(last = turn(ExchangeStatus.Working, draft = "Bây giờ là 9 giờ"), speaking = true))
        assertEquals(a.key, b.key)
        assertEquals(OrbMood.Speaking, b.mood)
    }

    @Test fun `answers are shown without Markdown`() {
        assertEquals("Hà Nội\nmưa, xem tin", plain("## Hà Nội\n- **mưa**, [xem tin](https://a.b)"))
        assertEquals("Để tôi làm ngay. Pin còn 100%. Giá 85.000 đồng.", plain("Để tôi làm ngay.Pin còn 100%. Giá 85.000 đồng."))
    }

    @Test fun `technical failures are said in plain words`() {
        assertFalse("URL" in failureText("Không kết nối được với dịch vụ mô hình. Hãy kiểm tra mạng và Base URL."))
        assertEquals("Tôi chưa làm được. Không tìm thấy liên hệ này.", failureText("Không tìm thấy liên hệ này."))
    }

    // ---------- motion ----------

    @Test fun `the orb rises with the voice fast and falls slowly`() {
        val m = OrbMotion(OrbMood.Listening)
        repeat(6) { m.step(1 / 60f, OrbMood.Listening, 1f, still = false) }
        val up = m.level
        repeat(6) { m.step(1 / 60f, OrbMood.Listening, 0f, still = false) }
        assertTrue("rose to $up", up > .8f)
        assertTrue("fell to ${m.level}", m.level > up * .6f)
    }

    @Test fun `reduced motion holds the orb still`() {
        val m = OrbMotion(OrbMood.Idle)
        repeat(60) { m.step(1 / 60f, OrbMood.Listening, 1f, still = true) }
        assertEquals(0f, m.phase, 0f)
        assertEquals(0f, m.level, 0f)
    }

    @Test fun `hours of frames never push the phase out of range`() {
        val m = OrbMotion(OrbMood.Thinking)
        repeat(200_000) { m.step(.05f, OrbMood.Thinking, 0f, still = false) }
        assertTrue(m.phase in 0f..OrbMotion.PERIOD)
        assertTrue(m.size.isFinite() && m.colors.all { it.isFinite() })
    }

    @Test fun `the light arrives where it was sent and then stops asking for frames`() {
        val m = StageMotion()
        m.glideTo(300f, 900f, .3f)
        repeat(20) { m.step(1 / 60f) }
        assertEquals(300f, m.x, .5f)
        assertEquals(900f, m.y, .5f)
        m.tap(300f, 900f)
        assertTrue(m.alive)
        repeat(60 * 5) { m.step(1 / 60f) }
        assertFalse(m.alive)
        assertTrue(m.rings.isEmpty() && m.trail.isEmpty())
    }

    @Test fun `the light flies fast and never long`() {
        assertEquals(72L, VelaStage.flightMs(0f, 2.75f))
        assertEquals(116L, VelaStage.flightMs(1_100f, 2.75f))
        assertEquals(148L, VelaStage.flightMs(9_999f, 2.75f))
    }

    @Test fun `the wave goes on while the app answers`() {
        val m = StageMotion()
        m.tap(300f, 900f)
        repeat(24) { m.step(1 / 60f) }
        assertTrue(m.rings.isNotEmpty())
    }

    @Test fun `the circle waits for a slow finger, but not for ever`() {
        val m = StageMotion()
        m.mark(100f, 200f, 300f, 260f)
        repeat(60 * 19) { m.step(1 / 60f) }
        assertNotNull(m.mark)
        assertTrue(m.alive)
        repeat(60 * 2) { m.step(1 / 60f) }
        assertNull(m.mark)
    }

    @Test fun `only something to point at brings the dock`() {
        assertTrue(LiveHands.visible(listOf(LiveStep.Open("Zalo"), LiveStep.Tap("Gửi"))))
        assertFalse(LiveHands.visible(listOf(LiveStep.Home)))
    }

    @Test fun `a drag follows its path`() {
        val m = StageMotion()
        m.drag(listOf(100f to 800f, 100f to 200f), 300)
        var lowest = 800f
        repeat(30) { m.step(1 / 60f); assertTrue(m.y <= lowest + .01f); lowest = m.y }
        assertEquals(200f, m.y, .5f)
    }

    @Test fun aNearVoiceSoonAfterAskingIsACommand() =
        assertEquals("cuộn xuống", SpokenReply.forVela("cuộn xuống", near = true, sinceAskMs = 5_000, own = ""))

    @Test fun aFarVoiceIsNot() = assertNull(SpokenReply.forVela("cuộn xuống", near = false, sinceAskMs = 5_000, own = ""))

    @Test fun tooLongAfterAskingNeedsTheName() = assertNull(SpokenReply.forVela("cuộn xuống", true, 25_000, ""))

    @Test fun theNameAlwaysWorks() = assertEquals("mở Zalo", SpokenReply.forVela("Vela ơi mở Zalo", false, 60_000, ""))

    @Test fun velasOwnWordsAreNotACommand() =
        assertNull(SpokenReply.forVela("cuộn xuống để xem thêm", true, 3_000, own = "Bạn cuộn xuống để xem thêm nhé"))

    // ---------- filler and backchannel ----------

    @Test fun `filler and backchannel alone are no request`() {
        listOf("ừ", "Ờ.", "à", "ừm", "uh", "vâng", "dạ", "Vâng ạ", "dạ vâng", "cái đó", "Cái này.", "hả", "hử", "ơ", "ê", "ok", "ừ ừ", "thế à",
            "ờ cái đó", "m", "k", "", "  ", "嗯", "không", "có", "được", "rồi").forEach {
            assertTrue("\"$it\"", SpokenReply.isFiller(it, afterQuestion = false))
        }
    }

    @Test fun `real requests are kept`() {
        listOf("mở Zalo", "à mở Zalo giúp tôi", "gọi cho con gái", "cái đó là gì", "mấy giờ rồi", "dừng lại", "cảm ơn", "Vela ơi",
            "đọc tin nhắn", "tăng âm lượng", "cái này bao nhiêu tiền", "không có gì", "có mưa không").forEach {
            assertFalse(it, SpokenReply.isFiller(it, afterQuestion = false))
        }
    }

    @Test fun `after a yes or no question a lone answer is real`() {
        listOf("vâng", "ừ", "dạ", "không", "có", "được", "ok", "đồng ý", "dạ vâng").forEach {
            assertFalse(it, SpokenReply.isFiller(it, afterQuestion = true))
        }
        // still nothing: a hesitation or a vague pointer answers no question
        listOf("ừm", "cái đó", "hả", "m").forEach { assertTrue(it, SpokenReply.isFiller(it, afterQuestion = true)) }
    }

    @Test fun `which of Vela's questions are answered yes or no`() {
        listOf("Bác có muốn nghe tiếp không?", "Tôi gọi cho con gái nhé?", "Bác đã uống thuốc chưa?", "Tôi mở rồi. Bác muốn xem ảnh à?",
            "Bác muốn nghe nhạc gì không?", "Đúng là số này phải không?", "Tôi bắt đầu nhé?", "Bác có cần gì nữa không",
            "Tôi mở máy ảnh nhé?").forEach { assertTrue(it, SpokenReply.asksYesNo(it)) }
        listOf("Cần tôi giúp gì nào?", "Bác muốn gọi cho ai?", "Bác đang ở đâu?", "Bây giờ là 9 giờ.", "Tôi nghe đây.", "",
            "Bác muốn mua bao nhiêu?", "Bác thấy sao?").forEach { assertFalse(it, SpokenReply.asksYesNo(it)) }
    }

    // ---------- a task that needs the person ----------

    @Test fun `a need is said aloud once`() {
        val alerts = NeedAlerts()
        val off = VelaNeed.Resume("run1-held-paused", "run1", "Trợ năng đang tắt. Bác bật lại giúp tôi.")
        assertTrue(alerts.firstTime(off))
        assertFalse("it came back: asked quietly", alerts.firstTime(off.copy()))
        // the same pause for a new reason, or another task, is new
        assertTrue(alerts.firstTime(off.copy(text = "Màn hình đang khoá.")))
        assertTrue(alerts.firstTime(VelaNeed.Confirm("run2-7", "run2", "Tôi sắp gửi tiền. Có đồng ý không?", 7)))
    }

    @Test fun `remembered needs are bounded`() {
        val alerts = NeedAlerts(keep = 2)
        val a = VelaNeed.Resume("a", "a", "A")
        assertTrue(alerts.firstTime(a))
        assertTrue(alerts.firstTime(VelaNeed.Resume("b", "b", "B")))
        assertTrue(alerts.firstTime(VelaNeed.Resume("c", "c", "C")))
        assertTrue("the oldest is forgotten", alerts.firstTime(a))
    }

    @Test fun aLiveTalkShowsWhatWasHeardAndWhatIsSaid() {
        fun at(phase: LivePhase, hide: Boolean = false) = velaScene(VelaMoment(live = LiveView(phase, "mở cải lương", "Dạ, con mở liền."), remark = "cũ", hideReply = hide))
        assertEquals(OrbMood.Listening to "Dạ, con mở liền.", at(LivePhase.Listening).let { it.mood to it.caption })
        assertEquals(OrbMood.Thinking to "mở cải lương", at(LivePhase.Thinking).let { it.mood to it.caption })
        assertEquals(OrbMood.Speaking to "Dạ, con mở liền.", at(LivePhase.Speaking).let { it.mood to it.caption })
        // for people who cannot read, answers are only spoken
        assertEquals("", at(LivePhase.Listening, hide = true).caption)
        assertEquals(VelaDisplayPrefs.SPEAKING, at(LivePhase.Speaking, hide = true).caption)
    }

    @Test fun `a press of our own is told by when it was made`() {
        org.junit.Assert.assertTrue(VelaStage.ownTouch(10_050, 10_000))
        org.junit.Assert.assertTrue(VelaStage.ownTouch(9_990, 10_000))
        org.junit.Assert.assertFalse("a finger before it", VelaStage.ownTouch(9_000, 10_000))
        org.junit.Assert.assertFalse("a finger after it", VelaStage.ownTouch(11_000, 10_000))
    }

    @Test fun `the live line needs no recogniser of the phone's own`() {
        val none = com.wangzan101.mika.voice.SpeechEngineSpec.Unavailable(com.wangzan101.mika.voice.SpeechEngineSpec.Why.ProviderGone)
        org.junit.Assert.assertTrue(canHear(live = true, own = none))
        org.junit.Assert.assertFalse(canHear(live = false, own = none))
    }

    @Test fun `the quick ear is fetched once and never over a paid line`() {
        val ready = com.wangzan101.mika.voice.ondevice.VoicePackInstaller.Preflight.Ready
        val paid = com.wangzan101.mika.voice.ondevice.VoicePackInstaller.Preflight.ConfirmMetered(77_000_000)
        org.junit.Assert.assertTrue(com.wangzan101.mika.voice.SecondEar.wants(installed = false, ready))
        org.junit.Assert.assertFalse(com.wangzan101.mika.voice.SecondEar.wants(installed = true, ready))
        org.junit.Assert.assertFalse(com.wangzan101.mika.voice.SecondEar.wants(installed = false, paid))
    }
}
