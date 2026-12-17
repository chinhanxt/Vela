package com.wangzan101.mika.voice

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.PlaybackParams
import android.os.Build
import android.os.SystemClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs

/** 16 位 PCM 输出最少要多大缓冲(字节);设备不支持这种格式时 ≤ 0。 */
internal fun pcm16MinBuffer(sampleRate: Int, channelMask: Int = AudioFormat.CHANNEL_OUT_MONO): Int =
    AudioTrack.getMinBufferSize(sampleRate, channelMask, AudioFormat.ENCODING_PCM_16BIT)

/** 流式写入的 16 位 PCM 播放轨道(还没 play);参数不被支持时 build 抛 UnsupportedOperationException。 */
internal fun pcm16Track(
    attributes: AudioAttributes,
    sampleRate: Int,
    bufferBytes: Int,
    channelMask: Int = AudioFormat.CHANNEL_OUT_MONO,
): AudioTrack = AudioTrack.Builder()
    .setAudioAttributes(attributes)
    .setAudioFormat(
        AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(sampleRate)
            .setChannelMask(channelMask)
            .build(),
    )
    .setBufferSizeInBytes(bufferBytes)
    .setTransferMode(AudioTrack.MODE_STREAM)
    .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
    .build()

internal fun normalizePcmPlaybackSpeed(speed: Float): Float =
    if (speed.isFinite() && speed > 0f) speed.coerceIn(0.25f, 4.0f) else 1f

