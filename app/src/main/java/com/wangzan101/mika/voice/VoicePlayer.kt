package com.wangzan101.mika.voice

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.PlaybackParams
import com.wangzan101.mika.core.model.StreamingTtsModel
import com.wangzan101.mika.core.model.TtsAudioPart
import com.wangzan101.mika.core.model.TtsModel
import com.wangzan101.mika.core.model.TtsRequest
import com.wangzan101.mika.core.model.TtsResponse
import com.wangzan101.mika.settings.FeatureFlags
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Mika 此刻的朗读状态。 */
sealed interface VoicePlayback {
    data object Idle : VoicePlayback
    data object Loading : VoicePlayback
    data object Playing : VoicePlayback
    data class Error(val message: String) : VoicePlayback
}

/**
 * 本机朗读。流式 PCM 数据到达后送入 AudioTrack，已合成的音频写缓存文件交给 MediaPlayer。
 * 同一时间只播一条,新的替换旧的:每次开播领一个代次,prepare 在路上的回调、旧播放器上的回调一律不落地。
 * 申请系统音频焦点(语音内容、短暂独占),来电或别的 App 出声时暂停/降低,播放结束、出错或被停下来时释放。
 */
class VoicePlayer(private val context: Context) {
    private val _state = MutableStateFlow<VoicePlayback>(VoicePlayback.Idle)
    val state: StateFlow<VoicePlayback> = _state.asStateFlow()

    private var player: MediaPlayer? = null
    private var pcmTrack: PcmAudioTrack? = null
    private var pendingPlayback: Job? = null
    private var file: File? = null
    private var focus: AudioFocusRequest? = null
    private val tickets = PlaybackTickets()
    private val audioManager by lazy { context.getSystemService(AudioManager::class.java) }
    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    /** 播一段合成好的音频;格式从 [mime] 猜扩展名,MediaPlayer 按文件内容解码。 */
    suspend fun play(bytes: ByteArray, mime: String) = loadAndPlay { ticket ->
        prepareFile(ticket, bytes, mime)
    }

    /** 播一段合成好的音频并等到播完或出错;适合试听测试需要知道是否真出声、并支持随时停止的场景。 */
    suspend fun playAndAwait(bytes: ByteArray, mime: String, onStarted: () -> Unit = {}) = loadAndPlay { ticket ->
        val completion = CompletableDeferred<VoicePlayback>(currentCoroutineContext().job)
        prepareFile(ticket, bytes, mime, onStarted, completion)
        val result = completion.await()
        if (result is VoicePlayback.Error) error(result.message)
    }

    /** 在服务支持时边合成边播，其他服务或语速继续使用完整音频响应。 */
    suspend fun play(
        model: TtsModel,
        request: TtsRequest,
        streaming: Boolean,
        onStarted: () -> Unit = {},
    ) = playRequests(model, listOf(request), streaming, onStarted)

    /** 按顺序朗读同一条回答的各段。 */
    internal suspend fun playRequests(
        model: TtsModel,
        requests: List<TtsRequest>,
        streaming: Boolean,
        onStarted: () -> Unit = {},
    ) {
        if (requests.isEmpty()) return
        loadAndPlay { ticket ->
            val fallback = if (streaming && model is StreamingTtsModel) {
                val response = playStreams(ticket, model, requests.asFlow(), stopOnFallback = true, onStarted = onStarted)
                drainPcm(if (response == null) VoicePlayback.Idle else VoicePlayback.Loading)
                response ?: return@loadAndPlay
            } else {
                null
            }
            // 回退后逐段合成，等当前文件播完再取下一段。
            for (index in (fallback?.index ?: 0)..requests.lastIndex) {
                val req = requests[index]
                val audio = if (fallback?.index == index) fallback.response else model.synthesize(req)
                _state.value = VoicePlayback.Loading
                val hasNext = index < requests.lastIndex
                val completion = if (hasNext) CompletableDeferred<VoicePlayback>(currentCoroutineContext().job) else null
                prepareFile(
                    ticket,
                    audio.bytes,
                    audio.mime,
                    { if (index == 0) onStarted() },
                    completion,
                    hasNext,
                    speed = req.speed ?: 1f,
                )
                val result = completion?.await()
                if (result is VoicePlayback.Error) error(result.message)
            }
        }
    }

