package com.wangzan101.mika.chat.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PrimeGateTest {
    @Test fun atMostOncePerGap() {
        val gate = PrimeGate(gapMs = 20_000)
        assertTrue(gate.begin(0, busy = false)); gate.end()
        assertFalse(gate.begin(19_999, busy = false))
        assertTrue(gate.begin(20_000, busy = false)); gate.end()
    }

    @Test fun neverWhileARequestIsInFlight() {
        val gate = PrimeGate(gapMs = 20_000)
        assertFalse(gate.begin(0, busy = true))
        // a refused attempt does not start the wait
        assertTrue(gate.begin(1, busy = false))
    }

    @Test fun neverTwoAtOnce() {
        val gate = PrimeGate(gapMs = 0)
        assertTrue(gate.begin(0, busy = false))
        assertFalse(gate.begin(60_000, busy = false))
        gate.end()
        assertTrue(gate.begin(60_001, busy = false))
    }
}
