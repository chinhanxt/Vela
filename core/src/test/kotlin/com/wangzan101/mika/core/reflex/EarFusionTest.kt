package com.wangzan101.mika.core.reflex

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EarFusionTest {
    private val command: (String) -> Boolean = { VietnameseReflexClassifier.classify(it) != null }
    private fun pick(vararg r: String?, known: List<String> = emptyList()) = EarFusion.choose(r.toList(), known, command)

    @Test fun agreeingEarsGiveOneReading() {
        assertEquals(EarFusion.Fused("Gọi cho Lan", null), pick("Gọi cho Lan", "gọi cho lan"))
        assertEquals(EarFusion.Fused("uống rồi", null), pick(null, "uống rồi"))
        assertNull(pick(null, " "))
    }

    @Test fun aKnownNameWins() {
        val known = EarWords.known(listOf("Trần Khánh Linh", "Lan"))
        // the first ear is preferred, but only the second names someone the person knows
        assertEquals(EarFusion.Fused("gọi video cho cháu khánh linh", "gọi video cho cháu khánh lẻ"),
            pick("gọi video cho cháu khánh lẻ", "gọi video cho cháu khánh linh", known = known))
        assertEquals("gọi cho lan", pick("gọi cho lam", "gọi cho lan", known = known)!!.text)
    }

    @Test fun thenACommandVelaUnderstands() {
        val f = pick("bật đèn thiên", "bật đèn pin")!!
        assertEquals("bật đèn pin", f.text)
        assertEquals("bật đèn thiên", f.other)
        // nothing to tell them apart: the first ear
        assertEquals(EarFusion.Fused("hôm nay trời đẹp quá", "hôm nay trời đẹp quả"), pick("hôm nay trời đẹp quá", "hôm nay trời đẹp quả"))
    }

    @Test fun namesAreCountedWhole() {
        assertEquals(1, EarFusion.hits("goi cho khanh linh", listOf("khanh linh", "linh")))
        assertEquals(0, EarFusion.hits("goi cho lanh", listOf("lan")))
    }

    @Test fun hotwordsFollowTheWinnersRules() {
        val hw = EarWords.hotwords(listOf("Nguyễn Văn Tuấn", "Lan", "Hằng (con gái)"), listOf("thuốc huyết áp"))
        assertTrue(hw.toString(), "NGUYỄN VĂN TUẤN" in hw && "VĂN TUẤN" in hw && "CHO TUẤN" in hw && "CHO LAN" in hw && "CHỊ LAN" in hw)
        assertTrue(hw.toString(), "THUỐC HUYẾT ÁP" in hw)
        assertTrue("one syllable is never a hotword", hw.none { ' ' !in it })
        assertTrue(hw.size <= EarWords.MAX)
        assertEquals(EarWords.MAX, EarWords.hotwords((0 until 30).map { "Người " + ('A' + it) + "x" }).size)
    }
}
