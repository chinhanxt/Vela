package com.wangzan101.mika.frontdesk

import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import com.wangzan101.mika.MikaApp
import com.wangzan101.mika.R
import com.wangzan101.mika.chat.AndroidBranchWorkspace
import com.wangzan101.mika.chat.ConversationStore
import com.wangzan101.mika.chat.RetryAttachmentStatus
import com.wangzan101.mika.core.agent.TaskState
import com.wangzan101.mika.core.frontdesk.DESK_LINE_MAX_CHARS
import com.wangzan101.mika.core.frontdesk.DeskBackground
import com.wangzan101.mika.core.frontdesk.DeskLedger
import com.wangzan101.mika.core.frontdesk.DeskSink
import com.wangzan101.mika.core.frontdesk.DeskTaskEntry
import com.wangzan101.mika.core.frontdesk.DeskTaskPort
import com.wangzan101.mika.core.frontdesk.DeskToolExecutor
import com.wangzan101.mika.core.frontdesk.DeskWords
import com.wangzan101.mika.core.frontdesk.FrontDesk
import com.wangzan101.mika.core.frontdesk.ReportPolicy
import com.wangzan101.mika.core.frontdesk.deskBackground
import com.wangzan101.mika.core.model.takeWhole
import com.wangzan101.mika.i18n.tr
import com.wangzan101.mika.miniapp.MiniApps
import com.wangzan101.mika.reflex.ReflexCoordinator
import com.wangzan101.mika.settings.ConnectionWarmer
import com.wangzan101.mika.settings.VietnameseModelSeed
import com.wangzan101.mika.task.SteerNote
import com.wangzan101.mika.task.SteerState
import com.wangzan101.mika.task.TaskRun
import com.wangzan101.mika.task.TaskService
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlin.coroutines.CoroutineContext

/** 把前台会话 [parent] 工作区 inbox/ 里的文件复制进子会话 [child],返回复制成的 (沙箱路径, 字节数)。 */
internal suspend fun carryInboxFiles(workspace: AndroidBranchWorkspace, parent: String, child: String): List<Pair<String, Long>> =
    workspace.copyWholeInbox(parent, child)
        .filter { it.status == RetryAttachmentStatus.COPIED && it.sizeBytes != null }
        .map { it.path to it.sizeBytes!! }

/**
 * 每条会话一个常驻前台,按会话编号懒建:建的时候从会话里记下的 `deskTasks` 接回之前派过的任务。
 * 各入口(聊天页、语音通话……)从这里拿同一个前台、它的工具执行器和每次调模型前的背景;会话删掉后它的前台一并收掉。
 * 每个前台在自己的 [SupervisorJob] 作用域里跑,一个前台的协程出错不影响别的。
 */
