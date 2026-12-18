package com.wangzan101.mika.core.run

import com.wangzan101.mika.core.action.ConfirmChoice
import com.wangzan101.mika.core.agent.Turn
import com.wangzan101.mika.core.tool.Verb

@JvmInline value class RunId(val value: String) {
    init { require(value.isNotBlank()) }
    override fun toString(): String = value
}

/** 一次运行的不可变开局信息。后续步骤会补能力、资源预算与审批快照。 */
data class RunSpec(
    val id: RunId,
    val goal: String,
    val threadId: String,
    val priorTurns: List<Turn> = emptyList(),
    val provenance: RunProvenance = RunProvenance(),
    /** null 表示默认能力；子 Run 可给严格子集。 */
    val capabilities: Set<String>? = null,
    /** 条件检查 Run 只允许读取；网页导航作为取得读取对象的准备动作例外。 */
    val readOnly: Boolean = false,
    val parent: RunId? = null,
    val stepBudget: Int? = null,
    /** 主循环、旁路调用和子任务共享的已报告 Token 预算；null 不限制。 */
    val tokenBudget: Long? = null,
    /** 由同一批次并行派发的子任务，宿主为它单独分配有状态的资源。 */
    val parallelChild: Boolean = false,
    val preauthorizedCallNumber: String? = null,
    /** 数据来源的 Run 只管这一个小应用：miniapp 工具只认这个 id，不给 miniapp_save；null 不限。 */
    val miniappScope: String? = null,
    /** 数据来源的 Run 是为 [miniappScope] 里哪条数据来源跑的：写进去的行来源记成 `feed:<id>`（设计稿 §6），和通知类数据来源直接写的一样。 */
    val miniappFeed: String? = null,
    /**
     * 说话的人不是主人(群里别人 @Mika,主人没让别人用手机):这一轮只聊天。不装任何能力(手机、浏览器、沙箱、
     * 外部服务……),通用工具只留 [GUEST_VERBS] 里那几样;碰主人数据的(记忆、资料卡、技能、知识、之前的记录、
     * 通知、设置、定时)一样都不给。宿主同时不往提示词里放主人的记忆和资料,也不从这一轮学东西。
     */
    val guest: Boolean = false,
    /**
     * Which tool set the run gets. [ToolProfile.Voice] is the lean set for phone tasks dispatched from a spoken turn
     * (see [VOICE_CAPABILITIES], [VOICE_VERBS] and RunAssembler); the default keeps today's full set.
     */
    val toolProfile: ToolProfile = ToolProfile.Full,
) {
    init {
        require(goal.isNotBlank() && threadId.isNotBlank())
        require(tokenBudget == null || tokenBudget > 0)
    }
}

/** [RunSpec.guest] 那一轮还给的通用工具:等一等、没办成就结束、搜网页、读网页。都不碰主人的数据。 */
val GUEST_VERBS: Set<Verb> = setOf(
    Verb.Wait, Verb.EndNotDone,
    Verb.WebSearch, Verb.WebFetch,
)

/** 从本次对话送给运行的输入。取消走控制通道,不会等在插话队列里。 */
sealed interface RunInput {
    /**
     * 插话是补充:撤掉还在等的模型请求,接在已有历史后面重问(做过的一概保留);正在执行的工具照常做完、结果照记,
     * 撤掉也不丢东西的等待提前结束(见 [waitOrSteer])。
     */
    data class Steer(val messageId: String, val text: String) : RunInput
    /** 和 [Steer] 走同一条路(旧入口的名字)。 */
    data class Redirect(val messageId: String, val text: String) : RunInput
    data class Answer(val text: String, val askId: String? = null) : RunInput
    data class Confirm(val choice: ConfirmChoice, val askId: String? = null) : RunInput
    data class HandBack(val result: com.wangzan101.mika.core.tool.HandBack, val askId: String? = null) : RunInput
    data object Cancel : RunInput
}

enum class InputReceipt { Accepted, NoPendingInteraction, NextTask, Closed }

sealed interface RunPhase {
    data object Queued : RunPhase
    data object Preparing : RunPhase
    data object Running : RunPhase
    data class WaitingUser(val askId: String? = null) : RunPhase
    data class Parked(val askId: String) : RunPhase
    data class Paused(val reason: String) : RunPhase
    data object Finishing : RunPhase
    data object Aftercare : RunPhase
    data object Ended : RunPhase
    data object Interrupted : RunPhase
}

/** Tool set of a run; see [RunSpec.toolProfile]. */
enum class ToolProfile { Full, Voice }

/** Capabilities a [ToolProfile.Voice] run may install (others are not opened at all): the phone screen, phone data, calls. */
val VOICE_CAPABILITIES: Set<String> = setOf("phone", "phonedata", "calls")

/**
 * Tools a [ToolProfile.Voice] run keeps, by verb (tools of the `calls` capability are kept whole; it is only installed when
 * the user turned calls on). What a spoken phone task needs: read and operate the screen, batch predictable steps, open
 * apps and links, alarms, timers and single calendar events, read phone data (contacts) and send a text (asks first),
 * and the ways to talk to the user or stop. Web, sandbox, files, media, mini apps, memory, skills, schedules, sub-agents
 * and Mika's own settings are left out.
 */
val VOICE_VERBS: Set<Verb> = setOf(
    // screen
    Verb.Observe, Verb.ListElements, Verb.FindVisually, Verb.Describe, Verb.Tap, Verb.TypeText, Verb.ClearText, Verb.Scroll, Verb.Swipe,
    Verb.Back, Verb.PressKey, Verb.PhoneFind, Verb.PhoneDialog, Verb.SetWheel, Verb.PhoneRun, Verb.DoEach,
    // apps and links
    Verb.ListApps, Verb.LaunchApp, Verb.TakeUserApp, Verb.PresentToUser, Verb.OpenLink,
    // clock and calendar
    Verb.SetAlarm, Verb.SetTimer, Verb.ShowAlarms, Verb.AddCalendarEvent,
    // phone data: read (contacts…) and send a text; sms_send always asks first (Irreversible)
    Verb.PhoneDataRead, Verb.SmsSend,
    // talking to the user, ending
    Verb.Wait, Verb.AskUser, Verb.RequestConfirmation, Verb.HandToUser, Verb.HandleObstacle, Verb.EndNotDone,
)
