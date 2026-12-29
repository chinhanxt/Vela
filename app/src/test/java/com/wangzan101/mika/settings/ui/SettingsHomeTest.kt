package com.wangzan101.mika.settings.ui

import com.wangzan101.mika.settings.AccessibilityState
import com.wangzan101.mika.core.device.shell.BuiltinShellFailure
import com.wangzan101.mika.core.device.shell.BuiltinShellStatus
import com.wangzan101.mika.settings.Prerequisites
import com.wangzan101.mika.settings.Problem
import com.wangzan101.mika.settings.SystemStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsHomeTest {
    private fun status(access: AccessibilityState = AccessibilityState.On, notify: Boolean = true) = SystemStatus(
        sdkInt = 36, builtinShell = BuiltinShellStatus.Failed(BuiltinShellFailure.ConnectFailed), accessibility = access, notificationsAllowed = notify,
        developerOptions = true, wirelessDebugging = true, usbDebugging = true, restrictedSettings = false,
    )
    private fun trouble(s: SystemStatus, model: Boolean, live: Boolean) = homeTrouble(Prerequisites.check(s, model), s.accessibility == AccessibilityState.On, live)

    /** The page said "chưa được thiết lập" on a phone where everything worked. */
    @Test fun aWorkingPhoneIsNotCalledBroken() {
        assertNull(trouble(status(), model = true, live = false))
        assertNull(trouble(status(), model = false, live = true))
    }

    @Test fun whatReallyStopsVelaIsShown() {
        assertEquals(Problem.NoModel, trouble(status(), model = false, live = false))
        assertTrue(trouble(status(AccessibilityState.Off), model = true, live = true) != null)
        assertEquals(Problem.NotificationsOff, trouble(status(notify = false), model = true, live = true))
    }
}
