package com.wangzan101.mika.velahub.orb

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.wangzan101.mika.MikaApp
import com.wangzan101.mika.core.reflex.EarFusion
import com.wangzan101.mika.core.reflex.EverydaySums
import com.wangzan101.mika.core.reflex.EarWords
import com.wangzan101.mika.core.reflex.VietnameseReflexClassifier
import com.wangzan101.mika.chat.ui.Exchange
import com.wangzan101.mika.chat.ui.ExchangeStatus
import com.wangzan101.mika.chat.ui.spokenTextOf
import com.wangzan101.mika.chat.ui.submitComposer
import com.wangzan101.mika.settings.ConnectionWarmer
import com.wangzan101.mika.settings.Prerequisites
import com.wangzan101.mika.task.TaskService
import com.wangzan101.mika.velahub.orb.TurnClock.Stage
import com.wangzan101.mika.voice.HoldToTalk
import com.wangzan101.mika.voice.SpeechEngineSpec
import com.wangzan101.mika.voice.model.VoiceModelEnvironment
import com.wangzan101.mika.voice.SpeechEvent
import com.wangzan101.mika.voice.SpeechFailure
import com.wangzan101.mika.voice.SpeechKind
import com.wangzan101.mika.voice.VoiceManners
import com.wangzan101.mika.voice.VoicePlayback
import com.wangzan101.mika.voice.turn.EchoGuard
import com.wangzan101.mika.voice.turn.Ending
import com.wangzan101.mika.voice.turn.Meanwhile
import com.wangzan101.mika.voice.turn.OpenEar
import com.wangzan101.mika.voice.turn.SentenceEnd
import com.wangzan101.mika.voice.turn.SmartTurn
import com.wangzan101.mika.voice.turn.SpeakingPace
import com.wangzan101.mika.voice.turn.TurnJudge
import com.wangzan101.mika.voice.turn.VoiceMemory
import com.wangzan101.mika.voice.ui.VoiceCopy
import com.wangzan101.mika.voice.ui.VoiceSheet
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import com.wangzan101.mika.core.reflex.live.Recital
import com.wangzan101.mika.velahub.live.LiveEnd
import com.wangzan101.mika.velahub.read.ReadingStore
import com.wangzan101.mika.velahub.live.LiveTalk
import com.wangzan101.mika.velahub.live.playsSomething

/** The answer being given to a question: which button lights up, and whether it is decided or only being heard. */
internal data class Lean(val yes: Boolean, val sure: Boolean)

/** One thing to say; [button] is the answer it names (true yes, false no), which lights up while it is spoken. */
internal class Spoken(val text: String, val button: Boolean? = null)

/** What the phone and the conversation are doing, as far as Vela's manners depend on it. */
private sealed interface Phase {
    data object Rest : Phase
    data object Busy : Phase
    data class Needs(val need: VelaNeed) : Phase
    data class Answered(val run: String?, val place: Int) : Phase
}

/**
 * The conversation: one at a time, the same on Vela's own screen and over other apps. It listens, decides when a person has
 * finished, hands over what was asked, tells what is being done and takes spoken answers, so that nothing has to be pressed.
 *
 * Manners: a person talking always silences Vela; a pause inside a sentence is waited out; consent counts only when given
 * after the question has been asked to its end, never from words caught while Vela itself was speaking. Main thread only.
 */
