package com.wangzan101.mika.core.reflex.live

import org.junit.Assert.assertEquals
import org.junit.Test

class LiveGradeTest {
    private fun t(reply: String = "Dạ xong rồi ạ", failed: Boolean = false, next: String? = null, ms: Long = 1_900) =
        LiveGrade.of(LiveTurnRecord("gửi đi", reply, listOf(Ran("gui_tin", failed)), next, ms)).mark

    @Test fun aClaimWithoutTheDeedIsBad() {
        assertEquals(Mark.Good, t())
        assertEquals(Mark.Bad, t("Con đã gửi rồi ạ", failed = true))
        assertEquals(Mark.Bad, t("Xong rồi bác ơi", failed = true))
        assertEquals(Mark.Good, t("Con chưa gửi được ạ", failed = true))
        assertEquals(Mark.Good, t("Dạ con chưa gửi, bác nói lại đã ạ", failed = true))
    }

    @Test fun thePersonsNextWordsTell() {
        assertEquals(Mark.Bad, t(next = "không phải cái đó"))
        assertEquals(Mark.Bad, t(next = "sai rồi con"))
        assertEquals(Mark.Good, t(next = "cảm ơn con"))
        assertEquals(Mark.Good, t(next = "không có gì"))
    }

    @Test fun aLongWaitIsDoubtful() = assertEquals(Mark.Doubt, t(ms = 5_200))

    /** It failed, was tried once more and came out well: what counts is the end. */
    @Test fun theLastTryCounts() = assertEquals(
        Mark.Good, LiveGrade.of(LiveTurnRecord("mở Zalo", "Con đã mở Zalo rồi ạ", listOf(Ran("thao_tac", true), Ran("thao_tac", false)), null, 1_500)).mark,
    )
}
