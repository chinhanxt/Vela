package com.wangzan101.mika.voice

import android.content.Context
import android.os.SystemClock
import android.util.Log
import com.wangzan101.mika.voice.model.VoiceModelEnvironment
import com.wangzan101.mika.voice.ondevice.InstalledVoicePack
import com.wangzan101.mika.voice.ondevice.OnDeviceEngines
import com.wangzan101.mika.voice.ondevice.VoicePackInstaller
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.launch

/**
 * Vela's second ear: Gipformer v3 (the Zalo AI Challenge 2026 LifeMate winners' Vietnamese recogniser), when its voice
 * pack is installed, writes down again the turn the first ear (the on-device Zipformer) heard, leaning towards the names
 * this person uses. The two readings are put together by [com.wangzan101.mika.core.reflex.EarFusion].
 *
 * Decoding runs in its own scope: whoever waits for it gives up after a limit without cancelling the native decoding (a
 * cancelled one would block the engine for the next turn).
 */
object SecondEar {
    const val PACK = "gipformer-v3-vi"
    private const val TAG = "VelaEar2"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /**
     * A server does the hearing right now ([com.wangzan101.mika.velahub.live.LiveTalk]): the big model, several hundred
     * megabytes on phones that have three gigabytes in all, stays out of memory. The small one still waits for "Vela ơi".
     */
    @Volatile var spared: () -> Boolean = { false }

    /** Out of memory at once instead of after its idle time. */
    fun letGo() { if (spared()) runCatching { OnDeviceEngines.shared.release(PACK) } }

    /** The installed second-ear pack on a phone that can run it, or null. */
    fun pack(context: Context): InstalledVoicePack? = if (spared()) null else runCatching {
        val env = VoiceModelEnvironment.get(context)
        val entry = env.voicePackCatalog?.invoke()?.entry(PACK) ?: return null
        if (env.voicePackBackends?.find(entry.backend)?.abiSupported() != true) return null
        env.voicePacks?.installedAny(entry)
    }.getOrNull()

    /** Loads the model in the background (when Vela starts listening), so the first turn does not wait for it. */
    fun prewarm(context: Context) {
        pack(context)?.let(OnDeviceEngines.shared::prewarm)
    }

    /**
     * Both ears loaded ahead (3 to 5 s each on a Galaxy A17): when Vela's screen comes up or a reminder is about to ask,
     * so the first answer is not the slow one.
     */
    fun prewarmBoth(context: Context) {
        scope.launch {
            runCatching {
                val env = VoiceModelEnvironment.get(context)
                env.voicePackCatalog?.invoke()?.entry(FIRST_PACK)?.let { env.voicePacks?.installedAny(it) }?.let(OnDeviceEngines.shared::prewarm)
            }
            prewarm(context)
        }
    }

    /**
     * The quick ear is what hears "dừng lại" and "khoan" while Vela works or speaks. It is too large for the package, so a
     * phone that has none gets it by itself, over a line that costs nothing; otherwise the settings page offers it.
     */
    fun fetchFirst(context: Context) {
        scope.launch {
            runCatching {
                val env = VoiceModelEnvironment.get(context)
                val entry = env.voicePackCatalog?.invoke()?.entry(FIRST_PACK) ?: return@launch Unit.also { Log.i(TAG, "no catalog of ears yet") }
                val installer = VoicePackInstaller.get(context)
                val installed = env.voicePacks?.installedAny(entry) != null
                val line = installer.preflight(entry)
                if (wants(installed, line)) Log.i(TAG, if (installer.download(entry)) "fetching the quick ear" else "the quick ear is being fetched already")
                else if (!installed) Log.i(TAG, "quick ear not fetched now: ${line.javaClass.simpleName}")
            }.onFailure { Log.w(TAG, "quick ear not fetched: ${it.javaClass.simpleName}") }
        }
    }

    internal fun wants(installed: Boolean, line: VoicePackInstaller.Preflight): Boolean = !installed && line == VoicePackInstaller.Preflight.Ready

    private const val FIRST_PACK = "zipformer-vi-int8"

    /**
     * Writes a short clip down with the quicker of the installed ears (about 0.1 s per second of sound), or gives null when
     * none is installed: used to find out whether somebody really talks while Vela is speaking.
     */
    fun quick(context: Context): (suspend (ShortArray) -> String)? {
        val pack = runCatching {
            val env = VoiceModelEnvironment.get(context)
            val entry = env.voicePackCatalog?.invoke()?.entry(FIRST_PACK) ?: return@runCatching null
            if (env.voicePackBackends?.find(entry.backend)?.abiSupported() != true) null else env.voicePacks?.installedAny(entry)
        }.getOrNull() ?: pack(context) ?: return null
        return { pcm ->
            // in its own scope: giving up on it must not cancel the native decoding
            val words = scope.async { runCatching { OnDeviceEngines.shared.engine(pack).transcribe(pcm, "vi") }.getOrNull().orEmpty() }
            words.await().trim()
        }
    }

    /** Starts writing [pcm] (16 kHz mono) down; null when it failed or heard nothing. */
    fun hear(pack: InstalledVoicePack, pcm: ShortArray, hotwords: List<String>): Deferred<String?> = scope.async {
        val t0 = SystemClock.uptimeMillis()
        runCatching { OnDeviceEngines.shared.engine(pack).transcribe(pcm, "vi", hotwords) }
            .onSuccess { Log.i(TAG, "wrote ${pcm.size * 1000L / Wav.RATE} ms of sound in ${SystemClock.uptimeMillis() - t0} ms, ${hotwords.size} hotwords") }
            .onFailure { Log.w(TAG, "second ear failed: ${it.javaClass.simpleName} ${it.message}") }
            .getOrNull()?.trim()?.takeIf { t -> t.any(Char::isLetterOrDigit) }
    }
}

/**
 * When the two ears heard the last sentence differently: the other reading, told to the brain next to the person's words
 * (a note at the end of the request, not their words), so it can choose by the conversation or ask back.
 */
object EarNote {
    private class Note(val text: String, val other: String, val at: Long)
    @Volatile private var note: Note? = null

    fun set(text: String, other: String?) {
        note = other?.let { Note(text.trim(), it.trim(), SystemClock.uptimeMillis()) }
    }

    /** The note for [lastUserText] when it is the sentence the ears just heard. */
    fun forText(lastUserText: String): String? {
        val n = note ?: return null
        if (SystemClock.uptimeMillis() - n.at > FRESH_MS || lastUserText.trim() != n.text) return null
        return "Ghi chú về giọng nói (không phải lời của bác): tai thứ hai của Vela nghe câu cuối là «${n.other}». " +
            "Nếu hai bản khác nhau ở tên người, số điện thoại, số tiền hay giờ giấc mà cuộc trò chuyện không cho biết bản nào đúng, " +
            "hãy hỏi lại bác một câu ngắn trước khi làm."
    }

    private const val FRESH_MS = 2 * 60_000L
}
