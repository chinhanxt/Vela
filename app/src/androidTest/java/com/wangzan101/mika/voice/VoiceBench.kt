package com.wangzan101.mika.voice

import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.speech.RecognitionListener
import android.speech.RecognitionSupport
import android.speech.RecognitionSupportCallback
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import com.wangzan101.mika.voice.ondevice.EngineOptions
import com.wangzan101.mika.voice.ondevice.InstalledVoicePack
import com.wangzan101.mika.voice.ondevice.SherpaOnnxBackend
import com.wangzan101.mika.voice.ondevice.VoicePackCatalog
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.Normalizer
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaType
import kotlinx.coroutines.runBlocking
import org.junit.Test

/**
 * Compares speech recognisers on this phone with the same recordings: the voice packs Vela can use and the phone's own
 * recogniser (fed the same sound through [RecognizerIntent.EXTRA_AUDIO_SOURCE]). Not part of the normal test run: it
 * needs recordings in `<external files>/bench` (`NNN.wav` 16 kHz mono and `NNN.txt`) and takes minutes.
 *
 * Run: `adb shell am instrument -w -e class com.wangzan101.mika.voice.VoiceBench <test package>/androidx.test.runner.AndroidJUnitRunner`
 * Results go to logcat (tag VoiceBench) and `<external files>/bench/result.txt`.
 */
class VoiceBench {
    private val ctx: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val dir = File(ctx.getExternalFilesDir(null), "bench")
    private val out = StringBuilder()

    private fun say(line: String) {
        Log.i(TAG, line)
        out.append(line).append('\n')
        File(dir, "result.txt").writeText(out.toString())
    }

    private class Case(val name: String, val text: String, val pcm: ShortArray)

    @Test
    fun compare() {
        dir.mkdirs()
        val real = dir.listFiles { f -> f.name.endsWith(".wav") }.orEmpty().sortedBy { it.name }.map { wav ->
            Case(wav.nameWithoutExtension, File(dir, wav.nameWithoutExtension + ".txt").readText().trim(), Wav.decode(wav.readBytes()))
        }
        val short = synthesize(SHORT)
        say("phone: ${android.os.Build.MODEL} Android ${android.os.Build.VERSION.RELEASE}; ${real.size} recordings, ${short.size} spoken by the phone's voice")
        googleSupport()

        val only = InstrumentationRegistry.getArguments().getString("only").orEmpty()
        val catalog = VoicePackCatalog.parse(ctx.assets.open("voice-models/catalog.json").bufferedReader().readText()) { _, _ -> true }
        for (id in listOf("zipformer-vi-int8", "dolphin-base-ctc-int8").filter { only.isEmpty() || only == it }) {
            val entry = catalog.entry(id) ?: continue
            val packDir = File(ctx.filesDir, "voice-models/$id/${entry.version}")
            if (!packDir.isDirectory) { say("$id: not installed"); continue }
            val t0 = SystemClock.elapsedRealtime()
            val engine = SherpaOnnxBackend().load(InstalledVoicePack(entry, packDir), EngineOptions.default())
            val load = SystemClock.elapsedRealtime() - t0
            runBlocking { engine.transcribe(real.firstOrNull()?.pcm ?: ShortArray(16000), "vi") } // warm up
            report("$id (load ${load} ms)", real, short) { pcm ->
                runBlocking { engine.transcribe(pcm, "vi") }
            }
            engine.close()
        }
        for (onDevice in listOf(true, false).filter { only.isEmpty() || only == "google" }) {
            val name = if (onDevice) "google-on-device" else "google-default"
            if (onDevice && !SpeechRecognizer.isOnDeviceRecognitionAvailable(ctx)) { say("$name: not available"); continue }
            if (!onDevice && !SpeechRecognizer.isRecognitionAvailable(ctx)) { say("$name: not available"); continue }
            // heard in real time: a dozen recordings are enough to compare
            report(name, real.take(12), short) { pcm -> google(pcm, onDevice) }
        }
    }