    /**
     * Streams a live [Flow] of [TtsRequest] sentences (e.g. from [StreamingAutoReader]) through a single
     * continuous [PcmAudioTrack] session with `buffer(1)` sentence lookahead prefetch.
     */
    internal suspend fun playRequestFlow(
        model: TtsModel,
        requests: Flow<TtsRequest>,
        streaming: Boolean,
        onStarted: () -> Unit = {},
    ) = loadAndPlay { ticket ->
        if (streaming && model is StreamingTtsModel) {
            playStreams(ticket, model, requests, stopOnFallback = false, onStarted = onStarted)
            drainPcm(VoicePlayback.Idle)
        } else {
            var index = 0
            requests.collect { req ->
                val audio = model.synthesize(req)
                _state.value = VoicePlayback.Loading
                val completion = CompletableDeferred<VoicePlayback>(currentCoroutineContext().job)
                val current = index++
                prepareFile(
                    ticket,
                    audio.bytes,
                    audio.mime,
                    { if (current == 0) onStarted() },
                    completion,
                    hasNext = true,
                    speed = req.speed ?: 1f,
                )
                val result = completion.await()
                if (result is VoicePlayback.Error) error(result.message)
            }
            release(VoicePlayback.Idle)
        }
    }

    private suspend fun loadAndPlay(block: suspend (Long) -> Unit) = withContext(Dispatchers.Main.immediate) {
        stop()
        // 先领代次再挂起:合成/写文件期间来了新请求,本次代次即作废,后续回调一律不落地
        val ticket = tickets.begin()
        val job = currentCoroutineContext().job
        pendingPlayback = job
        _state.value = VoicePlayback.Loading
        try {
            block(ticket)
        } catch (e: CancellationException) {
            if (pendingPlayback === job) release(VoicePlayback.Idle)
            throw e
        } catch (e: Exception) {
            if (pendingPlayback === job) release(VoicePlayback.Error(e.message ?: "cannot play audio"))
            throw e
        } finally {
            if (pendingPlayback === job) pendingPlayback = null
        }
    }

    private sealed interface StreamEvent {
        data class Pcm(val index: Int, val part: TtsAudioPart.Pcm, val speed: Float) : StreamEvent
        data class Fallback(val index: Int, val response: TtsResponse, val speed: Float = 1f) : StreamEvent
        data class Failed(val error: Exception) : StreamEvent
    }

    private data class Sentence(val index: Int, val speed: Float, val request: TtsRequest, val parts: Channel<PrefetchedPart>)

    private sealed interface PrefetchedPart {
        data class Part(val value: TtsAudioPart) : PrefetchedPart
        data class Error(val error: Exception) : PrefetchedPart
    }

    private suspend fun playStreams(
        ticket: Long,
        model: StreamingTtsModel,
        requests: Flow<TtsRequest>,
        stopOnFallback: Boolean,
        onStarted: () -> Unit,
    ): StreamEvent.Fallback? {
        var playingIndex = -1
        var fallback: StreamEvent.Fallback? = null
        var startedNotified = false
        fun notifyStartedOnce() {
            if (!startedNotified) {
                startedNotified = true
                onStarted()
            }
        }
        streamRequests(model, requests, stopOnFallback).collect { event ->
            when (event) {
                is StreamEvent.Pcm -> {
                    val part = event.part
                    val current = pcmTrack
                    if (event.index != playingIndex && current != null) {
                        if (current.sampleRate == part.sampleRate && current.channels == part.channels) {
                            current.writeSilence(SEGMENT_PAUSE_MS)
                            current.setSpeed(event.speed)
                        } else {
                            drainPcm(VoicePlayback.Loading)
                        }
                    }
                    playPcmChunk(ticket, part, event.speed, ::notifyStartedOnce)
                    playingIndex = event.index
                }
                is StreamEvent.Fallback -> {
                    if (stopOnFallback) {
                        fallback = event
                    } else {
                        drainPcm(VoicePlayback.Loading)
                        val completion = CompletableDeferred<VoicePlayback>(currentCoroutineContext().job)
                        prepareFile(
                            ticket,
                            event.response.bytes,
                            event.response.mime,
                            ::notifyStartedOnce,
                            completion,
                            hasNext = true,
                            speed = event.speed,
                        )
                        val result = completion.await()
                        if (result is VoicePlayback.Error) error(result.message)
                        playingIndex = event.index
                    }
                }
                is StreamEvent.Failed -> {
                    pcmTrack?.drain()
                    throw event.error
                }
            }
        }
        return fallback
    }

