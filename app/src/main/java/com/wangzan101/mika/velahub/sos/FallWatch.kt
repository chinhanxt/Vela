package com.wangzan101.mika.velahub.sos

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.util.Log

/**
 * Feels for falls all the time Vela's accessibility service runs (that service is always on, unlike the app). The sensor
 * is read on its own thread at game rate, batched, so the phone can sleep between batches. Turned off in Settings.
 */
object FallWatch {
    private const val PREFS = "vela_sos"
    private const val KEY_ON = "fall_watch"
    private const val TAG = "VelaFall"

    private var thread: HandlerThread? = null
    private var listener: SensorEventListener? = null

    fun enabled(context: Context): Boolean = prefs(context).getBoolean(KEY_ON, true)

    fun setEnabled(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(KEY_ON, on).apply()
        if (on) start(context) else stop(context)
    }

    @Synchronized fun start(context: Context) {
        val app = context.applicationContext
        if (listener != null || !enabled(app)) return
        val sm = app.getSystemService(SensorManager::class.java) ?: return
        val sensor = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return
        val t = HandlerThread("vela-fall").apply { start() }
        val detector = FallDetector()
        val main = Handler(Looper.getMainLooper())
        val l = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) {
                val ms = e.timestamp / 1_000_000L
                if (detector.feed(e.values[0], e.values[1], e.values[2], ms)) {
                    Log.i(TAG, "fall felt at ${SystemClock.elapsedRealtime()}")
                    main.post { EmergencyActivity.fall(app) }
                }
            }
            override fun onAccuracyChanged(s: Sensor?, accuracy: Int) {}
        }
        if (sm.registerListener(l, sensor, SensorManager.SENSOR_DELAY_GAME, BATCH_US, Handler(t.looper))) {
            thread = t
            listener = l
        } else t.quitSafely()
    }

    @Synchronized fun stop(context: Context) {
        val l = listener ?: return
        context.applicationContext.getSystemService(SensorManager::class.java)?.unregisterListener(l)
        thread?.quitSafely()
        thread = null
        listener = null
    }

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Readings may wait this long in the sensor hub; the person is asked a second or two later at most. */
    private const val BATCH_US = 1_000_000
}
