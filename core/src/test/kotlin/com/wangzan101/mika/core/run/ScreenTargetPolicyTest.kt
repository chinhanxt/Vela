package com.wangzan101.mika.core.run

import com.wangzan101.mika.core.run.ScreenTarget.Foreground
import com.wangzan101.mika.core.run.ScreenTarget.Virtual
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ScreenTargetPolicyTest {
    private val all = ScreenTargetPolicy.Device(helperAvailable = true, accessibilityReady = true, inHand = true, mainScreenFree = true)

    @Test fun personPresentFromVelaWantsTheirOwnScreen() {
        assertEquals(Foreground, ScreenTargetPolicy.preferred(RunOrigin.Ui, Attendance.Present, null))
    }

    @Test fun backgroundRunsWantTheHiddenScreen() {
        assertEquals(Virtual, ScreenTargetPolicy.preferred(RunOrigin.Trigger, Attendance.Unattended, null))
        assertEquals(Virtual, ScreenTargetPolicy.preferred(RunOrigin.Channel, Attendance.Reachable, null))
        assertEquals(Virtual, ScreenTargetPolicy.preferred(RunOrigin.Mcp, Attendance.Present, null))
        assertEquals(Virtual, ScreenTargetPolicy.preferred(RunOrigin.Child, Attendance.Unattended, null))
        assertEquals(Virtual, ScreenTargetPolicy.preferred(RunOrigin.Ui, Attendance.Unattended, null))
    }

    @Test fun explicitRequestWins() {
        assertEquals(Virtual, ScreenTargetPolicy.preferred(RunOrigin.Ui, Attendance.Present, Virtual))
        assertEquals(Foreground, ScreenTargetPolicy.preferred(RunOrigin.Trigger, Attendance.Unattended, Foreground))
    }

    @Test fun foregroundWhenWantedAndPossible() {
        assertEquals(Foreground, ScreenTargetPolicy.choose(RunOrigin.Ui, Attendance.Present, null, all))
        assertEquals(Foreground, ScreenTargetPolicy.choose(RunOrigin.Ui, Attendance.Present, null, all.copy(helperAvailable = false)))
    }

    @Test fun lockedPhoneOrBusyScreenFallsBackToHiddenScreen() {
        assertEquals(Virtual, ScreenTargetPolicy.choose(Foreground, all.copy(inHand = false)))
        assertEquals(Virtual, ScreenTargetPolicy.choose(Foreground, all.copy(mainScreenFree = false)))
        assertEquals(Virtual, ScreenTargetPolicy.choose(Foreground, all.copy(accessibilityReady = false)))
    }

    @Test fun scheduledRunStaysHiddenWhileHelperExists() {
        assertEquals(Virtual, ScreenTargetPolicy.choose(RunOrigin.Trigger, Attendance.Unattended, null, all))
    }

    @Test fun noHelperMeansTheUsersScreenIsTheOnlyWay() {
        val noHelper = all.copy(helperAvailable = false)
        assertEquals(Foreground, ScreenTargetPolicy.choose(Virtual, noHelper))
        assertEquals(Foreground, ScreenTargetPolicy.choose(Foreground, noHelper.copy(inHand = false)))
        assertEquals(Foreground, ScreenTargetPolicy.choose(RunOrigin.Trigger, Attendance.Unattended, null, noHelper))
    }

    @Test fun nothingPossible() {
        val none = ScreenTargetPolicy.Device(helperAvailable = false, accessibilityReady = false, inHand = true, mainScreenFree = true)
        assertNull(ScreenTargetPolicy.choose(Foreground, none))
        assertNull(ScreenTargetPolicy.choose(Virtual, none))
    }

    @Test fun provenanceDefaultsToNoExplicitScreen() {
        assertNull(RunProvenance().screenTarget)
    }
}
