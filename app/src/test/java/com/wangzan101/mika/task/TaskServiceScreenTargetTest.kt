package com.wangzan101.mika.task

import com.wangzan101.mika.core.run.ScreenTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class TaskServiceScreenTargetTest {
    @Test fun requestedScreenTravelsWithTheStartRequest() {
        val extras = TaskService.startExtras("mở YouTube", "c1", null, null, screenTarget = ScreenTarget.Foreground).toMap()
        assertEquals(ScreenTarget.Foreground, TaskService.screenTargetOf(extras[TaskService.EXTRA_SCREEN_TARGET]))
    }

    @Test fun noRequestMeansDecidedPerRun() {
        val extras = TaskService.startExtras("mở YouTube", "c1", null, null).toMap()
        assertFalse(TaskService.EXTRA_SCREEN_TARGET in extras)
        assertNull(TaskService.screenTargetOf(null))
        assertNull(TaskService.screenTargetOf("bogus"))
    }
}
