package com.wangzan101.mika.chat.ui

import android.os.Looper
import com.wangzan101.mika.R
import com.wangzan101.mika.chat.BranchWorkspace
import com.wangzan101.mika.chat.RetryAttachmentStatus
import com.wangzan101.mika.chat.SharedFile
import com.wangzan101.mika.core.agent.DeskTurn
import com.wangzan101.mika.core.agent.Turn
import com.wangzan101.mika.core.agent.UserWords
import com.wangzan101.mika.core.frontdesk.ClaimGate
import com.wangzan101.mika.core.frontdesk.DESK_LINE_MAX_CHARS
import com.wangzan101.mika.core.frontdesk.DESK_RESULT_MAX_CHARS
import com.wangzan101.mika.core.frontdesk.DeskTaskPhase
import com.wangzan101.mika.core.frontdesk.DeskBrain
import com.wangzan101.mika.core.frontdesk.DeskEvent
import com.wangzan101.mika.core.frontdesk.DeskReport
import com.wangzan101.mika.core.frontdesk.DeskSurface
import com.wangzan101.mika.core.frontdesk.DeskToolExecutor
import com.wangzan101.mika.core.frontdesk.DeskTools
import com.wangzan101.mika.core.frontdesk.DeskWords
import com.wangzan101.mika.core.frontdesk.FrontDesk
import com.wangzan101.mika.core.frontdesk.ReplyContext
import com.wangzan101.mika.core.frontdesk.DeskTaskView
import com.wangzan101.mika.core.frontdesk.TaskContinuation
import com.wangzan101.mika.core.reflex.PhoneActionRequest
import com.wangzan101.mika.core.reflex.ReflexIntent
import com.wangzan101.mika.core.reflex.ReflexOutcome
import com.wangzan101.mika.core.reflex.VietnameseReflexClassifier
import com.wangzan101.mika.frontdesk.DeskNotifier
import com.wangzan101.mika.frontdesk.DeskRegistry
import com.wangzan101.mika.frontdesk.TaskOutput
import com.wangzan101.mika.i18n.tr
import com.wangzan101.mika.settings.ConnectionWarmer
import com.wangzan101.mika.settings.ModelChoice
import com.wangzan101.mika.settings.Problem
import com.wangzan101.mika.voice.StreamingAutoReader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.contentOrNull
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

/** 聊天页接前台要的三样东西,由 app 装配,测试换成假的。 */
class DeskChatDeps(
    /** 这条会话常驻的前台;第一次要时会读会话记录,在 io 上调。 */
    val desk: (conversationId: String) -> FrontDesk,
    /** 聊天页用的前台工具执行器;[DeskWords] 由聊天页给(核对这段确实是用户在这条会话里打过的,交出所在的整句)。 */
    val executor: (conversationId: String, words: DeskWords) -> DeskToolExecutor,
    /**
     * 按此刻设置里的模型新造一个这条会话的文字前台;没配模型时为 null(发出去拦下,引导去模型设置)。
     * 每一轮(回话、汇报)都新造一个,所以设置里换了模型,下一句就用新的。
     */
    val brain: (conversationId: String, mainOverride: ModelChoice?) -> DeskBrain?,
    /** 给还没有标题、也还没存过一轮的会话按第一句话起标题(见 [com.wangzan101.mika.chat.ConversationTitler.ensure])。 */
    val title: suspend (conversationId: String, first: String) -> Unit = { _, _ -> },
    /** 可选的 System 1 本机快反射钩子（< 50ms）；未显式注入时在真实 App 进程内自动走 [DeskRegistry.appReflex]。 */
    val reflex: (suspend (userText: String) -> ReflexOutcome)? = null,
    /**
     * Whether Vela can operate the phone's screen right now (accessibility on). A phone action started while it is off
     * says so honestly instead of sounding like it will simply happen.
     */
    val phoneReady: () -> Boolean = { true },
    /**
     * A throwaway desk built exactly like [brain] would build the next one, around a
     * [com.wangzan101.mika.core.frontdesk.PrimingModel]: used to warm the server's prompt cache while the person is still
     * talking ([ChatDesk.prime]). Null where priming is not worth it (a paid service, no model), or not wired.
     */
    val primeBrain: ((conversationId: String?, mainOverride: ModelChoice?) -> DeskBrain?)? = null,
    /**
     * Whether the running task [taskId] works on a screen of its own (the hidden agent display) rather than on the user's
     * screen. True: a screen gesture said now ("cuộn xuống nữa", "quay lại") is meant for the task and is handed to it as
     * a steer instead of moving the user's screen. A mode that runs tasks on the user's own screen answers false, and the
     * gesture is done there as a reflex. The single seam for that decision ([DeskChatOps.taskOwnsScreen]).
     */
    val taskOwnsScreen: (taskId: String) -> Boolean = { true },
)

/**
 * 聊天页和前台之间的一层,跟着屏上的会话:收这条会话的任务板(卡片和「在办」条看它);
 * 页面开着时接上这条会话的前台,后台的汇报由这里说;页面不在时不接,汇报交给兜底(写回会话、发通知),这里不另做节流。
 */
internal class ChatDesk(private val vm: ChatViewModel, private val session: ChatSession, private val deps: DeskChatDeps) {
    private val _ui = session._ui
    private val lines = HashMap<String, DeskChatOps>()
    private val shown = MutableStateFlow(false)
    private val children = ConcurrentHashMap<String, Boolean>()
    @Volatile private var activeStreamingReader: StreamingAutoReader? = null

    internal fun cancelStreamingReader() {
        activeStreamingReader?.cancel()
        activeStreamingReader = null
    }

    internal fun setStreamingReader(reader: StreamingAutoReader?) {
        activeStreamingReader?.cancel()
        activeStreamingReader = reader
    }

