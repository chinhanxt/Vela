package com.wangzan101.mika.core.reflex

/**
 * System 1 instant device reflex intents (< 50ms local execution without an LLM round-trip).
 * Multi-step or ambiguous utterances never produce a [ReflexIntent] and pass cleanly to System 2.
 */
sealed interface ReflexIntent {
    data object QueryTime : ReflexIntent
    data object QueryDate : ReflexIntent
    data object QueryBattery : ReflexIntent
    data object QueryNetwork : ReflexIntent

    data class SetTorch(val enable: Boolean, val toggle: Boolean = false) : ReflexIntent

    enum class VolumeAction { UP, DOWN, MAX, MUTE, UNMUTE, SET_PERCENT }
    data class AdjustVolume(val action: VolumeAction, val percent: Int? = null) : ReflexIntent

    enum class BrightnessAction { UP, DOWN, MAX, MIN, AUTO, SET_PERCENT }
    data class AdjustBrightness(val action: BrightnessAction, val percent: Int? = null) : ReflexIntent

    enum class SettingTarget {
        WIFI,
        BLUETOOTH,
        MOBILE_DATA,
        AIRPLANE,
        LOCATION,
        DND,
        AUTO_ROTATE,
        GENERAL_SETTINGS,
    }

    enum class ToggleOp { ON, OFF, OPEN_PANEL }
    data class ToggleSetting(val target: SettingTarget, val op: ToggleOp) : ReflexIntent

    data class OpenApp(val rawTarget: String, val normalizedTarget: String = rawTarget) : ReflexIntent

    data class SetAlarm(val hour24: Int, val minute: Int, val label: String? = null) : ReflexIntent
    data class SetTimer(val durationSeconds: Int, val label: String? = null) : ReflexIntent
    data object ShowAlarms : ReflexIntent

    data class QuickCall(val targetNameOrNumber: String, val directDialNumber: String? = null) : ReflexIntent

    data object ReadUnreadSms : ReflexIntent
    data object ReadNotifications : ReflexIntent

    enum class ControlCommand { STOP, CANCEL, RESUME }
    data class TaskControl(val command: ControlCommand) : ReflexIntent

    data class DirectAnswer(val answerVi: String, val category: String) : ReflexIntent
}

/** Result of executing or routing a System 1 reflex candidate. */
sealed interface ReflexOutcome {
    data class Handled(
        val spokenReply: String,
        val displayReply: String = spokenReply,
        val actionTag: String,
    ) : ReflexOutcome

    data object PassToSystem2 : ReflexOutcome
}

/** Platform execution port for [ReflexIntent]. */
fun interface ReflexPort {
    suspend fun execute(intent: ReflexIntent): ReflexOutcome
}
