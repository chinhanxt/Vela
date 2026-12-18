package com.wangzan101.mika.core.run

/** Which screen a run's phone actions go to. */
enum class ScreenTarget {
    /**
     * The user's own screen (display 0), driven by the accessibility service alone: they see every step, the app's sound
     * plays normally, and no built-in helper (wireless debugging / Shizuku) is needed.
     */
    Foreground,

    /** Mika's own hidden, muted virtual display (needs the built-in helper); the user keeps using the phone meanwhile. */
    Virtual,
}

/**
 * The per-run screen choice, kept pure so it can be tested. [preferred] is what the run asks for before looking at the
 * device; [choose] turns that into the screen actually used given what the device offers right now.
 */
object ScreenTargetPolicy {
    /**
     * An explicit request wins ([RunProvenance.screenTarget]). Otherwise a person who asked just now (Vela by voice or the
     * chat, origin [RunOrigin.Ui] with [Attendance.Present]) gets their own screen; scheduled, remote, channel and child runs
     * stay on the hidden screen so they never take the phone out of the person's hands.
     */
    fun preferred(origin: RunOrigin, attendance: Attendance, requested: ScreenTarget?): ScreenTarget =
        requested ?: if (origin == RunOrigin.Ui && attendance == Attendance.Present) ScreenTarget.Foreground else ScreenTarget.Virtual

    /**
     * What the device offers at the moment of choosing; reading it claims nothing.
     * [helperAvailable]: the built-in helper is connected or can be started (paired, root, Shizuku, local port).
     * [accessibilityReady]: the accessibility service is running. [inHand]: screen on and unlocked.
     * [mainScreenFree]: no other live run is working on the user's screen.
     */
    data class Device(
        val helperAvailable: Boolean,
        val accessibilityReady: Boolean,
        val inHand: Boolean,
        val mainScreenFree: Boolean,
    )

    /**
     * Foreground when it is wanted and possible (accessibility running, phone in hand and unlocked, nobody else on that
     * screen); else the hidden screen when the helper can provide it; else the user's screen as the only way left (no
     * helper, but accessibility is on). Null when neither screen can be operated.
     */
    fun choose(preferred: ScreenTarget, device: Device): ScreenTarget? = when {
        preferred == ScreenTarget.Foreground && device.accessibilityReady && device.inHand && device.mainScreenFree -> ScreenTarget.Foreground
        device.helperAvailable -> ScreenTarget.Virtual
        device.accessibilityReady -> ScreenTarget.Foreground
        else -> null
    }

    /** [preferred] then [choose]. */
    fun choose(origin: RunOrigin, attendance: Attendance, requested: ScreenTarget?, device: Device): ScreenTarget? =
        choose(preferred(origin, attendance, requested), device)
}