    private fun streamRequests(
        model: StreamingTtsModel,
        requests: Flow<TtsRequest>,
        stopOnFallback: Boolean,
    ): Flow<StreamEvent> = channelFlow {
        val outerScope = this
        // Prefetch the next sentence stream concurrently (`buffer(1)` across sentence streams) while
        // the current sentence's PCM frames are still draining to AudioTrack, eliminating inter-sentence gaps.
        val indexedRequests = flow {
            var idx = 0
            requests.collect { emit(idx++ to it) }
        }
        val prefetchedSentences = indexedRequests.map { (index, request) ->
            val speed = request.speed ?: 1f
            val partChannel = Channel<PrefetchedPart>(PCM_LOOKAHEAD_CHUNKS)
            val producer = outerScope.launch {
                try {
                    model.streamAudio(request).collect { part ->
                        partChannel.send(PrefetchedPart.Part(part))
                    }
                    partChannel.close()
                } catch (e: CancellationException) {
                    partChannel.close(e)
                    throw e
                } catch (e: Exception) {
                    partChannel.trySend(PrefetchedPart.Error(e))
                    partChannel.close()
                }
            }
            partChannel.invokeOnClose { producer.cancel() }
            Sentence(index, speed, request, partChannel)
        }.buffer(1)

        var halted = false
        try {
            prefetchedSentences.collect { (index, speed, request, partChannel) ->
                if (halted) {
                    partChannel.cancel()
                    return@collect
                }
                var complete: TtsResponse? = null
                var receivedPcm = false
                for (item in partChannel) {
                    when (item) {
                        is PrefetchedPart.Part -> {
                            check(complete == null) { "unexpected audio after a complete response" }
                            when (val part = item.value) {
                                is TtsAudioPart.Pcm -> {
                                    send(StreamEvent.Pcm(index, part, speed))
                                    receivedPcm = true
                                }
                                is TtsAudioPart.Complete -> {
                                    check(!receivedPcm) { "unexpected complete audio after PCM" }
                                    complete = part.response
                                }
                            }
                        }
                        is PrefetchedPart.Error -> {
                            // the connection broke in the middle of a sentence: it is said again whole (by the next voice
                            // if need be) instead of the answer ending there
                            val whole = if (receivedPcm) try { model.synthesize(request) } catch (e: CancellationException) { throw e } catch (_: Exception) { null } else null
                            if (whole != null) { complete = whole; break }
                            halted = true
                            send(StreamEvent.Failed(item.error))
                            return@collect
                        }
                    }
                }
                val response = complete
                if (!receivedPcm && response == null) {
                    halted = true
                    send(StreamEvent.Failed(IllegalStateException("empty audio stream")))
                    return@collect
                }
                if (response != null) {
                    if (stopOnFallback) halted = true
                    send(StreamEvent.Fallback(index, response, speed))
                }
            }
        } finally {
            outerScope.coroutineContext.cancelChildren()
        }
    }.buffer(PCM_LOOKAHEAD_CHUNKS)

