package com.wangzan101.mika.velahub.family

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.util.Log
import android.view.Gravity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wangzan101.mika.MikaApp
import com.wangzan101.mika.cap.phone.a11y.OverlayPlacement
import com.wangzan101.mika.cap.phone.a11y.OverlayWindow
import com.wangzan101.mika.cap.phone.a11y.ScreenAccessibility
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * "Vela ơi reo lên": the phone rings, shakes and blinks for half a minute, so that it is found under the cushion. It rings
 * as loud as the alarm clock is set and never touches that setting; when the alarm is silent the family is told so.
 */
object RingHere {
    private const val TAG = "VelaFamily"
    private const val LONGEST_MS = 30_000L
    private const val BLINK_MS = 350L
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var ringing: Job? = null

    /** Gives the answer for the family. */
    fun start(app: MikaApp, who: String): String {
        val volume = app.getSystemService(AudioManager::class.java)?.getStreamVolume(AudioManager.STREAM_ALARM) ?: 0
        ringing?.cancel()
        ringing = scope.launch { ring(app, who) }
        Log.i(TAG, "ringing to be found, alarm volume $volume")
        return if (volume > 0) "Điện thoại đang reo, rung và nháy đèn trong 30 giây."
        else "Chuông báo thức trên máy đang tắt tiếng nên máy chỉ rung và nháy đèn trong 30 giây."
    }

    fun stop() { ringing?.cancel() }

    private suspend fun ring(app: MikaApp, who: String) {
        val context: Context = app
        var card: OverlayWindow? = null
        val player = runCatching {
            MediaPlayer().apply {
                setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                setDataSource(context, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM) ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE))
                isLooping = true
                prepare()
                start()
            }
        }.onFailure { Log.w(TAG, "no alarm sound: ${it.javaClass.simpleName}") }.getOrNull()
        @Suppress("DEPRECATION") val shaker = context.getSystemService(Vibrator::class.java)
        val camera = context.getSystemService(CameraManager::class.java)
        val torch = runCatching { camera?.cameraIdList?.firstOrNull { camera.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true } }.getOrNull()
        try {
            @Suppress("DEPRECATION")
            runCatching { context.getSystemService(PowerManager::class.java)?.newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP, "vela:found")?.acquire(LONGEST_MS) }
            runCatching { shaker?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 500, 400), 0)) }
            card = ScreenAccessibility.instance.value?.overlays()?.let { host ->
                host.open(OverlayPlacement(Gravity.CENTER)) {
                    Column(
                        Modifier.fillMaxWidth().padding(20.dp).clip(RoundedCornerShape(32.dp)).background(Color(0xFF15171A)).padding(28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(24.dp),
                    ) {
                        Text("$who đang tìm điện thoại", color = Color.White, fontSize = 30.sp, lineHeight = 38.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                        Text("Tìm thấy rồi", Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(Color(0xFFFF5A36)).clickable { stop() }.padding(vertical = 20.dp),
                            color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                    }
                }?.also { it.setWidth(host.area().width) }
            }
            var on = false
            var left = LONGEST_MS
            while (left > 0) {
                on = !on
                torch?.let { t -> runCatching { camera?.setTorchMode(t, on) } }
                delay(BLINK_MS)
                left -= BLINK_MS
            }
        } finally {
            torch?.let { t -> runCatching { camera?.setTorchMode(t, false) } }
            runCatching { shaker?.cancel() }
            runCatching { player?.stop(); player?.release() }
            card?.close()
            Log.i(TAG, "ringing over")
        }
    }
}