    /**
     * The whole wait after someone stops talking, as Vela has it: each sentence is played into a real session in real
     * time with the real voice detector and turn judge, and the clock runs from the last sound to the final words.
     * Once with the pauses written down while talking (peek), once only at the end; each without and with Smart Turn
     * (`-e smart off|on` for one only). "cut" counts sentences ended while more of them was still to come.
     *
     * Smart Turn gate (plan Task B4): with Smart Turn, cuts must not rise on any set and the p50 wait should fall;
     * otherwise set [com.wangzan101.mika.voice.turn.SmartTurn.enabled] to false. `-e all 1` uses every recording, not 10.
     */
    @Test
    fun turn() {
        dir.mkdirs()
        val args = InstrumentationRegistry.getArguments()
        val smartModes = when (args.getString("smart")) { "off" -> listOf(false); "on" -> listOf(true); else -> listOf(false, true) }
        com.wangzan101.mika.voice.turn.SmartTurn.install(ctx.assets)
        val real = dir.listFiles { f -> f.name.endsWith(".wav") }.orEmpty().sortedBy { it.name }.let { if (args.getString("all") != null) it else it.take(10) }.map { wav ->
            Case(wav.nameWithoutExtension, File(dir, wav.nameWithoutExtension + ".txt").readText().trim(), Wav.decode(wav.readBytes()))
        }
        val short = synthesize(SHORT)
        val catalog = VoicePackCatalog.parse(ctx.assets.open("voice-models/catalog.json").bufferedReader().readText()) { _, _ -> true }
        val entry = catalog.entry("zipformer-vi-int8")!!
        val engine = SherpaOnnxBackend().load(InstalledVoicePack(entry, File(ctx.filesDir, "voice-models/zipformer-vi-int8/${entry.version}")), EngineOptions.default())
        val write: suspend (ByteArray) -> String = { wav -> engine.transcribe(Wav.decode(wav), "vi") }
        runBlocking { write(Wav.encode(short.first().pcm)) }
        for (smart in smartModes) for (peek in listOf(true, false)) for ((set, cases) in listOf("short" to short, "recordings" to real)) {
            val judge = if (smart) com.wangzan101.mika.voice.turn.SmartTurn.open() ?: run { say("smart turn: model not available"); return } else null
            val waits = ArrayList<Long>()
            var errors = 0
            var words = 0
            var cuts = 0
            for (c in cases) {
                val played = playTurn(c.pcm, write, peek, judge)
                waits += played.wait
                errors += errors(c.text, played.heard)
                words += norm(c.text).size
                if (played.cut) cuts++
                Log.i(TAG, "turn smart=$smart peek=$peek ${c.name}: ${played.wait} ms${if (played.cut) " CUT" else ""}  ${played.heard}")
            }
            judge?.close()
            waits.sort()
            say("turn smart=$smart peek=$peek [$set] stop→words p50 ${waits[waits.size / 2]} ms p90 ${waits[waits.size * 9 / 10]} ms  " +
                "cut ${cuts}/${cases.size}  WER ${"%.1f".format(100.0 * errors / words.coerceAtLeast(1))}%")
        }
        engine.close()
    }

    /** Which home-server address the phone finds, and how long finding it takes (cold, then warm). */
    @Test
    fun probe() {
        for ((name, client) in listOf("modelHttp" to com.wangzan101.mika.settings.ProviderStore.modelHttp, "plain" to okhttp3.OkHttpClient())) repeat(2) {
            for (port in listOf(8811, 8812)) {
                val t0 = SystemClock.elapsedRealtime()
                val code = runCatching { client.newCall(okhttp3.Request.Builder().url("http://127.0.0.1:$port/health").build()).execute().use { it.code } }.getOrElse { it.toString() }
                say("$name $port: $code in ${SystemClock.elapsedRealtime() - t0} ms")
            }
        }
        for (limit in listOf(600L, 600L, 3_000L)) {
            val t0 = SystemClock.elapsedRealtime()
            val winner = runBlocking { VnVoiceHostProber.raceHosts(VnVoiceHostProber.candidates(com.wangzan101.mika.BuildConfig.VN_VOICE_HOST), limit) }
            say("probe limit $limit ms: winner=$winner after ${SystemClock.elapsedRealtime() - t0} ms")
        }
    }