    internal fun clearStreamingReader(reader: StreamingAutoReader?) {
        if (reader != null && activeStreamingReader === reader) {
            activeStreamingReader = null
        }
    }

    /** 聊天页在不在屏上(界面按生命周期报);默认不在,汇报都交给兜底。 */
    fun pageShown(value: Boolean) {
        shown.value = value
    }

    /** 页面开着,而且屏上就是这条会话。 */
    fun showing(conversationId: String) = shown.value && _ui.value.conversationId == conversationId

    /**
     * 这条会话由前台接。前台派出去的子任务的对话([com.wangzan101.mika.chat.ConversationStore.deskParent])不另起前台:
     * 在那里打的字照旧直接对它的任务说(在跑时插话、等回答时回答、空着时开新的一件)。还没有编号的新对话由前台接。
     * 是不是子对话在派出时就定了,记一次。
     */
    fun handles(conversationId: String?): Boolean =
        conversationId == null || !children.getOrPut(conversationId) { vm.store.deskParent(conversationId) != null }

    /** The desk of [conversationId] is still answering something: its server is busy and must not be primed now. */
    fun answering(conversationId: String?): Boolean =
        conversationId != null && synchronized(lines) { lines[conversationId] }?.answering == true

    /**
     * Has the server read what the desk will send for [conversationId] next (null: a conversation not started yet) —
     * system prompt, tools, the stored turns — and answer nothing ([com.wangzan101.mika.core.frontdesk.primeDesk]).
     */
    suspend fun prime(conversationId: String?) {
        val make = deps.primeBrain ?: return
        val brain = make(conversationId, vm.effectiveMainModelChoice(conversationId)) ?: return
        val prior = if (conversationId == null) emptyList()
        else withContext(vm.io) { runCatching { vm.store.turns(conversationId) }.getOrDefault(emptyList()) }
        com.wangzan101.mika.core.frontdesk.primeDesk(brain, prior)
    }

    /** 这条会话的前台入口;同一条会话一直是同一个(它记着这条会话的前台说过的话)。 */
    fun line(conversationId: String): DeskChatOps = synchronized(lines) {
        lines.getOrPut(conversationId) { DeskChatOps(conversationId, vm, session, deps, this) }
    }

    /** 问题卡上点了一个选项:原话直接回给屏上这条会话派出的任务 [taskId],不经前台模型。 */
    fun answer(taskId: String, words: String) {
        val id = _ui.value.conversationId ?: return
        vm.scope.launch(vm.io) { deps.desk(id).answer(taskId, words) }
    }

    /** 进度条或问题卡上点了停止:停下屏上这条会话派出的任务 [taskId]。 */
    fun cancel(taskId: String) {
        val id = _ui.value.conversationId ?: return
        vm.scope.launch(vm.io) { deps.desk(id).cancel(taskId) }
    }

    /** 输入框的停止键:停下屏上这条会话里前台还没回完的话,和它派出去、还在跑的每一件。 */
    fun stopAll() {
        val id = _ui.value.conversationId ?: return
        line(id).stopReplies()
        _ui.value.deskTasks.forEach { cancel(it.taskId) }
    }

    fun start() {
        vm.scope.launch {
            combine(_ui.map { it.conversationId }.distinctUntilChanged(), shown) { id, s -> id to s }
                .distinctUntilChanged()
                .collectLatest { (id, s) -> if (id != null) follow(id, s) }
        }
        // 会话删掉了:它的前台入口一并丢掉(前台本身由前台登记处收掉,后台任务不碰)
        vm.scope.launch { vm.store.deletions.collect { id -> synchronized(lines) { lines.remove(id) }; children.remove(id) } }
    }

    private suspend fun follow(id: String, attach: Boolean) = coroutineScope {
        // 子任务的对话不造前台,也不接上
        if (!withContext(vm.io) { handles(id) }) return@coroutineScope
        val desk = withContext(vm.io) { deps.desk(id) }
        val surface = line(id)
        var handle: AutoCloseable? = null
        try {
            // 页面开着才接上前台;别的入口(比如通话)正接着时不抢,它断开、空出来了再接回
            if (attach) launch { desk.attached.collect { if (it == null) handle = desk.attach(surface) } }
            // 和界面状态一起看:换对话重建界面时任务板清空了,编号没变也要补回去
            combine(desk.active, _ui) { views, _ -> views }.collect { views ->
                _ui.update { if (it.conversationId == id && it.deskTasks != views) it.copy(deskTasks = views) else it }
            }
        } finally {
            handle?.close()
        }
    }
}

/**
 * 聊天页里一条会话的前台:用户打的字交给这条会话的文字前台,它的回话一段一段流进那一问一答([Exchange.deskReply]),
 * 派出的任务挂成同一轮下面的卡片([Exchange.deskTasks]);每一轮存成 `status = desk` 的一轮,带这一轮派出的任务。
 * 后台有该说的变化、页面正开着这条会话时,由前台说一句,存成一行 `desk_report`;页面不在时返回 false,交给兜底。
 *
 * 回话和汇报一条一条来(前一句回完才回下一句):前台还在回的时候输入框照样能发,发出去的排在后面,派单不会因为抢话丢掉。
 * 前台交给后台的原话要核对:是用户在这条会话里说过的话(这一句或之前的,整句或其中一段)才认,交给后台的是那一整句;
 * 取消只认用户正在回的这一句。汇报的一轮不是用户开的口,前台的工具一概不认原话(只能把事说给用户听)。
 *
 * 前台跟着会话走:每一轮都按此刻的模型新造前台,用这条会话存下的轮次垫上(和通话打开时同一条路),
 * 所以通话里写进来的轮次、页面不在时兜底写下的汇报、设置里换的模型,下一句都已经算上;通话里说过的话也认作用户的原话。
 * 带附件的一句不经前台模型,直接派成一件新任务([sendFiles])。
 */
