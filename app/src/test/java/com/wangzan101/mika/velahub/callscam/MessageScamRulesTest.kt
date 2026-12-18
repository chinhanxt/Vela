package com.wangzan101.mika.velahub.callscam

import com.wangzan101.mika.velahub.LocalVnScamDetector
import com.wangzan101.mika.velahub.RiskLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageScamRulesTest {
    @Test
    fun onlyMessagingAppsAndTheDefaultSmsAppAreRead() {
        assertTrue(MessageScamRules.isMessaging("com.zing.zalo", null))
        assertTrue(MessageScamRules.isMessaging("com.samsung.android.messaging", null))
        assertTrue(MessageScamRules.isMessaging("vn.some.sms", "vn.some.sms"))
        assertFalse(MessageScamRules.isMessaging("com.vietcombank.app", "vn.some.sms"))
        assertFalse(MessageScamRules.isMessaging(null, null))
    }

    @Test
    fun partsAreJoinedOnceInOrder() {
        assertEquals("Ngân hàng\nTài khoản bị khóa", MessageScamRules.join(listOf(" Ngân hàng ", null, "", "Tài khoản bị khóa", "Ngân hàng")))
    }

    @Test
    fun sameWordsAreTheSameMessage() {
        assertEquals(MessageScamRules.key("Tài khoản bị KHÓA!!"), MessageScamRules.key("tài khoản   bị khóa"))
        assertTrue(MessageScamRules.key("a b") != MessageScamRules.key("a c"))
    }

    @Test
    fun aPhishingSmsIsWorthSayingAndAPlainOneIsNot() {
        val bad = LocalVnScamDetector.analyze(
            "VCB thong bao tai khoan cua quy khach bi khoa. Truy cap http://vietcombank-xacminh.top de xac thuc OTP ngay",
        )
        assertTrue(MessageScamRules.worthSaying(bad.level))
        val plain = LocalVnScamDetector.analyze("Tối nay con về ăn cơm với bố mẹ nhé")
        assertEquals(RiskLevel.SAFE, plain.level)
        assertFalse(MessageScamRules.worthSaying(plain.level))
    }

    @Test
    fun spokenWarningNamesTheSource() {
        val bad = LocalVnScamDetector.analyze("Tai file cap nhat VNeID tai http://103.45.6.7/vneid.apk")
        val said = MessageScamRules.spoken("Zalo", bad)
        assertTrue(said, said.startsWith("Cảnh báo lừa đảo: tin Zalo vừa tới"))
        assertTrue(MessageScamRules.spoken("tin nhắn", bad).contains("tin nhắn vừa tới"))
    }
}
