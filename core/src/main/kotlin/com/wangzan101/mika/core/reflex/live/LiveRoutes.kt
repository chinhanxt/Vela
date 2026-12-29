package com.wangzan101.mika.core.reflex.live

import com.wangzan101.mika.core.learn.replay.Anchors
import com.wangzan101.mika.core.learn.replay.RouteAnchors
import com.wangzan101.mika.core.learn.replay.Selector
import com.wangzan101.mika.core.run.record.RunEvent
import com.wangzan101.mika.core.screen.map.ScreenGraph
import com.wangzan101.mika.core.screen.map.ScreenMapBuilder
import com.wangzan101.mika.core.screen.map.ScreenMapGrower
import com.wangzan101.mika.core.screen.map.ScreenMapStore
import com.wangzan101.mika.core.screen.map.ScreenNode
import com.wangzan101.mika.core.screen.map.ScreenRecognizer
import com.wangzan101.mika.core.screen.map.Transition
import com.wangzan101.mika.core.screen.uistate.ScreenSnapshot
import com.wangzan101.mika.core.screen.uistate.UiElement

/**
 * Remembers which button led from which page to which, in the same maps the long tasks draw ([ScreenGraph]), and finds
 * the way to a button that is not on this page. A way is trusted once it has been walked twice without a miss
 * (as in Freedive's PipRoutes).
 */
class LiveRoutes(private val store: ScreenMapStore) {
    /** [pressed] on [before] brought up [after]. Buttons that send, pay or delete are never written down. */
    fun walked(app: String, before: ScreenSnapshot, pressed: UiElement, after: ScreenSnapshot, appAfter: String?) {
        val name = pressed.name.trim()
        if (appAfter != app || name.length !in 1..LONGEST || name.any(Char::isDigit) || pressed.secret || pressed.editable) return
        if (LiveScreen.never(pressed) || LiveScreen.danger(before, pressed) != null) return
        val a = RouteAnchors.texts(before)
        val b = RouteAnchors.texts(after)
        if (a.isEmpty() || b.isEmpty()) return
        // both ends by the whole of their fixed words: RouteAnchors.before/after leave some out, and one page would get two names
        val step = RunEvent.ActionTarget(0, 0, TAP, "{}", Selector(pressed.role, name, null, emptyList(), 0), Anchors(app, a), Anchors(app, b), effective = true)
        ScreenMapGrower.grow(store, ScreenMapBuilder().apply("live", listOf(step)))
    }

    /** The buttons to press, one after another, to come to the page with [words]; null when there is no trusted way. */
    fun way(app: String, now: ScreenSnapshot, words: String): List<String>? {
        val graph = store.load(app)?.trusted() ?: return null
        val here = here(graph, now) ?: return null
        val want = LiveSteps.fold(words)
        if (here.leadsTo(want)) return null
        return graph.nodes().filter { it.id != here.id && it.leadsTo(want) }.mapNotNull { graph.path(here.id, it.id) }
            .minByOrNull { it.size }?.takeIf { it.size in 1..FARTHEST }?.mapNotNull { it.target }
    }

    /** [words] did not lead on from here this time. */
    fun missed(app: String, now: ScreenSnapshot, words: String) {
        val graph = store.load(app) ?: return
        val here = here(graph, now) ?: return
        val want = LiveSteps.fold(words)
        store.save(app, graph.copy(nodes = graph.nodes + (here.id to here.copy(transitions = here.transitions.mapValues { (_, t) -> if (t.isFor(want)) t.copy(offTrack = t.offTrack + 1) else t }))))
    }

    private fun here(graph: ScreenGraph, now: ScreenSnapshot): ScreenNode? =
        RouteAnchors.texts(now).toSet().takeIf { it.isNotEmpty() }?.let { ScreenRecognizer.identify(it, graph.nodes()) }?.let { graph.nodes[it.id] }

    private fun ScreenGraph.trusted() = copy(nodes = nodes.mapValues { (_, n) -> n.copy(transitions = n.transitions.filterValues { it.target != null && it.count - it.offTrack >= SURE }) })
    private fun ScreenNode.leadsTo(want: String) = transitions.values.any { it.isFor(want) }
    /** By the whole name, or by the title when smaller print follows it, as in the rows of a settings page. */
    private fun Transition.isFor(want: String) = target != null && LiveSteps.fold(target).let { it == want || want.length >= TITLE && it.startsWith("$want ") }

    private companion object {
        const val TAP = "tap"
        const val SURE = 2
        const val FARTHEST = 4
        const val LONGEST = 60
        const val TITLE = 4
    }
}