internal class DeskChatOps(
    private val conversationId: String,
    private val vm: ChatViewModel,
    session: ChatSession,
    private val deps: DeskChatDeps,
    private val page: ChatDesk,
) : DeskSurface {
    private val _ui = session._ui
    private val turns = Mutex()
    private var executor: DeskToolExecutor? = null

    /** 汇报一轮用的执行器:不认任何原话(见 [DeskWords.None])。 */
    private var reportExecutor: DeskToolExecutor? = null

    /** 这条会话里用户说过的话:存下的(每一轮前重读,包括通话里说的)和这次打开后发的。 */
    private val said = CopyOnWriteArrayList<String>()

    /** 前台正在回的这一句(用户自己说的部分);不在回话时为 null。取消只认它。 */
    @Volatile private var current: String? = null

    /** 还没回完的话(含汇报、排队回复)和附件派发;输入框的停止键一起停掉。 */
    private val replies = java.util.concurrent.ConcurrentHashMap.newKeySet<Job>()

    private val uiCoalesceNs: Long =
        if (runCatching { Looper.getMainLooper() }.getOrNull() != null) UI_COALESCE_NS else 0L

    private class Stopped : CancellationException("Chat stopped")

    /** A reply (or a report) of this conversation is still being written. */
    val answering: Boolean get() = replies.isNotEmpty()

    /** 停下这条会话的前台工作,不取消常驻前台的汇报投递循环。 */
    fun stopReplies() {
        replies.toList().forEach { it.cancel(Stopped()) }
        page.cancelStreamingReader()
    }

    private fun <T : Job> tracked(job: T): T = job.also {
        replies += job
        job.invokeOnCompletion { replies -= job }
    }

    /** 附件还在导入当前会话、尚未派给子任务时也属于这次发送。 */
    fun trackAttachmentImport(job: Job) { tracked(job) }

    /**
     * When something the user asked for was last really done on the phone (a reflex reported it handled), by [ChatViewModel.clock].
     * A reply saying an action is done is only let through shortly after that, or after a task of this conversation finished.
     */
    @Volatile private var actedAt = 0L

    /** 起标题这件事这条入口做过没有。 */
    @Volatile private var named = false

    /** 聊天页给执行器的原话核对:落在用户说过的哪一句里(先看正在回的这一句,再从近往远,按 [DeskWords.matches]),交出那一整句。 */
    private val words = object : DeskWords {
        override fun said(fragment: String): String? {
            current?.takeIf { DeskWords.matches(it, fragment) }?.let { return it }
            return said.lastOrNull { DeskWords.matches(it, fragment) }
        }

        override fun saidNow(fragment: String): String? = current?.takeIf { DeskWords.matches(it, fragment) }
    }

    /**
     * 把 [text](已带上引用)交给前台:马上加一行用户气泡和「在想」,回话在后台流进来。
     * 没配模型时不发,界面上拦下并引导去模型设置,返回 false。
     * 编辑重发的 [beforeSend] 在找到这次用的模型后执行,截断旧轮次失败时也不发。
     */
    fun send(
        text: String,
        editHistory: List<String> = emptyList(),
        beforeSend: (() -> Boolean)? = null,
    ): Boolean {
        val plainWords = UserWords.saidToDesk(text).trim()
        // Only the user's own words (nothing quoted, no screen or file lines): the composer and the voice path hand over
        // what was said to Vela, so such an utterance is addressed to it.
        val pureUtterance = plainWords.isNotEmpty() && plainWords == text.trim()
        val customReflex = deps.reflex
        val classified = if (pureUtterance) VietnameseReflexClassifier.classify(plainWords) else null
        val matchedIntent = classified?.takeIf { customReflex == null }
        // Said while one task runs and plainly about it: may go straight into that task ([steerRunning]).
        val gesture = (classified as? ReflexIntent.Navigate)?.action in TASK_GESTURES
        val continuation = pureUtterance && TaskContinuation.matches(plainWords)
        val appCoordinator = if (matchedIntent != null) {
            DeskRegistry.appReflex ?: run {
                runCatching { deps.desk(conversationId) }
                DeskRegistry.appReflex
            }
        } else {
            null
        }
        val canTryReflex = pureUtterance && (customReflex != null || (matchedIntent != null && appCoordinator != null))
        // Asking for something to be done on the phone: never answered by the talking model (it cannot act and a small
        // model happily says "Đã mở YouTube…"); what a reflex does not handle is started as work right away.
        val actionRequest = pureUtterance && PhoneActionRequest.isRequest(plainWords)

        val brain = deps.brain(conversationId, vm.effectiveMainModelChoice(conversationId))
        if (brain == null && !canTryReflex && !gesture && !continuation) {
            _ui.update { it.copy(blocked = listOf(Problem.NoModel)) }
            return false
        }
        if (beforeSend?.invoke() == false) return false
        DeskRegistry.appInstance?.let(ConnectionWarmer::warmAll)
        remember(text)
        vm.flushPendingMainModel(conversationId)
        name(text)
        val runId = newRunId()
        val startedAt = vm.clock()
        val row = Exchange(
            text,
            emptyList(),
            ExchangeStatus.Working,
            live = true,
            runId = runId,
            startedAt = startedAt,
            deskReply = "",
            editHistory = editHistory,
        )
        _ui.update {
            if (it.conversationId != null && it.conversationId != conversationId) it
            else it.copy(conversationId = conversationId, exchanges = it.exchanges + row, blocked = null)
        }
        var blockedSynchronously = false
        val job = vm.scope.launch(start = CoroutineStart.UNDISPATCHED) {
            val replyContext = currentCoroutineContext()
            // Quick paths first and outside the turn queue, so they never wait behind a reply still being written:
            // a correction of the one running task goes straight into it, then an instant reflex. Each utterance takes
            // exactly one path; only what neither takes queues for the desk model below.
            val quick = try {
                val steered = if (gesture || continuation) steerRunning(plainWords, gesture) else null
                if (steered != null) {
                    QuickReply(tr(R.string.steer_received), toolLabel(DeskTools.ADD, steered), spoken = false)
                } else if (canTryReflex) {
                    val outcome = customReflex?.invoke(plainWords)
                        ?: matchedIntent?.let { appCoordinator?.execute(it, speakFeedback = true) }
                        ?: ReflexOutcome.PassToSystem2
                    (outcome as? ReflexOutcome.Handled)?.let {
                        actedAt = vm.clock()
                        // the app's reflex speaks for itself; an injected one is read like any reply
                        QuickReply(it.displayReply, null, spoken = customReflex == null)
                    }
                } else {
                    null
                }
            } catch (e: CancellationException) {
                withContext(NonCancellable) { inOrder { persist(Turn(text, "", DeskTurn.STATUS, runId = runId, atMs = startedAt)) } }
                throw e
            }
            if (quick != null) {
                update(runId) { it.copy(deskReply = quick.text, deskTool = quick.tool ?: it.deskTool, status = ExchangeStatus.Done(quick.text, null)) }
                if (!quick.spoken) autoRead(runId)
                // stored after the turns sent before it, so the conversation reads back in the order it was said
                withContext(NonCancellable) { inOrder { persist(Turn(text, quick.text, DeskTurn.STATUS, runId = runId, atMs = startedAt)) } }
                return@launch
            }
            // 先按发送顺序排上队;停止只取消回话,不取消等待落库的位置。
            withContext(NonCancellable) {
                turns.withLock {
                    var answering = false
                    try {
                        // 模型仍在原来的可取消上下文里运行。
                        withContext(replyContext) {
                            answering = true
                            if (brain != null) {
                                if (actionRequest && !busy()) act(text, plainWords, runId, startedAt)
                                else answer(brain, text, runId, startedAt)
                            } else {
                                blockedSynchronously = true
                                remove(runId)
                                _ui.update { cur ->
                                    if (cur.conversationId != conversationId) cur
                                    else cur.copy(
                                        blocked = listOf(Problem.NoModel),
                                        input = cur.input.ifBlank { text },
                                    )
                                }
                            }
                        }
                    } catch (e: CancellationException) {
                        if (!answering) {
                            persist(Turn(text, "", DeskTurn.STATUS, runId = runId, atMs = startedAt))
                        }
                        throw e
                    }
                }
            }
        }
        if (blockedSynchronously) return false
        replies += job
        job.invokeOnCompletion { cause ->
            replies -= job
            // 停在排队里、还没开始回的一句:这一轮也收尾,不一直转圈
            if (cause != null) update(runId) { if (it.status == ExchangeStatus.Working) it.copy(status = ExchangeStatus.Done(it.deskReply.orEmpty(), null)) else it }
        }
        return true
    }

    /**
     * 带着附件发来的一句:[goal] 是 [text] 加上文件行,文件已在这条会话的工作区里(气泡和「重新问」看的是这里)。
     * 不经前台模型(前台的工具不收文件),直接派成一件新的后台任务:文件复制进它的子会话,卡片挂在这一轮下面。
     * 有没有任务在跑都一样,输入框不因此变忙。[title] 是卡片上的标题。
     */
    fun sendFiles(text: String, goal: String, files: List<Pair<String, Long>>, title: String, editHistory: List<String> = emptyList()) {
        val typed = remember(text)
        vm.flushPendingMainModel(conversationId)
        name(text)
        val runId = newRunId()
        val startedAt = vm.clock()
        val row = Exchange(goal, emptyList(), ExchangeStatus.Working, live = true, runId = runId, startedAt = startedAt, deskReply = "",
            editHistory = editHistory)
        _ui.update {
            if (it.conversationId != null && it.conversationId != conversationId) it
            else it.copy(conversationId = conversationId, exchanges = it.exchanges + row, blocked = null)
        }
        // 发送返回前就进入 finally 的保护范围,紧接着点停止也会保存用户这一句。
        tracked(vm.scope.launch(start = CoroutineStart.UNDISPATCHED) {
            var tasks = emptyList<String>()
            var failure: String? = null
            try {
                currentCoroutineContext().ensureActive()
                val result = try {
                    executor(words).dispatchWithFiles(typed, title) { child -> copyFiles(child, files)?.let { ChatReduce.withAttachments(text, it) } }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    null
                }
                val status = result?.string("status")
                val taskId = result?.string("task_id")?.takeIf { status == "started" || status == "queued" }
                failure = if (taskId == null) result?.string("reason") ?: status ?: "dispatch_error" else null
                tasks = listOfNotNull(taskId)
            } finally {
                withContext(NonCancellable) {
                    update(runId) { it.copy(deskTasks = tasks, status = failure?.let(ExchangeStatus::Failed) ?: ExchangeStatus.Done("", null)) }
                    // 停止附件准备也要收尾;已经派出的任务编号不能因等待回话锁而丢掉。
                    turns.withLock { persist(Turn(goal, "", DeskTurn.STATUS, note = failure, runId = runId, atMs = startedAt, deskTasks = tasks)) }
                }
            }
        })
    }

    /**
     * 把这条会话工作区里的文件复制进子会话 [child] 的工作区;有一个没复制成就整件不派(返回 null)。
     * 这批文件导入时已按单个文件的上限收下,总量至少给到它们导入时大小的合计;合计不到默认总量时,剩下的额度照旧用来复制其余历史附件。
     */
    private suspend fun copyFiles(child: String, files: List<Pair<String, Long>>): List<Pair<String, Long>>? {
        val workspace = vm.branchWorkspace ?: return null
        val maxBytes = maxOf(BranchWorkspace.DEFAULT_MAX_BYTES, files.sumOf { it.second })
        val copied = workspace.copyInboxForRetry(conversationId, child, files.map { it.first }, maxBytes)
        if (copied.size != files.size || copied.any { it.status != RetryAttachmentStatus.COPIED || it.sizeBytes == null }) return null
        return copied.map { it.path to it.sizeBytes!! }
    }

    /**
     * 页面开着这条会话时说一句汇报。开始、排队、进度在进度条里实时看得到,要你处理在对话里有问题卡,都不另说一句;
     * 办好了把后台的完整结果原文写成一行汇报,不经前台模型转述;没办成由前台说(原因和下一步),写成一行汇报。
     * 页面不在、没配模型、前台什么也没说时返回 false(交给兜底);前台说失败时去掉这一行、抛出,也交给兜底。
     * 停止键只停前台说的那一句:说出一部分的写下,一个字没说的交给兜底;办好了的结果原文不经模型,不随停止取消。
     */
    override suspend fun deliver(report: DeskReport): Boolean {
        if (!page.showing(conversationId)) return false
        when (val event = report.event) {
            is DeskEvent.Started, is DeskEvent.Queued, is DeskEvent.Progress,
            is DeskEvent.NeedsAnswer, is DeskEvent.NeedsAction -> return true
            // 等回话锁时被停掉会让结果既不进对话也不交兜底,所以不进 [replies]
            is DeskEvent.Succeeded -> return turns.withLock { result(event.taskId, DeskNotifier.rowText(report).orEmpty()) }
            else -> Unit
        }
        return supervisorScope {
            var kept = false
            // 单条汇报独立取消,不能把 FrontDesk 常驻的投递协程也停掉。
            val reply = tracked(async(start = CoroutineStart.LAZY) { notice(report) { kept = true } })
            try {
                reply.await()
            } catch (e: CancellationException) {
                currentCoroutineContext().ensureActive()
                if (e is Stopped) kept else throw e
            }
        }
    }

    /** 没办成、取消了由前台说一句;停止时说出一部分就写下并调 [kept]。 */
    private suspend fun notice(report: DeskReport, kept: () -> Unit): Boolean {
        val brain = deps.brain(conversationId, vm.effectiveMainModelChoice(conversationId)) ?: return false
        return turns.withLock {
            if (!page.showing(conversationId)) return@withLock false
            val taskId = report.event.taskId
            val runId = newRunId()
            val startedAt = vm.clock()
            _ui.update {
                if (it.conversationId != conversationId) it
                else it.copy(exchanges = it.exchanges + Exchange("", emptyList(), ExchangeStatus.Working, live = true, runId = runId,
                    startedAt = startedAt, deskReply = "", deskTasks = listOf(taskId)))
            }
            val reply = StringBuilder()
            val tasks = mutableListOf(taskId)
            val gate = ClaimGate()
            try {
                prepare(brain)
                val ctx = context(runId, reply, tasks, executor(DeskWords.None), gate = gate)
                withContext(vm.store.meter(conversationId)) {
                    brain.notice(noticeText(report), ctx)
                }
                ctx.emit(gate.finish())
            } catch (e: CancellationException) {
                reply.append(gate.finish())
                val text = reply.toString()
                if (e is Stopped && text.isNotBlank()) {
                    withContext(NonCancellable) {
                        update(runId) { it.copy(deskReply = text, status = ExchangeStatus.Done(text, null)) }
                        persist(Turn("", text, DeskTurn.REPORT_STATUS, runId = runId, atMs = startedAt, deskTasks = tasks))
                    }
                    kept()
                } else remove(runId)
                throw e
            } catch (e: Throwable) {
                remove(runId)
                throw e
            }
            val text = reply.toString()
            if (text.isBlank() && tasks.size == 1) {
                remove(runId)
                return@withLock false
            }
            kept()
            withContext(NonCancellable) {
                val output = taskOutput(taskId)
                update(runId) { it.copy(deskReply = text, status = ExchangeStatus.Done(text, null), files = output.files, miniapps = output.miniapps,
                    photos = output.photos, videos = output.videos) }
                autoRead(runId)
                persist(Turn("", text, DeskTurn.REPORT_STATUS, runId = runId, atMs = startedAt, deskTasks = tasks, miniapps = output.miniapps,
                    photos = output.photos, videos = output.videos), output.files)
            }
            true
        }
    }

    /** 办好了的结果原文写成一行汇报(页面换走了就不写,返回 false 交给兜底)。 */
    private suspend fun result(taskId: String, text: String): Boolean {
        if (!page.showing(conversationId) || text.isBlank()) return false
        val runId = newRunId()
        val at = vm.clock()
        _ui.update {
            if (it.conversationId != conversationId) it
            else it.copy(exchanges = it.exchanges + Exchange("", emptyList(), ExchangeStatus.Done(text, null), live = true, runId = runId,
                startedAt = at, deskReply = text, deskTasks = listOf(taskId)))
        }
        autoRead(runId)
        withContext(NonCancellable) {
            // 文件卡片、小应用卡片、照片和视频后补:读子会话要走 IO,不能挡在结果原文前面,也不随停止丢掉
            val output = taskOutput(taskId)
            if (output != TaskOutput()) update(runId) {
                it.copy(files = output.files, miniapps = output.miniapps, photos = output.photos, videos = output.videos)
            }
            persist(Turn("", text, DeskTurn.REPORT_STATUS, runId = runId, atMs = at, deskTasks = listOf(taskId), miniapps = output.miniapps,
                photos = output.photos, videos = output.videos), output.files)
        }
        return true
    }

    private suspend fun answer(brain: DeskBrain, text: String, runId: String, startedAt: Long) {
        val reply = StringBuilder()
        val tasks = mutableListOf<String>()
        var failure: String? = null
        page.cancelStreamingReader()
        val streamingReader = if (vm.autoRead.value) {
            DeskRegistry.appInstance?.let { app ->
                runCatching { StreamingAutoReader(app, vm.scope) }.getOrNull()
            }
        } else {
            null
        }
        page.setStreamingReader(streamingReader)
        val plain = UserWords.saidToDesk(text).trim()
        // A claim that something was done on the phone never reaches the user unless it really was
        val gate = ClaimGate(::actionVerified)
        try {
            prepare(brain)
            current = plain.ifBlank { null }
            val ctx = context(runId, reply, tasks, executor(words), streamingReader, gate)
            withContext(vm.store.meter(conversationId)) {
                brain.reply(text, ctx)
            }
            ctx.emit(gate.finish())
            if (gate.blocked) ctx.emit(spacer(reply) + honestInstead(plain, tasks, runId))
        } catch (e: CancellationException) {
            current = null
            streamingReader?.cancel()
            page.clearStreamingReader(streamingReader)
            // 被停下:已经说出来的留着(还压在关卡里的半句核过再留),这一轮收尾
            reply.append(gate.finish())
            val spoken = reply.toString()
            update(runId) { it.copy(deskReply = spoken, status = ExchangeStatus.Done(spoken, null)) }
            // 派出去的任务得记进这一轮,下次打开会话才接得回来
            withContext(NonCancellable) { persist(Turn(text, reply.toString(), DeskTurn.STATUS, runId = runId, atMs = startedAt, deskTasks = tasks)) }
            throw e
        } catch (e: Exception) {
            streamingReader?.cancel()
            page.clearStreamingReader(streamingReader)
            failure = (e as? com.wangzan101.mika.core.model.ModelError)?.let { com.wangzan101.mika.core.agent.FailureTexts.text(com.wangzan101.mika.core.agent.FailureCode.of(it)) }
                ?: e.message ?: e::class.simpleName ?: "error"
        }
        current = null
        val spoken = reply.toString()
        val spokenLive = if (failure == null && streamingReader != null) {
            streamingReader.finish()
            streamingReader.hasSpoken
        } else {
            false
        }
        update(runId) {
            it.copy(deskReply = spoken, status = failure?.let(ExchangeStatus::Failed) ?: ExchangeStatus.Done(spoken, null))
        }
        if (spokenLive) {
            vm.scope.launch { vm.live.markAutoReadDone(runId) }
        } else {
            autoRead(runId)
        }
        withContext(NonCancellable) {
            persist(Turn(text, spoken, DeskTurn.STATUS, note = failure, runId = runId, atMs = startedAt, deskTasks = tasks))
        }
    }

    private fun context(
        runId: String,
        reply: StringBuilder,
        tasks: MutableList<String>,
        exec: DeskToolExecutor,
        streamingReader: StreamingAutoReader? = null,
        gate: ClaimGate? = null,
    ) = TurnContext(runId, reply, tasks, exec, streamingReader, gate)

    /** One reply's context: what the model says goes through [gate] (when given) before it is shown and read aloud. */
    private inner class TurnContext(
        private val runId: String,
        private val reply: StringBuilder,
        private val tasks: MutableList<String>,
        private val exec: DeskToolExecutor,
        private val streamingReader: StreamingAutoReader?,
        private val gate: ClaimGate?,
    ) : ReplyContext {
        private var lastUiFlushNs = 0L
        private var pendingUiFlush = false

        override suspend fun say(delta: String) {
            emit(gate?.feed(delta) ?: delta)
        }

        /** Shows and reads [text] as part of this reply, past the gate. */
        suspend fun emit(text: String) {
            if (text.isEmpty()) return
            reply.append(text)
            streamingReader?.onDelta(text)
            val nowNs = System.nanoTime()
            if (uiCoalesceNs == 0L || lastUiFlushNs == 0L || nowNs - lastUiFlushNs >= uiCoalesceNs) {
                lastUiFlushNs = nowNs
                pendingUiFlush = false
                val now = reply.toString()
                update(runId) { it.copy(deskReply = now) }
            } else {
                pendingUiFlush = true
            }
        }

        override suspend fun callTool(name: String, arguments: JsonObject): JsonObject {
            if (pendingUiFlush) {
                lastUiFlushNs = System.nanoTime()
                pendingUiFlush = false
                val now = reply.toString()
                update(runId) { it.copy(deskReply = now) }
            }
            val result = exec.execute(name, arguments)
            val status = result.string("status")
            val taskId = result.string("task_id")
            if (name == DeskTools.DISPATCH && taskId != null && (status == "started" || status == "queued")) {
                tasks += taskId
                update(runId) { it.copy(deskTasks = it.deskTasks + taskId) }
            } else if (name != DeskTools.DISPATCH && status == "ok") {
                toolLabel(name, arguments.string("task_id"))?.let { label -> update(runId) { it.copy(deskTool = label) } }
            }
            return result
        }
    }

    /**
     * A phone action the user asked for ([PhoneActionRequest]) that no reflex handled: started as work straight away,
     * with the user's own words, and answered with an honest line that it is being done (never that it is done).
     * When it could not be started, or the screen cannot be operated (accessibility off), the line says so.
     */
    private suspend fun act(text: String, plain: String, runId: String, startedAt: Long) {
        val tasks = mutableListOf<String>()
        try {
            val reply = startAction(plain, note = directRequestNote(plain), tasks = tasks)
            update(runId) { it.copy(deskReply = reply, deskTasks = it.deskTasks + tasks, status = ExchangeStatus.Done(reply, null)) }
            autoRead(runId)
            withContext(NonCancellable) { persist(Turn(text, reply, DeskTurn.STATUS, runId = runId, atMs = startedAt, deskTasks = tasks)) }
        } catch (e: CancellationException) {
            update(runId) { it.copy(deskTasks = it.deskTasks + tasks, status = ExchangeStatus.Done("", null)) }
            withContext(NonCancellable) { persist(Turn(text, "", DeskTurn.STATUS, runId = runId, atMs = startedAt, deskTasks = tasks)) }
            throw e
        }
    }

    /** Dispatches [plain] (the user's own words) as a task; returns the honest line to say. Started tasks go into [tasks]. */
    private suspend fun startAction(plain: String, note: String?, tasks: MutableList<String>): String {
        val before = current
        current = plain
        val result = try {
            executor(words).execute(DeskTools.DISPATCH, buildJsonObject {
                put("words", plain)
                put("title", ChatCopy.plainTitle(plain).take(DESK_LINE_MAX_CHARS))
                if (note != null) put("note", note)
            })
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        } finally {
            current = before
        }
        val status = result?.string("status")
        val taskId = result?.string("task_id")
        if (taskId == null || status !in STARTED) return tr(R.string.desk_action_not_started)
        if (status != "already_dispatched") tasks += taskId
        return if (deps.phoneReady()) tr(R.string.desk_action_started) else tr(R.string.desk_action_started_no_access)
    }

    /**
     * What to say after a claim was cut out of the model's reply: already working on it → that it is in progress;
     * the user asked for (or asked again for) a phone action and nothing is under way → start it now;
     * otherwise → that it has not been done.
     */
    private suspend fun honestInstead(plain: String, tasks: MutableList<String>, runId: String): String {
        if (tasks.isNotEmpty()) return tr(R.string.desk_claim_in_progress)
        if (busy()) return tr(R.string.desk_claim_in_progress)
        if (!PhoneActionRequest.needsAction(plain)) return tr(R.string.desk_claim_not_done)
        val earlier = said.lastOrNull { it != plain && PhoneActionRequest.isRequest(it) }
        val note = if (PhoneActionRequest.isRetry(plain) && earlier != null) "The user is asking again for an earlier request that was not done: $earlier"
            else directRequestNote(plain)
        val started = mutableListOf<String>()
        val line = startAction(plain, note, started)
        if (started.isNotEmpty()) {
            tasks += started
            update(runId) { it.copy(deskTasks = it.deskTasks + started) }
        }
        return line
    }

    /** A claimed action is true only right after a reflex did it or a task of this conversation finished. */
    private fun actionVerified(): Boolean {
        val now = vm.clock()
        if (now - actedAt < ACTION_FRESH_MS) return true
        val ui = _ui.value
        return ui.conversationId == conversationId &&
            ui.deskTasks.any { it.state == DeskTaskPhase.Done && now - it.updatedAt < ACTION_FRESH_MS }
    }

    /** Work of this conversation is under way or waiting on the user: what they say now belongs to it, not to a new task. */
    private suspend fun busy(): Boolean = openTasks().isNotEmpty()

    /** This conversation's tasks that are running, queued or waiting on the user. */
    private suspend fun openTasks(): List<DeskTaskView> = withContext(vm.io) {
        runCatching { deps.desk(conversationId).active.value }.getOrDefault(emptyList())
    }.filter { it.state == DeskTaskPhase.Running || it.state == DeskTaskPhase.Queued || it.state == DeskTaskPhase.NeedsYou }

    /** Whether the running task [taskId] works on its own screen, so a screen gesture said now is meant for it. */
    private fun taskOwnsScreen(taskId: String): Boolean = runCatching { deps.taskOwnsScreen(taskId) }.getOrDefault(false)

    /**
     * Hands [plain] (the user's own words, already remembered as said) straight to the task of this conversation, without
     * a desk model turn, when exactly one task is open and it is running (nothing queued, nothing waiting on an answer).
     * [gesture]: a screen gesture, taken only while that task works on a screen of its own ([taskOwnsScreen]); otherwise
     * a correction or continuation of the task ([TaskContinuation]). Goes through the desk's executor like `add_to_task`
     * (task in the ledger, words verified). Returns the task steered, or null when it was not taken: the utterance then
     * follows the ordinary path.
     */
    private suspend fun steerRunning(plain: String, gesture: Boolean): String? {
        val only = openTasks().singleOrNull()?.takeIf { it.state == DeskTaskPhase.Running } ?: return null
        if (gesture && !taskOwnsScreen(only.taskId)) return null
        val result = try {
            executor(words).execute(DeskTools.ADD, buildJsonObject {
                put("task_id", only.taskId)
                put("words", plain)
            })
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return null
        }
        return only.taskId.takeIf { result.string("status") == "ok" }
    }

    /** Runs [block] in this conversation's turn order: after the turns sent before, before the ones sent after. */
    private suspend fun <T> inOrder(block: suspend () -> T): T = turns.withLock { block() }

    /**
     * The brief that goes with a phone action started straight from the user's words ([act]): they already read as a request
     * to act on the phone ([PhoneActionRequest]), so the task is told so and does not ask a model again whether to act.
     */
    private fun directRequestNote(plain: String) = DIRECT_PHONE_NOTE_PREFIX + plain

    private fun spacer(reply: CharSequence) = if (reply.isEmpty() || reply.last().isWhitespace()) "" else " "

    /**
     * 每一轮回话、汇报前:重读这条会话存下的轮次(别的入口写进来的也在),垫给这一轮新造的前台,记下其中用户说过的话。
     */
    private suspend fun prepare(brain: DeskBrain) {
        val prior = withContext(vm.io) { runCatching { vm.store.turns(conversationId) }.getOrDefault(emptyList()) }
        said.addAllAbsent(prior.map { UserWords.saidToDesk(it.userText) }.filter { it.isNotBlank() })
        brain.seed(prior)
    }

    /** 和前台共用账本的工具执行器:[check] 是用户开口的一轮用的 [words],或汇报一轮用的 [DeskWords.None];各建一次。 */
    private suspend fun executor(check: DeskWords): DeskToolExecutor {
        val report = check === DeskWords.None
        synchronized(this) { if (report) reportExecutor else executor }?.let { return it }
        val made = withContext(vm.io) { deps.executor(conversationId, check) }
        return synchronized(this) {
            if (report) reportExecutor ?: made.also { reportExecutor = it } else executor ?: made.also { executor = it }
        }
    }

    /**
     * 记下用户这句里他自己说的话([UserWords.saidToDesk]):引的 Mika 的回答、屏幕和页面的说明、附件行都不记,
     * 前台拿它们派单核对不过。返回记下的那份(可能为空)。
     */
    private fun remember(text: String): String =
        UserWords.saidToDesk(text).also { if (it.isNotBlank()) said += it }

    /** 给前台的一条汇报:带上任务编号(它要接着回话、补话时用),后面是这件任务这次的变化。 */
    private fun noticeText(report: DeskReport) =
        "task_id ${report.event.taskId} · " + tr(R.string.desk_report_line, report.title, DeskNotifier.line(report.event).take(DESK_RESULT_MAX_CHARS))

    /** 前台给已有任务补话、回话、取消后,那一行上的小标签。 */
    private fun toolLabel(name: String, taskId: String?): String? {
        val title = _ui.value.deskTasks.firstOrNull { it.taskId == taskId }?.title.orEmpty()
        return when (name) {
            DeskTools.ADD -> tr(R.string.desk_tool_added, title)
            DeskTools.ANSWER -> tr(R.string.desk_tool_answered, title)
            DeskTools.CANCEL -> tr(R.string.desk_tool_cancelled, title)
            else -> null
        }
    }

    private fun update(runId: String, change: (Exchange) -> Exchange) = _ui.update { ui ->
        if (ui.conversationId != conversationId) ui
        else ui.copy(exchanges = ui.exchanges.map { if (it.runId == runId) change(it) else it })
    }

    /**
     * 正常说完的这一轮按设置自动朗读;停下的不读(任务路径停下的一轮为 Cancelled,也不读)。
     * 只派了任务、没说话的一轮不读:迁移后的朗读入口对空文本也会先解析朗读模型,解析失败会报错。
     * 汇报在后台线程上收尾;去重键和任务路径一样在 [ChatViewModel.scope] 里读写,所以切回那里再做。
     */
    private fun autoRead(runId: String) {
        vm.scope.launch {
            val ui = _ui.value
            if (ui.conversationId != conversationId) return@launch
            ui.exchanges.firstOrNull { it.runId == runId && !it.deskReply.isNullOrBlank() }?.let(vm.live::maybeAutoRead)
        }
    }

    private fun remove(runId: String) = _ui.update { ui ->
        if (ui.conversationId != conversationId) ui else ui.copy(exchanges = ui.exchanges.filterNot { it.runId == runId })
    }

    /**
     * 这条入口发出的第一句:请模型给会话起标题(会话已有标题、已存过轮次的由 ensure 自己跳过)。
     * 和回话并行,这一轮落库前就已经查过「还没存过轮次」;只试一次,后面的话不再起。
     */
    private fun name(first: String) {
        if (named) return
        named = true
        vm.scope.launch(vm.io) {
            try {
                deps.title(conversationId, first)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // 起不出标题就不记,界面照旧用第一句话
            }
        }
    }

    private suspend fun persist(turn: Turn, files: List<SharedFile> = emptyList()) {
        withContext(vm.io) { runCatching { vm.store.append(conversationId, turn, files) } }
    }

    /** 后台任务 [taskId](它的子会话)最近一轮的文件和小应用:汇报那一行跟着出文件卡片、小应用卡片,和在子会话里看到的一样。 */
    private suspend fun taskOutput(taskId: String): TaskOutput =
        withContext(vm.io) { DeskNotifier.taskOutput(vm.store, taskId) }

    private fun newRunId() = DeskTurn.RUN_PREFIX + UUID.randomUUID()

    private fun JsonObject.string(key: String): String? = (get(key) as? JsonPrimitive)?.contentOrNull

    /** What a quick path ([send]) answered: shown and stored as the reply; [spoken] when it was already read aloud. */
    private class QuickReply(val text: String, val tool: String?, val spoken: Boolean)

    companion object {
        private const val UI_COALESCE_NS = 24_000_000L

        /** Screen gestures that, while a task works on its own screen, belong to the task, not the user's screen. */
        private val TASK_GESTURES = setOf(ReflexIntent.NavAction.BACK, ReflexIntent.NavAction.SCROLL_UP, ReflexIntent.NavAction.SCROLL_DOWN)

        /** How long after a reflex acted, or a task finished, a reply may still say it is done. */
        private const val ACTION_FRESH_MS = 10 * 60_000L

        /** Dispatch results that mean the work is (already) under way. */
        private val STARTED = setOf("started", "queued", "already_dispatched")

        /** 前台那一轮的编号前缀(见 [DeskTurn.RUN_PREFIX]):只用来认这一轮,没有运行记录可看。 */
        const val RUN_PREFIX = DeskTurn.RUN_PREFIX
    }
}

/** Start of the brief [DeskChatOps] gives a phone action it dispatches straight from the user's words; such tasks get the lean voice tool set. */
internal const val DIRECT_PHONE_NOTE_PREFIX = "The user asked for this phone action directly, in these words: "