    private suspend fun drainPcm(nextState: VoicePlayback = VoicePlayback.Idle) {
        val audio = pcmTrack ?: return
        // the position the track reports runs ahead of the loudspeaker: silence behind the last word, so that what is
        // thrown away when the track closes is not the word's end
        audio.writeSilence(TAIL_SILENCE_MS)
        audio.drain()
        // 只收 PCM 资源:流式会话可能还在继续(格式变化/回退到整段),代次不能作废
        pcmTrack = null
        runCatching { audio.close() }
        focus?.let { runCatching { audioManager.abandonAudioFocusRequest(it) } }
        focus = null
        _state.value = nextState
    }

    private suspend fun playPcmChunk(ticket: Long, chunk: TtsAudioPart.Pcm, speed: Float, onStarted: () -> Unit) {
        val first = pcmTrack == null
        val elderClear = runCatching { FeatureFlags.get(context).elderClearVoice() }.getOrDefault(false)
        val audio = pcmTrack ?: PcmAudioTrack(attributes, chunk.sampleRate, chunk.channels, speed, elderClear).also { track ->
            pcmTrack = track
            check(requestFocus { change ->
                // 代次作废或换了新轨道后,旧轨道上的焦点回调一律忽略
                if (pcmTrack === track && tickets.owns(ticket)) {
                    when (change) {
                        // another app began to play (YouTube just opened): the sentence is short, it is said to its end
                        AudioManager.AUDIOFOCUS_LOSS -> if (com.wangzan101.mika.velahub.orb.CallQuiet.now(context)) stop() else track.setVolume(1f)
                        AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> track.pause()
                        AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> track.setVolume(0.2f)
                        AudioManager.AUDIOFOCUS_GAIN -> {
                            track.setVolume(1f)
                            track.resume()
                        }
                    }
                }
            }) { "audio focus is not available" }
            track.resume()
        }
        check(audio.sampleRate == chunk.sampleRate && audio.channels == chunk.channels) { "PCM format changed during playback" }
        audio.setSpeed(speed)
        audio.write(chunk.bytes)
        if (first) {
            _state.value = VoicePlayback.Playing
            onStarted()
        }
    }

    private suspend fun prepareFile(
        ticket: Long,
        bytes: ByteArray,
        mime: String,
        onStarted: () -> Unit = {},
        completion: CompletableDeferred<VoicePlayback>? = null,
        hasNext: Boolean = false,
        speed: Float = 1f,
    ) {
        fun finishSegment(result: VoicePlayback) {
            // 中间段播完只收媒体资源,同轮后续段落还要继续用这个代次
            if (hasNext && result == VoicePlayback.Idle) {
                releaseMedia(VoicePlayback.Loading)
            } else {
                release(result)
            }
            completion?.complete(result)
        }

        val dir = File(context.cacheDir, "voice")
        val f = File(dir, "tts-${System.nanoTime()}.${extensionOf(mime)}")
        try {
            withContext(Dispatchers.IO) {
                dir.mkdirs()
                f.writeBytes(bytes)
            }
            // 写文件期间来了新请求:本次代次作废,不建播放器、不碰状态(文件由 finally 清掉)。
            // 必须抛出取消而不是静默返回,否则等这个 deferred 的协程会永远挂住
            if (!tickets.owns(ticket)) throw CancellationException("playback was replaced")
            file = f
            val mp = MediaPlayer()
            // 设置数据源等抛异常时 mp 还没交给 player,不在这里释放就漏掉原生播放器
            try {
                mp.apply {
                    setAudioAttributes(attributes)
                    setDataSource(f.absolutePath)
                    setOnPreparedListener { prepared ->
                        if (!tickets.owns(ticket) || player !== prepared) return@setOnPreparedListener
                        if (requestFocus(ticket, prepared)) {
                            _state.value = VoicePlayback.Playing
                            onStarted()
                            if (abs(speed - 1f) >= 0.005f) {
                                runCatching {
                                    prepared.playbackParams = PlaybackParams()
                                        .allowDefaults()
                                        .setSpeed(speed.coerceIn(0.5f, 2.0f))
                                        .setPitch(1.0f)
                                }
                            }
                            prepared.start()
                        } else {
                            finishSegment(VoicePlayback.Error("audio focus is not available"))
                        }
                    }
                    setOnCompletionListener { if (tickets.owns(ticket) && player === it) finishSegment(VoicePlayback.Idle) }
                    setOnErrorListener { failed, what, extra ->
                        if (tickets.owns(ticket) && player === failed) finishSegment(VoicePlayback.Error("player error $what/$extra"))
                        true
                    }
                }
            } catch (e: Throwable) {
                mp.release()
                throw e
            }
            player = mp
            mp.prepareAsync()
        } catch (e: CancellationException) {
            if (tickets.owns(ticket)) release(VoicePlayback.Idle)
            throw e
        } catch (e: Exception) {
            // 代次已作废的旧请求:本轮已被顶替,同样以取消退出,不留下等不到的 deferred
            if (!tickets.owns(ticket)) throw CancellationException("playback was replaced")
            finishSegment(VoicePlayback.Error(e.message ?: "cannot play audio"))
        } finally {
            // 没落地的临时文件(被新请求顶替、中途取消)不留盘上
            if (file !== f) f.delete()
        }
    }

