package com.wangzan101.mika.velahub.orb

import android.content.Context
import com.wangzan101.mika.core.agent.TaskState
import com.wangzan101.mika.takeover.Takeover
import com.wangzan101.mika.task.ConfirmationNotifier
import com.wangzan101.mika.task.TaskCenterState
import com.wangzan101.mika.task.TaskRun
import com.wangzan101.mika.task.TaskService
import com.wangzan101.mika.task.TaskService.Companion.isActive
import com.wangzan101.mika.settings.ui.StatusCopy
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf

/** Something a running task is waiting for a person to decide or do. [text] is shown and read aloud. */
internal sealed interface VelaNeed {
    val key: String
    val runKey: String
    val text: String

    /** Money or another step that cannot be undone: one explicit yes, for this step only. */
    data class Confirm(override val key: String, override val runKey: String, override val text: String, val request: Int) : VelaNeed

    /** A question; the next thing said is the answer. */
    data class Ask(override val key: String, override val runKey: String, override val text: String, val options: List<String>) : VelaNeed

    /** A step only the person may do: a password, a code, a payment. */
    data class HandOver(override val key: String, override val runKey: String, override val text: String, val handed: Boolean) : VelaNeed

    /** Stopped until someone says go on. */
    data class Resume(override val key: String, override val runKey: String, override val text: String) : VelaNeed
}

/** The running tasks as the Vela screen and the on-screen dock see them. */
internal data class VelaWork(
    val running: Boolean = false,
    val line: String = "",
    val need: VelaNeed? = null,
    /** The answer of a task that has just ended, with the key of that run. */
    val ended: Pair<String, TaskState>? = null,
)

internal fun needOf(runKey: String, state: TaskState, stage: Takeover.Stage, appName: (String) -> String? = { it }): VelaNeed? = when (state) {
    is TaskState.WaitingConfirmation -> {
        val r = state.request
        val what = listOfNotNull(r.target.ifBlank { null }, r.content.ifBlank { null }, r.amount?.ifBlank { null }).joinToString(", ")
        val where = r.app.ifBlank { null }?.let(appName)?.let { " trong $it" }.orEmpty()
        val request = ConfirmationNotifier.requestKey(state)
        VelaNeed.Confirm("$runKey-$request", runKey, "Tôi sắp làm bước này$where: ${what.ifEmpty { "thao tác quan trọng" }}. $ASK_CONSENT", request)
    }
    is TaskState.WaitingInput -> VelaNeed.Ask("$runKey-ask-${state.prompt.hashCode()}", runKey, plain(state.prompt), state.options.orEmpty())
    is TaskState.WaitingTakeover -> {
        val handed = stage == Takeover.Stage.HandedOver
        val pay = StatusCopy.paymentLines(state.item, state.amount, state.address)
        val ask = if (handed) "Làm xong thì bấm nút bên dưới, tôi sẽ làm tiếp."
        else listOfNotNull(plain(state.message).ifBlank { "Bước này cần tự tay làm." }, pay).joinToString("\n")
        VelaNeed.HandOver("$runKey-hand-$handed", runKey, ask, handed)
    }
    is TaskState.Held -> if (state.reason.resumable || state.reason.needsYou)
        VelaNeed.Resume("$runKey-held-${state.reason.code}", runKey, plain(state.reason.why).ifBlank { "Tôi đang tạm dừng." }) else null
    else -> null
}

internal const val ASK_CONSENT = "Có đồng ý không?"

/** One sentence about what a running task is doing; empty while it is still thinking. */
internal fun lineOf(state: TaskState): String = when (state) {
    is TaskState.Running -> plain(state.narration ?: state.reason ?: "")
    is TaskState.Held -> plain(state.reason.why)
    else -> ""
}

@OptIn(ExperimentalCoroutinesApi::class)
internal fun TaskCenterState.velaWork(appName: (String) -> String?): Flow<VelaWork> {
    var previous = emptyList<TaskRun>()
    // between two steps there is nothing new to say: the last sentence stays instead of flickering
    var said = ""
    return runs.flatMapLatest { current ->
        // a run leaves the list as it ends: keep the one that just left, to say how it went
        val gone = previous.filter { r -> current.none { it === r } && !r.state.value.isActive() }
        previous = current
        val all = current + gone
        if (all.isEmpty()) flowOf(VelaWork())
        else combine(all.map { r -> combine(r.state, r.takeoverStage) { s, st -> Triple(r, s, st) } }) { list ->
            val needing = list.firstNotNullOfOrNull { (r, s, st) -> needOf(r.key, s, st, appName) }
            val active = list.filter { it.second.isActive() }
            val line = active.firstNotNullOfOrNull { lineOf(it.second).ifEmpty { null } }
            val shown = if (active.isEmpty()) "" else line ?: said
            // a question is over once it is answered; it does not linger as what is being done
            said = if (needing == null) shown else ""
            VelaWork(
                running = active.isNotEmpty(),
                line = shown,
                need = needing,
                ended = list.lastOrNull { it.second is TaskState.Terminal }?.let { it.first.key to it.second },
            )
        }
    }.distinctUntilChanged()
}

/** The name people know an app by; null for a package that has none here, so a raw package name is never read out. */
internal fun appNames(context: Context): (String) -> String? = { name ->
    runCatching {
        val pm = context.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(name, 0)).toString()
    }.getOrNull() ?: name.takeIf { '.' !in it }
}

/** The buttons of a [VelaNeed], acting on exactly the run that asked. */
internal class VelaNeedActions(private val context: Context) {
    fun yes(need: VelaNeed) = when (need) {
        is VelaNeed.Confirm -> TaskService.approve(context, need.request, need.runKey)
        is VelaNeed.HandOver -> if (need.handed) TaskService.handBack(context, runKey = need.runKey) else TaskService.takeOver(context, runKey = need.runKey)
        is VelaNeed.Resume -> TaskService.resume(context, need.runKey)
        is VelaNeed.Ask -> Unit
    }

    fun no(need: VelaNeed) = when (need) {
        is VelaNeed.Confirm -> TaskService.decline(context, need.request, need.runKey)
        is VelaNeed.HandOver -> TaskService.skip(context, runKey = need.runKey)
        is VelaNeed.Resume, is VelaNeed.Ask -> TaskService.cancel(context, need.runKey)
    }

    fun answer(need: VelaNeed.Ask, words: String) = TaskService.answer(context, words, need.runKey)
}

internal fun yesLabel(need: VelaNeed): String = when (need) {
    is VelaNeed.Confirm -> "Đồng ý"
    is VelaNeed.HandOver -> if (need.handed) "Tôi làm xong rồi" else "Để tôi làm"
    is VelaNeed.Resume -> "Làm tiếp"
    is VelaNeed.Ask -> ""
}

internal fun noLabel(need: VelaNeed): String = when (need) {
    is VelaNeed.Confirm -> "Không"
    is VelaNeed.HandOver -> "Bỏ qua"
    is VelaNeed.Resume, is VelaNeed.Ask -> "Thôi, dừng lại"
}

/**
 * Which needs have been said aloud. A held task that needs the person (accessibility off, a confirmation) is told once,
 * also over other apps; when the same need comes back (the run flickers between steps, Vela's screen opens again) it is
 * asked again only quietly, with the card and the ear. A need with new words is new.
 */
internal class NeedAlerts(private val keep: Int = 32) {
    private val said = LinkedHashSet<String>()

    /** True the first time [need] comes up: say it now. */
    fun firstTime(need: VelaNeed): Boolean {
        if (!said.add(need.key + "\u0000" + need.text)) return false
        while (said.size > keep) said.remove(said.first())
        return true
    }
}
