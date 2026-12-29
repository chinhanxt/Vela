package com.wangzan101.mika.velahub.live

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.wangzan101.mika.BuildConfig
import com.wangzan101.mika.core.reflex.live.LiveAccess
import java.security.SecureRandom
import java.util.UUID

/**
 * The live voice ("Nói chuyện nhanh"): off until somebody turns it on, because it sends what is said to a server. In a package
 * without a home server it is the only voice there is, so it is on, and the page with the pairing code says where the sound goes. Which
 * server is a setting: the public XiaoZhi one, or the team's own with the same protocol.
 */
internal class LiveSettings(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("vela_live", Context.MODE_PRIVATE)

    private var turnedOn by mutableStateOf(prefs.getBoolean("on", BuildConfig.VN_VOICE_HOST.isBlank()))
    var on: Boolean
        get() = turnedOn
        set(v) { turnedOn = v; prefs.edit().putBoolean("on", v).apply() }

    var server: String
        get() = prefs.getString("server", null)?.takeIf { it.isNotBlank() } ?: LiveAccess.PUBLIC_SERVER
        set(v) = prefs.edit().putString("server", v.trim()).apply()

    /** Where the server said to connect, so the next talk need not ask again; cleared when it no longer works. */
    var access: LiveAccess.Ready?
        get() = prefs.getString("url", null)?.let { LiveAccess.Ready(it, prefs.getString("token", null).orEmpty()) }
        set(v) = prefs.edit().apply { if (v == null) remove("url").remove("token") else putString("url", v.url).putString("token", v.token) }.apply()

    /** How much this phone's microphone had to be turned up last time ([com.wangzan101.mika.core.reflex.live.LiveGain]). */
    var gainDb: Float
        get() = prefs.getFloat("gain", 0f)
        set(v) = prefs.edit().putFloat("gain", v).apply()

    /** This phone as the server knows it: made up once, not the phone's real address. */
    val device: String by lazy {
        prefs.getString("device", null) ?: ByteArray(5).also(SecureRandom()::nextBytes)
            .joinToString(":", "02:") { "%02x".format(it) }.also { prefs.edit().putString("device", it).apply() }
    }
    val client: String by lazy { prefs.getString("client", null) ?: UUID.randomUUID().toString().also { prefs.edit().putString("client", it).apply() } }
}
