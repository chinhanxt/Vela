package com.wangzan101.mika.velahub.live

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import com.wangzan101.mika.BuildConfig
import kotlin.concurrent.thread

/** Test builds only: says what kept the main thread busy whenever the picture stood still (tag VelaSlow). */
internal object SlowMain {
    @Volatile private var beat = 0L
    private var on = false

    fun watch() {
        if (!BuildConfig.TEST_HOOKS || on) return
        on = true
        val main = Handler(Looper.getMainLooper())
        val stack = Looper.getMainLooper().thread
        thread(name = "vela-slow", isDaemon = true) {
            while (true) {
                val sent = SystemClock.uptimeMillis()
                beat = 0
                main.post { beat = SystemClock.uptimeMillis() }
                val seen = LinkedHashMap<String, Int>()
                while (beat == 0L) {
                    Thread.sleep(STEP_MS)
                    if (SystemClock.uptimeMillis() - sent > STEP_MS * 3) stack.stackTrace.filter { "mika" in it.className }.take(3).joinToString(" < ") { "${it.fileName}:${it.lineNumber}" }
                        .ifEmpty { stack.stackTrace.take(3).joinToString(" < ") { "${it.className.substringAfterLast('.')}.${it.methodName}" } }.let { seen[it] = (seen[it] ?: 0) + 1 }
                }
                val took = beat - sent
                if (took > SLOW_MS) Log.i("VelaSlow", "$took ms: " + seen.entries.sortedByDescending { it.value }.take(5).joinToString(" || ") { "${it.value}x ${it.key}" })
                Thread.sleep(STEP_MS)
            }
        }
    }

    private const val STEP_MS = 25L
    private const val SLOW_MS = 250L
}
