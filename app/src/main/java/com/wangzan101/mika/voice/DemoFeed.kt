package com.wangzan101.mika.voice

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import com.wangzan101.mika.BuildConfig
import java.io.File

/**
 * Debug builds only, for filming and hands-free tests. Vela itself runs unchanged; only what comes in from outside is staged:
 * - `am broadcast -a com.wangzan101.mika.debug.HEAR --es wav demo/a.wav` puts a 16 kHz mono WAV from `files/` into the
 *   microphone as if someone spoke it, once Vela listens and has been silent for a moment;
 * - `--ez on true` starts demo mode: the room is not heard, and family is not really messaged (the text is logged);
 *   `--ez over true` puts the WAV in while Vela is speaking (someone talks over it, or its own echo);
 *   `--es real "Tên"` lets messages and calls to that one person, and nobody else, really go out;
 *   `--ez on false` ends it; `--es photo demo/box.png` stands in for the camera picture.
 * Logs under the tag VelaDemo carry the wall clock, so a video can be cut to them.
 */
object DemoFeed {
    private const val ACTION = "com.wangzan101.mika.debug.HEAR"
    private const val TAG = "VelaDemo"
    private const val QUIET_MS = 700L

    @Volatile var on = false
        private set
    @Volatile var photo: File? = null
        private set
    /** The only person who is really written to or rung while testing. */
    @Volatile var real: String? = null
        private set

    private val lock = Any()
    private var sound: ShortArray? = null
    private var name = ""
    private var quietSince = 0L
    private var over = false

    fun register(context: Context, speaking: () -> Boolean) {
        if (!BuildConfig.TEST_HOOKS) return
        this.speaking = speaking
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, intent: Intent?) {
                intent ?: return
                if (intent.hasExtra("on")) { on = intent.getBooleanExtra("on", false); if (on) com.wangzan101.mika.velahub.live.SlowMain.watch(); if (!on) { photo = null; real = null; synchronized(lock) { sound = null; began = 0 } } }
                intent.getStringExtra("real")?.let { real = it.ifBlank { null } }
                intent.getStringExtra("photo")?.let { p -> photo = File(context.filesDir, p).takeIf { it.isFile } }
                intent.getStringExtra("wav")?.let { w ->
                    val pcm = runCatching { Wav.decode(File(context.filesDir, w).readBytes()) }.getOrNull() ?: return log("no $w")
                    synchronized(lock) { sound = pcm; name = w; began = 0; quietSince = 0; over = intent.getBooleanExtra("over", false) }
                }
                log("on=$on photo=${photo?.name} wav=${intent.getStringExtra("wav")}")
            }
        }
        runCatching { ContextCompat.registerReceiver(context, receiver, IntentFilter(ACTION), ContextCompat.RECEIVER_EXPORTED) }
    }

    private var speaking: () -> Boolean = { false }
    fun log(s: String) { if (BuildConfig.TEST_HOOKS) Log.i(TAG, "${System.currentTimeMillis()} $s") }

    /** Called by the recorder for every block it read: [reader] is that recorder. */
    fun into(reader: Any, buf: ShortArray, n: Int) {
        if (!BuildConfig.TEST_HOOKS || (!on && sound == null)) return
        synchronized(lock) {
            // a quiet room rather than digital zero, which some detectors treat as a dead microphone
            if (on) for (i in 0 until n) buf[i] = ((i * 7919) % 5 - 2).toShort()
            val s = sound ?: return
            val now = SystemClock.uptimeMillis()
            if (began == 0L) {
                // over Vela's voice: once it has been speaking for a moment; otherwise once it has been silent for one
                if (speaking() != over) { quietSince = 0; return }
                if (quietSince == 0L) quietSince = now
                if (now - quietSince < QUIET_MS) return
                began = now
                places.clear()
                log("say $name ${s.size * 1000L / Wav.RATE}")
            }
            // as in a room: every open microphone hears the same moment, also while Vela hands over from one to the next
            var from = places[reader] ?: (((now - began) * Wav.RATE / 1000).toInt() - if (places.isEmpty()) 0 else n)
            for (i in 0 until n) { if (from in s.indices) buf[i] = s[from]; from++ }
            places[reader] = from
            if (from >= s.size) { sound = null; began = 0; quietSince = 0; places.clear(); log("said $name") }
        }
    }
    private var began = 0L
    private val places = java.util.WeakHashMap<Any, Int>()
}
