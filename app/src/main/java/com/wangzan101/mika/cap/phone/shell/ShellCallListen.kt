package com.wangzan101.mika.cap.phone.shell

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.util.Log
import kotlin.concurrent.thread

/**
 * Only listens to a call that a person is having (the scam guard): nothing is muted, nothing is played into it and the
 * loudspeaker is not needed. A SIM call is taken from the phone network's own voice stream; a Zalo or Messenger call from
 * what the app plays (the other side's voice). Mono 16 kHz PCM16LE through a pipe, until the owner stops or dies.
 */
@SuppressLint("PrivateApi", "DiscouragedPrivateApi", "MissingPermission")
internal class ShellCallListen(private val context: Context) {
    private class Session(val owner: IBinder, val record: AudioRecord, val release: () -> Unit) {
        @Volatile var stopped = false
        val death = IBinder.DeathRecipient { stopped = true }
    }

    private var active: Session? = null
    private val manager: AudioManager by lazy { AudioManager::class.java.getConstructor(Context::class.java).newInstance(context) }

    @Synchronized
    fun open(owner: IBinder): Bundle {
        active?.let(::finish)
        val errors = ArrayList<String>()
        val ways: List<Pair<String, () -> Pair<AudioRecord, () -> Unit>>> = when (manager.mode) {
            AudioManager.MODE_IN_CALL -> listOf(
                "sim_both" to { source(MediaRecorder.AudioSource.VOICE_CALL) to {} },
                "sim_other" to { source(MediaRecorder.AudioSource.VOICE_DOWNLINK) to {} },
            )
            AudioManager.MODE_IN_COMMUNICATION -> listOf("app_other" to ::appVoice)
            else -> return Bundle().apply { putBoolean("ready", false); putString("reason", "no call is under way") }
        }
        for ((name, make) in ways) {
            var made: Pair<AudioRecord, () -> Unit>? = null
            try {
                made = make()
                val (record, release) = made
                check(record.state == AudioRecord.STATE_INITIALIZED) { "not initialized" }
                record.startRecording()
                check(record.recordingState == AudioRecord.RECORDSTATE_RECORDING) { "did not start" }
                val pipe = ParcelFileDescriptor.createPipe()
                val session = Session(owner, record, release)
                owner.linkToDeath(session.death, 0)
                active = session
                pump(session, pipe[1])
                return Bundle().apply {
                    putBoolean("ready", true)
                    putString("source", name)
                    putInt("rate", RATE)
                    putParcelable("audio", pipe[0])
                }
            } catch (e: Throwable) {
                val why = (e as? java.lang.reflect.InvocationTargetException)?.targetException ?: e
                errors += "$name: ${why.javaClass.simpleName} ${why.message.orEmpty().take(120)}"
                made?.let { (r, release) -> runCatching { r.release() }; runCatching(release) }
            }
        }
        return Bundle().apply { putBoolean("ready", false); putString("reason", errors.joinToString("; ")) }
    }

    @Synchronized
    fun stop(owner: IBinder) { active?.takeIf { it.owner == owner }?.let(::finish) }

    @Synchronized
    fun stopAll() { active?.let(::finish) }

    private fun finish(s: Session) {
        s.stopped = true
        if (active === s) active = null
    }

    private fun pump(s: Session, out: ParcelFileDescriptor) = thread(name = "vela-call-listen", isDaemon = true) {
        try {
            ParcelFileDescriptor.AutoCloseOutputStream(out).use { o ->
                val buf = ByteArray(RATE / 10 * 2)
                while (!s.stopped) {
                    val n = s.record.read(buf, 0, buf.size)
                    if (n < 0) break
                    if (n > 0) o.write(buf, 0, n)
                }
            }
        } catch (_: java.io.IOException) {
            // the reader closed its end: the call is over for it
        } catch (t: Throwable) {
            Log.w(TAG, "call listening stopped", t)
        } finally {
            runCatching { s.record.stop() }
            runCatching { s.record.release() }
            runCatching(s.release)
            runCatching { s.owner.unlinkToDeath(s.death, 0) }
            synchronized(this) { if (active === s) active = null }
        }
    }

    private fun format() = AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(RATE)
        .setChannelMask(AudioFormat.CHANNEL_IN_MONO).build()

    private fun source(which: Int): AudioRecord = AudioRecord.Builder().apply {
        if (Build.VERSION.SDK_INT >= 31) setContext(context)
        setAudioSource(which)
        setAudioFormat(format())
        setBufferSizeInBytes(maxOf(AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT), RATE))
    }.build()

    /**
     * What a calling app plays, still heard as usual by the person. The platform keeps this from ordinary apps and offers
     * it to shell only through hidden classes (Android 13+); any difference in them ends in the microphone being used.
     */
    private fun appVoice(): Pair<AudioRecord, () -> Unit> {
        check(Build.VERSION.SDK_INT >= 33) { "needs Android 13" }
        val int = Int::class.javaPrimitiveType!!
        val ruleClass = Class.forName("android.media.audiopolicy.AudioMixingRule")
        val rules = Class.forName("android.media.audiopolicy.AudioMixingRule\$Builder").getConstructor().newInstance()
        val r = rules.javaClass
        r.getMethod("setTargetMixRole", int).invoke(rules, ruleClass.getField("MIX_ROLE_PLAYERS").getInt(null))
        r.getMethod("addMixRule", int, Any::class.java).invoke(rules, ruleClass.getField("RULE_MATCH_ATTRIBUTE_USAGE").getInt(null),
            AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION).build())
        r.getMethod("voiceCommunicationCaptureAllowed", Boolean::class.javaPrimitiveType).invoke(rules, true)
        val rule = r.getMethod("build").invoke(rules)

        val mixClass = Class.forName("android.media.audiopolicy.AudioMix")
        val mixes = Class.forName("android.media.audiopolicy.AudioMix\$Builder").getConstructor(ruleClass).newInstance(rule)
        mixes.javaClass.getMethod("setFormat", AudioFormat::class.java).invoke(mixes, format())
        val loopAndRender = mixClass.getField("ROUTE_FLAG_LOOP_BACK").getInt(null) or mixClass.getField("ROUTE_FLAG_RENDER").getInt(null)
        mixes.javaClass.getMethod("setRouteFlags", int).invoke(mixes, loopAndRender)
        val mix = mixes.javaClass.getMethod("build").invoke(mixes)

        val policyClass = Class.forName("android.media.audiopolicy.AudioPolicy")
        val policies = Class.forName("android.media.audiopolicy.AudioPolicy\$Builder").getConstructor(Context::class.java).newInstance(context)
        policies.javaClass.getMethod("addMix", mixClass).invoke(policies, mix)
        val policy = policies.javaClass.getMethod("build").invoke(policies)
        val status = AudioManager::class.java.getDeclaredMethod("registerAudioPolicyStatic", policyClass).apply { isAccessible = true }.invoke(null, policy) as Int
        check(status == 0) { "audio policy refused ($status)" }
        val release = {
            AudioManager::class.java.getDeclaredMethod("unregisterAudioPolicyAsyncStatic", policyClass).apply { isAccessible = true }.invoke(null, policy)
            Unit
        }
        return try {
            (policyClass.getMethod("createAudioRecordSink", mixClass).invoke(policy, mix) as AudioRecord) to release
        } catch (e: Throwable) {
            runCatching(release)
            throw e
        }
    }

    companion object {
        private const val TAG = "VelaCallListen"
        const val RATE = 16_000
    }
}
