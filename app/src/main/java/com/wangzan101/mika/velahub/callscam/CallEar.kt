package com.wangzan101.mika.velahub.callscam

import android.content.Context
import android.os.Binder
import android.os.ParcelFileDescriptor
import android.util.Log
import com.wangzan101.mika.MikaApp
import com.wangzan101.mika.voice.model.VoiceModelEnvironment
import com.wangzan101.mika.voice.resolveInstalledOnDevicePackRef
import java.io.InputStream

/** The call's own sound through the paired helper; null when there is no helper or it cannot give it (then the microphone). */
internal class CallEar private constructor(private val stream: InputStream, val bothSides: Boolean, private val end: () -> Unit) {
    /** Like AudioRecord.read: bytes read, or negative at the end. */
    fun read(into: ByteArray, at: Int, most: Int): Int = runCatching { stream.read(into, at, most) }.getOrDefault(-1)

    fun close() {
        runCatching(end)
        runCatching { stream.close() }
    }

    companion object {
        private const val TAG = "VelaCallEar"

        fun helperReady(context: Context): Boolean = (context.applicationContext as? MikaApp)?.phone?.hub?.shell?.value != null

        fun open(context: Context): CallEar? {
            val shell = (context.applicationContext as? MikaApp)?.phone?.hub?.shell?.value ?: return null
            val owner = Binder()
            val got = runCatching { shell.openCallListen(owner) }.onFailure { Log.i(TAG, "helper: ${it.javaClass.simpleName}") }.getOrNull() ?: return null
            @Suppress("DEPRECATION")
            val fd = got.getParcelable<ParcelFileDescriptor>("audio")
            if (!got.getBoolean("ready") || fd == null) {
                Log.i(TAG, "call sound not available: ${got.getString("reason")}")
                return null
            }
            Log.i(TAG, "listening to the call itself: ${got.getString("source")}")
            return CallEar(ParcelFileDescriptor.AutoCloseInputStream(fd), got.getString("source") == "sim_both") { shell.stopCallListen(owner) }
        }

        /** Writes down one piece of the call on the phone itself; null when no speech pack is installed or nothing was said. */
        suspend fun onPhone(context: Context, wav: ByteArray): String? {
            val env = VoiceModelEnvironment.get(context)
            val pack = resolveInstalledOnDevicePackRef(env) ?: return null
            return env.stt.transcribeChain(context, listOf(pack), "vi-VN")(wav).trim().takeIf { t -> t.any(Char::isLetterOrDigit) }
        }
    }
}
