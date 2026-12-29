package com.wangzan101.mika.velahub.live

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaFormat
import android.os.Build
import com.wangzan101.mika.core.reflex.live.LiveProtocol
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** The microphone's sound as Opus packets of [LiveProtocol.FRAME_MS], made by Android's own encoder. One thread only. */
internal class OpusOut : AutoCloseable {
    private val codec = MediaCodec.createEncoderByType(OPUS)
    private val info = MediaCodec.BufferInfo()
    private var fed = 0L

    init {
        codec.configure(MediaFormat.createAudioFormat(OPUS, LiveProtocol.IN_RATE, 1).apply { setInteger(MediaFormat.KEY_BIT_RATE, 24_000) }, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()
    }

    fun packets(pcm: ShortArray, each: (ByteArray) -> Unit) {
        var from = 0
        while (from < pcm.size) {
            val i = codec.dequeueInputBuffer(WAIT_US)
            if (i >= 0) {
                val room = codec.getInputBuffer(i)!!.order(ByteOrder.nativeOrder())
                room.clear()
                val n = minOf(pcm.size - from, room.remaining() / 2)
                room.asShortBuffer().put(pcm, from, n)
                codec.queueInputBuffer(i, 0, n * 2, fed * 1_000_000 / LiveProtocol.IN_RATE, 0)
                fed += n
                from += n
            }
            drain(each)
        }
    }

    private fun drain(each: (ByteArray) -> Unit) {
        while (true) {
            val o = codec.dequeueOutputBuffer(info, 0)
            if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) continue
            if (o < 0) return
            if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                val b = codec.getOutputBuffer(o)!!
                b.position(info.offset); b.limit(info.offset + info.size)
                each(ByteArray(info.size).also(b::get))
            }
            codec.releaseOutputBuffer(o, false)
        }
    }

    override fun close() { runCatching { codec.stop() }; codec.release() }
}

/**
 * Vela's voice as it comes from the server: Opus packets decoded and played at once. [write] and [flush] on one thread,
 * [left] from any.
 */
internal class OpusIn(rate: Int) : AutoCloseable {
    private val codec = MediaCodec.createDecoderByType(OPUS)
    private val info = MediaCodec.BufferInfo()
    private var track: AudioTrack? = null
    private var at = 0L
    @Volatile private var written = 0L
    /** Silence behind the last words, part of the head's way from the next sentence on. */
    private var padded = 0

    init {
        val head = ByteBuffer.allocate(19).order(ByteOrder.LITTLE_ENDIAN).put("OpusHead".toByteArray()).put(1).put(1).putShort(0).putInt(rate).putShort(0).put(0).apply { flip() }
        fun nanos(n: Long) = ByteBuffer.allocate(8).order(ByteOrder.nativeOrder()).putLong(n).apply { flip() }
        codec.configure(MediaFormat.createAudioFormat(OPUS, OUT_RATE, 1).apply {
            setByteBuffer("csd-0", head); setByteBuffer("csd-1", nanos(0)); setByteBuffer("csd-2", nanos(80_000_000))
        }, null, null, 0)
        codec.start()
    }

    fun write(packet: ByteArray) {
        val i = codec.dequeueInputBuffer(WAIT_US)
        if (i >= 0) {
            codec.getInputBuffer(i)!!.apply { clear(); put(packet) }
            codec.queueInputBuffer(i, 0, packet.size, at, 0)
            at += 20_000
        }
        while (true) {
            val o = codec.dequeueOutputBuffer(info, 5_000)
            if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { open(codec.outputFormat); continue }
            if (o < 0) return
            if (info.size > 0) {
                val t = track ?: open(codec.outputFormat)
                written += padded; padded = 0
                val b = codec.getOutputBuffer(o)!!
                b.position(info.offset); b.limit(info.offset + info.size)
                val n = t.write(b, info.size, AudioTrack.WRITE_BLOCKING)
                if (n > 0) written += n / 2 / t.channelCount
                if (t.playState != AudioTrack.PLAYSTATE_PLAYING) t.play()
            }
            codec.releaseOutputBuffer(o, false)
        }
    }

    private fun open(f: MediaFormat): AudioTrack {
        track?.let { return it }
        val rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        val mask = if (f.getInteger(MediaFormat.KEY_CHANNEL_COUNT) == 1) AudioFormat.CHANNEL_OUT_MONO else AudioFormat.CHANNEL_OUT_STEREO
        val least = AudioTrack.getMinBufferSize(rate, mask, AudioFormat.ENCODING_PCM_16BIT)
        return AudioTrack.Builder()
            // as Vela's other voices: it follows the media volume the person has set
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setChannelMask(mask).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
            .setBufferSizeInBytes(maxOf(least * 2, rate / 5 * 2)).setTransferMode(AudioTrack.MODE_STREAM).build().also {
                if (Build.VERSION.SDK_INT >= 31) it.setStartThresholdInFrames(rate / 25)
                track = it
            }
    }

    /** Milliseconds of voice written but not heard yet. */
    val left: Long get() = track?.let { (written - (it.playbackHeadPosition.toLong() and 0xffffffffL)).coerceAtLeast(0) * 1_000 / it.sampleRate } ?: 0

    /** The last words are only played once the track's buffer has filled up behind them: with silence, which [left] leaves out. */
    fun ended() {
        val t = track ?: return
        val quiet = ShortArray(t.bufferSizeInFrames * t.channelCount)
        padded = runCatching { t.write(quiet, 0, quiet.size, AudioTrack.WRITE_NON_BLOCKING) }.getOrDefault(0).coerceAtLeast(0) / t.channelCount
    }

    /** Silent at once; what comes after begins anew. */
    fun flush() {
        track?.release()
        track = null
        written = 0; padded = 0
        runCatching { codec.flush() }
    }

    override fun close() { track?.release(); track = null; runCatching { codec.stop() }; codec.release() }

    private companion object { const val OUT_RATE = 48_000 }
}

private const val OPUS = MediaFormat.MIMETYPE_AUDIO_OPUS
private const val WAIT_US = 20_000L
