package com.wangzan101.mika.voice

import com.wangzan101.mika.core.model.ModelError
import com.wangzan101.mika.voice.model.VoiceModelError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/** 录音器的最小接口:[PcmRecorder] 实现它,测试换成假的。 */
interface Recorder {
    val level: StateFlow<Float>

    /** Chance of a human voice in the newest block, set before [level] changes; negative when unknown. */
    val voice: Float get() = -1f
    fun start(): Boolean
    fun stop(): ShortArray
    fun cancel()

    /** The sound so far, exactly as [stop] would hand it over now, without stopping; null when this recorder cannot. */
    fun peek(): ShortArray? = null
}

/**
 * 服务商那条路:按着时录音、只发 [SpeechEvent.Level];松开后发 [SpeechEvent.Converting],
 * 把整段录音交给 [transcribe](WAV 进、文字出,失败抛 [ModelError]),给出 Final 或 Failed(Provider)。
 * 构造时就开始录;录音不足 [MIN_MS] 当没听清,不去调服务商。
 * 转写最多等 [timeoutMs](默认 [TRANSCRIBE_TIMEOUT_MS]),超时当网络不通给 Failed(Network),界面不会一直转圈。
 *
 * With [peekWith] (a quick recogniser on the phone only) every pause of [PEEK_AFTER_MS] is written down at once and sent as
 * a late [SpeechEvent.Partial]: the turn judge then knows from the words whether the sentence is finished, and when
 * nothing was said after that pause the text is final the moment the recording stops, with no second pass.
 */
class ProviderSpeech(
    private val recorder: Recorder,
    private val transcribe: suspend (wav: ByteArray) -> String,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val timeoutMs: Long = TRANSCRIBE_TIMEOUT_MS,
    /** Writes down a pause while the person talks; null = only at the end. Never a remote service: it runs at every pause. */
    private val peekWith: (suspend (wav: ByteArray) -> String)? = null,
) : SpeechSession {
    private val out = SessionEvents()
    override val events: Flow<SpeechEvent> = out.flow
    override val live = false

    private var levels: Job? = null
    private var work: Job? = null
    private var released = false

    /** One recogniser call at a time: a pause written down and the final pass never run side by side. */
    private val decoding = Mutex()
    private class Peeked(val sound: ShortArray, val text: Deferred<String?>)
    @Volatile private var peeked: Peeked? = null
    private var pause: Job? = null

    init {
        if (!recorder.start()) {
            out.finish(SpeechEvent.Failed(SpeechFailure.MicUnavailable))
        } else {
            levels = scope.launch {
                var fresh = false
                recorder.level.collect {
                    val voice = recorder.voice
                    out.send(SpeechEvent.Level(it, voice))
                    if (peekWith == null || voice < 0f) return@collect
                    if (voice >= PEEK_VOICE) {
                        fresh = true
                        pause?.cancel()
                        pause = null
                    } else if (fresh && pause == null) {
                        // a timer, not the next reading: a silent microphone may send the same level, which nobody hears
                        pause = launch {
                            delay(PEEK_AFTER_MS)
                            fresh = !peek()
                            pause = null
                        }
                    }
                }
            }
        }
    }

    /** Writes down the sound so far; false when the recogniser is still busy with the last pause (tried again later). */
    private fun peek(): Boolean {
        val write = peekWith ?: return true
        if (peeked?.text?.isActive == true) return false
        val sound = recorder.peek() ?: return true
        if (sound.size < Wav.RATE * MIN_MS / 1000) return true
        val text = scope.async {
            try {
                decoding.withLock { write(Wav.encode(sound)) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        }
        peeked = Peeked(sound, text)
        scope.launch {
            val words = runCatching { text.await() }.getOrNull()?.trim()
            if (!words.isNullOrEmpty()) out.send(SpeechEvent.Partial(words, "", late = true))
        }
        return true
    }

    override fun soFar(): ShortArray? = if (out.finished || out.cancelled) null else recorder.peek()

    @Synchronized
    override fun release() {
        if (released || out.finished || out.cancelled) return
        released = true
        levels?.cancel()
        pause?.cancel()
        // stop 会等读循环退出(短暂阻塞),放到后台线程,别卡住主线程
        work = scope.launch {
            val pcm = recorder.stop()
            if (pcm.size < Wav.RATE * MIN_MS / 1000) {
                out.finish(SpeechEvent.Final(""))
                return@launch
            }
            // nothing was said after the last pause: its words are the whole turn
            val early = peeked
            if (early != null && early.sound.contentEquals(pcm)) {
                val ready = runCatching { early.text.await() }.getOrNull()
                if (ready != null) {
                    out.finish(SpeechEvent.Final(ready))
                    return@launch
                }
            }
            early?.text?.cancel()
            out.send(SpeechEvent.Converting)
            val wav = Wav.encode(pcm)
            // 连接一直不回(客户端只有很长的读超时、没有整体超时):到点就不等了。
            // 出错在超时块里面就接住,原样的错误交出去(不跨协程边界,不会被换成拷贝)
            val result = withTimeoutOrNull(timeoutMs) {
                try {
                    SpeechEvent.Final(decoding.withLock { transcribe(wav) })
                } catch (e: CancellationException) {
                    throw e
                } catch (e: ModelError) {
                    SpeechEvent.Failed(SpeechFailure.Provider(e))
                } catch (e: VoiceModelError) {
                    // 语音层自己的分类(本机语音包没装、本机识别失败……)原样交给界面,不包成「回复解析不了」
                    SpeechEvent.Failed(SpeechFailure.Provider(e))
                } catch (e: Exception) {
                    SpeechEvent.Failed(SpeechFailure.Provider(ModelError.BadResponse(e.message.orEmpty(), e)))
                }
            } ?: SpeechEvent.Failed(SpeechFailure.Network)
            out.finish(result)
        }
    }

    @Synchronized
    override fun cancel() {
        if (!out.cancel()) return
        levels?.cancel()
        pause?.cancel()
        peeked?.text?.cancel()
        work?.cancel()
        recorder.cancel()
    }

    companion object {
        /** 比这短的录音多半是误触,直接当没听清。 */
        const val MIN_MS = 500

        /** 松开后等服务商转写的上限;一段最多 60 秒的录音,正常几秒内转好。 */
        const val TRANSCRIBE_TIMEOUT_MS = 30_000L

        /**
         * Silence after which the words so far are written down: past the .25 s of tail the recording keeps after the
         * last voice, so the sound handed over at the end is the same when nothing more was said.
         */
        const val PEEK_AFTER_MS = 340L

        /** The recorder's own threshold for marking a block as voice: the two must agree on where speech ends. */
        private const val PEEK_VOICE = .25f
    }
}
