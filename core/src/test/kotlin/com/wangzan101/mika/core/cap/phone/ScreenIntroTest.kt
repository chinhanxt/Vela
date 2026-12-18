package com.wangzan101.mika.core.cap.phone

import com.wangzan101.mika.core.prompt.Prompts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenIntroTest {
    private val section = Prompts.capability(PHONE)

    @Test fun hiddenScreenKeepsTheSectionAsIs() {
        assertEquals(section, screenIntro(section, onUserScreen = false))
    }

    @Test fun foregroundSwapsTheVirtualDisplayOpening() {
        val text = screenIntro(section, onUserScreen = true)
        assertFalse(text.contains("dedicated virtual display"))
        assertTrue(text.contains(FOREGROUND_INTRO))
        assertTrue(text.startsWith("## Phone"))
        // the rest of the section stays
        assertTrue(text.contains("Start by observing the current screen"))
    }

    @Test fun unknownWordingStillGetsTheForegroundNote() {
        assertEquals("$FOREGROUND_INTRO\n\nsomething else", screenIntro("something else", onUserScreen = true))
    }
}
