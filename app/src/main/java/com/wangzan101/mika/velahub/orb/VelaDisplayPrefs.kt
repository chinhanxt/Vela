package com.wangzan101.mika.velahub.orb

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * "Ẩn chữ AI": the Vela screen, the floating dock and "Nhìn giúp tôi" say the answer aloud and do not print it.
 * Meant for people who cannot read or cannot see small text. On by default; what the person said stays visible so a
 * mishearing is still caught, and questions that need a yes/no keep their words.
 */
object VelaDisplayPrefs {
    private const val PREFS = "vela_display"
    private const val KEY_HIDE = "hide_ai_text"

    /** What is shown in place of an answer while the text is hidden. */
    const val SPOKEN = "Vela đã trả lời bằng giọng nói."
    const val SPEAKING = "Vela đang nói…"

    private val state = MutableStateFlow(true)
    @Volatile private var loaded = false

    fun hideAiText(context: Context): StateFlow<Boolean> {
        if (!loaded) synchronized(this) {
            if (!loaded) {
                state.value = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_HIDE, true)
                loaded = true
            }
        }
        return state.asStateFlow()
    }

    fun setHideAiText(context: Context, hide: Boolean) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_HIDE, hide).apply()
        loaded = true
        state.value = hide
    }

    fun hidden(context: Context): Boolean = hideAiText(context).value
}
