package com.wangzan101.mika.reflex

import android.app.SearchManager
import android.content.Intent
import android.provider.MediaStore
import android.view.KeyEvent
import com.wangzan101.mika.core.reflex.ReflexIntent.MediaAction
import com.wangzan101.mika.core.reflex.ReflexOutcome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeepLinkActionsTest {

    /** Records every spec tried; [accepts] decides which ones an installed app would take. */
    private class FakeStarter(private val accepts: (LaunchSpec) -> Boolean = { true }) : ActivityStarter {
        val tried = mutableListOf<LaunchSpec>()
        override fun start(spec: LaunchSpec): Boolean { tried += spec; return accepts(spec) }
    }

    private class FakeKeys(override val musicActive: Boolean = true, private val accepts: Boolean = true) : MediaKeys {
        val pressed = mutableListOf<Int>()
        override fun press(keyCode: Int): Boolean { pressed += keyCode; return accepts }
    }

    private fun handled(outcome: ReflexOutcome): ReflexOutcome.Handled {
        assertTrue("expected Handled, got $outcome", outcome is ReflexOutcome.Handled)
        return outcome as ReflexOutcome.Handled
    }

    @Test
    fun youtubeSearchUsesTheAppSearchIntentFirstAndActsSilently() {
        val starter = FakeStarter()
        val out = handled(launchFirst(DeepLinkPlans.youTube("nhạc sơn tùng"), starter))
        val spec = starter.tried.single()
        assertEquals(Intent.ACTION_SEARCH, spec.action)
        assertEquals(DeepLinkPlans.YOUTUBE_PACKAGE, spec.packageName)
        assertEquals(mapOf(SearchManager.QUERY to "nhạc sơn tùng"), spec.extras)
        assertEquals("", out.spokenReply)
        assertTrue(out.displayReply.contains("nhạc sơn tùng"))
        assertEquals("youtube_search", out.actionTag)
    }

    @Test
    fun youtubeMissingFallsBackToTheResultsPageInTheBrowser() {
        val starter = FakeStarter { it.packageName == null }
        val out = handled(launchFirst(DeepLinkPlans.youTube("nhạc sơn tùng"), starter))
        val last = starter.tried.last()
        assertEquals(Intent.ACTION_VIEW, last.action)
        assertEquals("https://www.youtube.com/results?search_query=nh%E1%BA%A1c%20s%C6%A1n%20t%C3%B9ng", last.data)
        assertEquals("youtube_search_web", out.actionTag)
        assertEquals(3, starter.tried.size) // app search, app results link, browser
    }

    @Test
    fun nothingStartsPassesToTheAgent() {
        val plans = listOf(
            DeepLinkPlans.youTube("a"),
            DeepLinkPlans.music("a"),
            DeepLinkPlans.music(""),
            DeepLinkPlans.maps("a", directions = true),
            DeepLinkPlans.maps("a", directions = false),
            DeepLinkPlans.webSearch("a"),
            DeepLinkPlans.zalo("0901234567", "Lan", call = true),
        )
        for (plan in plans) {
            assertEquals(ReflexOutcome.PassToSystem2, launchFirst(plan, FakeStarter { false }))
        }
    }

    @Test
    fun musicAsksThePlayerThenSearchesYoutube() {
        val plan = DeepLinkPlans.music("lạc trôi")
        val first = plan.first()
        assertEquals(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH, first.action)
        assertEquals("lạc trôi", first.extras[SearchManager.QUERY])
        assertEquals(DeepLinkPlans.MEDIA_FOCUS_ANY, first.extras[MediaStore.EXTRA_MEDIA_FOCUS])
        // named players, then the YouTube search; the open question "which app?" only when nothing else took it
        assertEquals(listOf(DeepLinkPlans.YOUTUBE_PACKAGE, DeepLinkPlans.YOUTUBE_MUSIC_PACKAGE), plan.take(2).map { it.packageName })
        assertEquals(DeepLinkPlans.youTube("lạc trôi"), plan.drop(2).dropLast(1))
        assertEquals(null, plan.last().packageName)

        val starter = FakeStarter { it.action != MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH }
        assertEquals("youtube_search", handled(launchFirst(plan, starter)).actionTag)
    }

    @Test
    fun bareMusicPlaysAnythingElseOpensYoutubeMusic() {
        val plan = DeepLinkPlans.music("")
        assertEquals("", plan[0].extras[SearchManager.QUERY])
        assertEquals(DeepLinkPlans.YOUTUBE_PACKAGE, plan[0].packageName)
        assertTrue(DeepLinkPlans.wantsToListen("nhạc bolero"))
        assertFalse(DeepLinkPlans.wantsToListen("cách nấu phở"))
        val opens = plan.first { it.action == Intent.ACTION_MAIN }
        assertEquals(DeepLinkPlans.YOUTUBE_MUSIC_PACKAGE, opens.packageName)
        assertEquals(listOf(Intent.CATEGORY_LAUNCHER), opens.categories)
        assertEquals("https://music.youtube.com", plan.last().data)
        assertEquals("Đã bật nhạc.", handled(launchFirst(plan, FakeStarter())).displayReply)
    }

    @Test
    fun directionsStartGoogleNavigationThenAnyMapThenTheWeb() {
        val plan = DeepLinkPlans.maps("chợ bến thành", directions = true)
        assertEquals("google.navigation:q=ch%E1%BB%A3%20b%E1%BA%BFn%20th%C3%A0nh", plan[0].data)
        assertEquals(DeepLinkPlans.MAPS_PACKAGE, plan[0].packageName)
        assertEquals("geo:0,0?q=ch%E1%BB%A3%20b%E1%BA%BFn%20th%C3%A0nh", plan[1].data)
        assertEquals(null, plan[1].packageName)
        assertTrue(plan[2].data!!.startsWith("https://www.google.com/maps/dir/?api=1&destination="))
        val out = handled(launchFirst(plan, FakeStarter()))
        assertEquals("Đã chỉ đường đến chợ bến thành.", out.displayReply)
        assertEquals("maps_directions", out.actionTag)
    }

    @Test
    fun placeSearchUsesGeoQuery() {
        val plan = DeepLinkPlans.maps("nhà thuốc", directions = false)
        assertEquals("geo:0,0?q=nh%C3%A0%20thu%E1%BB%91c", plan[0].data)
        assertEquals(DeepLinkPlans.MAPS_PACKAGE, plan[0].packageName)
        assertTrue(plan.last().data!!.startsWith("https://www.google.com/maps/search/?api=1&query="))
        plan.forEach { assertFalse(it.data!!.contains(' ')) }
    }

    @Test
    fun webSearchOpensThePageSoNobodyIsAskedWhichApp() {
        val plan = DeepLinkPlans.webSearch("giá vàng")
        assertEquals("https://www.google.com/search?q=gi%C3%A1%20v%C3%A0ng", plan[0].data)
        assertEquals(Intent.ACTION_WEB_SEARCH, plan[1].action)
        assertEquals(mapOf(SearchManager.QUERY to "giá vàng"), plan[1].extras)
    }

    @Test
    fun zaloOpensTheChatLinkAndNeverDials() {
        val plan = DeepLinkPlans.zalo("0901234567", "Lan", call = true)
        assertEquals("https://zalo.me/0901234567", plan[0].data)
        assertEquals(DeepLinkPlans.ZALO_PACKAGE, plan[0].packageName)
        plan.forEach {
            assertEquals(Intent.ACTION_VIEW, it.action)
            assertFalse(it.data!!.startsWith("tel:"))
        }
        val out = handled(launchFirst(plan, FakeStarter()))
        assertTrue(out.displayReply.contains("Lan"))
        assertEquals("", out.spokenReply)
    }

    @Test
    fun zaloPhoneAcceptsVietnameseNumbersOnly() {
        assertEquals("0901234567", DeepLinkPlans.zaloPhone("090 123 4567"))
        assertEquals("84901234567", DeepLinkPlans.zaloPhone("+84 901 234 567"))
        assertEquals("0901234567", DeepLinkPlans.zaloPhone("090-123-4567"))
        assertEquals(null, DeepLinkPlans.zaloPhone("lan"))
        assertEquals(null, DeepLinkPlans.zaloPhone("115"))
        assertEquals(null, DeepLinkPlans.zaloPhone("anh 0901234567"))
    }

    @Test
    fun mediaActionsPressTheirKeysSilently() {
        val expected = mapOf(
            MediaAction.PAUSE to KeyEvent.KEYCODE_MEDIA_PAUSE,
            MediaAction.PLAY to KeyEvent.KEYCODE_MEDIA_PLAY,
            MediaAction.NEXT to KeyEvent.KEYCODE_MEDIA_NEXT,
            MediaAction.PREVIOUS to KeyEvent.KEYCODE_MEDIA_PREVIOUS,
        )
        for ((action, code) in expected) {
            val keys = FakeKeys()
            val out = handled(mediaControl(action, keys))
            assertEquals(listOf(code), keys.pressed)
            assertEquals("", out.spokenReply)
            assertTrue(out.displayReply.isNotBlank())
        }
    }

    @Test
    fun mediaWithoutAudioServiceOrRefusedPassesToTheAgent() {
        assertEquals(ReflexOutcome.PassToSystem2, mediaControl(MediaAction.NEXT, null))
        assertEquals(ReflexOutcome.PassToSystem2, mediaControl(MediaAction.NEXT, FakeKeys(accepts = false)))
    }

    @Test
    fun bareStopPausesMusicOnlyWhenVelaIsIdle() {
        assertTrue(bareStopPausesMedia(activeRuns = 0, velaSpeaking = false, musicActive = true))
        assertFalse("a task runs: stop the task", bareStopPausesMedia(activeRuns = 1, velaSpeaking = false, musicActive = true))
        assertFalse("Vela talks: stop Vela", bareStopPausesMedia(activeRuns = 0, velaSpeaking = true, musicActive = true))
        assertFalse("nothing plays: old behaviour", bareStopPausesMedia(activeRuns = 0, velaSpeaking = false, musicActive = false))
    }

    @Test
    fun bareResumePlaysOnlyWhatAReflexPausedRecently() {
        val now = 10 * 60 * 60_000L
        assertTrue(bareResumePlaysMedia(activeRuns = 0, mediaPausedAtMs = now - 60_000L, nowMs = now))
        assertFalse(bareResumePlaysMedia(activeRuns = 1, mediaPausedAtMs = now - 60_000L, nowMs = now))
        assertFalse(bareResumePlaysMedia(activeRuns = 0, mediaPausedAtMs = 0L, nowMs = now))
        assertFalse(bareResumePlaysMedia(activeRuns = 0, mediaPausedAtMs = now - MEDIA_RESUME_WINDOW_MS - 1, nowMs = now))
    }
}
