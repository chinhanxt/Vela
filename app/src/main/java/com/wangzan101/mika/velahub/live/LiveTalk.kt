package com.wangzan101.mika.velahub.live

import android.content.Context
import android.graphics.Bitmap
import android.media.AudioManager
import android.media.MediaRecorder
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.wangzan101.mika.BuildConfig
import com.wangzan101.mika.MikaApp
import com.wangzan101.mika.cap.phone.a11y.PhoneOcr
import com.wangzan101.mika.cap.phone.a11y.ScreenAccessibility
import com.wangzan101.mika.core.reflex.ReflexIntent
import com.wangzan101.mika.core.reflex.ReflexOutcome
import com.wangzan101.mika.core.reflex.live.EarlyStart
import com.wangzan101.mika.core.reflex.live.LiveAccess
import com.wangzan101.mika.core.reflex.live.LiveAction
import com.wangzan101.mika.core.reflex.live.LiveCommands
import com.wangzan101.mika.core.reflex.live.LiveEvent
import com.wangzan101.mika.core.reflex.live.LiveGain
import com.wangzan101.mika.core.reflex.live.LiveGate
import com.wangzan101.mika.core.reflex.live.LiveGrade
import com.wangzan101.mika.core.reflex.live.LiveKept
import com.wangzan101.mika.core.reflex.live.LiveLimits
import com.wangzan101.mika.core.reflex.live.LivePhantom
import com.wangzan101.mika.core.reflex.live.LiveProtocol
import com.wangzan101.mika.core.reflex.live.LiveScreen
import com.wangzan101.mika.core.reflex.live.LiveSight
import com.wangzan101.mika.core.reflex.live.LiveStep
import com.wangzan101.mika.core.reflex.live.LiveSteps
import com.wangzan101.mika.core.reflex.live.LiveTurn
import com.wangzan101.mika.core.reflex.live.LiveTurnRecord
import com.wangzan101.mika.core.reflex.live.Mark
import com.wangzan101.mika.core.reflex.live.Nearest
import com.wangzan101.mika.core.reflex.live.Ran
import com.wangzan101.mika.core.reflex.live.Recital
import com.wangzan101.mika.core.reflex.live.SendPause
import com.wangzan101.mika.core.safety.gate.IrrevAction
import com.wangzan101.mika.diag.TroubleLog
import com.wangzan101.mika.diag.TroubleRules
import com.wangzan101.mika.reflex.EverydayActions
import com.wangzan101.mika.reflex.VietnameseAppCatalog
import com.wangzan101.mika.velahub.HabitStore
import com.wangzan101.mika.velahub.LocalVnScamDetector
import com.wangzan101.mika.velahub.RiskLevel
import com.wangzan101.mika.velahub.callscam.OpenPageRules
import com.wangzan101.mika.velahub.callscam.OpenPageWatch
import com.wangzan101.mika.velahub.look.ui.LookActivity
import com.wangzan101.mika.velahub.meds.LunarDayAlarms
import com.wangzan101.mika.velahub.meds.PressureStore
import com.wangzan101.mika.velahub.orb.SpokenReply
import com.wangzan101.mika.velahub.read.ReadingStore
import com.wangzan101.mika.velahub.sos.EmergencyContacts
import com.wangzan101.mika.velahub.sos.SosContact
import com.wangzan101.mika.voice.DemoFeed
import com.wangzan101.mika.voice.PcmRecorder
import com.wangzan101.mika.voice.SecondEar
import com.wangzan101.mika.voice.Wav
import com.wangzan101.mika.voice.turn.EchoGuard
import com.wangzan101.mika.voice.turn.SmartTurn
import com.wangzan101.mika.voice.turn.SpeakingPace
import java.io.IOException
import java.util.concurrent.Executors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

internal enum class LivePhase { Listening, Thinking, Speaking }

/** What the screen shows of a live talk. */
internal data class LiveView(val phase: LivePhase, val heard: String = "", val reply: String = "", /** Shown but not spoken: the seconds before a message goes. */ val note: String = "")

/** Why a live talk is over. */
internal sealed interface LiveEnd {
    /** Nobody said anything more, or they said goodbye. */
    data object Quiet : LiveEnd
    /** Work of several steps for Vela's own agent. */
    data class Task(val what: String) : LiveEnd
    /** No line to the server ([unheard]: words it never got). */
    data class Lost(val unheard: String?) : LiveEnd
    /** Something long for the phone's own voice to read out. */
    data class Read(val what: Recital) : LiveEnd
}

/**
 * A talk with a voice server over one open line: the server hears, thinks and speaks, this phone does what is asked
 * ([LiveCommands]). The microphone is only open between being called and falling silent; before that and after it Vela's own
 * ear on the phone waits for "Vela ơi" and nothing leaves the phone. Main thread, except the sound.
 */
internal class LiveTalk(private val app: MikaApp, private val pace: SpeakingPace) {
    val settings = LiveSettings(app)

    var view by mutableStateOf<LiveView?>(null)
        private set
    /** Set while the server does not know this phone yet: to be entered in its console. */
    var code by mutableStateOf<String?>(null)
        private set
    @Volatile var level = 0f
        private set

    val speaking get() = view?.phase == LivePhase.Speaking
    val listening get() = view?.phase == LivePhase.Listening
    val active get() = view != null

    /** The camera is open for this talk ("nhìn giúp"): leaving Vela's first screen for it is no goodbye. */
    @Volatile var looking = false
        private set

    /** After a lost line the phone's own way is used for a while instead of making the person wait again. */
    private var notBefore = 0L
    private var tapped = false
    private val hands = LiveHands(app)
    private var talking: Talk? = null
    private val notes = LiveNotes(app)
    private val background = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** A line opened before anybody spoke, for the next talk. The server hangs up on a silent one after about a minute. */
    private var spare: LiveLink? = null
    private var coming: Deferred<Result<LiveLink>>? = null
    private var warming: Job? = null

    init { SecondEar.spared = { ready } }

    val ready: Boolean get() = settings.on && SystemClock.elapsedRealtime() >= notBefore && online()