/** Writes PCM16LE with backpressure, hardware [PlaybackParams] speed scaling, and drains final frames before release. */
internal class PcmAudioTrack(
    attributes: AudioAttributes,
    val sampleRate: Int,
    val channels: Int,
    speed: Float = 1f,
    elderClear: Boolean = false,
) {
    private val lock = Any()
    private val frameBytes = channels * Short.SIZE_BYTES
    private val framesWritten = AtomicLong(0L)
    private val startFrames: Int
    private var track: AudioTrack?
    private var masteringEffects: AutoCloseable? = null
    private var currentSpeed: Float = normalizePcmPlaybackSpeed(speed)
    private var lastAppliedSpeed: Float = Float.NaN
    private var speedApplied: Boolean = false
    @Volatile
    private var needsFadeIn: Boolean = true

    val speed: Float
        get() = synchronized(lock) { currentSpeed }

    init {
        val channelMask = when (channels) {
            1 -> AudioFormat.CHANNEL_OUT_MONO
            2 -> AudioFormat.CHANNEL_OUT_STEREO
            else -> error("unsupported PCM channel count: $channels")
        }
        val minBufferBytes = pcm16MinBuffer(sampleRate, channelMask)
        check(minBufferBytes > 0) { "unsupported PCM format: $sampleRate Hz, $channels channels" }
        val rawBytes = maxOf(minBufferBytes * 3, sampleRate * frameBytes / 4)
        val bufferBytes = ((rawBytes + frameBytes - 1) / frameBytes) * frameBytes
        val audioTrack = pcm16Track(attributes, sampleRate, bufferBytes, channelMask)
        try {
            check(audioTrack.state == AudioTrack.STATE_INITIALIZED) { "cannot initialize PCM playback" }
            startFrames = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val target = (sampleRate / 25).coerceIn(1, audioTrack.bufferSizeInFrames)
                audioTrack.setStartThresholdInFrames(target)
            } else {
                audioTrack.bufferSizeInFrames
            }
            masteringEffects = runCatching {
                VelaAudioDsp.attachOutputMasteringEffects(
                    audioSessionId = audioTrack.audioSessionId,
                    elderClearVoice = elderClear,
                    sampleRate = sampleRate,
                    channels = channels,
                )
            }.getOrNull()
            applySpeedLocked(audioTrack, currentSpeed)
        } catch (e: Exception) {
            runCatching { masteringEffects?.close() }
            masteringEffects = null
            audioTrack.release()
            throw e
        }
        track = audioTrack
    }

    private fun applySpeedLocked(audio: AudioTrack, targetSpeed: Float) {
        if (abs(targetSpeed - 1f) < 0.005f && !speedApplied) {
            lastAppliedSpeed = 1f
            return
        }
        val applied = runCatching {
            audio.playbackParams = PlaybackParams().allowDefaults().setSpeed(targetSpeed).setPitch(1.0f)
        }.isSuccess || runCatching {
            audio.playbackParams = PlaybackParams().setSpeed(targetSpeed)
        }.isSuccess
        if (applied) {
            speedApplied = true
            lastAppliedSpeed = targetSpeed
        }
    }

    fun setSpeed(speed: Float) = synchronized(lock) {
        val next = normalizePcmPlaybackSpeed(speed)
        if (lastAppliedSpeed.isFinite() && abs(next - lastAppliedSpeed) < 0.005f) return@synchronized
        currentSpeed = next
        track?.let { applySpeedLocked(it, next) }
    }

    fun pause() = synchronized(lock) { track?.pause() }

    fun resume() = synchronized(lock) {
        track?.let { audio ->
            applySpeedLocked(audio, currentSpeed)
            audio.play()
            applySpeedLocked(audio, currentSpeed)
        }
    }

    fun setVolume(volume: Float) = synchronized(lock) { track?.setVolume(volume) }

    fun close() {
        synchronized(lock) {
            val audio = track ?: return
            track = null
            runCatching { masteringEffects?.close() }
            masteringEffects = null
            runCatching { audio.pause() }
            runCatching { audio.flush() }
            audio.release()
        }
    }

    suspend fun write(bytes: ByteArray) {
        require(bytes.size % frameBytes == 0) { "incomplete PCM frame" }
        if (bytes.isEmpty()) return
        if (needsFadeIn) {
            VelaAudioDsp.applyCosineMicroFadePcm16Le(
                bytes = bytes,
                length = bytes.size,
                sampleRate = sampleRate,
                fadeInMs = 4,
                fadeOutMs = 0,
                channels = channels,
            )
            needsFadeIn = false
        }
        writeSlice(bytes, 0, bytes.size)
    }

    private suspend fun writeSlice(bytes: ByteArray, startOffset: Int, length: Int) = withContext(Dispatchers.IO) {
        var offset = startOffset
        val end = startOffset + length
        var lastProgressAt = SystemClock.elapsedRealtime()
        while (offset < end) {
            ensureActive()
            val count = synchronized(lock) {
                val audio = track ?: throw CancellationException()
                audio.write(bytes, offset, end - offset, AudioTrack.WRITE_NON_BLOCKING)
            }
            check(count >= 0 && count % frameBytes == 0) { "PCM write failed: $count" }
            if (count == 0) {
                lastProgressAt = awaitPlaybackProgress(lastProgressAt)
            } else {
                framesWritten.addAndGet((count / frameBytes).toLong())
                offset += count
                lastProgressAt = SystemClock.elapsedRealtime()
            }
        }
    }

    suspend fun writeSilence(durationMillis: Int) {
        if (durationMillis <= 0) return
        val totalBytes = (sampleRate.toLong() * durationMillis / 1_000L).toInt() * frameBytes
        writeZeroBytes(totalBytes)
        needsFadeIn = true
    }

    private suspend fun writeZeroBytes(totalBytes: Int) {
        var remaining = totalBytes
        val maxAligned = (ZERO_CHUNK.size / frameBytes) * frameBytes
        while (remaining > 0) {
            val chunk = minOf(remaining, maxAligned)
            writeSlice(ZERO_CHUNK, 0, chunk)
            remaining -= chunk
        }
    }

    suspend fun drain() = withContext(Dispatchers.IO) {
        val finalFrame = framesWritten.get()
        var lastPosition = 0L
        var lastProgressAt = SystemClock.elapsedRealtime()
        while (true) {
            ensureActive()
            val played = playbackHeadFrames()
            if (played >= finalFrame) break
            if (played > lastPosition) {
                lastPosition = played
                lastProgressAt = SystemClock.elapsedRealtime()
            }

            // A restart after an underrun can require the start threshold again.
            val queuedFrames = framesWritten.get() - played
            if (queuedFrames < startFrames) {
                writeZeroBytes((startFrames - queuedFrames.toInt()) * frameBytes)
            }
            lastProgressAt = awaitPlaybackProgress(lastProgressAt)
        }
    }

    private fun playbackHeadFrames(): Long = synchronized(lock) {
        val audio = track ?: throw CancellationException()
        audio.playbackHeadPosition.toLong() and 0xFFFF_FFFFL
    }

    private suspend fun awaitPlaybackProgress(lastProgressAt: Long): Long {
        val paused = synchronized(lock) {
            val audio = track ?: throw CancellationException()
            audio.playState == AudioTrack.PLAYSTATE_PAUSED
        }
        val now = SystemClock.elapsedRealtime()
        check(paused || now - lastProgressAt < STALL_TIMEOUT_MS) { "PCM playback stalled" }
        delay(POLL_MS)
        return if (paused) now else lastProgressAt
    }

    private companion object {
        const val POLL_MS = 5L
        const val STALL_TIMEOUT_MS = 5_000L
        val ZERO_CHUNK = ByteArray(2048)
    }
}
