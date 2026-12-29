package com.wangzan101.mika.velahub.orb

import com.wangzan101.mika.cap.phone.a11y.OverlayArea
import com.wangzan101.mika.capsule.CapsuleDocking
import com.wangzan101.mika.capsule.DockArea
import com.wangzan101.mika.capsule.DockSide
import com.wangzan101.mika.core.screen.uistate.ScreenBox
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VelaBubbleRulesTest {
    private fun mark(front: Boolean = false, ear: Boolean = true, a11y: Boolean = true, dock: Boolean = false, listening: Boolean = false) =
        BubbleRules.mark(front, ear, a11y, dock, listening)

    @Test fun `the bubble shows over other apps while the ear is kept open`() {
        assertEquals(AwayMark.Bubble, mark())
        assertEquals(AwayMark.Bubble, mark(listening = true))
    }

    @Test fun `nothing is drawn over Vela's own pages`() {
        assertEquals(AwayMark.None, mark(front = true))
        assertEquals(AwayMark.None, mark(front = true, listening = true, dock = true))
    }

    @Test fun `the dock moves up when the button is under it`() {
        assertFalse(BubbleRules.dockOnTop(null, 2_400, 60, 260))
        assertFalse(BubbleRules.dockOnTop(ScreenBox(0, 900, 200, 1_000), 2_400, 60, 260))
        assertTrue(BubbleRules.dockOnTop(ScreenBox(0, 2_200, 200, 2_300), 2_400, 60, 260))
    }

    @Test fun `without the accessibility service there is nowhere to draw`() {
        assertEquals(AwayMark.None, mark(a11y = false))
        assertEquals(AwayMark.None, mark(a11y = false, listening = true))
    }

    @Test fun `beside a task's dock only the pill says the microphone records`() {
        assertEquals(AwayMark.Pill, mark(dock = true, listening = true))
        assertEquals(AwayMark.None, mark(dock = true, listening = false))
    }

    @Test fun `a closed ear shows no bubble`() {
        assertEquals(AwayMark.None, mark(ear = false))
        assertEquals(AwayMark.Pill, mark(ear = false, listening = true))
    }

    @Test fun `a person talking comes first, then Vela talking, then working`() {
        assertEquals(BubbleMood.Listening, BubbleRules.mood(listening = true, speaking = true, busy = true))
        assertEquals(BubbleMood.Speaking, BubbleRules.mood(listening = false, speaking = true, busy = true))
        assertEquals(BubbleMood.Thinking, BubbleRules.mood(listening = false, speaking = false, busy = true))
        assertEquals(BubbleMood.Ready, BubbleRules.mood(listening = false, speaking = false, busy = false))
    }

    @Test fun `only a drop close to the target turns listening off`() {
        assertTrue(BubbleRules.overTarget(500f, 1800f, 540f, 1850f, 80f))
        assertTrue(BubbleRules.overTarget(540f, 1770f, 540f, 1850f, 80f))
        assertFalse(BubbleRules.overTarget(540f, 1769f, 540f, 1850f, 80f))
        assertFalse(BubbleRules.overTarget(100f, 900f, 540f, 1850f, 80f))
    }

    @Test fun `let go, the bubble snaps to the nearer edge and stays on screen`() {
        val area = DockArea.of(OverlayArea(1080, 2400, insetTop = 80, insetBottom = 60), margin = 16, gap = 60, room = 30)
        val size = 240
        val left = CapsuleDocking.release(x = 300, y = 1000, w = size, h = size, area = area)
        assertEquals(DockSide.Left, left.side)
        assertEquals(area.left, CapsuleDocking.dockedX(left.side, area, size))
        val right = CapsuleDocking.release(x = 600, y = 5000, w = size, h = size, area = area)
        assertEquals(DockSide.Right, right.side)
        assertEquals(area.right - size, CapsuleDocking.dockedX(right.side, area, size))
        assertEquals(area.bottom - size, CapsuleDocking.y(right.fraction, area, size))
    }

    @Test fun oneTapListensAndASecondQuickTapOpensVela() {
        assertEquals(TapAction.Listen, BubbleRules.tapAction(sinceLastTapMs = 10_000, earOpen = true, micAllowed = true))
        assertEquals(TapAction.Open, BubbleRules.tapAction(sinceLastTapMs = 200, earOpen = true, micAllowed = true))
        assertEquals(TapAction.Listen, BubbleRules.tapAction(sinceLastTapMs = BubbleRules.DOUBLE_TAP_MS + 1, earOpen = true, micAllowed = true))
    }

    @Test fun aTapOpensVelaWhenItCannotListenFromHere() {
        assertEquals(TapAction.Open, BubbleRules.tapAction(sinceLastTapMs = 10_000, earOpen = false, micAllowed = true))
        assertEquals(TapAction.Open, BubbleRules.tapAction(sinceLastTapMs = 10_000, earOpen = true, micAllowed = false))
    }
}