    private fun online(): Boolean {
        val net = app.getSystemService(ConnectivityManager::class.java) ?: return false
        return net.getNetworkCapabilities(net.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
    }

    /** Has the server say whether this phone may talk to it; [code] is set when it still has to be entered there. */
    suspend fun check(): Boolean = runCatching {
        when (val a = LiveLink.access(settings.server, settings.device, settings.client, BuildConfig.VERSION_NAME)) {
            is LiveAccess.Ready -> { settings.access = a; code = null; notBefore = 0; true }
            is LiveAccess.NeedsCode -> { code = a.code; false }
            LiveAccess.Unusable -> false
        }
    }.onFailure { if (it is CancellationException) throw it; Log.w(TAG, "server not reached: ${it.javaClass.simpleName} ${it.message}") }.getOrDefault(false)

    /** Another server: what the old one said no longer holds. */
    fun changed() { settings.access = null; code = null; notBefore = 0; cool() }

    /**
     * Vela's screen is in front and somebody may speak any moment: a line is kept open for them, renewed when the server
     * hangs up, for a few minutes at most ([wanted] false ends it sooner).
     */
    fun warm(wanted: () -> Boolean) {
        if (warming?.isActive == true || !ready) return
        // the first answer of the judge of sentences takes a second, the following ones a fifth of that
        background.launch(Dispatchers.Default) { runCatching { SmartTurn.open()?.use { it.endChance(ShortArray(LiveProtocol.IN_RATE)) } } }
        warming = background.launch {
            repeat(RENEWALS) {
                while (active) delay(WARM_LOOK_MS)
                if (!wanted() || !ready) return@launch
                if (spare?.closed != false) {
                    val t0 = SystemClock.uptimeMillis()
                    val next = async { runCatching { connect() } }
                    coming = next
                    val got = next.await()
                    // somebody may have begun to talk while it was being opened and taken it over
                    if (coming === next) { coming = null; spare = got.getOrNull() }
                    got.exceptionOrNull()?.let { Log.i(TAG, "no spare line: ${it.message}"); return@launch }
                    Log.i(TAG, "spare line ready after ${SystemClock.uptimeMillis() - t0} ms")
                }
                while (active || spare?.closed == false && wanted()) delay(WARM_LOOK_MS)
                if (!wanted()) { cool(); return@launch }
            }
        }
    }

    private fun cool() { spare?.let { runCatching { it.close() } }; spare = null }

    /** The orb was tapped: while Vela speaks it falls silent and listens, while it listens what was said so far is the turn. */
    fun tap() { tapped = true }

    /** The person wants it to stop: whatever a command is doing ends here, and the server hears [why] instead of a result. */
    fun halt(why: String) { talking?.halt(why) }

    /** For the test hooks: a row of steps as if the server had asked for it. */
    internal suspend fun tryOut(steps: String, heard: String): String =
        LiveSteps.parse(steps)?.let { hands.go(it, Consent(heard, "")).run { (if (failed) "NOT " else "") + told } } ?: "not understood"

    private suspend fun connect(): LiveLink {
        val s = settings
        val known = s.access
        if (known != null) try {
            return LiveLink.open(known, s.device, s.client)
        } catch (e: TimeoutCancellationException) {
            s.access = null
        } catch (e: IOException) {
            s.access = null
        }
        when (val a = LiveLink.access(s.server, s.device, s.client, BuildConfig.VERSION_NAME)) {
            is LiveAccess.Ready -> { s.access = a; code = null; return LiveLink.open(a, s.device, s.client) }
            is LiveAccess.NeedsCode -> { code = a.code; Log.i(TAG, "this phone must be entered in the server's console first"); throw IOException("needs code") }
            LiveAccess.Unusable -> throw IOException("no usable answer")
        }
    }

    /** The line for a talk that begins now. */
    private suspend fun line(): LiveLink {
        spare?.takeIf { !it.closed }?.let { spare = null; return it }
        coming?.let { c -> coming = null; c.await().getOrNull()?.takeIf { !it.closed }?.let { return it } }
        return connect()
    }

    /**
     * Talks until it is over. [first]: what was already said to Vela's own ear ("Vela ơi, mở cải lương") and its [sound], which
     * the server hears for itself; without them Vela listens at once, and
     * what is said while the line is still being opened is kept and sent after. [stay]: whether it makes sense to go on
     * listening after an answer.
     */
    suspend fun run(first: String?, sound: ShortArray?, stay: () -> Boolean): LiveEnd {
        tapped = false
        SecondEar.letGo()
        view = LiveView(if (first == null) LivePhase.Listening else LivePhase.Thinking, first.orEmpty())
        val ear = Executors.newSingleThreadExecutor { Thread(it, "vela-live-ear") }.asCoroutineDispatcher()
        val voice = Executors.newSingleThreadExecutor { Thread(it, "vela-live-voice") }.asCoroutineDispatcher()
        try {
            return coroutineScope { Talk(this, sound, stay, ear, voice).also { talking = it }.run().also { coroutineContext.cancelAll() } }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "line lost: ${e.message}")
            settings.access = null
            notBefore = SystemClock.elapsedRealtime() + if (code != null) CODE_BACK_MS else BACK_MS
            return LiveEnd.Lost(first)
        } finally {
            talking = null
            view = null
            looking = false
            level = 0f
            ear.close()
            voice.close()
        }
    }

    private fun kotlin.coroutines.CoroutineContext.cancelAll() = this[Job]?.children?.forEach { it.cancel() }