    /** 停下来并释放。 */
    fun stop() = finish(VoicePlayback.Idle)

    fun fail(message: String) = finish(VoicePlayback.Error(message))

    private fun requestFocus(ticket: Long, mp: MediaPlayer): Boolean {
        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(attributes)
            .setOnAudioFocusChangeListener { change ->
                // 焦点回调挂在旧播放器上时,代次和实例都对不上,直接忽略
                if (!tickets.owns(ticket) || player !== mp) return@setOnAudioFocusChangeListener
                when (change) {
                    AudioManager.AUDIOFOCUS_LOSS -> if (com.wangzan101.mika.velahub.orb.CallQuiet.now(context)) stop() else mp.setVolume(1f, 1f)
                    AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> if (mp.isPlaying) mp.pause()
                    AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> mp.setVolume(0.2f, 0.2f)
                    AudioManager.AUDIOFOCUS_GAIN -> {
                        mp.setVolume(1f, 1f)
                        if (!mp.isPlaying) runCatching { mp.start() }
                    }
                }
            }
            .build()
        focus = req
        return audioManager.requestAudioFocus(req) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    private fun requestFocus(onFocusChange: (Int) -> Unit): Boolean {
        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(attributes)
            .setOnAudioFocusChangeListener { onFocusChange(it) }
            .build()
        focus = req
        return audioManager.requestAudioFocus(req) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    private fun finish(state: VoicePlayback) {
        val job = pendingPlayback
        pendingPlayback = null
        job?.cancel()
        release(state)
    }

    private fun release(state: VoicePlayback) {
        // 作废当前代次:prepare 在路上的回调、旧播放器上的回调此后一律丢弃
        tickets.invalidate()
        releaseMedia(state)
    }

    /** 只释放播放器、PCM、焦点和临时文件,不作废代次:同轮分段之间仍要继续用。 */
    private fun releaseMedia(state: VoicePlayback) {
        val oldPlayer = player
        player = null
        runCatching { oldPlayer?.release() }
        runCatching { pcmTrack?.close() }
        pcmTrack = null
        focus?.let { runCatching { audioManager.abandonAudioFocusRequest(it) } }
        focus = null
        file?.delete()
        file = null
        _state.value = state
    }

    private fun extensionOf(mime: String): String = when (mime.substringAfter('/', "").lowercase()) {
        "mpeg", "mp3" -> "mp3"
        "ogg", "opus" -> "ogg"
        "aac" -> "aac"
        "flac" -> "flac"
        "wav", "x-wav" -> "wav"
        else -> "wav"
    }

    private companion object {
        // 每块最多 8 KiB，44.1 kHz 单声道大约可预读 2.2 秒。
        const val PCM_LOOKAHEAD_CHUNKS = 24
        const val SEGMENT_PAUSE_MS = 40
        const val TAIL_SILENCE_MS = 200
    }
}
