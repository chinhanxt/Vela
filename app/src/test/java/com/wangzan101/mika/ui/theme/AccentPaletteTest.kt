package com.wangzan101.mika.ui.theme

import androidx.compose.ui.graphics.Color
import com.wangzan101.mika.settings.ThemeAccent
import kotlin.math.pow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** 强调色只换强调色组;默认余烬橙与全部七种颜色均满足 WCAG 2.x AA(floor >= 4.5,背景对比 >= 3.0)。 */
class AccentPaletteTest {
    @Test fun emberIsTheDefaultPalette() {
        assertSame(LightColors, palette(dark = false, accent = ThemeAccent.Ember))
        assertSame(DarkColors, palette(dark = true, accent = ThemeAccent.Ember))
    }

    @Test fun otherAccentsOnlyReplaceAccentColors() {
        for (dark in listOf(false, true)) {
            val base = if (dark) DarkColors else LightColors
            for (accent in ThemeAccent.entries) {
                val c = palette(dark, accent)
                val (color, on) = accentTone(accent, dark)
                assertEquals(color, c.accent)
                assertEquals(on, c.onAccent)
                // 淡底和原来同样的透明度,颜色跟着换
                assertEquals(base.accentSoft.alpha, c.accentSoft.alpha, 0.002f)
                assertEquals(color.copy(alpha = 1f), c.accentSoft.copy(alpha = 1f))
                assertEquals(base.bg, c.bg)
                assertEquals(base.surface, c.surface)
                assertEquals(base.surfaceElevated, c.surfaceElevated)
                assertEquals(base.activeSegment, c.activeSegment)
                assertEquals(base.ink, c.ink)
                assertEquals(base.ok, c.ok)
                assertEquals(base.warn, c.warn)
                assertEquals(base.bad, c.bad)
                assertEquals(base.series, c.series)
                assertEquals(dark, c.isDark)
            }
        }
    }

    @Test fun textOnEveryAccentMeetsWcagAaAndDefaultEmberFloor() {
        for (dark in listOf(false, true)) {
            val ember = palette(dark, ThemeAccent.Ember)
            val floor = contrast(ember.accent, ember.onAccent)
            assertTrue("Ember floor dark=$dark must meet WCAG AA 4.5: ${"%.2f".format(floor)}", floor >= 4.5)
            for (accent in ThemeAccent.entries) {
                val c = palette(dark, accent)
                val ratio = contrast(c.accent, c.onAccent)
                assertTrue("$accent dark=$dark: ${"%.2f".format(ratio)} < ${"%.2f".format(floor)}", ratio >= floor - 0.01)
                val inkOnSurface = contrast(c.accentInk, c.surface)
                assertTrue("$accent accentInk on surface dark=$dark: ${"%.2f".format(inkOnSurface)} < 4.5", inkOnSurface >= 4.5)
            }
        }
    }

    @Test fun everyAccentStandsOutFromThePage() {
        for (dark in listOf(false, true)) {
            for (accent in ThemeAccent.entries) {
                val c = palette(dark, accent)
                val ratio = contrast(c.accent, c.bg)
                assertTrue("$accent dark=$dark: ${"%.2f".format(ratio)}", ratio >= 3.0)
            }
        }
    }

    @Test fun plainListAndChatPreserveSmokedObsidianHierarchy() {
        val plainDark = DarkColors.forPlainList()
        assertNotEquals(Color.Black, plainDark.bg)
        assertEquals(Color(0xFF111316), plainDark.bg)
        assertEquals(Color(0xFF1A1D22), plainDark.surface)
        assertEquals(Color(0xFF23272E), plainDark.surfaceElevated)

        val chatDark = DarkColors.forChat()
        assertEquals(Color(0xFF111316), chatDark.bg)
        assertEquals(Color(0xFF1E2229), chatDark.answer)
    }

    private fun contrast(a: Color, b: Color): Double {
        val (hi, lo) = listOf(luminance(a), luminance(b)).sortedDescending()
        return (hi + 0.05) / (lo + 0.05)
    }

    /** WCAG 2 相对亮度(sRGB)。 */
    private fun luminance(c: Color): Double {
        fun channel(v: Float): Double = if (v <= 0.03928f) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
        return 0.2126 * channel(c.red) + 0.7152 * channel(c.green) + 0.0722 * channel(c.blue)
    }
}