    private inner class Talk(private val scope: CoroutineScope, sound: ShortArray?, private val stay: () -> Boolean, private val ear: CoroutineDispatcher, private val voice: CoroutineDispatcher) {
        private val mic = PcmRecorder(streaming = true, unbounded = true, inputSource = MediaRecorder.AudioSource.VOICE_COMMUNICATION, chunkMs = LiveProtocol.FRAME_MS)
        private val opened: Deferred<LiveLink> = scope.async { line() }
        private var link: LiveLink? = null
        private var player: OpusIn? = null
        /** Sound is meant for the server right now. */
        @Volatile private var sending = true
        private val waiting = ArrayDeque<ShortArray>().apply {
            val n = LiveProtocol.IN_RATE * LiveProtocol.FRAME_MS / 1_000
            sound?.let { s -> for (i in s.indices step n) addLast(s.copyOfRange(i, minOf(i + n, s.size))) }
        }
        /** What was said before the line was open is a whole sentence already ([sound]): the server need not wait for more of it. */
        private var whole = sound != null
        private var lastVoice = SystemClock.uptimeMillis()
        private var answered = false
        private var awaits = false
        /** A command came since the person last spoke. */
        private var called = false
        private var end: LiveEnd? = null
        private var task: String? = null
        private var taskAt = 0L
        private var listeningFrom = SystemClock.uptimeMillis()
        private var rest = false
        private var busy = 0
        private var spokeAt = 0L
        private val began = SystemClock.uptimeMillis()
        private val gain = LiveGain(settings.gainDb.toDouble())
        /** What Vela said before the person's last words: a "vâng" only counts as the answer to a question. */
        private var asked = ""
        private var turn: LiveTurn? = null
        /** The sentence being listened to has begun ([hearing]); false starts a new one. */
        @Volatile private var listened = false
        /** The last turn was heard and written down on this phone already. */
        private var vouched = false
        /** Vela is answering a sentence nobody said: none of it is shown or heard. */
        private var deaf = false
        /** When the server was told the turn is over, until it says what it heard; 0 while it listens. */
        @Volatile private var closedAt = 0L
        /** The commands of one sentence, one after another: two hands on one screen would only get in each other's way. */
        private val oneByOne = Mutex()

        suspend fun run(): LiveEnd {
            try {
                if (!mic.start()) throw IOException("no microphone")
                val ears = scope.launch(ear) { hearing() }
                val line = opened.await()
                Log.i(TAG, "line there after ${SystemClock.uptimeMillis() - began} ms")
                player = withContext(voice) { OpusIn(line.rate) }
                Log.i(TAG, "listening from ${SystemClock.uptimeMillis() - began} ms on")
                line.send(LiveProtocol.listen(line.session))
                link = line
                val told = scope.launch { listenToServer(line) }
                DemoFeed.log("live listening")
                while (end == null && scope.isActive) {
                    delay(BEAT_MS)
                    if (told.isCompleted && end == null) end = if (answered || task != null) over() else throw IOException("line closed")
                    if (!ears.isActive && end == null) throw IOException("microphone closed")
                    if (tapped) { tapped = false; cut() }
                    // a cough: nothing was written down, and the server only listens again when it is told to
                    if (closedAt != 0L && view?.phase == LivePhase.Listening && SystemClock.uptimeMillis() - closedAt > NOTHING_MS) { closedAt = 0L; listened = false; line.send(LiveProtocol.listen(line.session)) }
                    val quiet = SystemClock.uptimeMillis() - lastVoice
                    if (view?.phase == LivePhase.Listening && quiet > (if (app.foreground.visible.value) FRONT_MS else if (answered) NEXT_MS else FIRST_MS)) end = LiveEnd.Quiet
                    // a television keeps the ear busy without ever being understood
                    if (view?.phase == LivePhase.Listening && SystemClock.uptimeMillis() - listeningFrom > LISTEN_MS) end = LiveEnd.Quiet
                    if (task != null && view?.phase != LivePhase.Speaking && SystemClock.uptimeMillis() - taskAt > TASK_MS) end = over()
                    if (end == null && view?.phase == LivePhase.Thinking && busy == 0 && quiet > STUCK_MS) throw IOException("no answer")
                }
                return end!!
            } finally {
                withContext(NonCancellable) {
                    mic.cancel()
                    opened.cancel()
                    runCatching { link?.close() }
                    withContext(voice) { runCatching { player?.close() } }
                }
            }
        }

        private fun over(): LiveEnd = task?.let { LiveEnd.Task(it) } ?: reading?.let { LiveEnd.Read(it) } ?: LiveEnd.Quiet
        private var reading: Recital? = null

        private val limits = LiveLimits()
        private val ran = ArrayList<Ran>()
        /** How long the person waited for the first sound of this answer. */
        private var waited = 0L

        /** The turn that is over, marked in the background: nobody waits for it, and nothing leaves the phone ([LiveGrade]). */
        private fun grade(next: String?) {
            val v = view ?: return
            if (v.heard.isBlank() || v.reply.isBlank()) return
            val r = LiveTurnRecord(v.heard, v.reply, ran.toList(), next, waited)
            background.launch(Dispatchers.Default) {
                val g = LiveGrade.of(r)
                Log.i(TAG, "turn marked ${g.mark}${if (g.why.isEmpty()) "" else ": ${g.why}"}")
                if (g.mark != Mark.Good) TroubleLog.add(app, "cham", r.ran.joinToString(", ") { it.name }.ifEmpty { "trả lời" }, g.why)
            }
        }

        /** Every block of the microphone, for as long as the talk lasts: sent, kept until the line is open, or watched for somebody cutting in. */
        private suspend fun hearing() {
            var packets = 0
            var bytes = 0
            var blocks = 0
            OpusOut().use { out ->
                val lately = ArrayDeque<ShortArray>()
                var voiced = 0
                var look: Deferred<Boolean>? = null
                val gate = LiveGate()
                // what is said while Vela thinks or works ([LiveMind])
                var fresh = 0
                var hushed = 0
                var over: Deferred<String>? = null
                // the sentence read along, for an app that can be opened before it ends ([EarlyStart])
                val quick = SecondEar.quick(app)
                var along: Deferred<String>? = null
                var alongAt = 0
                var alongPaused = false
                var alongOver = quick == null
                turn = LiveTurn({ (pace.pauseMs * 1.15f).toInt().coerceIn(450, 1_100) }, { pace.pausedFor(it.toLong()) })
                val smart = if (SmartTurn.enabled) SmartTurn.open() else null
                val sentence = ArrayDeque<ShortArray>()
                var done = false
                try { for (raw in mic.chunks) {
                    level = if (sending) mic.level.value else 0f
                    // without the voice detector (another kind of phone) plain loudness has to do
                    val voiceNow = mic.voice.let { if (it >= 0f) it >= VOICED else mic.level.value > LOUD }
                    // over Vela's own voice the room is judged as it is: turned up, the loudspeaker would pass for a person
                    val block = if (sending) gain.louder(raw, mic.voice) else raw
                    if (sending) {
                        if (++blocks % 250 == 0) Log.i(TAG, "sent $packets packets, $bytes bytes, of $blocks blocks, turned up ${gain.gainDb.toInt()} dB")
                        if (voiceNow) lastVoice = SystemClock.uptimeMillis()
                        lately.clear(); voiced = 0
                        // a suspicion from before belongs to the sentence that was cut, not to the next one
                        look?.cancel(); look = null
                        val turn = turn!!
                        if (!listened) {
                            listened = true; done = false; sentence.clear()
                            // said over Vela's work or voice: part of this sentence, and perhaps all of it
                            turn.begin(carried * LiveProtocol.FRAME_MS)
                            if (carried > 0) sentence.addAll(waiting)
                            carried = 0
                            along = null; alongAt = 0; alongPaused = false; alongOver = quick == null
                        }
                        sentence.addLast(block)
                        if (sentence.size > SENTENCE_BLOCKS) sentence.removeFirst()
                        gate.pass(block, mic.voice).forEach(waiting::addLast)
                        val next = turn.block(voiceNow)
                        if (!alongOver) {
                            along?.takeIf { it.isCompleted }?.let { l ->
                                along = null
                                val words = runCatching { l.await() }.getOrDefault("")
                                val pkg = EarlyStart.app(words, alongPaused) { VietnameseAppCatalog.exactly(app, it) }
                                if (pkg != null || !EarlyStart.mayBe(words)) alongOver = true
                                if (pkg != null) background.launch { if (hands.early(pkg)) { Log.i(TAG, "early: app opened ${turn.spoken} ms into the sentence"); DemoFeed.log("live early $pkg") } }
                            }
                            if (turn.spoken > ALONG_MOST_MS) alongOver = true
                            else if (along == null && !alongOver && (turn.spoken - alongAt >= ALONG_MS || next == LiveTurn.Next.Ask)) {
                                alongAt = turn.spoken
                                alongPaused = next == LiveTurn.Next.Ask
                                val pcm = joined(sentence)
                                along = scope.async(Dispatchers.Default) { quick!!(pcm) }
                            }
                        }
                        when (next) {
                            LiveTurn.Next.Ask -> if (smart != null) {
                                val of = turn.pause
                                val pcm = joined(sentence)
                                scope.launch(ear) {
                                    val t0 = SystemClock.uptimeMillis()
                                    val chance = withContext(Dispatchers.Default) { runCatching { smart.endChance(pcm) }.getOrDefault(0f) }
                                    Log.i(TAG, "finished? ${"%.2f".format(chance)} in ${SystemClock.uptimeMillis() - t0} ms")
                                    turn.judged(of, chance)
                                }
                            }
                            LiveTurn.Next.Over -> done = true
                            LiveTurn.Next.Go -> Unit
                        }
                        val line = link
                        // kept until the line is open
                        if (line == null) { while (waiting.size > KEEP_BLOCKS) waiting.removeFirst(); continue }
                        val send = { p: ByteArray -> packets++; bytes += p.size; line.sound(p) }
                        while (waiting.isNotEmpty()) out.packets(waiting.removeFirst(), send)
                        if (whole || done) { if (whole) vouched = true; over(line, if (whole) "whole" else "finished"); whole = false; done = false }
                        continue
                    }
                    listened = false
                    lately.addLast(block)
                    if (lately.size > LATELY_BLOCKS) lately.removeFirst()
                    if (view?.phase == LivePhase.Thinking && quick != null) {
                        over?.takeIf { it.isCompleted }?.let { l ->
                            over = null
                            val words = runCatching { l.await() }.getOrDefault("")
                            val means = mind.words(words)
                            Log.i(TAG, "over Vela's work: ${words.length} chars, $means")
                            if (means == LiveMind.Do.Drop) {
                                // the whole sentence goes to the server as the next one, and only then does anything new begin
                                carried = voicedLately.count { it }
                                waiting.clear(); waiting.addAll(lately)
                                fresh = 0
                                withContext(Dispatchers.Main.immediate) { drop() }
                            }
                        }
                        mind.heard(voiceNow)
                        voicedLately.addLast(voiceNow)
                        if (voicedLately.size > LATELY_BLOCKS) voicedLately.removeFirst()
                        if (voiceNow) { fresh++; hushed = 0 } else hushed++
                        if (fresh >= HOLD_BLOCKS) mind.voice()
                        if (over == null && (fresh >= CUT_BLOCKS || fresh >= HOLD_BLOCKS && hushed == HUSH_BLOCKS)) {
                            fresh = 0
                            val pcm = joined(lately)
                            over = scope.async(Dispatchers.Default) { quick(pcm) }
                        }
                        if (hushed > LATELY_BLOCKS / 4) fresh = 0
                        voiced = 0
                        continue
                    }
                    fresh = 0; voicedLately.clear()
                    if (view?.phase != LivePhase.Speaking) { voiced = 0; continue }
                    voiced = if (voiceNow) voiced + 1 else (voiced - 1).coerceAtLeast(0)
                    look?.takeIf { it.isCompleted }?.let { l ->
                        look = null
                        if (runCatching { l.await() }.getOrDefault(false)) {
                            // their first words were said over Vela: they go in front of the rest
                            waiting.addAll(lately)
                            carried = CUT_BLOCKS
                            vouched = true
                            withContext(Dispatchers.Main.immediate) { cut() }
                        }
                    }
                    if (voiced >= CUT_BLOCKS && look == null) { voiced = 0; look = person(lately.toList()) }
                } } finally { smart?.close() }
            }
        }

        private val mind = LiveMind(SystemClock::uptimeMillis)
        private val voicedLately = ArrayDeque<Boolean>()
        /** Blocks of voice already heard of the sentence that is about to be listened to. One thread, with [hearing]. */
        private var carried = 0
        private var dropped = false

        init { hands.gate = { while (mind.tick() == LiveMind.Do.Hold) delay(BEAT_MS) } }

        /** "Dừng lại", "à không…" while Vela thinks or works: everything stops, and it listens to the rest of what they say. */
        private fun drop() {
            val line = link ?: return
            halt("Người dùng vừa bảo dừng hoặc đổi ý. Đã dừng, phần còn lại chưa làm.")
            line.send(LiveProtocol.abort(line.session))
            DemoFeed.log("live dropped")
            dropped = true
            view = view?.copy(phase = LivePhase.Listening, heard = "", reply = "")
            task = null
            reading = null
            line.send(LiveProtocol.listen(line.session))
            lastVoice = SystemClock.uptimeMillis()
            listeningFrom = lastVoice
            listened = false
            sending = true
        }

        private fun over(line: LiveLink, why: String) {
            Log.i(TAG, "turn over ($why) ${SystemClock.uptimeMillis() - lastVoice} ms after the last voice")
            line.send(LiveProtocol.stopListening(line.session))
            closedAt = SystemClock.uptimeMillis()
        }

        private fun joined(blocks: Collection<ShortArray>) = ShortArray(blocks.sumOf { it.size }).also { all -> var i = 0; blocks.forEach { it.copyInto(all, i); i += it.size } }

        /** Whether these last moments hold a person's words and not Vela's own from the loudspeaker. */
        private fun person(blocks: List<ShortArray>): Deferred<Boolean>? {
            val read = SecondEar.quick(app) ?: return null
            val own = view?.reply.orEmpty()
            // while its hands work only words meant for Vela count: a television must not take a job out of them
            val working = busy > 0
            if (working) mind.voice()
            val pcm = joined(blocks)
            return scope.async(Dispatchers.Default) {
                val words = read(pcm)
                (EchoGuard.personSpoke(words, own) { SpokenReply.stops(it) || SpokenReply.corrects(it) || SpokenReply.addressed(it) != null } && (!working || mind.over(words) == LiveMind.Do.Drop)).also { Log.i(TAG, "over Vela's voice: ${words.length} chars, ${if (it) "a person" else "not a person"}") }
            }
        }

        private suspend fun listenToServer(line: LiveLink) {
            for (n in line.news) when (n) {
                is LiveNews.Voice -> if (!deaf && view?.phase == LivePhase.Speaking) {
                    if (spokeAt == 0L) { spokeAt = SystemClock.uptimeMillis(); waited = spokeAt - lastVoice; Log.i(TAG, "first sound ${spokeAt - lastVoice} ms after the last voice") }
                    withContext(voice) { player?.write(n.packet) }
                }
                is LiveNews.Said -> said(line, n.event)
            }
        }

        private suspend fun said(line: LiveLink, e: LiveEvent) {
            if (e is LiveEvent.Heard) { closedAt = 0L; dropped = false }
            // what the server still had to say to the request that was taken back
            if (dropped) when (e) {
                is LiveEvent.Call -> { line.send(LiveProtocol.result(line.session, e.id, "Người dùng đã đổi ý. Đừng làm việc này.", true)); return }
                LiveEvent.SpeakStart, is LiveEvent.Sentence, LiveEvent.SpeakStop -> return
                else -> Unit
            }
            when (e) {
                is LiveEvent.Heard -> if (LivePhantom.isOne(e.text, turn?.spoken?.takeIf { !vouched && mic.voice >= 0f })) {
                    Log.i(TAG, "nobody said that: ${e.text.length} chars out of ${turn?.spoken} ms of voice")
                    DemoFeed.log("live phantom «${e.text}»")
                    deaf = true
                    line.send(LiveProtocol.abort(line.session))
                    listenAgain(line)
                } else {
                    // "khoan" that only the server heard, while something is still being done or counted down
                    if (busy > 0 && (SpokenReply.stops(e.text) || SpokenReply.corrects(e.text))) halt("Người dùng bảo dừng, việc này chưa làm xong.")
                    grade(e.text)
                    limits.begin()
                    ran.clear()
                    waited = 0L
                    deaf = false
                    vouched = false
                    answered = true
                    called = false
                    asked = view?.reply.orEmpty()
                    // it was understood like this: a good start for the next talk
                    settings.gainDb = gain.gainDb.toFloat()
                    sending = false
                    spokeAt = 0L
                    Log.i(TAG, "heard ${e.text.length} chars ${SystemClock.uptimeMillis() - lastVoice} ms after the last voice")
                    DemoFeed.log("live heard «${e.text}»")
                    view = LiveView(LivePhase.Thinking, e.text)
                }
                LiveEvent.SpeakStart -> if (!deaf) { sending = false; view = view?.copy(phase = LivePhase.Speaking) }
                is LiveEvent.Sentence -> if (!deaf) view = view?.let { it.copy(reply = (it.reply + " " + e.text).trim()) }
                LiveEvent.SpeakStop -> if (deaf) { deaf = false; line.send(LiveProtocol.listen(line.session)) } else {
                    withContext(voice) { player?.ended() }
                    val until = SystemClock.uptimeMillis() + LONGEST_MS
                    while ((player?.left ?: 0) > 30 && SystemClock.uptimeMillis() < until && view?.phase == LivePhase.Speaking) delay(BEAT_MS)
                    view?.reply?.takeIf { it.isNotBlank() }?.let { DemoFeed.log("live said «$it»") }
                    keep()
                    if (view?.phase != LivePhase.Speaking) return
                    when {
                        task != null || rest || reading != null -> end = over()
                        !stay() && !awaits -> end = LiveEnd.Quiet
                        else -> { delay(ROOM_MS); listenAgain(line) }
                    }
                    if (end != null) grade(null)
                    awaits = false
                }
                is LiveEvent.Call -> if (deaf) line.send(LiveProtocol.result(line.session, e.id, "Không ai nói câu đó. Đừng làm gì.", true)) else {
                    called = true
                    busy++
                    acts.removeAll { !it.second.isActive }
                    acts += e to scope.launch { oneByOne.withLock { act(line, e) } }.also { it.invokeOnCompletion { busy-- } }
                }
                LiveEvent.Goodbye -> end = over()
                is LiveEvent.Trouble -> { Log.w(TAG, "the server says: ${e.why}"); if (view?.phase != LivePhase.Speaking) line.close() }
                is LiveEvent.Hello, is LiveEvent.Ask -> Unit
            }
        }

        /** A medicine or a reminder that was only promised is done after all ([LiveKept]). */
        private suspend fun keep() {
            val v = view ?: return
            if (called || v.heard.isBlank()) return
            val i = LiveKept.forgotten(v.heard, v.reply) ?: return
            called = true
            val done = simple(i)
            Log.i(TAG, "only promised, done by the phone: ${i.javaClass.simpleName} ${if (done.failed) "refused" else "done"}")
            DemoFeed.log("live kept ${i.javaClass.simpleName} -> ${done.told}")
        }

        private fun listenAgain(line: LiveLink) {
            line.send(LiveProtocol.listen(line.session))
            lastVoice = SystemClock.uptimeMillis()
            listeningFrom = lastVoice
            listened = false
            view = view?.copy(phase = LivePhase.Listening)
            sending = true
        }

        /** Vela stops talking and hears the person out; while it is already listening, their turn is over. */
        private suspend fun cut() {
            val line = link ?: return
            when (view?.phase) {
                LivePhase.Speaking -> {
                    keep()
                    // still at work while it spoke: the person has the word now
                    if (busy > 0) halt("Người dùng vừa ngắt lời. Đã dừng, phần còn lại chưa làm.")
                    line.send(LiveProtocol.abort(line.session))
                    view = view?.copy(phase = LivePhase.Listening, heard = "", reply = "")
                    withContext(voice) { player?.flush() }
                    line.send(LiveProtocol.listen(line.session))
                    lastVoice = SystemClock.uptimeMillis()
                    listeningFrom = lastVoice
                    sending = true
                }
                LivePhase.Listening -> over(line, "tapped")
                else -> Unit
            }
        }

        /** Whom the message waiting to be sent is for, as far as a test has to know. */
        private var drafted: String? = null

        /** While filming or testing ([DemoFeed]) nobody is really rung or written to. */
        private fun rehearsed(i: ReflexIntent): ReflexOutcome? {
            if (!DemoFeed.on) return null
            DemoFeed.real?.let { one ->
                val to = when (i) {
                    is ReflexIntent.ZaloSend -> i.target.also { drafted = it }
                    is ReflexIntent.ZaloChat -> i.target
                    is ReflexIntent.CallFamily -> i.who
                    ReflexIntent.SendDraft -> drafted
                    else -> null
                }
                if (to == one) return null
            }
            val what = when (i) {
                is ReflexIntent.CallFamily, is ReflexIntent.QuickCall, is ReflexIntent.Emergency -> "Đang gọi."
                is ReflexIntent.ZaloChat -> if (i.call) "Đang gọi Zalo cho ${i.target}." else return null
                is ReflexIntent.ZaloSend -> "Đã viết cho ${i.target}: ${i.body}. Hỏi người dùng có gửi không."
                ReflexIntent.SendDraft -> "Đã gửi."
                else -> return null
            }
            DemoFeed.log("rehearsed ${i.javaClass.simpleName}")
            return ReflexOutcome.Handled(what, actionTag = "rehearsal")
        }

        /** "con gái" becomes the person entered as family; when that could be several, the person is asked. */
        private fun named(a: LiveAction): LiveAction {
            val i = (a as? LiveAction.Do)?.intent ?: return a
            val said = when (i) {
                is ReflexIntent.CallFamily -> i.who
                is ReflexIntent.ZaloSend -> i.target
                is ReflexIntent.ZaloRead -> i.target
                is ReflexIntent.ZaloChat -> i.target
                else -> null
            } ?: return a
            val family = EmergencyContacts.effective(app)
            val who = LiveCommands.relative(said, family.map { it.name }) ?: return repaired(a, i, said, family)
            val person = family.firstOrNull { it.name == who }
                ?: return LiveAction.Refuse(if (family.isEmpty()) "Chưa có ai trong danh sách người nhà. Nhờ con cháu thêm trong Cài đặt." else "Chưa biết $said là ai: ${family.joinToString { it.name }}. Hỏi người dùng.")
            val zalo = person.zaloName.ifBlank { person.name }
            return a.copy(intent = when (i) {
                is ReflexIntent.CallFamily -> i.copy(who = person.name)
                is ReflexIntent.ZaloSend -> i.copy(target = zalo)
                is ReflexIntent.ZaloRead -> i.copy(target = zalo)
                is ReflexIntent.ZaloChat -> i.copy(target = zalo)
                else -> i
            })
        }

        /** The commands not finished yet. */
        private val acts = ArrayList<Pair<LiveEvent.Call, Job>>()

        fun halt(why: String) {
            hands.rest()
            val line = link ?: return
            acts.filter { it.second.isActive }.forEach { (call, job) ->
                job.cancel()
                Log.i(TAG, "command ${call.name} stopped by the person")
                DemoFeed.log("live ${call.name} STOPPED")
                line.send(LiveProtocol.result(line.session, call.id, why, true))
            }
            acts.clear()
        }

        /**
         * A name the server's ear got slightly wrong. One that differs only in its accents is put right; a call to somebody
         * who is merely called something like it is asked about first. For a message Zalo's own friends count too, and it is
         * read back anyway, so there only the family's names are put right.
         */
        private fun repaired(a: LiveAction.Do, i: ReflexIntent, said: String, family: List<SosContact>): LiveAction {
            val call = i is ReflexIntent.CallFamily
            val names = family.flatMap { listOf(it.name, it.zaloName) }.filter(String::isNotBlank)
            val hit = Nearest.of(said, names) ?: if (call) Nearest.of(said, contacts) else null
            if (hit == null || hit.name.equals(said.trim(), ignoreCase = true)) return a
            if (!hit.sure) return if (call) LiveAction.Refuse("Không có ai tên «$said». Hỏi người dùng có phải ${hit.name} không, rồi gọi lại đúng tên đó.") else a
            Log.i(TAG, "a name put right")
            return a.copy(intent = when (i) {
                is ReflexIntent.CallFamily -> i.copy(who = hit.name)
                is ReflexIntent.ZaloSend -> i.copy(target = hit.name)
                is ReflexIntent.ZaloRead -> i.copy(target = hit.name)
                is ReflexIntent.ZaloChat -> i.copy(target = hit.name)
                else -> i
            })
        }

        private suspend fun act(line: LiveLink, call: LiveEvent.Call) {
            val t0 = SystemClock.uptimeMillis()
            val nudge = limits.note(call.name, call.args.toString())
            var (told, failed) = try {
                if (nudge?.refuse == true) HandsDone(nudge.text, true)
                else withTimeoutOrNull(LiveLimits.ms(call.name)) { done(named(LiveCommands.action(call.name, call.args))) } ?: HandsDone("QUÁ GIỜ, không chắc đã xong hay chưa. Đừng làm lại ngay. Gọi xem_man_hinh xem đã tới đâu rồi nói thật với người dùng.", true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "command ${call.name}: ${e.javaClass.simpleName}")
                HandsDone(NOT_DONE, true)
            }
            if (nudge?.refuse == false) told += " ${nudge.text}"
            ran += Ran(call.name, failed)
            if (failed) TroubleLog.add(app, "lenh", TroubleRules.what(call.name, call.args.mapValues { (_, v) -> (v as? JsonPrimitive)?.contentOrNull.orEmpty() }), TroubleRules.why(told))
            else HabitStore.note(app, call.name, view?.heard.orEmpty())
            Log.i(TAG, "command ${call.name} ${if (failed) "refused" else "done"} in ${SystemClock.uptimeMillis() - t0} ms, ${t0 - lastVoice} ms after the last voice")
            DemoFeed.log("live ${call.name} ${call.args} -> ${if (failed) "NOT " else ""}$told")
            line.send(LiveProtocol.result(line.session, call.id, told, failed))
        }

        private suspend fun done(a: LiveAction): HandsDone {
            val consent = Consent(view?.heard.orEmpty(), asked)
            return when (a) {
                is LiveAction.Do -> {
                    awaits = a.awaits
                    val i = a.intent
                    when {
                        // what was written goes out only on the person's own word
                        i == ReflexIntent.SendDraft && !LiveScreen.allowed(IrrevAction.send, consent.heard, consent.asked) -> {
                            awaits = true
                            HandsDone("Người dùng chưa nói đồng ý gửi. Đọc lại lời nhắn và hỏi: bác có muốn gửi không?", true)
                        }
                        // somebody only reached on Zalo is rung there and then, so that what is told is what became of it
                        i == ReflexIntent.SendDraft -> {
                            awaits = true
                            if (paused()) simple(i).also { awaits = it.failed } else HandsDone("Chưa gửi. Tin vẫn còn đó, hỏi người dùng muốn sửa gì.", true)
                        }
                        i is ReflexIntent.CallFamily && !i.urgent -> {
                            val family = EmergencyContacts.effective(app)
                            // a name outside the family is looked up by the call itself: never somebody else in its place
                            val one = family.firstOrNull { it.name == i.who } ?: if (i.who.isNullOrBlank()) family.firstOrNull() else null
                            hands.awake()
                            simple(if (one != null && one.phone.isBlank()) ReflexIntent.ZaloChat(one.zaloName.ifBlank { one.name }, call = true) else i)
                        }
                        i is ReflexIntent.ZaloChat || i is ReflexIntent.ZaloSend || i is ReflexIntent.ZaloRead -> { hands.awake(); simple(i) }
                        // opened is only what really came to the front
                        i is ReflexIntent.OpenApp && ScreenAccessibility.instance.value != null -> hands.go(listOf(LiveStep.Open(i.rawTarget)), consent)
                        i is ReflexIntent.AppSearch || i is ReflexIntent.MapsQuery || i is ReflexIntent.WebSearch || i is ReflexIntent.YouTubeSearch || i is ReflexIntent.PlayMusic -> hands.cameUp { simple(i) }
                        else -> simple(i)
                    }
                }
                is LiveAction.Several -> coroutineScope { a.intents.map { async { simple(it) } }.awaitAll() }.filterNot { it.failed }.joinToString(" ") { it.told }.let { told -> listOf(told, LunarDayAlarms.soon(app)).filter(String::isNotBlank).joinToString(" ") }.let { if (it.isBlank()) HandsDone(NOT_DONE, true) else HandsDone(it, false) }
                is LiveAction.Camera -> camera()
                is LiveAction.Photo -> photo(a.question.ifBlank { consent.heard })
                is LiveAction.Read -> read(a)
                is LiveAction.Pressure -> HandsDone(if (a.sys != null && a.dia != null) PressureStore.add(app, a.sys!!, a.dia!!, a.pulse) else PressureStore.recent(app), false)
                is LiveAction.Yearly -> HandsDone(LunarDayAlarms.add(app, a.day), false)
                is LiveAction.YearlyOff -> LunarDayAlarms.remove(app, a.name)?.let { HandsDone(it, false) } ?: HandsDone("Không có ngày nào tên như vậy: ${LunarDayAlarms.all(app).joinToString { it.name }.ifEmpty { "chưa ghi ngày nào" }}.", true)
                LiveAction.CheckScreen -> checkScreen()
                is LiveAction.Hands -> hands.go(LiveSteps.asSaid(a.steps, consent.heard, hands.left), consent, a.expect).also { if (it.failed) awaits = true }
                LiveAction.Look -> hands.look()
                is LiveAction.Remember -> notes.remember(a.what, consent.heard).let { HandsDone(it.first, it.second) }
                is LiveAction.Recall -> HandsDone(notes.recall(a.about), false)
                is LiveAction.Todo -> notes.todo(a.add, a.done).let { HandsDone(it.first, it.second) }
                is LiveAction.TextSize -> LiveTextSize.set(app, a.step).let { HandsDone(it.first, it.second) }
                is LiveAction.CheckScam -> HandsDone(LocalVnScamDetector.analyze(a.text).spokenSummary, false)
                LiveAction.Drill -> {
                    // Vela falls silent, or its own voice would be in the pretended call
                    rest = true
                    com.wangzan101.mika.velahub.callscam.VelaCallScamGuardian.get(app).runRealisticScamDrill()
                    HandsDone("Cuộc gọi lừa đảo giả bắt đầu sau vài giây. Chỉ nói một câu ngắn: con diễn thử cho bác xem.", false)
                }
                is LiveAction.Task -> { task = a.what; taskAt = SystemClock.uptimeMillis(); HandsDone("Vela bắt đầu làm ngay bây giờ. Chỉ nói một câu ngắn: để con làm.", false) }
                LiveAction.Rest -> { rest = true; HandsDone("Chào ngắn một câu.", false) }
                is LiveAction.Refuse -> HandsDone(a.why, true)
            }
        }

        /** The last seconds in which "khoan" still helps. False when the screen went dark or was locked meanwhile. */
        private suspend fun paused(): Boolean {
            val power = app.getSystemService(android.os.PowerManager::class.java)
            val keys = app.getSystemService(android.app.KeyguardManager::class.java)
            try {
                return SendPause.run(SendPause.SECONDS, { left ->
                    val line = SendPause.line(null, left, ears = SecondEar.quick(app) != null)
                    app.stage.acting(line)
                    view = view?.copy(note = line)
                    DemoFeed.log("live sending in $left")
                }, { delay(1_000) }) { power?.isInteractive != false && keys?.isKeyguardLocked != true }
            } finally {
                app.stage.acting(null)
                view = view?.copy(note = "")
            }
        }

        /** Found and fetched here; read out by the phone itself once the server has said one sentence ([LiveEnd.Read]). */
        private suspend fun read(a: LiveAction.Read): HandsDone {
            val what = when (a.kind) {
                "doc_tiep" -> ReadingStore.last(app) ?: return HandsDone("Không có gì đang đọc dở. Hỏi muốn nghe truyện hay nghe báo.", true)
                "bao" -> EverydayActions(app) { null }.article(a.name?.let { n -> Regex("\\d+").find(n)?.value?.toInt() ?: ORDER.indexOfFirst { it in LiveSteps.fold(n).split(' ') }.takeIf { it >= 0 }?.plus(1) } ?: 1)
                    ?: return HandsDone("Chưa lấy được bài báo này. Nói thật và mời nghe truyện.", true)
                else -> withContext(Dispatchers.IO) { ReadingStore.story(app, a.name) } ?: return HandsDone("Không có truyện đó. Có: ${ReadingStore.stories(app).joinToString { it.title }}. Hỏi muốn nghe truyện nào.", true)
            }
            reading = what
            return HandsDone("Máy sẽ tự đọc «${what.title}» ngay sau câu này. Chỉ nói đúng một câu ngắn: để con đọc cho bác nghe.", false)
        }

        /** The page or chat that is open, judged on this phone. */
        private suspend fun checkScreen(): HandsDone {
            val root = hands.awake()?.rootInActiveWindow ?: return HandsDone("Quyền Trợ năng đang tắt nên chưa xem được màn hình.", true)
            if (root.packageName?.toString() == app.packageName) return HandsDone("Đang ở màn hình của Vela. Nhờ người dùng mở trang hoặc tin nhắn cần xem rồi hỏi lại.", true)
            val page = withContext(Dispatchers.Default) { runCatching { OpenPageWatch.read(root) }.getOrNull() } ?: return HandsDone("Trang này có ô mật khẩu nên Vela không đọc. Dặn người dùng đừng nhập gì nếu không chắc.", true)
            when (OpenPageRules.whose(page.url)) {
                OpenPageRules.Whose.State -> return HandsDone("Đây là trang ${OpenPageRules.host(page.url)}, tên miền của cơ quan nhà nước.", false)
                OpenPageRules.Whose.News -> return HandsDone("Đây là trang báo ${OpenPageRules.host(page.url)}. Chữ trên đó là bài viết, không phải ai nhắn cho người dùng.", false)
                OpenPageRules.Whose.Anybody -> Unit
            }
            val v = LocalVnScamDetector.analyze(listOfNotNull(OpenPageRules.host(page.url), page.texts.joinToString("\n").take(4_000)).joinToString("\n"))
            return HandsDone((page.url?.let { "Trang đang mở là ${OpenPageRules.host(it)}. " }.orEmpty()) + v.spokenSummary, false)
        }

        /** Names in the phone's own contacts, read once in a talk. */
        private val contacts: List<String> by lazy {
            if (app.checkSelfPermission(android.Manifest.permission.READ_CONTACTS) != android.content.pm.PackageManager.PERMISSION_GRANTED) emptyList()
            else runCatching {
                app.contentResolver.query(android.provider.ContactsContract.Contacts.CONTENT_URI, arrayOf(android.provider.ContactsContract.Contacts.DISPLAY_NAME_PRIMARY), "${android.provider.ContactsContract.Contacts.HAS_PHONE_NUMBER}=1", null, null)
                    ?.use { c -> buildList { while (c.moveToNext() && size < MOST_CONTACTS) c.getString(0)?.let(::add) } }
            }.getOrNull().orEmpty()
        }

        private suspend fun camera(): HandsDone {
            awaits = true
            looking = true
            LookActivity.openForLive(app)
            return HandsDone("Máy ảnh đang mở. Chỉ nói một câu ngắn: bác đưa vào trước máy, thấy rõ thì nói chụp đi.", false)
        }

        /** One picture, read twice: by the server's eye and by this phone. */
        private suspend fun photo(question: String): HandsDone {
            awaits = true
            val screen = LookActivity.forLive ?: withTimeoutOrNull(CAMERA_MS) { camera(); while (LookActivity.forLive == null) delay(100); LookActivity.forLive }
            val t0 = SystemClock.uptimeMillis()
            val shot = screen?.takeForLive() ?: return HandsDone("Chưa chụp được. Nhờ người dùng giữ yên rồi nói chụp lại.", true)
            val taken = SystemClock.uptimeMillis()
            val eye = link?.vision
            val (seen, read) = coroutineScope {
                val far = async(Dispatchers.IO) {
                    if (eye == null) null else runCatching { LiveLink.see(eye, settings.device, settings.client, jpeg(shot), LiveSight.question(question)) }
                        .onFailure { if (it is CancellationException) throw it; Log.w(TAG, "picture not seen: ${it.message}") }.getOrNull()
                }
                // the reader of printed words keeps nothing and clears the picture it was given
                val near = async(Dispatchers.Default) { runCatching { PhoneOcr.read(shot.copy(Bitmap.Config.ARGB_8888, false)).map { it.text } }.getOrDefault(emptyList()) }
                far.await() to near.await()
            }
            Log.i(TAG, "picture taken in ${taken - t0} ms, seen in ${SystemClock.uptimeMillis() - taken} ms: ${seen?.length ?: 0} letters far, ${read.size} lines near")
            if (seen == null) runCatching { withTimeoutOrNull(OTHER_EYE_MS) { screen.askForLive(shot, question) } }.getOrNull()?.let { return HandsDone("Đọc câu này cho người dùng: $it", false) }
            val scam = read.joinToString(" ").takeIf { it.length > 30 }?.let { runCatching { LocalVnScamDetector.analyze(it) }.getOrNull() }?.takeIf { it.level == RiskLevel.DANGER }?.spokenSummary
            return LiveSight.told(seen, read, scam)?.let { HandsDone(it, false) } ?: HandsDone("Ảnh không rõ. Nhờ người dùng đưa gần lại, đủ sáng, rồi nói chụp lại.", true)
        }

        private fun jpeg(b: Bitmap): ByteArray {
            val k = minOf(1f, 1_280f / maxOf(b.width, b.height))
            val small = if (k < 1f) Bitmap.createScaledBitmap(b, (b.width * k).toInt(), (b.height * k).toInt(), true) else b
            return java.io.ByteArrayOutputStream().use { small.compress(Bitmap.CompressFormat.JPEG, 82, it); it.toByteArray() }
        }

        private suspend fun simple(i: ReflexIntent): HandsDone =
            when (val o = runCatching { rehearsed(i) ?: app.reflex.execute(i, speakFeedback = false) }.onFailure { if (it is CancellationException) throw it }.getOrNull()) {
                is ReflexOutcome.Handled -> HandsDone(o.spokenReply.ifBlank { o.displayReply.ifBlank { "Đã làm xong." } }, false)
                else -> HandsDone(NOT_DONE, true)
            }
    }

