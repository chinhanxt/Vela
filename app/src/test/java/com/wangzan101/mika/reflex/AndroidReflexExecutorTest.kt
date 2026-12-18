package com.wangzan101.mika.reflex

import android.accessibilityservice.AccessibilityService
import com.wangzan101.mika.core.reflex.ReflexIntent.NavAction
import com.wangzan101.mika.core.reflex.ReflexOutcome
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AndroidReflexExecutorTest {

    private class FakeNavigator(
        override val width: Int = 1080,
        override val height: Int = 2400,
        private val accepts: Boolean = true,
    ) : ScreenNavigator {
        val globalActions = mutableListOf<Int>()
        val swipes = mutableListOf<Pair<Swipe, Long>>()
        override fun globalAction(action: Int): Boolean { globalActions += action; return accepts }
        override suspend fun swipe(swipe: Swipe, durationMs: Long): Boolean { swipes += swipe to durationMs; return accepts }
    }

    @Test
    fun scrollDownSwipesUpwardOverMostOfTheScreenCentre() {
        val s = scrollPath(1080, 2400, down = true)
        assertEquals(540f, s.x, 0.01f)
        assertTrue("finger moves up to show content below", s.toY < s.fromY)
        assertEquals(2400 * 0.55f, s.fromY - s.toY, 1f)
        assertEquals(1200f, (s.fromY + s.toY) / 2, 1f)
    }

    @Test
    fun scrollUpSwipesDownward() {
        val s = scrollPath(1080, 2400, down = false)
        assertTrue(s.toY > s.fromY)
        assertEquals(2400 * 0.55f, s.toY - s.fromY, 1f)
    }

    @Test
    fun swipeStaysInsideTheScreen() {
        for ((w, h) in listOf(1080 to 2400, 720 to 1280, 2400 to 1080, 1 to 1)) {
            for (down in listOf(true, false)) {
                val s = scrollPath(w, h, down)
                assertTrue(s.x in 0f..w.toFloat())
                assertTrue(s.fromY in 0f..h.toFloat() && s.toY in 0f..h.toFloat())
            }
        }
    }

    @Test
    fun withoutAccessibilityEveryNavigationPassesToSystem2() = runBlocking {
        for (action in NavAction.entries) {
            assertEquals(ReflexOutcome.PassToSystem2, navigate(action, null))
        }
    }

    @Test
    fun globalActionsMapToAccessibilityActionsAndStaySilent() = runBlocking {
        val expected = mapOf(
            NavAction.BACK to AccessibilityService.GLOBAL_ACTION_BACK,
            NavAction.HOME to AccessibilityService.GLOBAL_ACTION_HOME,
            NavAction.RECENTS to AccessibilityService.GLOBAL_ACTION_RECENTS,
        )
        for ((action, id) in expected) {
            val nav = FakeNavigator()
            val outcome = navigate(action, nav)
            assertEquals(listOf(id), nav.globalActions)
            assertTrue(outcome is ReflexOutcome.Handled)
            assertEquals("", (outcome as ReflexOutcome.Handled).spokenReply)
            assertTrue(outcome.displayReply.isNotBlank())
        }
    }

    @Test
    fun scrollUsesOneQuarterSecondSwipe() = runBlocking {
        val nav = FakeNavigator()
        val outcome = navigate(NavAction.SCROLL_DOWN, nav)
        assertTrue(outcome is ReflexOutcome.Handled)
        assertEquals(listOf(scrollPath(1080, 2400, down = true) to 250L), nav.swipes)
        assertTrue(nav.globalActions.isEmpty())
    }

    @Test
    fun refusedActionPassesToSystem2() = runBlocking {
        val nav = FakeNavigator(accepts = false)
        assertEquals(ReflexOutcome.PassToSystem2, navigate(NavAction.BACK, nav))
        assertEquals(ReflexOutcome.PassToSystem2, navigate(NavAction.SCROLL_UP, nav))
    }
}