    /** The home server's VieNeu voice heard from the phone: first sound of a streamed sentence. */
    @Test
    fun vieneu() {
        val client = com.wangzan101.mika.settings.ProviderStore.modelHttp
        val lines = listOf("Dạ.", "Dạ, để con xem pin giúp bác.", "Pin còn sáu mươi phần trăm, đủ dùng đến tối ạ.", "Hôm nay trời nắng, ba mươi hai độ, chiều có thể mưa rào.")
        repeat(2) { round ->
            for (line in lines) {
                val body = org.json.JSONObject().put("model", "vieneu-v3-turbo").put("voice", "Trúc Ly").put("input", line).put("stream", true).put("response_format", "pcm").toString()
                val base = InstrumentationRegistry.getArguments().getString("base") ?: "http://127.0.0.1:8812"
                val req = okhttp3.Request.Builder().url("$base/v1/audio/speech")
                    .header("Authorization", "Bearer ${com.wangzan101.mika.BuildConfig.VN_VOICE_KEY}")
                    .post(okhttp3.RequestBody.create("application/json".toMediaType(), body)).build()
                val t0 = SystemClock.elapsedRealtime()
                var first = -1L
                var bytes = 0L
                client.newCall(req).execute().use { r ->
                    val src = r.body!!.byteStream()
                    val buf = ByteArray(4096)
                    while (true) {
                        val n = src.read(buf)
                        if (n < 0) break
                        if (first < 0 && (0 until n).any { buf[it].toInt() != 0 }) first = SystemClock.elapsedRealtime() - t0
                        bytes += n
                    }
                }
                say("vieneu round $round: first sound $first ms, whole ${SystemClock.elapsedRealtime() - t0} ms, ${"%.1f".format(bytes / 48000.0)} s audio: $line")
            }
        }
    }

