package com.wangzan101.mika.settings

import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 外观改了(设置页或任务里)界面当场跟着换,默认启动即为烟熏黑曜石深色([ThemeMode.Dark])配余烬橙([ThemeAccent.Ember])。 */
class FeatureFlagsThemeTest {
    @Test fun defaultsToDarkAndUnknownFallsBack() {
        val prefs = FeatureFlagsCapsuleTest.MemoryPrefs()
        assertEquals(ThemeMode.Dark, FeatureFlags(prefs).themeMode())
        prefs.edit().putString("theme_mode", "Sepia").commit()
        assertEquals(ThemeMode.Dark, FeatureFlags(prefs).themeMode())
    }

    @Test fun changesEmitCurrentThenEachChange() = runTest {
        val flags = FeatureFlags(FeatureFlagsCapsuleTest.MemoryPrefs())
        val seen = mutableListOf<ThemeMode>()
        val job = launch { flags.themeModeChanges().take(3).toList(seen) }
        runCurrent()
        flags.setThemeMode(ThemeMode.System)
        runCurrent()
        SelfConfigImpl(flags).set("appearance", "light")
        job.join()
        assertEquals(listOf(ThemeMode.Dark, ThemeMode.System, ThemeMode.Light), seen)
    }

    @Test fun accentDefaultsToEmberAndUnknownFallsBack() {
        val prefs = FeatureFlagsCapsuleTest.MemoryPrefs()
        assertEquals(ThemeAccent.Ember, FeatureFlags(prefs).themeAccent())
        prefs.edit().putString("theme_accent", "Neon").commit()
        assertEquals(ThemeAccent.Ember, FeatureFlags(prefs).themeAccent())
    }

    @Test fun accentChangesEmitCurrentThenEachChange() = runTest {
        val flags = FeatureFlags(FeatureFlagsCapsuleTest.MemoryPrefs())
        val seen = mutableListOf<ThemeAccent>()
        val job = launch { flags.themeAccentChanges().take(4).toList(seen) }
        runCurrent()
        flags.setThemeAccent(ThemeAccent.Teal)
        runCurrent()
        SelfConfigImpl(flags).set("accent_color", "graphite")
        runCurrent()
        SelfConfigImpl(flags).set("accent_color", "ember")
        job.join()
        assertEquals(listOf(ThemeAccent.Ember, ThemeAccent.Teal, ThemeAccent.Graphite, ThemeAccent.Ember), seen)
    }

    @Test fun velaFontScaleCoercesAndEmitsChanges() = runTest {
        val flags = FeatureFlags(FeatureFlagsCapsuleTest.MemoryPrefs())
        assertEquals(1.0f, flags.velaFontScale(), 0.0001f)
        val seen = mutableListOf<Float>()
        val job = launch { flags.velaFontScaleChanges().take(4).toList(seen) }
        runCurrent()
        flags.setVelaFontScale(1.25f)
        runCurrent()
        flags.setVelaFontScale(2.5f)
        runCurrent()
        flags.setVelaFontScale(0.4f)
        job.join()
        assertEquals(listOf(1.0f, 1.25f, 1.55f, 0.9f), seen)
    }

    @Test fun elderClearVoiceDefaultsFalseAndPersists() {
        val flags = FeatureFlags(FeatureFlagsCapsuleTest.MemoryPrefs())
        assertFalse(flags.elderClearVoice())
        flags.setElderClearVoice(true)
        assertTrue(flags.elderClearVoice())
    }

    @Test fun skinStartsEmptyWithReadableDefaults() {
        val skin = FeatureFlags(FeatureFlagsCapsuleTest.MemoryPrefs()).skin()
        assertEquals(SkinSpec(), skin)
        assertEquals(false, skin.active)
        assertNull(skin.accentHue)
    }

    @Test fun skinRoundTripsAndOutOfRangeValuesAreClamped() {
        val prefs = FeatureFlagsCapsuleTest.MemoryPrefs()
        val flags = FeatureFlags(prefs)
        val spec = SkinSpec(version = 7L, scrim = 88, blur = SkinBlur.Strong, focus = -0.5f, accentFromImage = false, hue = 210f)
        flags.setSkin(spec)
        assertEquals(spec, flags.skin())
        // 手改过的、旧版本存下的越界值:遮罩不低于下限,位置在 -1..1
        prefs.edit().putInt("skin_scrim", 10).putFloat("skin_focus", 9f).putString("skin_blur", "Gauss").commit()
        val read = flags.skin()
        assertEquals(SkinSpec.MIN_SCRIM, read.scrim)
        assertEquals(1f, read.focus)
        assertEquals(SkinBlur.Light, read.blur)
        // 换回纯色时取到的颜色一起清掉
        flags.setSkin(read.copy(version = 0L, hue = null))
        assertNull(flags.skin().hue)
    }

    @Test fun imageAccentOnlyWhenThereIsAnImageAndItIsWanted() {
        assertEquals(30f, SkinSpec(version = 1L, hue = 30f).accentHue)
        assertNull(SkinSpec(version = 0L, hue = 30f).accentHue)
        assertNull(SkinSpec(version = 1L, hue = 30f, accentFromImage = false).accentHue)
        assertNull(SkinSpec(version = 1L, hue = null).accentHue)
    }

    @Test fun skinChangesEmitCurrentThenEachChange() = runTest {
        val flags = FeatureFlags(FeatureFlagsCapsuleTest.MemoryPrefs())
        val seen = mutableListOf<SkinSpec>()
        val job = launch { flags.skinChanges().take(3).toList(seen) }
        runCurrent()
        flags.setSkin(SkinSpec(version = 100L, hue = 40f))
        runCurrent()
        flags.setSkin(SkinSpec(version = 100L, hue = 40f, scrim = 90))
        job.join()
        assertEquals(listOf(SkinSpec(), SkinSpec(version = 100L, hue = 40f), SkinSpec(version = 100L, hue = 40f, scrim = 90)), seen)
    }
}
