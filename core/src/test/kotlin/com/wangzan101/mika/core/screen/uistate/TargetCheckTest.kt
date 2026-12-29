package com.wangzan101.mika.core.screen.uistate

import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull

class TargetCheckTest {
    private val at = ScreenBox(100, 500, 500, 600)

    @Test fun aRowThatWasReusedIsNeverPressed() {
        assertEquals(Aimed.Same, TargetCheck.compare("Hẹn giờ", at, "Hẹn giờ", ScreenBox(100, 520, 500, 620)))
        assertEquals(Aimed.Moved, TargetCheck.compare("Hẹn giờ", at, "Hẹn giờ", ScreenBox(100, 700, 500, 800)))
        assertEquals(Aimed.Other, TargetCheck.compare("Hẹn giờ", at, "Xóa tất cả", at))
        assertEquals(Aimed.Other, TargetCheck.compare("Hẹn giờ", at, null, null))
    }

    @Test fun aCounterThatGoesOnIsStillTheSameButton() =
        assertEquals(Aimed.Same, TargetCheck.compare("Thích 12", at, "Thích 13", at))

    @Test fun aHalfCoveredButtonIsPressedWhereItIsFree() {
        val b = ScreenBox(0, 0, 200, 100)
        assertEquals(100 to 50, ClearSpot.of(b, emptyList(), 40))
        assertEquals(50 to 50, ClearSpot.of(b, listOf(ScreenBox(100, 0, 200, 100)), 40))
        assertNull(ClearSpot.of(b, listOf(b), 40))
        assertNull(ClearSpot.of(b, listOf(ScreenBox(30, 0, 200, 100)), 40))
    }

    @Test fun anotherNumberIsAnotherRow() {
        assertEquals(Aimed.Other, TargetCheck.compare("0912 345 678", at, "0987 345 678", at))
        assertEquals(Aimed.Other, TargetCheck.compare("500.000đ", at, "5.000.000đ", at))
        assertEquals(Aimed.Same, TargetCheck.compare("Còn 00:12", at, "Còn 00:11", at))
    }
}
