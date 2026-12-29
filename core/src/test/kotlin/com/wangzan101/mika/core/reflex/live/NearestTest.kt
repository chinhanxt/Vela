package com.wangzan101.mika.core.reflex.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NearestTest {
    @Test fun aMisheardNameIsRepairedOnlyWhenItIsCertain() {
        assertEquals(Hit("Tường", true), Nearest.of("tuong", listOf("Tường", "Hoa")))
        assertEquals(Hit("Hoa", true), Nearest.of("Hoa", listOf("Hòa", "Hoa")))
        assertNull(Nearest.of("Hoà", listOf("Hoa", "Hóa")))
        assertNull(Nearest.of("Lang", listOf("Lan", "Long")))
        assertEquals(Hit("Shopee", false), Nearest.of("Shopi", listOf("Shopee", "Zalo")))
        assertNull(Nearest.of("bác sĩ", listOf("Lan")))
        assertNull(Nearest.of("", listOf("Lan")))
    }

    @Test fun theSameNameTwiceIsOneName() = assertEquals(Hit("Lan", true), Nearest.of("lan", listOf("Lan", "Lan")))

    /** "Hưng" and "Hùng" are two people: with tones that differ the person is asked first. */
    @Test fun anotherToneMayBeAnotherPerson() {
        assertEquals(Hit("Hùng", false), Nearest.of("Hưng", listOf("Hùng", "Hoa")))
        assertEquals(Hit("Tường", false), Nearest.of("Tương", listOf("Tường", "Hoa")))
        assertEquals(Hit("Hùng", true), Nearest.of("Hung", listOf("Hùng", "Hoa")))
    }
}