internal class VelaTalk(private val app: MikaApp) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val needs = VelaNeedActions(app)
    private val prefs = app.getSharedPreferences("vela_talk", Context.MODE_PRIVATE)
    private val pace = SpeakingPace(prefs.getFloat(PACE, SpeakingPace.START_MS), prefs.getFloat(LOUD, 0f)) { ms, loud ->
        prefs.edit().putFloat(PACE, ms).putFloat(LOUD, loud).apply()
    }

    /** The talk over an open line, when it is turned on; without it, or without a network, everything goes the phone's own way. */
    val live = LiveTalk(app, pace)

    /** The recogniser's side of it, for the picture. */
    val hold = HoldToTalk(SystemClock::elapsedRealtime, MAX_MS, minMs = 0)

    /** A conversation is going on: after an answer Vela listens again. */
    var engaged by mutableStateOf(false)
        private set
    var sheet by mutableStateOf<VoiceSheet?>(null)
    var remark by mutableStateOf<String?>(null)
    /** The beginning of a sentence whose rest is still being waited for. */
    var begun by mutableStateOf("")
        private set
    var lean by mutableStateOf<Lean?>(null)
        private set
    /** The button being named aloud right now. */
    var cue by mutableStateOf<Boolean?>(null)
        private set
    /** Exchanges from here on belong to what is on the screen; it starts empty. */
    var from by mutableIntStateOf(Int.MAX_VALUE)

    /** What only the visible screen can do. */
    class Screen(val allowMic: () -> Boolean, val leave: () -> Unit, val settings: () -> Unit)
    var screen: Screen? = null
    var check: Prerequisites.Check? = null

    private var turn: Job? = null
    private var falseCuts = 0
    /** Vela's voice was stopped while it worked and nothing came of it yet ([read] then says the answer again). */
    private var silenced = false
    private var askedAt = 0L
    /** The clock of the turn heard last; [ask] takes it over. */
    private var clock: TurnClock? = null
    /** The voice heard last was the person at the phone, not a television or another room. */
    private var lastNear = false
    /** What Vela said last: after a yes/no question a lone "vâng" or "không" is the answer, otherwise it is filler. */
    private var lastSaid = ""
    /** What was asked last, to tell whether a task's result is itself the answer (then it is said in full). */
    private var lastAsked = ""
    /** Needs that have been said aloud once; asked again only quietly. */
    private val alerts = NeedAlerts()
    private var work = VelaWork()
    /** Vela goes on listening over other apps once its screen is left, until it is turned off ([off]). */
    private var stayOn = false
    /** Vela's own screen is started. */
    private var screenUp = false
    private var departedAt = 0L
    private val bubble = VelaBubble(app, this)
    private val vm get() = app.chat
    private val front get() = app.foreground.visible.value
    private val speaking get() = live.speaking || app.reflex.systemSpeaking.value || vm.voice.value is VoicePlayback.Playing
    /** "Nói ít" or "Đầy đủ", as set on the voice settings page; read each time so a change counts at once. */
    private val style get() = app.voiceSettings.state.value.style
    val listening get() = hold.state.value is HoldToTalk.State.Listening
    private val last: Exchange? get() = vm.ui.value.exchanges.let { l -> l.lastOrNull()?.takeIf { l.size > from } }

    fun start() {
        // over another app the orb is not seen: a bubble (or, beside the dock, a pill) says the microphone is open
        bubble.start(scope)
        scope.launch {
            // over another app nothing must leave the ear open but deaf: whatever ended the last turn, it waits to be called
            VelaEar.openState.collectLatest { open ->
                while (open) {
                    delay(AWAY_CHECK_MS)
                    if (away && turn?.isActive != true && !work.running && work.need == null && !app.stage.showing) converse { standBy() }
                }
            }
        }
        scope.launch {
            val tasks = app.taskState.velaWork(appNames(app))
            launch { tasks.map { if (it.running && it.need == null) it.line else "" }.distinctUntilChanged().conflate().collect(::narrate) }
            tasks.collect { work = it }
        }
        scope.launch {
            // the chat is not built for a process that only runs in the background
            combine(app.foreground.visible, app.taskState.velaWork(appNames(app))) { seen, w -> seen || w.running || w.need != null }.first { it }
            combine(app.taskState.velaWork(appNames(app)), vm.ui) { w, ui ->
                val ex = ui.exchanges.lastOrNull()?.takeIf { ui.exchanges.size > from }
                when {
                    w.need != null -> Phase.Needs(w.need)
                    w.running || ex?.status == ExchangeStatus.Working -> Phase.Busy
                    ex != null -> Phase.Answered(ex.runId, ui.exchanges.size)
                    else -> Phase.Rest
                }
            }.distinctUntilChanged { a, b -> if (a is Phase.Needs && b is Phase.Needs) a.need.key == b.need.key && a.need.text == b.need.text else a == b }.collect(::enter)
        }
    }

    private fun enter(phase: Phase) {
        when (phase) {
            Phase.Rest -> Unit
            Phase.Busy -> converse { mind() }
            // a question that turns up while somebody is talking waits for the end of their sentence
            // said aloud once, over other apps too; when it comes back it is asked quietly
            is Phase.Needs -> {
                val quietly = !alerts.firstTime(phase.need)
                if (midTurn && minding != null && minding === turn) afterThem { askFor(phase.need, quietly) } else converse { askFor(phase.need, quietly) }
            }
            // behind other apps the dock tells how it ended ([VelaStage])
            is Phase.Answered -> when {
                front -> converse { read(phase) }
                // a task's ending over other apps is told by the dock ([VelaStage]); without an ear there is nobody to tell
                !away || phase.run != null && app.stage.showing -> { turn?.cancel(); turn = null }
                else -> converse { read(phase) }
            }
        }
    }

    private fun converse(block: suspend CoroutineScope.() -> Unit) {
        yielding = false
        turn?.cancel()
        begin(block)
    }

    /**
     * Known as [turn] before it runs: on the main thread a launched block runs at once, and what it does may start the next
     * turn. Set afterwards, [turn] would point back at the finished one, and the newer one's open ear could never be
     * closed: it went on listening through Vela's answer and cut it off.
     */
    private fun begin(block: suspend CoroutineScope.() -> Unit) {
        val job = scope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY, block = block)
        turn = job
        job.start()
    }

    /** Lets the turn that is hearing someone finish with what they say, then goes on with [block]. */
    private fun afterThem(block: suspend CoroutineScope.() -> Unit) {
        val old = turn
        yielding = true
        begin {
            withTimeoutOrNull(FINISH_MS) { old?.join() }
            old?.cancelAndJoin()
            yielding = false
            block()
        }
    }

    /** A person is speaking into a recording right now. */
    private var midTurn = false

    /** The running turn is [mind]: the only one a question may wait for. */
    private var minding: Job? = null

    /** The running turn should end once the person has been heard out. */
    private var yielding = false

    // ---------- what hands can do ----------

    /** The microphone or the orb was tapped: listen now, or take what was said so far. */
    fun mic() {
        if (live.active) { live.tap(); return }
        if (listening) { hold.release(); return }
        if (onCall) return
        hush()
        remark = null
        sheet = null
        if (screen?.allowMic?.invoke() == false) return
        keepOn()
        engaged = true
        val need = work.need
        converse { if (need != null) askFor(need, quietly = true) else goOn(null, FIRST_WAIT_MS) }
    }

    /** Opening Vela is enough to be heard: it says so and listens. */
    fun arrive() {
        if (engaged || listening || work.running || work.need != null || last?.status == ExchangeStatus.Working) return
        if (app.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return
        if (!canHear(live.settings.on, app.voice.spec())) return
        engaged = true
        converse {
            // over the open line Vela hears at once: a greeting would only talk over the first words
            if (live.ready) return@converse goOn(null, FIRST_WAIT_MS)
            val said = say(listOf(Spoken(GREETINGS.random())))
            goOn(said, FIRST_WAIT_MS)
        }
    }

    /** Vela's screen has come up (before [present], which waits until it is really in front). */
    fun shown() {
        screenUp = true
        lent = false
        com.wangzan101.mika.voice.SecondEar.prewarmBoth(app)
        if (live.settings.on) com.wangzan101.mika.voice.SecondEar.fetchFirst(app)
        live.warm { screenUp }
    }

    /**
     * Vela's screen is in front: the microphone service starts now, while Android still allows it, so that Vela keeps
     * hearing after the screen is left.
     */
    fun present() {
        screenUp = true
        keepOn()
    }

    private fun keepOn() {
        if (!front || app.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return
        if (!canHear(live.settings.on, app.voice.spec())) return
        stayOn = true
        VelaEar.hold(app)
    }

    /**
     * Vela's screen was left. Work that was asked for goes on, and so does the ear for it; with the ear kept on, Vela goes
     * on listening over the other app. Going to another of Vela's own pages stops it, as before.
     */
    fun depart() {
        screenUp = false
        departedAt = SystemClock.uptimeMillis()
        if (work.running || work.need != null || last?.status == ExchangeStatus.Working) return
        if (!stayOn || !VelaEar.open) return quit()
        scope.launch {
            // the page stops a moment before Vela as a whole is known to be behind
            delay(DEPART_SETTLE_MS)
            when {
                screenUp || live.looking -> Unit
                front -> quit()
                turn?.isActive != true -> converse { standBy() }
            }
        }
    }

    /** Stops listening behind other apps until Vela is opened again: the bubble, the notification's button. */
    fun off(spoken: Boolean = false) {
        stayOn = false
        quit()
        if (spoken) app.reflex.say("Vâng, tôi thôi nghe. Khi cần cứ mở Vela nhé.")
    }

    fun quit() {
        engaged = false
        turn?.cancel()
        // lent out: the voice and the microphone are the other screen's now
        if (!lent) { hush(); hold.dispose() }
        begun = ""
        VelaEar.letGo(app)
    }

    fun hush() { vm.stopSpeaking(); app.reflex.stopSpeaking() }

    // ---------- lent to another Vela screen ("Nhìn giúp tôi") ----------

    /** Another Vela screen talks with the person now: this conversation stops, and nothing else listens meanwhile. */
    /** Somebody is in the middle of a sentence to Vela. */
    val hearingSomeone get() = midTurn

    @Volatile private var lent = false

    fun lend() {
        lent = true
        turn?.cancel()
        turn = null
        hush()
        begun = ""
    }

    /** That screen is gone: wait to be called again where Vela was waiting before. */
    fun giveBack() {
        lent = false
        if (turn?.isActive == true) return
        engaged = false
        if (standing) converse { standBy() }
    }

    /**
     * For a lent screen: says [text] (the person may cut in) and gives what they said then or within [waitMs] after,
     * without acting on it. Null when nobody said anything [accept] takes for an answer. With [cutIn] false the ear opens only once Vela
     * has finished: where Vela's own words, heard back from its loudspeaker, would be a dangerous answer.
     */
    suspend fun exchange(
        text: String?, waitMs: Long, cutIn: Boolean = true,
        /** Words that are a whole answer already: Vela does not wait for more ("uống rồi con" is not the start of "con …"). */
        settles: (String) -> Boolean = { false },
        /** The few phrases this screen waits for ("chụp đi", "uống rồi"): the second ear leans towards them. */
        expects: List<String> = emptyList(),
        accept: (String) -> Boolean = ANYTHING,
    ): String? {
        engaged = true
        expected = expects
        try { return exchanged(text, waitMs, cutIn, settles, accept) } finally { expected = emptyList() }
    }

    @Volatile private var expected: List<String> = emptyList()

    private suspend fun exchanged(text: String?, waitMs: Long, cutIn: Boolean, settles: (String) -> Boolean, accept: (String) -> Boolean): String? {
        falseCuts = 0
        val own = text.orEmpty()
        val cut = when {
            own.isBlank() -> null
            cutIn -> say(sentences(own).map { Spoken(it) }, accept = accept)
            else -> { lastSaid = own; app.reflex.tell(own); null }
        }
        if (cut != null) return cut
        if (own.isNotBlank()) delay(if (cutIn) TAIL_MS else ROOM_MS)
        // a cough or people talking nearby does not use up the time to answer
        val until = SystemClock.uptimeMillis() + waitMs
        while (true) {
            val left = until - SystemClock.uptimeMillis()
            if (left < MIN_WAIT_MS) return null
            val heard = hear(left, settles = settles)
            if (heard == null) {
                if (sheet != null || !canListenHere) return null
                delay(MIN_WAIT_MS)
                continue
            }
            // "chụp", "có" are also words of the question: said after it ended, a short answer is the person's
            // (nor is a whole answer an echo for sharing words with the question: "có, nhắc tôi nhé")
            val echo = own.isNotBlank() && !settles(heard) && heard.trim().split(Regex("\\s+")).size > 2 && EchoGuard.isEcho(heard, own)
            if (echo) continue
            // a hard-to-hear "uống rồi" may be right only in the recogniser's other guesses
            com.wangzan101.mika.voice.HeardAlternates.firstFitting(heard, accept)?.let { return it }
        }
    }

    fun stopAll() {
        hush()
        live.halt("Người dùng bấm Dừng. Đã dừng, chưa làm tiếp.")
        vm.stopAll()
        app.taskState.runs.value.forEach { TaskService.cancel(app, it.key) }
    }

    fun clear() {
        remark = null
        from = Int.MAX_VALUE
        vm.dismissBlocked()
        vm.newConversation()
    }

    fun typed(text: String) {
        hush()
        clock = null
        turnSound = null
        val need = work.need
        converse { if (need != null) { if (!reply(need, text, sure = true)) askFor(need) } else take(text) }
    }

    fun press(need: VelaNeed, yes: Boolean) { hush(); converse { settle(need, yes) } }
    fun pick(need: VelaNeed.Ask, words: String) { hush(); converse { needs.answer(need, words) } }

    // ---------- hearing ----------

    /**
     * One turn of a person, whole: pauses inside it are waited out, and when the recogniser only writes at the end and the
     * sentence turns out unfinished ("gọi cho…"), it listens on and has the whole taken down anew. Null when nobody spoke.
     */
    private suspend fun hear(waitMs: Long, midSentence: Boolean = false, settles: (String) -> Boolean = { false }): String? =
        // one microphone, one listener: two at once take each other's sound
        ear.withLock {
            // cut in on Vela: it is silent already, and waiting would lose their first words
            if (!midSentence) awaitQuiet()
            sounding = false
            hearAlone(waitMs, midSentence, settles)?.takeUnless { words ->
                EchoGuard.isStretchOf(words, lastSaid + " . " + last?.let(::replyOf).orEmpty(), sounding).also {
                    if (it) Log.i(TAG, "ignored Vela's own voice, ${words.length} chars")
                }
            }
        }

    /** Vela's voice came out of the loudspeaker while the microphone was open. */
    private var sounding = false

    /** Speaking, or about to: between two pieces of an answer the voice is only loading the next one. */
    private val voicing get() = speaking || vm.voice.value is VoicePlayback.Loading

    internal val voicingNow get() = voicing

    /** Until Vela has really finished: a gap between two sentences is not the end. */
    private suspend fun awaitQuiet() {
        var quiet = 0L
        withTimeoutOrNull(LONGEST_ANSWER_MS) {
            while (quiet < QUIET_MS) { delay(BEAT_MS); quiet = if (voicing) 0L else quiet + BEAT_MS }
        }
    }

    private val ear = Mutex()

    /** The turn heard last, as it was recorded: the live voice hears it for itself. */
    private var turnSound: ShortArray? = null

    private suspend fun hearAlone(waitMs: Long, midSentence: Boolean, settles: (String) -> Boolean): String? {
        begun = ""
        turnSound = null
        try {
            var said = hearOnce(waitMs, midSentence, settles) ?: return null
            var more = 0
            while (!said.live && more < MORE_PARTS && (said.resumed || !settles(said.words) && (SentenceEnd.of(said.words) == Ending.Open || said.other?.let(EverydaySums::unfinished) == true))) {
                more++
                begun = said.words
                VoiceMemory.goOnFromLast()
                // the next words come with the sound of the earlier ones in front, so they replace them
                val whole = hearOnce(if (said.words.isEmpty()) AFTER_CUT_MS else if (EverydaySums.unfinished(said.words)) SUM_WAIT_MS else MORE_WAIT_MS, said.resumed, settles) ?: break
                said = if (whole.words.isEmpty()) Heard(begun, whole.live, whole.resumed, said.other) else whole
            }
            return said.words.ifEmpty { null }?.let { fuse(it, said.other) }
        } finally {
            VoiceMemory.forget()
            begun = ""
        }
    }

    /** [resumed]: they went on talking while this was being written down. */
    private class Heard(val words: String, val live: Boolean, val resumed: Boolean, val other: String? = null)

    /**
     * The two ears put together ([EarFusion]): the second ear (Gipformer) first, then the first; a reading naming someone
     * the person knows wins, then one Vela understands as a command. The other reading goes to the brain as a note
     * ([com.wangzan101.mika.voice.EarNote]) and is tried for answers ([com.wangzan101.mika.voice.HeardAlternates]).
     */
    private fun fuse(first: String, second: String?): String {
        // filming: the room is not heard, so these are only the staged words
        if (com.wangzan101.mika.voice.DemoFeed.on) com.wangzan101.mika.voice.DemoFeed.log("heard «$first» / «$second»")
        val known = if (second == null) emptyList() else earWords().second
        val fused = EarFusion.choose(listOf(second, first), known) {
            when (val i = VietnameseReflexClassifier.classify(it)) {
                null -> false
                // "mở youtue" is shaped like an order, but there is no such app
                is com.wangzan101.mika.core.reflex.ReflexIntent.OpenApp -> com.wangzan101.mika.reflex.VietnameseAppCatalog.knows(app, i.rawTarget)
                else -> true
            }
        }
            ?: return first
        if (fused.other != null) Log.i(TAG, "ears differ: took the ${if (fused.text == second) "second" else "first"} ear's reading")
        com.wangzan101.mika.voice.HeardAlternates.put(listOf(fused.text) + listOfNotNull(fused.other))
        com.wangzan101.mika.voice.EarNote.set(fused.text, fused.other)
        return fused.text
    }

    /** Hotwords for the second ear and the names that decide between the ears: family, who wrote lately, their medicines. */
    private fun earWords(): Pair<List<String>, List<String>> {
        val family = runCatching { com.wangzan101.mika.velahub.sos.EmergencyContacts.effective(app) }.getOrDefault(emptyList())
            .flatMap { listOf(it.name, it.zaloName) }.filter { it.isNotBlank() }
        val wrote = runCatching { com.wangzan101.mika.velahub.family.NoticeHub.recent(gone = true).map { it.who }.take(8) }.getOrDefault(emptyList())
        val meds = runCatching { com.wangzan101.mika.velahub.meds.MedStore.plans(app).map { it.name }.distinct() }.getOrDefault(emptyList())
        val names = (family + wrote).distinct()
        // after the names: the apps an old person asks for most, as far as this phone has them
        val apps = APPS.filter { com.wangzan101.mika.reflex.VietnameseAppCatalog.exactly(app, it) != null }.take(MOST_APPS)
        return EarWords.hotwords(names, meds + apps) to EarWords.known(names, meds)
    }

    private suspend fun hearOnce(waitMs: Long, midSentence: Boolean, settles: (String) -> Boolean): Heard? {
        val spec = app.voice.spec()
        if (spec is SpeechEngineSpec.Unavailable) {
            sheet = VoiceSheet.Unavailable(spec.why)
            engaged = false
            return null
        }
        ConnectionWarmer.warmAll(app)
        // the phone's own voice takes ~0.5 s to wake: let it do that while the person talks
        if (!live.ready) runCatching { VoiceModelEnvironment.get(app).tts.prewarm(app) }
        hold.reset()
        val session = app.voice.start()
        // the second ear, when its pack is installed: it writes each pause down as it comes, like the first ear does
        val ear2 = com.wangzan101.mika.voice.SecondEar.pack(app)
        if (ear2 != null) com.wangzan101.mika.voice.SecondEar.prewarm(app)
        val hot = if (ear2 != null) (EarWords.phrases(expected) + earWords().first).distinct().take(EarWords.MAX) else emptyList()
        var second: kotlinx.coroutines.Deferred<String?>? = null
        var secondFrom = 0L
        var lastVoiceAt = 0L
        /** Starts the second ear on the sound so far unless it already has it ([last]: the turn is over, the newest sound counts). */
        fun listenAgain(now: Long, last: Boolean) {
            if (ear2 == null) return
            val running = second
            if (running != null && secondFrom >= lastVoiceAt) return
            if (running != null && running.isActive && !last) return
            val pcm = session.soFar()?.takeIf { it.size >= com.wangzan101.mika.voice.Wav.RATE / 2 } ?: return
            secondFrom = now
            second = com.wangzan101.mika.voice.SecondEar.hear(ear2, pcm, hot)
        }
        hold.press(session)
        val judge = TurnJudge(SystemClock.uptimeMillis(), pace, waitMs, settles, midSentence)
        val stamp = TurnClock(SystemClock::uptimeMillis).also { clock = it }
        // null where the model or its library is missing: the pause rules alone decide, as before
        val smart = if (SmartTurn.enabled) SmartTurn.open() else null
        return try {
            coroutineScope {
                // Smart Turn runs for 50-90 ms: off the 40 ms loop, one at a time, only once a pause has begun
                var judging: Job? = null
                fun askSmart(now: Long) {
                    if (smart == null || judging?.isActive == true || !judge.wantsEndCheck(now)) return
                    judging = launch {
                        val chance = withContext(Dispatchers.Default) {
                            val pcm = session.soFar()?.takeIf { it.isNotEmpty() } ?: return@withContext null
                            val t0 = SystemClock.uptimeMillis()
                            runCatching { smart.endChance(pcm) }.getOrNull()?.also {
                                Log.i(TurnClock.TAG, "smart chance=${"%.2f".format(it)} ms=${SystemClock.uptimeMillis() - t0}")
                            }
                        } ?: return@launch
                        judge.endChance(SystemClock.uptimeMillis(), chance)
                    }
                }
                var primed = false
                val pump = launch {
                    session.events.collect { e ->
                        val now = SystemClock.uptimeMillis()
                        if (e is SpeechEvent.Level) {
                            judge.sound(e.value, e.voice, now)
                            if (e.voice >= VOICED) lastVoiceAt = now
                        }
                        if (e is SpeechEvent.Partial) {
                            judge.words(now, e.stable + e.tail, e.late)
                            if (work.need is VelaNeed.Confirm) lean = leaning(e.stable + e.tail)
                        }
                        hold.onEvent(e)
                    }
                }
                var result: String? = null
                val meanwhile = Meanwhile()
                var bridge: Job? = null
                var bridgedAt = 0L
                while (true) {
                    when (val s = hold.state.value) {
                        is HoldToTalk.State.Done -> {
                            stamp.mark(Stage.Words)
                            // some recognisers answer a noise with a lone full stop
                            result = s.text.trim().takeIf { t -> t.any(Char::isLetterOrDigit) }.orEmpty()
                            break
                        }
                        is HoldToTalk.State.Problem -> {
                            if (s.why != null) explain(s.why) else if (judge.heard) result = ""
                            break
                        }
                        is HoldToTalk.State.Converting -> if (bridge == null && !session.live) {
                            bridgedAt = SystemClock.uptimeMillis()
                            bridge = launch { meanwhile.listen() }
                        }
                        is HoldToTalk.State.Listening -> {
                            midTurn = judge.heard
                            if (speaking) sounding = true
                            hold.tick()
                            if (VoiceMemory.takeHeldVoice()) judge.broughtVoice(SystemClock.uptimeMillis())
                            // someone began to talk: the brain reads its standing prompt now, not after they finish
                            if (judge.heard && !primed) { primed = true; primeBrain() }
                            if (!s.ended) askSmart(SystemClock.uptimeMillis())
                            // its own pause watch: [TurnJudge.wantsEndCheck] answers once per pause and is Smart Turn's
                            if (!s.ended && lastVoiceAt > 0 && SystemClock.uptimeMillis() - lastVoiceAt >= EAR2_PAUSE_MS) listenAgain(SystemClock.uptimeMillis(), last = false)
                            if (s.ended) { turnSound = session.soFar(); stamp.mark(Stage.SpeechEnd); listenAgain(SystemClock.uptimeMillis(), last = true); hold.release() }
                            else when (judge.check(SystemClock.uptimeMillis())) {
                                TurnJudge.Verdict.Finished -> { turnSound = session.soFar(); stamp.mark(Stage.SpeechEnd); listenAgain(SystemClock.uptimeMillis(), last = true); hold.release() }
                                TurnJudge.Verdict.Nobody -> break
                                TurnJudge.Verdict.Listen -> Unit
                            }
                        }
                        // the microphone was taken away from this turn: over, instead of waiting for ever with the ear held
                        HoldToTalk.State.Idle -> { Log.w(TAG, "the microphone was closed while listening"); break }
                    }
                    delay(BEAT_MS)
                }
                midTurn = false
                pump.cancel()
                judging?.cancel()
                // a fragment like "gọi cho chị" may be followed by the rest after a breath: a moment more to hear it begin
                val r = result
                if (bridge != null && r != null && mayGoOn(r, settles)) {
                    val left = bridgedAt + GRACE_MS - SystemClock.uptimeMillis()
                    if (left > 0) withTimeoutOrNull(left) { while (!meanwhile.spoke) delay(BEAT_MS) }
                }
                bridge?.cancelAndJoin()
                lastNear = !pace.isFar(judge.loudness)
                if (!result.isNullOrEmpty()) pace.spokeAt(judge.loudness) else if (judge.ignoredSomeone) pace.missedVoice()
                // the second ear's reading of the same turn, if it is ready soon: never more than a moment's wait
                val other = if (result == null || result!!.isEmpty() && !judge.heard) null else second?.let { d ->
                    val t0 = SystemClock.uptimeMillis()
                    withTimeoutOrNull(SECOND_EAR_WAIT_MS) { d.await() }.also {
                        Log.i(TAG, "second ear ${if (d.isCompleted) "ready" else "late"} after ${SystemClock.uptimeMillis() - t0} ms")
                    }
                }
                // a one-word answer the first ear wrote nothing for: the second ear's word is the turn
                result?.let { if (it.isEmpty() && !other.isNullOrBlank()) Heard(other, session.live, meanwhile.spoke) else Heard(it, session.live, meanwhile.spoke, other) }
            }
        } finally {
            midTurn = false
            hold.dispose()
            // the scope above has waited for any Smart Turn run, so the session is free for the next turn
            smart?.close()
        }
    }

    /**
     * Has the brain read what it will be sent next (system, tools, the conversation so far) while the person is still
     * talking, so the request that follows only adds their words. Not when the words go to a task instead.
     */
    private fun primeBrain() {
        if (work.running || work.need != null || last?.status == ExchangeStatus.Working) return
        vm.primeModel()
    }

    private fun mayGoOn(words: String, settles: (String) -> Boolean): Boolean =
        words.isEmpty() || words.trim().split(Regex("\\s+")).size <= SHORT_TURN && !settles(words) && SentenceEnd.of(words) != Ending.Closed &&
            SpokenReply.consent(words) == Consent.Unclear && !isStop(words)

    private fun explain(why: SpeechFailure) {
        engaged = false
        when (why) {
            is SpeechFailure.Unavailable -> sheet = VoiceSheet.Unavailable(why.why)
            is SpeechFailure.ServiceNoPermission -> sheet = VoiceSheet.ServicePermission(why.service)
            SpeechFailure.NoPermission, SpeechFailure.AudioError -> sheet = VoiceSheet.MicBlocked
            else -> remark = VoiceCopy.failure(why)
        }
    }

    private val canListenHere get() = (front || VelaEar.open) && !onCall

    /** On a phone or app call: Vela neither listens nor talks over it ([CallQuiet]). */
    private val onCall get() = CallQuiet.now(app)

    /** Listening over another app, kept on after Vela's screen was left. */
    private val away get() = stayOn && VelaEar.open && !front

    /** Waiting to be called makes sense: on Vela's own screen, or over other apps with the ear kept on. */
    private val standing get() = screenUp && front || away

    // ---------- speaking ----------

    /**
     * Says everything in order and gives back what a person said over it, or null. Words that turn out to be Vela's own
     * echo, or no words at all, do not count: the interrupted piece is said again from its beginning. While [asking],
     * "đồng ý" may be either the person or Vela naming that answer; it is handed back, and only ever leads to asking again.
     */
    private suspend fun say(parts: List<Spoken>, asking: Boolean = false, accept: (String) -> Boolean = ANYTHING): String? {
        val all = parts.joinToString(" ") { it.text }
        lastSaid = all
        if (onCall) return null
        var i = 0
        try {
            while (i < parts.size) {
                cue = parts[i].button
                if (!cutShort(all, { asking && SpokenReply.consent(it) != Consent.Unclear || accept !== ANYTHING && accept(it) }) { app.reflex.tell(parts[i].text) }) { i++; continue }
                cue = null
                val words = overheard(all, asking)
                // talk that is no answer: the interrupted piece is said again, and after a few times said to its end
                if (words != null) { if (accept(words)) return words else falseCuts++ }
            }
            return null
        } finally {
            cue = null
        }
    }

    /**
     * What tells a person from Vela's own voice ([own]) and from noise while Vela is speaking ([EchoGuard.personSpoke]);
     * null without an ear on the phone, then any voice counts. [wanted]: only words that also pass it stop Vela.
     */
    private fun surely(own: () -> String, answer: (String) -> Boolean = { false }, wanted: (String) -> Boolean = { true }): (suspend (ShortArray) -> Boolean)? {
        val read = com.wangzan101.mika.voice.SecondEar.quick(app) ?: return null
        return { pcm ->
            val words = read(pcm)
            val person = EchoGuard.personSpoke(words, own()) { isStop(it) || SpokenReply.addressed(it) != null || answer(it) } && wanted(words)
            Log.i(TAG, "over Vela's voice: ${words.length} chars, ${if (person) "a person, Vela stops" else "not a person, Vela goes on"}")
            person
        }
    }

    /**
     * Runs [talking] with an ear open; true when somebody spoke up, with Vela already silent. Vela is saying [own] and only
     * stops for a person's words, not for its own echo or a noise.
     */
    private suspend fun cutShort(own: String, answer: (String) -> Boolean = { false }, talking: suspend () -> Unit): Boolean {
        if (!engaged || !canListenHere || falseCuts >= MAX_FALSE_CUTS || hold.state.value !is HoldToTalk.State.Idle) { talking(); return false }
        return coroutineScope {
            val voice = launch { talking() }
            val person = launch { OpenEar.untilSomeoneSpeaks(pace::isFar, surely({ own }, answer), strict = { true }) }
            val cut = select { voice.onJoin { false }; person.onJoin { true } }
            if (cut) hush()
            voice.cancel()
            person.cancel()
            person.join()
            cut
        }
    }

    private suspend fun overheard(own: String, asking: Boolean = false): String? {
        val words = hear(AFTER_CUT_MS, midSentence = true)
        if (words != null && (!EchoGuard.isEcho(words, own) || asking && SpokenReply.consent(words) != Consent.Unclear)) return words
        // a phone whose microphone hears its own loudspeaker would interrupt itself for ever
        falseCuts++
        return null
    }

    /** What is being done, in passing: never over a person, never queued up behind the work. */
    private suspend fun narrate(line: String) {
        if (!VoiceManners.shouldSpeak(SpeechKind.Narration, style)) return
        if (line.isBlank() || askedAt == 0L || listening || OpenEar.someoneTalking()) return
        if (speaking) withTimeoutOrNull(NARRATE_WAIT_MS) { while (speaking) delay(100) } ?: return
        if (!work.running || work.need != null || listening || OpenEar.someoneTalking()) return
        app.reflex.tell(line)
        delay(NARRATE_GAP_MS)
    }

    // ---------- the conversation ----------

    /** Takes what was said (or listens for it) and acts on it. */
    private suspend fun goOn(said: String?, waitMs: Long) {
        if (said == null && !engaged) return
        if (said == null && live.ready) return liveTurn(null)
        var words = said ?: hear(waitMs)
        // "ừ", "cái đó" caught from the room is no request: listen on instead of answering it
        var skipped = 0
        while (words != null && filler(words) && skipped++ < MAX_FILLERS) words = hear(waitMs)
        if (words != null && filler(words)) words = null
        if (words != null) return take(words)
        rest()
        standBy()
    }

    /**
     * Vela's screen is still open but nobody is talking: it stays reachable without a touch. Shortly after a conversation
     * anything said counts; later only what begins by calling Vela, so a television cannot steer the phone.
     */
    private suspend fun standBy() {
        if (front) live.warm { screenUp }
        val since = SystemClock.uptimeMillis()
        while (standing && sheet == null) {
            // behind other apps an ear nobody uses for long is closed, so a forgotten one does not run all day
            val left = if (front) Long.MAX_VALUE else maxOf(since, departedAt) + AWAY_IDLE_MS - SystemClock.uptimeMillis()
            if (left <= 0) return off()
            if (onCall) { delay(CALL_CHECK_MS); continue }
            withTimeoutOrNull(left) { OpenEar.untilSomeoneSpeaks(pace::isFar, strict = { true }) } ?: continue
            val words = hear(AFTER_CUT_MS, midSentence = true) ?: continue
            val called = SpokenReply.addressed(words)
            if (called == null && filler(words) || called != null && called.isNotBlank() && filler(called)) continue
            // over another app the room's talk is not for Vela: it has to be called, or its bubble touched
            val fresh = front && SystemClock.uptimeMillis() - since < OPEN_FOR_ALL_MS && words.trim().contains(' ')
            if (called == null && !fresh) continue
            engaged = true
            if (called != null && called.isBlank()) return goOn(say(listOf(Spoken("Tôi nghe đây."))), FIRST_WAIT_MS)
            return take(called ?: words)
        }
        // over another app with a problem that only Vela's screen can show: the ear is not left open for nothing
        if (away) off()
    }

    /** Talks over the open line; what it cannot do itself goes on the way it would have without it. */
    private suspend fun liveTurn(words: String?, sound: ShortArray? = null) {
        awaitQuiet()
        // the captions are the live talk's now, not the last answer's
        from = Int.MAX_VALUE
        clock = null
        if (front) VelaEar.hold(app)
        when (val end = live.run(words, sound) { front || VelaEar.open && !app.playsSomething() }) {
            LiveEnd.Quiet -> { rest(); standBy() }
            is LiveEnd.Task -> ask(end.what)
            is LiveEnd.Read -> recite(end.what)
            is LiveEnd.Lost -> {
                live.code?.let { remark = "Vela chưa được ghép với máy chủ. Mã ghép: $it" }
                if (end.unheard != null) ask(end.unheard) else goOn(null, FIRST_WAIT_MS)
            }
        }
    }

    /** Reads a story or an article to its end, or until somebody has something to say; the place is kept for "đọc tiếp". */
    private suspend fun recite(r: Recital) {
        Log.i(TAG, "reading from sentence ${r.from} of ${r.parts.size}")
        for (i in r.from until r.parts.size) {
            ReadingStore.at(app, r, i)
            val said = say(listOf(Spoken(r.parts[i]))) ?: continue
            if (!isStop(said) && !filler(said)) return take(SpokenReply.addressed(said)?.ifBlank { null } ?: said)
            goOn(say(listOf(Spoken("Vâng, con dừng ở đây. Muốn nghe nữa thì bác nói đọc tiếp."))), NEXT_WAIT_MS)
            return
        }
        ReadingStore.over(app)
        goOn(say(listOf(Spoken("Hết rồi ạ."))), NEXT_WAIT_MS)
    }

    private fun rest() {
        engaged = false
        askedAt = 0L
        if (!stayOn) VelaEar.letGo(app)
    }

    private suspend fun take(text: String) {
        remark = null
        when {
            isStop(text) && (work.running || last?.status == ExchangeStatus.Working) -> halt()
            // several people, a television, half of Vela's own answer: written down as one long sentence it must not
            // become a task on somebody's phone
            text.trim().split(Regex("\\s+")).size > LONGEST_REQUEST && SpokenReply.addressed(text) == null -> {
                Log.i(TAG, "too long to be one request, ${text.length} chars")
                missed()
                goOn(say(listOf(Spoken("Vela nghe chưa rõ. Bác nói lại ngắn hơn nhé."))), NEXT_WAIT_MS)
            }
            else -> when (SpokenReply.command(text)) {
                ScreenCommand.Close -> {
                    app.reflex.tell("Vâng, tạm biệt. Khi cần cứ mở Vela nhé.")
                    stopAll(); clear()
                    stayOn = false
                    val leave = screen?.leave
                    rest()
                    leave?.invoke()
                }
                ScreenCommand.OpenSettings -> { rest(); if (!front) app.stage.openVela(); screen?.settings?.invoke() }
                // what the phone does by itself is quicker without the server, and what was typed has no sound to send it
                null -> {
                    val sound = turnSound
                    if (sound != null && live.ready && app.reflex.match(text).let { it == null || it is com.wangzan101.mika.core.reflex.ReflexIntent.LookHelp }) liveTurn(text, sound) else ask(text)
                }
            }
        }
    }

    /**
     * What a request really costs: Vela asked the person to say it again ([missed]), so the time runs from their first
     * try, not from the sentence that worked. Logged (tag VelaTurn) when the request finally goes through.
     */
    private var retries = 0
    private var firstTryAt = 0L

    private fun missed() {
        if (retries == 0) firstTryAt = SystemClock.uptimeMillis()
        retries++
    }

    private fun ask(text: String) {
        if (retries > 0) {
            Log.i("VelaTurn", "request after $retries re-ask(s), ${SystemClock.uptimeMillis() - firstTryAt} ms since the first try")
            retries = 0
        }
        val ready = check ?: return
        askedAt = SystemClock.uptimeMillis()
        lastAsked = text
        silenced = false
        val size = vm.ui.value.exchanges.size
        if (from > size) from = size
        if (front) VelaEar.hold(app)
        val stamp = clock
        clock = null
        stamp?.mark(Stage.Sent)
        vm.submitComposer(ready, text) {}
        stamp?.let { time(it, askedAt, size) }
        // silence after a request feels like not being heard; "Nói ít" waits longer and then says only "Vâng."
        scope.launch {
            val mark = askedAt
            val manner = style
            delay(VoiceManners.fillerAfterMs(manner))
            val ex = last
            val waited = SystemClock.uptimeMillis() - mark
            if (mark == askedAt && ex?.status == ExchangeStatus.Working && ex.draft.isNullOrBlank() && !work.running && !speaking && !listening &&
                VoiceManners.shouldSpeak(SpeechKind.Filler, manner, waited)) app.reflex.tell(VoiceManners.fillers(manner).random())
        }
    }

    /**
     * Follows the request sent at [mark] until Vela is first heard (or it ended silently, or another request came) and
     * logs how long each step took, once.
     */
    private fun time(stamp: TurnClock, mark: Long, before: Int) = scope.launch {
        var quietSince = 0L
        while (mark == askedAt && SystemClock.uptimeMillis() - mark < CLOCK_MS) {
            val ex = vm.ui.value.exchanges.let { l -> l.lastOrNull()?.takeIf { l.size > before } }
            if (!ex?.draft.isNullOrBlank()) stamp.mark(Stage.FirstText)
            app.reflex.handledAt.let { if (it >= mark) stamp.mark(Stage.Acted, it) }
            if (speaking) { stamp.mark(Stage.FirstSound); break }
            val now = SystemClock.uptimeMillis()
            if (ex != null && ex.status != ExchangeStatus.Working && !work.running) {
                if (quietSince == 0L) quietSince = now else if (now - quietSince > CLOCK_QUIET_MS) break
            }
            delay(CLOCK_BEAT_MS)
        }
        stamp.line()?.let { Log.i(TurnClock.TAG, it) }
    }

    private fun isStop(text: String) = SpokenReply.stops(text)

    /** Heard words that carry no request ([SpokenReply.isFiller]); a lone yes or no after Vela's yes/no question is kept. */
    private fun filler(words: String): Boolean =
        SpokenReply.isFiller(words, afterQuestion = SpokenReply.asksYesNo(lastSaid)).also { if (it) Log.i(TAG, "ignored filler, ${words.length} chars") }

    private suspend fun halt() {
        silenced = false
        stopAll()
        remark = "Đã dừng lại."
        app.reflex.tell("Vâng, tôi dừng rồi.")
        goOn(null, NEXT_WAIT_MS)
    }

    /**
     * While Vela thinks or works: hears "dừng lại" at any time. Other words count only when they are meant for Vela, so a
     * television or a visitor does not steer the phone. Only its own echo makes the ear rest a little: after other voices it
     * listens on at once, or "Vela ơi" said right after them would lose its beginning.
     */
    private suspend fun mind() {
        if (askedAt == 0L) return
        minding = currentCoroutineContext()[Job]
        minding()
    }

    private suspend fun minding() {
        var pause = 0L
        while (true) {
            delay(pause)
            while (!canListenHere) delay(500)
            fun saying() = work.line + " " + (last?.draft ?: "") + " " + lastSaid + " " + VoiceManners.allFillers.joinToString(" ")
            // over its own voice Vela stops only for words that are meant for it
            OpenEar.untilSomeoneSpeaks(
                pace::isFar,
                surely(::saying) { w -> isStop(w) || !SpokenReply.forVela(w, true, SystemClock.uptimeMillis() - askedAt, saying()).isNullOrBlank() || SpokenReply.addressed(w) != null },
                strict = { speaking },
            )
            val own = saying()
            val overVela = speaking
            if (overVela) { hush(); silenced = true }
            val words = hear(AFTER_CUT_MS, midSentence = true)
            if (yielding && (words == null || SpokenReply.addressed(words).isNullOrBlank() && !isStop(words))) return
            if (words == null || EchoGuard.isEcho(words, own)) { pause = (pause + 1_000L).coerceAtMost(MIND_REST_MS); continue }
            val forVela = SpokenReply.forVela(words, lastNear, SystemClock.uptimeMillis() - askedAt, own)
                // "ừ", "cái đó" while Vela works is someone in the room, not a new request
                ?.takeUnless { it.isNotBlank() && !isStop(it) && filler(it) }
            when {
                isStop(forVela ?: words) -> { halt(); return }
                !forVela.isNullOrBlank() -> { ask(forVela); pause = 0L; if (yielding) return }
                yielding -> { if (!forVela.isNullOrBlank()) ask(forVela); return }
                forVela != null -> { app.reflex.tell("Tôi nghe đây."); hear(NEXT_WAIT_MS)?.let { if (isStop(it)) { halt(); return } else ask(it) } }
                else -> pause = 0L
            }
        }
    }

    /** An answer has come: make sure it is heard, then listen for what comes next. */
    private suspend fun read(phase: Phase.Answered) {
        val ex = last ?: return
        val failed = ex.status as? ExchangeStatus.Failed
        val full = replyOf(ex).ifEmpty { failed?.let { failureText(it.reason) }.orEmpty() }
        // "Nói ít": a task that went well is told in a few words; the screen still shows all of it
        val short = if (failed == null) spokenTextOf(ex, vm.ui.value, style) else ""
        val words = if (short.isNotBlank() && short != (ex.status as? ExchangeStatus.Done)?.answer) plain(short) else full
        if (words.isNotEmpty()) lastSaid = words
        val quick = SystemClock.uptimeMillis() - app.reflex.lastSpokeAt < JUST_SPOKE_MS && speaking
        // the voice that was reading this answer was stopped for somebody who then asked for nothing: say it after all
        val again = silenced
        silenced = false
        val said = when {
            words.isEmpty() || askedAt == 0L -> null
            // the chosen voice reads answers by itself, beginning before they are complete
            !again && (quick || (app.hasVoice() && failed == null)) -> {
                withTimeoutOrNull(VOICE_STARTS_MS) { while (!speaking) delay(50) }
                val from = SystemClock.uptimeMillis()
                if (!cutShort(words) { while (speaking || vm.voice.value is VoicePlayback.Loading) delay(80) }) null
                // cut for nothing: the rest is said, beginning with the sentence that was interrupted
                else overheard(words) ?: say(SpokenRest.after(sentences(words), SystemClock.uptimeMillis() - from - AFTER_CUT_MS).map { Spoken(it) })
            }
            else -> say(sentences(words).map { Spoken(it) })
        }
        delay(TAIL_MS)
        goOn(said, NEXT_WAIT_MS)
    }

    /**
     * Over another app: says how a task ended and listens for what is next. Null when nothing more is wanted. [outcome] marks
     * [ending] as the result of a task that succeeded: in "Nói ít" it is shortened unless it answers what was asked.
     */
    suspend fun afterword(ending: String, outcome: Boolean = false): String? {
        val text = if (outcome) VoiceManners.spokenOutcome(ending, style, VoiceManners.isQuestion(request())) else ending
        lastSaid = text
        if (app.hasVoice()) withTimeoutOrNull(OWN_VOICE_MS) { while (!voicing) delay(50) }
        val said = if (voicing) { awaitQuiet(); null } else say(sentences(text).map { Spoken(it) })
        if (!engaged || !VelaEar.open) { rest(); return null }
        delay(TAIL_MS)
        var words = said ?: hear(NEXT_WAIT_MS)
        var skipped = 0
        while (words != null && !isStop(words) && filler(words) && skipped++ < MAX_FILLERS) words = hear(NEXT_WAIT_MS)
        if (words != null && !isStop(words) && filler(words)) words = null
        if (words == null || isStop(words) || SpokenReply.command(words) == ScreenCommand.Close || SpokenReply.consent(words) == Consent.No) { rest(); return null }
        return words
    }

    /** The person's last request: asked here, or else the last one in the conversation. */
    private fun request(): String = lastAsked.ifBlank { vm.ui.value.exchanges.lastOrNull { it.goal.isNotBlank() }?.goal.orEmpty() }

    /** Over another app: hands over a new request. Gives the answer, or null once a task has begun to show itself. */
    suspend fun askBehind(words: String): String? {
        val before = vm.ui.value.exchanges.size
        ask(words)
        return withTimeoutOrNull(BEHIND_MS) {
            while (true) {
                if (work.running || work.need != null) return@withTimeoutOrNull null
                val ex = vm.ui.value.exchanges.lastOrNull()?.takeIf { vm.ui.value.exchanges.size > before && it.status != ExchangeStatus.Working }
                if (ex != null) return@withTimeoutOrNull replyOf(ex).ifEmpty { "Tôi chưa làm được việc này." }
                delay(100)
            }
            @Suppress("UNREACHABLE_CODE") null
        }
    }

    // ---------- questions ----------

    private suspend fun askFor(need: VelaNeed, quietly: Boolean = false) {
        lean = null
        engaged = true
        hush()
        val confirm = need is VelaNeed.Confirm
        var said = if (quietly) null else say(questionOf(need), confirm)
        // given while the question was still being asked: worth asking back, not worth acting on
        var early = said != null
        var likely = false
        var silence = 0
        while (true) {
            if (said == null) {
                if (!canListenHere) return
                delay(TAIL_MS)
                early = false
                said = hear(ANSWER_WAIT_MS) { SpokenReply.consent(it) != Consent.Unclear && need is VelaNeed.Confirm }
            }
            val words = said
            said = null
            if (words == null) {
                if (sheet != null) return
                lean = null
                // on Vela's screen asked twice aloud, over other apps once; then a quiet ear until the person is ready
                if (silence++ == 0 && need !is VelaNeed.HandOver && front) said = say(reminderOf(need), confirm).also { early = it != null }
                else OpenEar.untilSomeoneSpeaks(pace::isFar, strict = { false })
                continue
            }
            silence = 0
            if (isStop(words) && need !is VelaNeed.Confirm) { halt(); return }
            if (need is VelaNeed.Confirm) {
                val means = SpokenReply.consent(words)
                // a "không" that Vela itself was just saying is no more certain than such a "đồng ý"
                val doubtful = early && EchoGuard.isEcho(words, questionOf(need).joinToString(" ") { it.text })
                when {
                    means == Consent.No && !doubtful -> { settle(need, false); return }
                    means == Consent.Yes && !early || (means == Consent.Yes || means == Consent.Likely) && likely -> { settle(need, true); return }
                    means == Consent.No -> {
                        likely = false
                        lean = Lean(yes = false, sure = false)
                        said = say(listOf(Spoken("Tôi nghe chưa kịp. Bác trả lời lại giúp tôi.")))
                        early = false
                    }
                    means != Consent.Unclear -> {
                        // nothing in this sentence can come back as a yes, so an answer spoken over it counts
                        likely = true
                        lean = Lean(yes = true, sure = false)
                        said = say(listOf(Spoken("Vậy tôi làm nhé?", true)))
                        early = false
                    }
                    else -> {
                        likely = false
                        lean = null
                        missed()
                        said = say(listOf(Spoken("Tôi chưa rõ.")) + reminderOf(need), true)
                        early = said != null
                    }
                }
                continue
            }
            if (reply(need, words, sure = !early)) return
        }
    }

    /** An answer to anything but a confirmation; false when it was not one. */
    private suspend fun reply(need: VelaNeed, words: String, sure: Boolean): Boolean {
        when {
            need is VelaNeed.Ask -> { lean = null; needs.answer(need, words) }
            need is VelaNeed.Confirm -> when (SpokenReply.consent(words)) {
                Consent.Yes -> if (sure) settle(need, true) else return false
                Consent.No -> settle(need, false)
                else -> return false
            }
            SpokenReply.goesOn(words) || SpokenReply.consent(words).let { it == Consent.Yes || it == Consent.Likely } -> settle(need, true)
            SpokenReply.consent(words) == Consent.No -> settle(need, false)
            else -> return false
        }
        return true
    }

    /** The chosen button fills while Vela says what it understood; only then is it done. */
    private suspend fun settle(need: VelaNeed, yes: Boolean) {
        try {
            lean = Lean(yes, sure = true)
            val words = when {
                need is VelaNeed.Confirm -> if (yes) "Vâng, tôi làm ngay." else "Vâng, tôi không làm nữa."
                yes -> "Vâng."
                else -> "Vâng, tôi bỏ qua."
            }
            scope.launch { app.reflex.tell(words) }
            delay(SETTLE_MS)
            if (work.need?.key == need.key) if (yes) needs.yes(need) else needs.no(need)
            delay(SETTLE_MS)
        } finally {
            lean = null
        }
    }

    private fun leaning(words: String): Lean? = when (SpokenReply.consent(words)) {
        Consent.Yes, Consent.Likely -> Lean(yes = true, sure = false)
        Consent.No -> Lean(yes = false, sure = false)
        Consent.Unclear -> null
    }

    internal companion object {
        private const val PACE = "pause_ms"
        private val APPS = listOf("Đồng hồ", "Máy tính", "Cài đặt", "Bản đồ", "Danh bạ", "Máy ảnh", "Tin nhắn", "Ghi chú")
        private const val MOST_APPS = 6
        private const val LOUD = "loudness"
        private const val MAX_MS = 60_000L
        private const val BEAT_MS = 40L
        private const val TAIL_MS = 260L
        private const val ROOM_MS = 500L
        private const val LONGEST_REQUEST = 30
        private const val QUIET_MS = 400L
        private const val LONGEST_ANSWER_MS = 120_000L
        private const val MIN_WAIT_MS = 700L
        private const val FIRST_WAIT_MS = 9_000L
        private const val NEXT_WAIT_MS = 7_000L
        private const val ANSWER_WAIT_MS = 9_000L
        private const val AFTER_CUT_MS = 1_800L
        private const val MORE_WAIT_MS = 3_200L
        /** Between "mở máy tính giùm tui" and the sum itself: a breath, not a search for words. */
        private const val SUM_WAIT_MS = 2_200L
        private const val MORE_PARTS = 3
        /** Longest wait for the second ear once the first has the words. */
        private const val SECOND_EAR_WAIT_MS = 700L
        /** Silence after which the second ear writes the sound so far down (as the first ear does, [ProviderSpeech.PEEK_AFTER_MS]). */
        private const val EAR2_PAUSE_MS = 340L
        /** A block the recorder marks as voice (its own threshold). */
        private const val VOICED = .25f
        private const val MAX_FILLERS = 3
        private const val TAG = "VelaTalk"
        private const val GRACE_MS = 650L
        private const val SHORT_TURN = 3
        private const val MAX_FALSE_CUTS = 2
        private const val OPEN_FOR_ALL_MS = 60_000L
        private const val MIND_REST_MS = 8_000L
        private const val FINISH_MS = 12_000L
        private const val VOICE_STARTS_MS = 2_500L
        private const val OWN_VOICE_MS = 900L
        private const val JUST_SPOKE_MS = 4_000L
        private const val NARRATE_WAIT_MS = 4_000L
        private const val NARRATE_GAP_MS = 500L
        private const val BEHIND_MS = 120_000L
        private const val CLOCK_MS = 30_000L
        private const val CLOCK_QUIET_MS = 3_000L
        private const val CLOCK_BEAT_MS = 30L
        private const val DEPART_SETTLE_MS = 1_200L
        private const val AWAY_IDLE_MS = 30 * 60_000L
        private const val CALL_CHECK_MS = 1_500L
        private const val AWAY_CHECK_MS = 2_000L
        const val SETTLE_MS = 640L
        private val GREETINGS = listOf("Tôi nghe đây.", "Vâng, tôi đây.", "Cần tôi giúp gì nào?")

        fun questionOf(need: VelaNeed): List<Spoken> = when (need) {
            is VelaNeed.Confirm -> listOf(Spoken(need.text.removeSuffix(ASK_CONSENT).trim())) + reminderOf(need)
            is VelaNeed.Ask -> sentences(need.text).map { Spoken(it) } +
                (if (need.options.isEmpty()) emptyList() else listOf(Spoken(need.options.take(4).joinToString(", hay ") + "?")))
            is VelaNeed.HandOver -> sentences(need.text).map { Spoken(it) }
            is VelaNeed.Resume -> sentences(need.text).map { Spoken(it) } + reminderOf(need)
        }

        fun reminderOf(need: VelaNeed): List<Spoken> = when (need) {
            is VelaNeed.Confirm -> listOf(Spoken("Nói đồng ý để tôi làm,", true), Spoken("hoặc nói không để bỏ qua.", false))
            is VelaNeed.Resume -> listOf(Spoken("Nói làm tiếp,", true), Spoken("hoặc nói thôi.", false))
            is VelaNeed.Ask -> listOf(Spoken(need.text))
            is VelaNeed.HandOver -> emptyList()
        }

        /** Pieces short enough that repeating one after an interruption is not tiresome. */
        fun sentences(text: String): List<String> {
            val out = ArrayList<String>()
            for (piece in text.split(Regex("(?<=[.!?…])\\s+|\\n+")).map { it.trim() }.filter { it.isNotEmpty() }) {
                if (out.isNotEmpty() && out.last().length < SHORT_PIECE) out[out.lastIndex] = out.last() + " " + piece else out += piece
            }
            return out
        }

        private const val SHORT_PIECE = 40

        /** Any words will do: nothing in particular is waited for. */
        private val ANYTHING: (String) -> Boolean = { true }
    }
}

/** The live line hears by itself; without it the phone needs a recogniser of its own. */
internal fun canHear(live: Boolean, own: SpeechEngineSpec): Boolean = live || own !is SpeechEngineSpec.Unavailable
