package com.wangzan101.mika.core.reflex.live

import com.wangzan101.mika.core.screen.map.ScreenGraph
import com.wangzan101.mika.core.screen.map.ScreenMapStore
import com.wangzan101.mika.core.screen.uistate.ScreenSnapshot
import com.wangzan101.mika.core.screen.uistate.UiElement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LiveRoutesTest {
    private val kept = HashMap<String, ScreenGraph>()
    private val routes = LiveRoutes(object : ScreenMapStore {
        override fun load(app: String) = kept[app]
        override fun save(app: String, graph: ScreenGraph) { kept[app] = graph }
        override fun apps() = kept.keys.toList()
    })
    private fun page(vararg names: String) = ScreenSnapshot("s", "s", names.mapIndexed { i, n -> UiElement("@$i", "Button", n, 0, 0, listOf(50, 100 + i * 80, 950, 160 + i * 80), null, true, false, false) }, 1080, 2400)
    private val home = page("Màn hình", "Âm thanh", "Pin")
    private val screen = page("Cỡ chữ", "Độ sáng", "Hình nền")
    private val size = page("Nhỏ", "Vừa", "Lớn")
    private fun walk() {
        routes.walked("s", home, home.elements[0], screen, "s")
        routes.walked("s", screen, screen.elements[0], size, "s")
    }

    @Test fun aWayIsTrustedAfterTwoWalks() {
        walk()
        assertNull(routes.way("s", home, "Cỡ chữ"))
        walk()
        assertEquals(listOf("Màn hình"), routes.way("s", home, "Cỡ chữ"))
        assertNull("it is on this page already", routes.way("s", screen, "Cỡ chữ"))
        routes.missed("s", home, "Màn hình")
        assertNull(routes.way("s", home, "Cỡ chữ"))
    }

    @Test fun whatCannotBeTakenBackIsNeverPartOfAWay() {
        val chat = page("Gửi", "Xóa tài khoản", "Ảnh")
        repeat(3) { routes.walked("s", chat, chat.elements[0], screen, "s"); routes.walked("s", chat, chat.elements[1], size, "s") }
        assertNull(kept["s"])
    }

    @Test fun anotherAppIsNoPageOfThisOne() {
        repeat(2) { routes.walked("s", home, home.elements[0], screen, "other") }
        assertNull(routes.way("s", home, "Cỡ chữ"))
    }

    @Test fun aRowIsKnownByItsTitleWithoutTheSmallPrintBelow() {
        val first = page("Màn hình Giao diện tối, cỡ chữ, độ sáng màn hình", "Âm thanh", "Pin")
        val second = page("Cỡ chữ Nhỏ, vừa, lớn", "Hình nền", "Cỡ khác")
        repeat(2) { routes.walked("s", first, first.elements[0], second, "s"); routes.walked("s", second, second.elements[0], size, "s") }
        assertEquals(listOf("Màn hình Giao diện tối, cỡ chữ, độ sáng màn hình"), routes.way("s", first, "Cỡ chữ"))
        assertNull("one short word is no title", routes.way("s", first, "Cỡ"))
    }
}
