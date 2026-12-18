package com.wangzan101.mika.velahub.orb

import com.wangzan101.mika.velahub.orb.ui.VelaFace
import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import com.wangzan101.mika.ui.theme.MikaTheme
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** The one screen in the states that are hard to reach by hand. Pictures go to the app's external files. */
class VelaFaceTest {
    @get:Rule val rule = createComposeRule()

    private fun show(scene: VelaScene, level: Float = 0f, need: VelaNeed? = null, lean: Lean? = null, cue: Boolean? = null, onMic: () -> Unit = {}, onYes: (VelaNeed) -> Unit = {}, onPick: (String) -> Unit = {}) {
        rule.mainClock.autoAdvance = false
        rule.setContent {
            MikaTheme(dark = false) {
                VelaFace(scene, { level }, listening = scene.mood == OrbMood.Listening, still = false, typing = false, need = need, fix = null, lean = lean, cue = cue,
                    onMic = onMic, onClose = {}, onLabel = {}, onTyped = {}, onYes = onYes, onNo = {}, onPick = { _, w -> onPick(w) }, onLogo = {})
            }
        }
        rule.mainClock.advanceTimeBy(1_500)
    }

    private fun picture(name: String) {
        val dir = InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir("vela-face")!!
        File(dir, "$name.png").outputStream().use { rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun listeningShowsTheWordsAndTheMicrophoneEndsIt() {
        var ended = 0
        show(VelaScene(OrbMood.Listening, "Đang nghe", "Gọi video cho con gái tôi", " bây giờ", "hear"), level = .8f, onMic = { ended++ })
        rule.onNodeWithText("Gọi video cho con gái tôi bây giờ").assertIsDisplayed()
        picture("listening")
        rule.onNodeWithContentDescription("Nói xong").performClick()
        assertEquals(1, ended)
    }

    @Test fun aConfirmationHasTwoClearAnswers() {
        val need = VelaNeed.Confirm("k", "r", "Tôi sắp đặt 1 hộp vitamin C, 85.000 đồng. Có đồng ý không?", 1)
        var yes: VelaNeed? = null
        show(VelaScene(OrbMood.NeedsYou, "Chờ trả lời", need.text, key = "need"), need = need, onYes = { yes = it })
        picture("confirm")
        rule.onNodeWithText("Không").assertIsDisplayed()
        rule.onNodeWithText("Đồng ý").performClick()
        assertEquals(need, yes)
    }

    @Test fun aQuestionOffersItsChoices() {
        val need = VelaNeed.Ask("k", "r", "Gọi cho Lan nào ạ?", listOf("Lan con gái", "Lan hàng xóm"))
        var picked = ""
        show(VelaScene(OrbMood.NeedsYou, "Chờ trả lời", need.text, key = "need"), need = need, onPick = { picked = it })
        picture("ask")
        rule.onNodeWithText("Lan con gái").performClick()
        assertEquals("Lan con gái", picked)
    }

    @Test fun aLongAnswerScrollsAboveTheButtons() {
        show(VelaScene(OrbMood.Speaking, "Đang nói", "Hôm nay Hà Nội có mưa rào vào buổi chiều, nhiệt độ từ 19 đến 24 độ. ".repeat(9), key = "reply"))
        picture("long")
        rule.onNodeWithContentDescription("Đóng").assertIsDisplayed()
    }

    @Test fun theAnswerBeingNamedStandsOut() {
        show(VelaScene(OrbMood.NeedsYou, "Chờ trả lời", "Tôi sẽ gọi cho chị Lan nhé?", key = "need"), need = VelaNeed.Confirm("k", "r", "x", 1), cue = true)
        picture("cue-yes")
    }

    @Test fun theAnswerGivenOpensOverTheOther() {
        show(VelaScene(OrbMood.NeedsYou, "Chờ trả lời", "Tôi sẽ gọi cho chị Lan nhé?", key = "need"), need = VelaNeed.Confirm("k", "r", "x", 1), lean = Lean(yes = true, sure = true))
        picture("sure-yes")
    }

    @Test fun orbIdle() { show(VelaScene(OrbMood.Idle, "Hỏi Vela")); picture("orb-idle") }
    @Test fun orbThinking() { show(VelaScene(OrbMood.Thinking, "Đang nghĩ", "Mấy giờ rồi", key = "g")); picture("orb-thinking") }
    @Test fun orbActing() { show(VelaScene(OrbMood.Acting, "Đang làm", "Đang mở Zalo", key = "a")); picture("orb-acting") }
    @Test fun orbTrouble() { show(VelaScene(OrbMood.Trouble, "Hỏi Vela", "Chưa có mạng.", key = "f")); picture("orb-trouble") }
    @Test fun orbSpeaking() { show(VelaScene(OrbMood.Speaking, "Đang nói", "Bây giờ là chín giờ.", key = "r")); picture("orb-speaking") }
}
