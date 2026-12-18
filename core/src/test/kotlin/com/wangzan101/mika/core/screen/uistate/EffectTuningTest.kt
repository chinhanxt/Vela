package com.wangzan101.mika.core.screen.uistate

import org.junit.Assert.assertEquals
import org.junit.Test

/** The second look after an apparent no_effect only when the port has not already watched its whole change window. */
class EffectTuningTest {
    @Test fun phonePortThatWaitedAndSawNoChangeIsNotRechecked() {
        assertEquals(0L, EffectTuning.recheckMs(phone = true, portChanged = false, loading = false))
    }

    @Test fun everythingElseKeepsTheSecondLook() {
        val r = EffectTuning.RECHECK_MS
        assertEquals(r, EffectTuning.recheckMs(phone = true, portChanged = null, loading = false)) // port did not wait
        assertEquals(r, EffectTuning.recheckMs(phone = true, portChanged = true, loading = false)) // port saw a change we do not
        assertEquals(r, EffectTuning.recheckMs(phone = true, portChanged = false, loading = true)) // still loading
        assertEquals(r, EffectTuning.recheckMs(phone = false, portChanged = false, loading = false)) // web and other surfaces
    }
}
