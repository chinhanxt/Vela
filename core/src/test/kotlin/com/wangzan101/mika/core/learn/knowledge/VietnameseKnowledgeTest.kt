package com.wangzan101.mika.core.learn.knowledge

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VietnameseKnowledgeTest {
    private val resources = File("src/main/resources")

    @Test fun vietnameseBuildShowsNoChineseGuideNames() {
        val built = KnowledgeIndex.build(resources)
        assertTrue(built.errors.joinToString("\n"), built.errors.isEmpty())

        KnowledgeIndex.hidden = KnowledgeIndex.NOT_FOR_VIETNAM
        try {
            val entries = KnowledgeStore.loadBundled()
            val catalog = GuideCatalog.loadBundled()
            val names = entries.map { it.name }.toSet()
            assertTrue(
                names.containsAll(
                    listOf(
                        "zalo", "momo", "vneid", "shopee", "shopee.vn", "youtube", "tiktok", "google-maps", "android-settings",
                        "xanh-sm", "vnexpress", "bao-moi", "long-chau", "messenger", "facebook", "shopee-food", "viettel-money",
                    ),
                ),
            )
            assertEquals(emptySet<String>(), names.intersect(KnowledgeIndex.NOT_FOR_VIETNAM))
            val han = Regex("""\p{IsHan}""")
            assertEquals(emptyList<String>(), entries.filter { han.containsMatchIn(it.display) }.map { it.name })

            val store = KnowledgeStore(entries)
            assertEquals("com.zing.zalo", store.packageFor("Zalo"))
            assertNull("Zalo should not have slow careful pacing", catalog.appPace("com.zing.zalo"))
            assertEquals("careful", catalog.appPace("com.ss.android.ugc.trill"))
            assertEquals("careful", catalog.appPace("com.zhiliaoapp.musically"))
            assertEquals("com.gsm.customer", store.packageFor("Xanh SM"))
            assertEquals("fr.playsoft.vnexpress", store.packageFor("VnExpress"))
            assertEquals("com.epi", store.packageFor("Báo Mới"))
            assertEquals("vn.frt.longchau.app", store.packageFor("Long Châu"))
            assertEquals("com.facebook.orca", store.packageFor("Messenger"))
            assertEquals("com.facebook.katana", store.packageFor("Facebook"))
            assertEquals("com.deliverynow", store.packageFor("ShopeeFood"))
            assertEquals("com.bplus.vtpay", store.packageFor("Viettel Money"))
            assertEquals("com.android.settings", store.packageFor("Cài đặt"))
            assertEquals("com.google.android.apps.maps", store.packageFor("Bản đồ"))

            assertEquals("zalo", store.matchTask("mở Zalo nhắn cho mẹ").first().name)
            assertEquals("xanh-sm", store.matchTask("đặt xe Xanh SM đi sân bay Nội Bài").first().name)
            assertEquals("long-chau", store.matchTask("vào FPT Long Châu tìm thuốc hạ sốt").first().name)
            assertEquals("shopee-food", store.matchTask("mở ShopeeFood đặt trà sữa").first().name)
            assertEquals("viettel-money", store.matchTask("mở Viettel Money chuyển khoản").first().name)
            assertEquals("android-settings", store.matchTask("mở cài đặt bật Wi-Fi").first().name)

            // 越南语声调边界: "be" 不得误命中 "bến" / "bếp" / "bệnh"
            assertTrue(store.matchTask("chỉ đường đi bến xe Mỹ Đình", 5).none { it.name == "be-app" })
            assertTrue(store.matchTask("mua đồ nhà bếp và bệnh viện", 5).none { it.name == "be-app" })
            assertEquals("be-app", store.matchTask("mở Be đặt xe về nhà").first().name)
        } finally {
            KnowledgeIndex.hidden = emptySet()
        }
    }
}