    private companion object {
        const val TAG = "VelaLive"
        const val CAMERA_MS = 6_000L
        const val MOST_CONTACTS = 1_000
        val ORDER = listOf("mot", "hai", "ba")
        const val OTHER_EYE_MS = 15_000L
        const val NOT_DONE = "Chưa làm được việc này trên điện thoại. Nói thật với người dùng, đừng nói là đã làm."
        const val BEAT_MS = 30L
        const val WARM_LOOK_MS = 400L
        /** A silent line lasts about a minute, so this is how many minutes one is kept ready. */
        const val RENEWALS = 8
        const val ROOM_MS = 180L
        const val FIRST_MS = 9_000L
        const val NEXT_MS = 8_000L
        /** On Vela's own screen there is time to think: only silence goes to the server meanwhile ([LiveGate]). */
        const val FRONT_MS = 20_000L
        const val STUCK_MS = 10_000L
        /** What was heard comes back within a second; asking too soon on a slow line would lose the answer. */
        const val NOTHING_MS = 2_500L
        const val LONGEST_MS = 60_000L
        const val LISTEN_MS = 45_000L
        const val TASK_MS = 4_000L
        const val BACK_MS = 60_000L
        const val CODE_BACK_MS = 5_000L
        const val VOICED = .5f
        const val LOUD = .06f
        /** 12 s of talk before the line is open; 2.4 s before Vela was cut short; 0.36 s of voice to suspect a person. */
        const val KEEP_BLOCKS = 600
        const val LATELY_BLOCKS = 120
        const val CUT_BLOCKS = 18
        /** 0.16 s of voice hold the next step back; 0.2 s of silence after it, and the words so far are looked at. */
        const val HOLD_BLOCKS = 8
        const val HUSH_BLOCKS = 10
        /** A sentence is read along every 0.48 s of voice, for its first 2.5 s. */
        const val ALONG_MS = 480
        const val ALONG_MOST_MS = 2_500
        /** 8 s, as much as Smart Turn hears. */
        const val SENTENCE_BLOCKS = 400
    }
}

/** Something is playing on the phone (a video Vela has just opened): its sound would be taken for the person's. */
internal fun Context.playsSomething(): Boolean = getSystemService(AudioManager::class.java)?.isMusicActive == true
