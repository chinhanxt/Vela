package com.wangzan101.mika.voice

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import com.wangzan101.mika.BuildConfig
import com.wangzan101.mika.voice.model.VoiceModelEnvironment
import com.wangzan101.mika.voice.ondevice.OnDeviceEngines
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File

/**
 * Debug builds only: `adb shell am broadcast -a com.wangzan101.mika.debug.EARS --es dir ear-bench [--es hot "CHO LAN/ĐÈN PIN"]`
 * writes down every 16 kHz mono WAV in `files/<dir>` with each installed Vietnamese voice pack and logs, under the tag
 * VelaEars, how long each took and what it heard: the ears measured on the phone itself, without speaking to it.
 */
object EarBench {
    private const val ACTION = "com.wangzan101.mika.debug.EARS"
    private const val TAG = "VelaEars"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    fun register(context: Context) {
        if (!BuildConfig.DEBUG) return
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, intent: Intent?) {
                val dir = File(context.filesDir, intent?.getStringExtra("dir") ?: "ear-bench")
                val hot = intent?.getStringExtra("hot")?.split('/')?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
                scope.launch { runCatching { run(context, dir, hot) }.onFailure { Log.w(TAG, "bench failed", it) } }
            }
        }
        runCatching { ContextCompat.registerReceiver(context, receiver, IntentFilter(ACTION), ContextCompat.RECEIVER_EXPORTED) }
    }

    private suspend fun run(context: Context, dir: File, hot: List<String>) {
        val env = VoiceModelEnvironment.get(context)
        val catalog = env.voicePackCatalog?.invoke() ?: return Log.i(TAG, "no catalog").let { }
        val packs = catalog.packs.filter { "vi" in it.languages }.mapNotNull { e -> env.voicePacks?.installedAny(e) }
        Log.i(TAG, "packs: ${packs.joinToString { it.entry.id }}; cores ${Runtime.getRuntime().availableProcessors()}")
        val wavs = dir.listFiles { f -> f.name.endsWith(".wav") }?.sortedBy { it.name }.orEmpty()
        for (pack in packs) {
            val t0 = SystemClock.uptimeMillis()
            val engine = OnDeviceEngines.shared.engine(pack)
            Log.i(TAG, "${pack.entry.id} loaded in ${SystemClock.uptimeMillis() - t0} ms")
            var audioMs = 0L
            var decodeMs = 0L
            for (w in wavs) {
                val pcm = Wav.decode(w.readBytes())
                val t = SystemClock.uptimeMillis()
                val text = engine.transcribe(pcm, "vi", if (pack.entry.id == SecondEar.PACK) hot else emptyList())
                val dt = SystemClock.uptimeMillis() - t
                audioMs += pcm.size * 1000L / Wav.RATE
                decodeMs += dt
                Log.i(TAG, "${pack.entry.id} ${w.name} ${pcm.size * 1000L / Wav.RATE} ms audio -> $dt ms: $text")
            }
            if (audioMs > 0) Log.i(TAG, "${pack.entry.id} total: ${decodeMs * 1000 / audioMs} ms per second of audio")
        }
    }
}
