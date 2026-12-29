package com.wangzan101.mika.velahub.callscam

import com.wangzan101.mika.velahub.RiskLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenPageRulesTest {
    private val trick = "Ngân hàng yêu cầu cập nhật sinh trắc học gấp, bấm link vietcombank-xacthuc.top và nhập mã OTP để không bị khóa tài khoản"

    @Test fun aFakePageWarnsAndTheNewsAboutItDoesNot() {
        assertEquals(RiskLevel.DANGER, OpenPageRules.verdict("vietcombank-xacthuc.top", trick)!!.level)
        assertNull(OpenPageRules.verdict("vnexpress.net", trick))
        assertNull(OpenPageRules.verdict("https://m.tuoitre.vn/canh-bao-123.htm", trick))
        assertNull(OpenPageRules.verdict("dichvucong.gov.vn", trick))
        assertEquals("only looks like the newspaper", RiskLevel.DANGER, OpenPageRules.verdict("vnexpress.net.tin-moi.top", trick)!!.level)
        assertNull("no address was read: nobody knows whose page it is", OpenPageRules.verdict(null, trick))
        assertEquals("a chat has no address", RiskLevel.DANGER, OpenPageRules.message(trick)!!.level)
    }

    @Test fun onlyBrowsersAndChatsAreLookedAt() {
        for (p in listOf("com.android.chrome", "com.zing.zalo", "com.coccoc.trinhduyet")) assertTrue(p, OpenPageRules.worthLooking(p))
        for (p in listOf("com.VCB", "com.android.settings", "com.wangzan101.mika", "com.facebook.katana", "com.google.android.gm", "com.ss.android.ugc.trill")) assertFalse(p, OpenPageRules.worthLooking(p))
    }

    @Test fun theAddressIsFoundAmongTheWords() {
        assertEquals("vietcombank-xacthuc.top", OpenPageRules.host("https://vietcombank-xacthuc.top/dang-nhap?x=1"))
        assertEquals("vnexpress.net", OpenPageRules.host("vnexpress.net/tin"))
        assertNull(OpenPageRules.host("Tìm kiếm hoặc nhập địa chỉ web"))
    }

    @Test fun readingAboutSwindlesIsNoSwindle() {
        val news = "Công an khởi tố, bắt tạm giam nhóm giả danh ngân hàng, dụ nạn nhân bấm link và nhập mã OTP để chiếm đoạt tài sản"
        assertNull(OpenPageRules.verdict("24h.com.vn", news))
        for (t in listOf(news, "Công an khởi tố, bắt tạm giam giám đốc công ty xây dựng ở Hà Nội", "Mẹ ơi đừng nghe số lạ xưng công an nói mẹ rửa tiền nha mẹ")) assertNull(t, OpenPageRules.message(t))
        assertEquals(RiskLevel.DANGER, OpenPageRules.message("Tôi là cán bộ công an, bà liên quan đường dây rửa tiền, chuyển tiền xác minh vào tài khoản an toàn và giữ bí mật")!!.level)
    }

    @Test fun whatIsAskedAboutIsReallyLookedAt() {
        assertEquals(OpenPageRules.Whose.State, OpenPageRules.whose("https://dichvucong.gov.vn/x"))
        assertEquals(OpenPageRules.Whose.News, OpenPageRules.whose("vnexpress.net"))
        for (h in listOf("docs.google.com", "sites.google.com", "m.facebook.com", "gov.vn.xacthuc.top", null)) assertEquals(OpenPageRules.Whose.Anybody, OpenPageRules.whose(h))
    }

    @Test fun oneWarningADayIsEnough() {
        var t = 0L
        val said = SaidOnce(24 * 3_600_000L) { t }
        assertEquals(true, said.first("a.top")); assertEquals(false, said.first("a.top")); assertEquals(true, said.first("b.top"))
        t += 25 * 3_600_000L
        assertEquals(true, said.first("a.top"))
    }
}