    /** How soon the phone's own Vietnamese voice starts to give sound for a sentence (the fallback when the home server is away). */
    @Test
    fun voice() {
        dir.mkdirs()
        val ready = CountDownLatch(1)
        var tts: TextToSpeech? = null
        main.post { tts = TextToSpeech(ctx, { ready.countDown() }, "com.google.android.tts") }
        ready.await(10, TimeUnit.SECONDS)
        val engine = tts!!
        engine.language = Locale.forLanguageTag("vi-VN")
        val firstSound = ArrayList<Long>()
        val lines = listOf("Dạ.", "Dạ, để con xem pin giúp bác.", "Pin còn sáu mươi phần trăm, đủ dùng đến tối ạ.", "Con đang gọi cho cô Lan, bác chờ một chút nhé.", "Hôm nay trời nắng, ba mươi hai độ, chiều có thể mưa rào.")
        for ((i, line) in lines.withIndex()) {
            val done = CountDownLatch(1)
            var t0 = 0L
            var first = -1L
            engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}
                override fun onAudioAvailable(utteranceId: String?, audio: ByteArray?) { if (first < 0) first = SystemClock.elapsedRealtime() - t0 }
                override fun onDone(utteranceId: String?) { done.countDown() }
                @Deprecated("old API") override fun onError(utteranceId: String?) { done.countDown() }
            })
            t0 = SystemClock.elapsedRealtime()
            engine.synthesizeToFile(line, Bundle(), File(ctx.cacheDir, "say-$i.wav"), "say-$i")
            done.await(20, TimeUnit.SECONDS)
            val total = SystemClock.elapsedRealtime() - t0
            firstSound += first
            say("system voice: first sound ${first} ms, whole ${total} ms, ${line.length} chars: $line")
        }
        engine.shutdown()
        // the app's own path: a fresh engine for every sentence, or one kept warm
        for (keep in listOf(false, true)) {
            val model = SystemTtsModel(
                context = ctx,
                engineFactory = { AndroidSystemTtsEngine(it, "com.google.android.tts") },
                resolvedLanguage = { com.wangzan101.mika.i18n.AppLanguage.resolved(ctx) },
                outputDir = { File(ctx.cacheDir, "voice") },
                keeper = if (keep) SystemTtsKeeper() else null,
            )
            // as in Vela: warmed while the person is still talking
            if (keep) { model.warm(); SystemClock.sleep(1_500) }
            val each = lines.map { line ->
                val t0 = SystemClock.elapsedRealtime()
                runBlocking { model.synthesize(com.wangzan101.mika.core.model.TtsRequest(line)) }
                SystemClock.elapsedRealtime() - t0
            }
            say("app voice keep=$keep: per sentence ${each.joinToString()} ms")
        }
    }

    /** A microphone that plays [sound] then silence in real time, and cuts the recording like [PcmRecorder]. */
    private class PlayedMic(private val sound: ShortArray) : Recorder {
        override val level = kotlinx.coroutines.flow.MutableStateFlow(0f)
        @Volatile override var voice = -1f
        private val got = ArrayList<Short>()
        private var from = -1
        private var to = -1
        override fun start() = true
        override fun cancel() {}
        override fun stop(): ShortArray = spoken().also { if (it.isNotEmpty()) VelaAudioDsp.enhanceRecordedSpeechInPlace(it, Wav.RATE) }
        override fun peek(): ShortArray = stop()
        @Synchronized private fun spoken(): ShortArray {
            val a = if (from < 0) 0 else (from - Wav.RATE * 12 / 100).coerceAtLeast(0)
            val b = if (to < 0) got.size else (to + Wav.RATE / 4).coerceAtMost(got.size)
            return got.subList(a, maxOf(a, b)).toShortArray()
        }
        @Synchronized fun feed(block: ShortArray, chance: Float, lvl: Float) {
            if (chance >= .25f) { if (from < 0) from = got.size; to = got.size + block.size }
            block.forEach { got += it }
            voice = chance
            level.value = lvl
        }
        val soundSize get() = sound.size
    }

    private class Played(val heard: String, val wait: Long, val cut: Boolean)

    /**
     * Plays [pcm] in real time into a session and the turn judge. With [smart], each pause asks it as Vela does: off this
     * thread, one at a time, the answer handed to the judge on this thread.
     */
    private fun playTurn(pcm: ShortArray, write: suspend (ByteArray) -> String, peek: Boolean, smart: com.wangzan101.mika.voice.turn.SmartTurn? = null): Played {
        val mic = PlayedMic(pcm)
        val session = ProviderSpeech(mic, write, peekWith = write.takeIf { peek })
        val judge = com.wangzan101.mika.voice.turn.TurnJudge(SystemClock.uptimeMillis(), com.wangzan101.mika.voice.turn.SpeakingPace(), 8_000)
        var final: String? = null
        val done = CountDownLatch(1)
        val pump = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Default).launch {
            session.events.collect { e ->
                if (e is SpeechEvent.Partial) judge.words(SystemClock.uptimeMillis(), e.stable + e.tail, e.late)
                if (e is SpeechEvent.Final) { final = e.text; done.countDown() }
            }
        }
        val sense = com.wangzan101.mika.voice.turn.VoiceSense.open()!!
        val chunk = Wav.RATE / 20
        val all = pcm + ShortArray(Wav.RATE * 4)
        var t = SystemClock.uptimeMillis()
        var lastSound = t
        val answer = java.util.concurrent.atomic.AtomicReference<Float?>()
        var asking: Thread? = null
        var stoppedAt = all.size
        for (i in all.indices step chunk) {
            val block = all.copyOfRange(i, minOf(i + chunk, all.size))
            val chance = sense.chance(block)
            var sum = 0.0
            block.forEach { sum += it.toDouble() * it }
            val lvl = (Math.sqrt(sum / block.size) / 8000.0).coerceIn(0.0, 1.0).toFloat()
            mic.feed(block, chance, lvl)
            t += 50
            SystemClock.sleep((t - SystemClock.uptimeMillis()).coerceAtLeast(0))
            val now = SystemClock.uptimeMillis()
            if (chance >= .5f) lastSound = now
            judge.sound(lvl, chance, now)
            answer.getAndSet(null)?.let { judge.endChance(now, it) }
            if (smart != null && asking?.isAlive != true && judge.wantsEndCheck(now)) {
                val sound = mic.peek()
                asking = Thread { answer.set(runCatching { smart.endChance(sound) }.getOrNull()) }.also { it.start() }
            }
            if (judge.check(now) != com.wangzan101.mika.voice.turn.TurnJudge.Verdict.Listen) { stoppedAt = i + chunk; break }
        }
        asking?.join()
        // ended while the sentence still had voice to come: a cut
        var later = 0
        for (j in stoppedAt until pcm.size step chunk) if (sense.chance(pcm.copyOfRange(j, minOf(j + chunk, pcm.size))) >= .5f) later++
        val cut = later * 50 >= 150
        sense.close()
        session.release()
        done.await(10, TimeUnit.SECONDS)
        val wait = SystemClock.uptimeMillis() - lastSound
        pump.cancel()
        return Played(final.orEmpty(), wait, cut)
    }

    /** Word errors and the wait after the end of the sound, for long recordings and for short answers. */
    private fun report(name: String, real: List<Case>, short: List<Case>, run: (ShortArray) -> String) {
        for ((set, cases) in listOf("recordings" to real, "short" to short)) {
            if (cases.isEmpty()) continue
            var errors = 0
            var words = 0
            var exact = 0
            val waits = ArrayList<Long>()
            val wrong = ArrayList<String>()
            for (c in cases) {
                val t0 = SystemClock.elapsedRealtime()
                val heard = runCatching { run(c.pcm) }.getOrElse { "ERR ${it.message}" }
                // the phone's recogniser hears the sound in real time: only the wait after its end counts
                waits += if (name.startsWith("google")) lastGoogleWait else SystemClock.elapsedRealtime() - t0
                val e = errors(c.text, heard)
                Log.i(TAG, "$name ${c.name}: $heard")
                errors += e
                words += norm(c.text).size
                if (e == 0) exact++ else if (wrong.size < 8) wrong += "${c.text} → $heard"
            }
            waits.sort()
            say("$name [$set] WER ${"%.1f".format(100.0 * errors / words.coerceAtLeast(1))}%  exact ${exact}/${cases.size}  wait p50 ${waits[waits.size / 2]} ms p90 ${waits[waits.size * 9 / 10]} ms")
            wrong.forEach { say("    $it") }
        }
    }

    private fun googleSupport() {
        if (android.os.Build.VERSION.SDK_INT < 33) return
        val latch = CountDownLatch(1)
        main.post {
            runCatching {
                val r = SpeechRecognizer.createOnDeviceSpeechRecognizer(ctx)
                r.checkRecognitionSupport(intent(onDevice = true), ctx.mainExecutor, object : RecognitionSupportCallback {
                    override fun onSupportResult(s: RecognitionSupport) {
                        say("google on-device vi: installed=${s.installedOnDeviceLanguages.filter { it.startsWith("vi") }} supported=${s.supportedOnDeviceLanguages.filter { it.startsWith("vi") }} pending=${s.pendingOnDeviceLanguages.filter { it.startsWith("vi") }} online=${s.onlineLanguages.filter { it.startsWith("vi") }}")
                        if (s.installedOnDeviceLanguages.none { it.startsWith("vi") } && s.supportedOnDeviceLanguages.any { it.startsWith("vi") }) {
                            r.triggerModelDownload(intent(onDevice = true))
                            say("google on-device vi: download requested")
                        }
                        r.destroy(); latch.countDown()
                    }
                    override fun onError(error: Int) { say("google on-device support check error $error"); r.destroy(); latch.countDown() }
                })
            }.onFailure { say("google on-device: ${it.message}"); latch.countDown() }
        }
        latch.await(20, TimeUnit.SECONDS)
    }

    private fun intent(onDevice: Boolean) = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, "vi-VN")
        putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, onDevice)
    }

    /** Feeds [pcm] at the speed it was spoken, like a microphone, and returns the final words. */
    private fun google(pcm: ShortArray, onDevice: Boolean): String {
        val (read, write) = ParcelFileDescriptor.createPipe()
        val latch = CountDownLatch(1)
        var text = ""
        var recognizer: SpeechRecognizer? = null
        main.post {
            val r = if (onDevice) SpeechRecognizer.createOnDeviceSpeechRecognizer(ctx) else SpeechRecognizer.createSpeechRecognizer(ctx)
            recognizer = r
            r.setRecognitionListener(object : RecognitionListener {
                override fun onResults(results: Bundle) {
                    text = results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty(); latch.countDown()
                }
                override fun onError(error: Int) { text = "ERR $error"; latch.countDown() }
                override fun onReadyForSpeech(params: Bundle?) {}
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onPartialResults(partialResults: Bundle?) {}
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
            r.startListening(intent(onDevice).apply {
                putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, read)
                putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
                putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
                putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, Wav.RATE)
                putExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION, false)
            })
        }
        // the sound with a little silence after it, in real time; the wait is measured from its end
        val stream = FileOutputStream(write.fileDescriptor)
        val sound = pcm + ShortArray(Wav.RATE * 6 / 10)
        // a recogniser that stops reading would block the pipe for ever: write on the side, give up on time
        val writer = Thread {
            val chunk = Wav.RATE / 50
            val bytes = ByteBuffer.allocate(chunk * 2).order(ByteOrder.LITTLE_ENDIAN)
            var t = SystemClock.elapsedRealtime()
            runCatching {
                for (i in sound.indices step chunk) {
                    if (latch.count == 0L) break
                    bytes.clear()
                    for (k in i until minOf(i + chunk, sound.size)) bytes.putShort(sound[k])
                    stream.write(bytes.array(), 0, bytes.position())
                    t += 20
                    SystemClock.sleep((t - SystemClock.elapsedRealtime()).coerceAtLeast(0))
                }
            }
        }.apply { isDaemon = true; start() }
        writer.join(sound.size * 1000L / Wav.RATE + 3_000)
        runCatching { stream.close() }
        runCatching { write.close() }
        val ended = SystemClock.elapsedRealtime()
        latch.await(15, TimeUnit.SECONDS)
        lastGoogleWait = SystemClock.elapsedRealtime() - ended
        main.post { recognizer?.destroy() }
        runCatching { read.close() }
        SystemClock.sleep(300)
        return text
    }

    private var lastGoogleWait = 0L

    /** Short answers and requests in the phone's Vietnamese voice, so every recogniser hears the same sound. */
    private fun synthesize(lines: List<String>): List<Case> {
        val ready = CountDownLatch(1)
        var ok = false
        lateinit var tts: TextToSpeech
        main.post {
            tts = TextToSpeech(ctx, { status -> ok = status == TextToSpeech.SUCCESS; ready.countDown() }, "com.google.android.tts")
        }
        ready.await(20, TimeUnit.SECONDS)
        if (!ok || tts.setLanguage(Locale("vi", "VN")) < TextToSpeech.LANG_AVAILABLE) { say("no Vietnamese phone voice"); return emptyList() }
        val cases = ArrayList<Case>()
        for ((i, line) in lines.withIndex()) {
            val f = File(ctx.cacheDir, "tts-$i.wav")
            val done = CountDownLatch(1)
            tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}
                override fun onDone(utteranceId: String?) { done.countDown() }
                @Deprecated("old API") override fun onError(utteranceId: String?) { done.countDown() }
            })
            tts.synthesizeToFile(line, Bundle(), f, "u$i")
            done.await(20, TimeUnit.SECONDS)
            val pcm = runCatching { to16k(f.readBytes()) }.getOrNull() ?: continue
            // the same little silence around it that Vela's recorder leaves
            cases += Case("tts-$i", line, ShortArray(Wav.RATE * 12 / 100) + pcm + ShortArray(Wav.RATE / 4))
        }
        main.post { tts.shutdown() }
        return cases
    }

    private fun to16k(wav: ByteArray): ShortArray {
        val b = ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN)
        val rate = b.getInt(24)
        var p = 12
        while (p + 8 < wav.size) {
            val id = String(wav, p, 4)
            val size = b.getInt(p + 4)
            if (id == "data") { p += 8; break }
            p += 8 + size
        }
        val n = (wav.size - p) / 2
        val src = ShortArray(n) { b.getShort(p + 2 * it) }
        if (rate == Wav.RATE) return src
        val m = (n.toLong() * Wav.RATE / rate).toInt()
        return ShortArray(m) { i ->
            val x = i.toDouble() * rate / Wav.RATE
            val j = x.toInt().coerceAtMost(n - 2)
            (src[j] + (src[j + 1] - src[j]) * (x - j)).toInt().toShort()
        }
    }

    private fun norm(s: String) = Normalizer.normalize(s.lowercase(Locale.ROOT), Normalizer.Form.NFC)
        .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ").split(Regex("\\s+")).filter { it.isNotEmpty() }

    private fun errors(ref: String, hyp: String): Int {
        val r = norm(ref)
        val h = norm(hyp)
        val d = IntArray(h.size + 1) { it }
        for (i in 1..r.size) {
            var prev = d[0]
            d[0] = i
            for (j in 1..h.size) {
                val keep = d[j]
                d[j] = minOf(d[j] + 1, d[j - 1] + 1, prev + if (r[i - 1] == h[j - 1]) 0 else 1)
                prev = keep
            }
        }
        return d[h.size]
    }

    private val main = Handler(Looper.getMainLooper())

    private companion object {
        const val TAG = "VoiceBench"
        val SHORT = listOf(
            "đồng ý", "không", "ừ", "được rồi", "dừng lại", "thôi", "Vela ơi", "có", "vâng",
            "Vela ơi xem pin giúp tôi", "bây giờ là mấy giờ rồi", "gọi cho con gái tôi nhé",
            "mở cài đặt rồi xem pin giúp tôi", "nhắn tin cho anh Hùng là tối nay tôi về muộn",
            "đặt báo thức sáu giờ sáng mai", "bật đèn pin lên", "thời tiết hôm nay thế nào",
            "mở YouTube cho tôi xem cải lương", "tăng âm lượng lên", "gọi video cho cháu Lan",
        )
    }
}