class DeskRegistry(
    private val conversations: ConversationStore,
    private val tasks: DeskTaskPort,
    private val sink: DeskSink,
    private val memory: suspend (String) -> String?,
    /** 用户的小应用，每个一行名字和用处（按用户这句话排）；没有、总开关关着时为 null。 */
    private val miniApps: suspend (String) -> String? = { null },
    private val clock: () -> Long = System::currentTimeMillis,
    context: CoroutineContext = Dispatchers.Default,
    /** 每次调模型前注入的一行实时设备上下文（本地时钟、星期、电量），仅进未缓存附注。 */
    private val liveStatus: () -> String? = { formatLiveClockLine(clock()) },
) {
    constructor(app: MikaApp) : this(app, CoroutineScope(SupervisorJob() + Dispatchers.Default))

    private constructor(app: MikaApp, scope: CoroutineScope) : this(
        app.conversations,
        AppDeskTaskPort(
            app.conversations,
            app.taskState.runs.map { list -> list.map { TaskRunDesk(app, it) } },
            { app.taskState.runs.value.map { TaskRunDesk(app, it) } },
            { words, child, brief -> TaskService.start(app, words, child, brief = brief) },
            // 任务总数上限:开进程时按设备定好,任务服务每次决定开始还是排队时照样发布,两边看的是同一个数(手机座位另算)。
            { app.taskState.parallelLimit.value.max },
            scope,
            { tr(R.string.desk_task_not_started) },
            { tr(R.string.task_interrupted) },
            carryFiles = { parent, child -> runBlocking { carryInboxFiles(AndroidBranchWorkspace(app), parent, child) } },
            projectOf = app.workspaceResolver::projectIdOf,
        ),
        DeskNotifier(app.conversations) { DeskNotifier.post(app, it) },
        AppDeskMemory(
            { app.memory.settings().switches.value.useMemory },
            { app.memory.store().let { it.reloadIfNeeded(); it.items.value } },
        )::recall,
        miniApps = { said -> withContext(Dispatchers.IO) { MiniApps.get(app).deskIndex(said) } },
        liveStatus = { formatLiveDeviceStatus(app) },
    ) {
        appInstance = app
        appReflex = app.reflex
        VietnameseModelSeed.seedIfEmpty(app, app.providers, app.appScope)
        ConnectionWarmer.warmAll(app)
    }

    private val root = SupervisorJob()
    private val scope = CoroutineScope(root + context)

    private class Desk(val desk: FrontDesk, val ledger: DeskLedger, val scope: CoroutineScope)

    private val desks = HashMap<String, Desk>()

    init {
        scope.launch { conversations.deletions.collect(::forget) }
    }

    /** 这条会话的前台;第一次要时建,并接回会话里记着的任务。 */
    fun desk(conversationId: String): FrontDesk = entry(conversationId).desk

    /**
     * 给一个入口用的前台工具执行器:和前台共用账本,派出的任务交给前台跟进。
     * [words] 由入口给(核对这段确实是用户在这个入口说过的,交出所在的整句)。
     */
    fun executor(conversationId: String, words: DeskWords): DeskToolExecutor {
        val entry = entry(conversationId)
        return DeskToolExecutor(tasks, entry.ledger, words, clock, conversationId) { entry.desk.track(it.taskId, it.title) }
    }

    /** 每次调模型前给前台备的背景:实时时间与电量、这条会话的任务板、这句话的相关记忆和用户的小应用。 */
    fun background(conversationId: String): DeskBackground {
        val base = deskBackground({ desk(conversationId).active.value }, memory, miniApps)
        return DeskBackground { lastUserText ->
            val live = runCatching { liveStatus()?.takeIf { it.isNotBlank() } }.getOrNull()
            // Vela's two ears heard the last sentence differently: the other reading, so the brain can choose or ask
            val ear = com.wangzan101.mika.voice.EarNote.forText(lastUserText)
            val rest = base.render(lastUserText)
            listOfNotNull(live, ear, rest).takeIf { it.isNotEmpty() }?.joinToString("\n\n")
        }
    }

    /**
     * 运行 [runKey] 以 [end] 收尾时,是不是有一个前台此刻正跟着这次运行、会把这个结局说出来(页面开着在聊天里说,
     * 不在时兜底发一条通知)。是的话前台就是唯一的声音,任务不再自己发「任务完成」。
     * 不算的:子会话里直接开的另一次运行(端口跟的不是它)、前台会话已删(前台收掉了)、进程重启后没接回、
     * 用户自己取消的(前台不说)、还没收尾的。
     */
    fun reportsEnding(runKey: String, end: TaskState): Boolean {
        if (end !is TaskState.Terminal || !ReportPolicy.saysEnding(end)) return false
        val taskId = tasks.followedTaskOf(runKey) ?: return false
        return synchronized(desks) { desks.values.any { it.desk.tracks(taskId) } }
    }

    /** 会话删掉了:收掉它的前台(不碰后台任务)。 */
    fun forget(conversationId: String) {
        val removed = synchronized(desks) { desks.remove(conversationId) } ?: return
        removed.scope.cancel()
    }

    private fun entry(conversationId: String): Desk {
        synchronized(desks) { desks[conversationId]?.let { return it } }
        val restored = restoredEntries(conversationId)
        val entry = synchronized(desks) {
            // 两个入口同时来要时只留先放进去的那个。
            desks[conversationId]?.let { return it }
            val deskScope = CoroutineScope(scope.coroutineContext + SupervisorJob(root))
            val ledger = DeskLedger()
            Desk(FrontDesk(conversationId, deskScope, tasks, ledger, ReportPolicy(clock), sink, clock), ledger, deskScope)
                .also { desks[conversationId] = it }
        }
        // 接回要读子会话,不占这把锁;接回本身可以重复做,先拿到前台的入口不受影响。
        entry.desk.restore(restored)
        return entry
    }

    /**
     * 会话里记着的、前台派过的任务(按第一次出现的先后)。标题取子会话的标题,没有就用子会话第一句话,
     * 再没有用派单那一轮用户说的话;原话取子会话第一句话。
     */
    private fun restoredEntries(conversationId: String): List<DeskTaskEntry> {
        val firstSeen = LinkedHashMap<String, com.wangzan101.mika.core.agent.Turn>()
        for (turn in conversations.turns(conversationId)) for (id in turn.deskTasks) firstSeen.putIfAbsent(id, turn)
        return firstSeen.map { (child, parentTurn) ->
            val first = conversations.turns(child).firstOrNull()
            val words = first?.userText.orEmpty()
            val title = (conversations.title(child) ?: words.ifBlank { parentTurn.userText }).takeWhole(DESK_LINE_MAX_CHARS)
            DeskTaskEntry(child, title, words, first?.atMs ?: parentTurn.atMs ?: 0L)
        }
    }

    companion object {
        private val VIETNAM_ZONE: ZoneId = ZoneId.of("Asia/Ho_Chi_Minh")
        private val GENERIC_UTC_ZONES = setOf("UTC", "GMT", "Etc/UTC", "Etc/GMT", "Z")
        private val LIVE_CLOCK_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

        @Volatile internal var appInstance: MikaApp? = null
        @Volatile internal var appReflex: ReflexCoordinator? = null

        internal fun formatLiveClockLine(nowMs: Long): String {
            val sysZone = ZoneId.systemDefault()
            val primaryZone = if (sysZone.id in GENERIC_UTC_ZONES) VIETNAM_ZONE else sysZone
            val zdt = Instant.ofEpochMilli(nowMs).atZone(primaryZone)
            val vnDay = when (zdt.dayOfWeek) {
                DayOfWeek.MONDAY -> "Thứ hai"
                DayOfWeek.TUESDAY -> "Thứ ba"
                DayOfWeek.WEDNESDAY -> "Thứ tư"
                DayOfWeek.THURSDAY -> "Thứ năm"
                DayOfWeek.FRIDAY -> "Thứ sáu"
                DayOfWeek.SATURDAY -> "Thứ bảy"
                DayOfWeek.SUNDAY -> "Chủ nhật"
            }
            val enDay = zdt.dayOfWeek.name.lowercase().replaceFirstChar { it.uppercase() }
            val extraVn = if (primaryZone != VIETNAM_ZONE) {
                val vnNow = Instant.ofEpochMilli(nowMs).atZone(VIETNAM_ZONE)
                " (Vietnam: ${vnNow.format(LIVE_CLOCK_FORMAT)} Asia/Ho_Chi_Minh)"
            } else {
                ""
            }
            val vnDate = Instant.ofEpochMilli(nowMs).atZone(VIETNAM_ZONE).toLocalDate()
            val lunarVi = com.wangzan101.mika.core.reflex.VietnameseLunarAndMath.formatLunarVi(vnDate)
            return "Live device context: ${zdt.format(LIVE_CLOCK_FORMAT)} ${primaryZone.id}$extraVn, $enDay / $vnDay, $lunarVi"
        }

        internal fun formatLiveDeviceStatus(app: MikaApp, nowMs: Long = System.currentTimeMillis()): String {
            val clockPart = formatLiveClockLine(nowMs)
            val batteryPart = runCatching {
                val bm = app.getSystemService(BatteryManager::class.java)
                val sticky = app.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                val propPct = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
                val pct = if (propPct in 1..100) {
                    propPct
                } else {
                    val level = sticky?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
                    val scale = sticky?.getIntExtra(BatteryManager.EXTRA_SCALE, 100)?.takeIf { it > 0 } ?: 100
                    if (level >= 0) (level * 100) / scale else -1
                }
                if (pct !in 0..100) return@runCatching null
                val status = sticky?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
                val charging = bm?.isCharging == true ||
                    status == BatteryManager.BATTERY_STATUS_CHARGING ||
                    status == BatteryManager.BATTERY_STATUS_FULL
                if (charging) "battery $pct% (charging)" else "battery $pct%"
            }.getOrNull()
            return if (batteryPart != null) "$clockPart, $batteryPart" else clockPart
        }
    }
}

/**
 * 给在跑的任务补一句话,走本机插话:收件箱收下(下一步就带上)或转成任务收尾后的下一件事都算收下,
 * 任务已停、这句作废或根本没记下才算没收下。不走远程追加:那条要求任务带 MCP 外部编号,前台派出的子任务没有。
 */
internal fun steerLocally(words: String, steer: (text: String, messageId: String) -> Unit, notes: () -> List<SteerNote>): Boolean {
    val id = UUID.randomUUID().toString()
    steer(words, id)
    return when (notes().firstOrNull { it.id == id }?.state) {
        null, SteerState.Cancelled, SteerState.Withdrawn -> false
        else -> true
    }
}

/** 任务服务里的一件任务,给前台端口用。 */
private class TaskRunDesk(private val app: MikaApp, private val run: TaskRun) : DeskRun {
    override val conversationId: String get() = run.conversationId
    override val key: String get() = run.key
    override val state: StateFlow<TaskState> get() = run.state
    override fun steer(words: String): Boolean = steerLocally(words, run::steer) { run.steers.value }
    override fun answer(words: String) = TaskService.answer(app, words, run.key)
    override fun cancel() = TaskService.cancel(app, run.key)
}
