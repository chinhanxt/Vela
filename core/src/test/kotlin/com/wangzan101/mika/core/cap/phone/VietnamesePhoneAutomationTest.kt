package com.wangzan101.mika.core.cap.phone

import com.wangzan101.mika.core.assembly.toolDispatcher
import com.wangzan101.mika.core.model.Part
import com.wangzan101.mika.core.safety.gate.GateTarget
import com.wangzan101.mika.core.safety.gate.IrrevAction
import com.wangzan101.mika.core.safety.gate.IrreversibleDetector
import com.wangzan101.mika.core.screen.uistate.ActionResult
import com.wangzan101.mika.core.screen.uistate.BackAffordance
import com.wangzan101.mika.core.screen.uistate.ScreenPort
import com.wangzan101.mika.core.screen.uistate.ScreenSnapshot
import com.wangzan101.mika.core.screen.uistate.UiElement
import com.wangzan101.mika.core.screen.uistate.UiTreeJson
import com.wangzan101.mika.core.screen.uistate.UiTreeNode
import com.wangzan101.mika.core.screen.uistate.UiWindowTree
import com.wangzan101.mika.core.screen.uistate.UnseenField
import com.wangzan101.mika.core.screen.uistate.Verification
import com.wangzan101.mika.core.screen.uistate.VisibleTextLine
import com.wangzan101.mika.core.tool.FakeScreen
import com.wangzan101.mika.core.tool.execute
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VietnamesePhoneAutomationTest {

    @Test fun unseenFieldFoldsVietnameseDiacriticsAndCrossedD() {
        val before = listOf(VisibleTextLine("Tìm địa điểm", listOf(100, 100, 500, 160)))
        val after = listOf(
            VisibleTextLine("Tìm địa điểm", listOf(100, 100, 500, 160)),
            // OCR 漏掉了部分声调与 đ 横杠
            VisibleTextLine("Nguyen Van Dong 285", listOf(100, 220, 620, 280)),
        )
        assertEquals("nguyenvandong285", UnseenField.key("Nguyễn Văn Đồng 285"))
        assertEquals(Verification.MATCH, UnseenField.verify("Nguyễn Văn Đồng 285", before, after, changed = true))
    }

    @Test fun backAffordanceRecognisesVietnameseLabels() {
        val labels = listOf("Quay lại", "Trở lại", "Trở về", "Di chuyển lên", "Điều hướng lên")
        for (label in labels) {
            val el = UiElement(
                ref = "@e1",
                role = "Button",
                name = label,
                centerX = 800,
                centerY = 1200,
                bounds = listOf(700, 480, 900, 540),
                resourceId = null,
                clickable = true,
                editable = false,
                scrollable = false,
            )
            assertEquals(label, el, BackAffordance.find(listOf(el), 1080, 2400))
        }
    }

    @Test fun irreversibleDetectorHandlesVietnameseSearchExemptionsAndMoneyOrderDeleteGates() {
        // 1. 越南语付款、转账、充值、下单、打车、删除、撤回门控
        assertEquals(IrrevAction.pay, IrreversibleDetector.matchName("Thanh toán"))
        assertEquals(IrrevAction.pay, IrreversibleDetector.matchName("Thanh toán 150.000₫"))
        assertEquals(IrrevAction.pay, IrreversibleDetector.matchName("Chuyển tiền"))
        assertEquals(IrrevAction.pay, IrreversibleDetector.matchName("Chuyển khoản ngay"))
        assertEquals(IrrevAction.pay, IrreversibleDetector.matchName("Nạp tiền 50.000 VNĐ"))
        assertEquals(IrrevAction.order, IrreversibleDetector.matchName("Đặt hàng"))
        assertEquals(IrrevAction.order, IrreversibleDetector.matchName("Mua ngay"))
        assertEquals(IrrevAction.order, IrreversibleDetector.matchName("Đặt xe"))
        assertEquals(IrrevAction.delete, IrreversibleDetector.matchName("Xóa"))
        assertEquals(IrrevAction.delete, IrreversibleDetector.matchName("Xoá tin nhắn"))
        assertEquals(IrrevAction.delete, IrreversibleDetector.matchName("Thu hồi"))

        // 状态与付款方式选择器不是直接扣款动作
        assertNull(IrreversibleDetector.matchName("Phương thức thanh toán"))
        assertNull(IrreversibleDetector.matchName("Đã thanh toán"))
        assertNull(IrreversibleDetector.matchName("Lịch sử thanh toán"))

        // 2. ₫ / VNĐ / VND 金额与越南语通用确认框 ("Xác nhận")
        val paySheet = ScreenSnapshot(
            snapshotId = "p1",
            packageName = "com.bplus.vtpay",
            elements = listOf(
                UiElement("@e1", "TextView", "Phương thức thanh toán", 540, 1400, listOf(50, 580, 950, 630), null, false, false, false),
                UiElement("@e2", "TextView", "Tổng thanh toán: 250.000₫", 540, 1650, listOf(50, 680, 950, 740), null, false, false, false),
                UiElement("@e3", "Button", "Xác nhận", 540, 2100, listOf(80, 860, 920, 940), null, true, false, false),
            ),
            width = 1080,
            height = 2400,
        )
        assertTrue(IrreversibleDetector.hasPayableAmount(paySheet))
        assertNotNull(IrreversibleDetector.paymentPage(paySheet))
        assertEquals(IrrevAction.pay, IrreversibleDetector.matchName("Xác nhận", paySheet, paySheet.elements[2]))

        val vndOrderSheet = paySheet.copy(
            elements = listOf(
                UiElement("@e1", "TextView", "Tổng cộng", 200, 1650, listOf(50, 680, 350, 740), null, false, false, false),
                UiElement("@e2", "TextView", "185.000 VNĐ", 750, 1650, listOf(550, 680, 950, 740), null, false, false, false),
                UiElement("@e3", "Button", "Đồng ý", 540, 2100, listOf(80, 860, 920, 940), null, true, false, false),
            ),
        )
        assertTrue(IrreversibleDetector.hasPayableAmount(vndOrderSheet))
        assertEquals(IrrevAction.order, IrreversibleDetector.matchName("Đồng ý", vndOrderSheet, vndOrderSheet.elements[2]))

        // 3. 越南语搜索框回车豁免 ("Tìm kiếm" / "Tìm")
        val searchSnap = ScreenSnapshot(
            snapshotId = "p2",
            packageName = "com.ss.android.ugc.trill",
            elements = listOf(
                UiElement(
                    ref = "@e1",
                    role = "EditText",
                    name = "phở bò",
                    centerX = 450,
                    centerY = 140,
                    bounds = listOf(60, 40, 820, 90),
                    resourceId = "et_input",
                    clickable = true,
                    editable = true,
                    scrollable = false,
                    focused = true,
                    placeholder = "Tìm kiếm món ăn, địa điểm",
                ),
            ),
            width = 1080,
            height = 2400,
        )
        val enterArgs = buildJsonObject {
            put("ref", "@e1")
            put("snapshotId", "p2")
            put("text", "phở bò")
            put("pressEnter", true)
        }
        assertNull(IrreversibleDetector.classify(GateTarget.Enter, enterArgs, searchSnap))
    }

    @Test fun uiTreeJsonPrunesStatelessWrappersByOverFiftyPercentWhileKeepingSemantics() {
        fun wrap(depth: Int, leaf: UiTreeNode): UiTreeNode =
            if (depth == 0) leaf else UiTreeNode("FrameLayout", listOf(0, 0, 999, 999), children = listOf(wrap(depth - 1, leaf)))

        val rawRows = (1..12).map { i ->
            val title = UiTreeNode("TextView", listOf(40, i * 60, 600, i * 60 + 40), ref = "@e${i * 2 - 1}", text = "Mục $i")
            val btn = UiTreeNode("Button", listOf(700, i * 60, 940, i * 60 + 40), ref = "@e${i * 2}", text = "Xem", clickable = true)
            val divider = UiTreeNode("View", listOf(0, i * 60 + 45, 999, i * 60 + 46))
            val bg = UiTreeNode("ImageView", listOf(0, i * 60, 999, i * 60 + 45))
            wrap(4, UiTreeNode("LinearLayout", listOf(0, i * 60, 999, i * 60 + 50), children = listOf(bg, wrap(3, title), wrap(3, btn), divider)))
        }
        val list = UiTreeNode("RecyclerView", listOf(0, 0, 999, 999), scrollable = true, children = rawRows)
        val root = wrap(6, list)

        fun countNodes(nodes: List<UiTreeNode>): Int = nodes.sumOf { 1 + countNodes(it.children) }
        val rawCount = countNodes(listOf(root))
        val pruned = UiTreeJson.pruneNodes(listOf(root))
        val prunedCount = countNodes(pruned)

        val reduction = 1.0 - prunedCount.toDouble() / rawCount.toDouble()
        assertTrue("Expected >= 55% node pruning, got ${(reduction * 100).toInt()}% ($rawCount -> $prunedCount)", reduction >= 0.55)

        val snap = ScreenSnapshot(
            snapshotId = "p1",
            packageName = "com.example",
            elements = emptyList(),
            width = 1080,
            height = 2400,
            windows = listOf(UiWindowTree(1, "application", 0, null, "com.example", true, true, listOf(root))),
        )
        val jsonStr = UiTreeJson.windows(snap).toString()
        assertTrue("@e1" in jsonStr && "@e24" in jsonStr && "\"scrollable\":true" in jsonStr)
    }

    @Test fun screenSessionSkipsRedundantWaitStableWhenWindowTreePortAlreadySettled() = runTest {
        val calls = mutableListOf<String>()
        val port = object : ScreenPort by FakeScreen() {
            var step = 0
            private fun snap(i: Int): ScreenSnapshot {
                val label = if (i == 0) "Trang chủ" else "Đã mở"
                val el = UiElement("@e1", "Button", label, 500, 500, listOf(100, 200, 400, 260), null, true, false, false)
                val tree = UiWindowTree(
                    id = 1,
                    type = "application",
                    layer = 0,
                    title = null,
                    packageName = "com.zing.zalo",
                    active = true,
                    focused = true,
                    nodes = listOf(UiTreeNode("Button", el.bounds, ref = "@e1", text = label, clickable = true)),
                )
                return ScreenSnapshot("p${i + 1}", "com.zing.zalo", listOf(el), 1080, 2400, windows = listOf(tree))
            }
            override suspend fun snapshot(): ScreenSnapshot = snap(step++)
            override suspend fun peek(): ScreenSnapshot = snap(maxOf(0, step - 1))
            override suspend fun tapRef(ref: String, snapshotId: String): ActionResult {
                calls += "tapRef $ref $snapshotId"
                return ActionResult.Ok(changed = true)
            }
            override suspend fun waitStable(timeoutMs: Long): Boolean {
                calls += "waitStable $timeoutMs"
                return true
            }
        }
        val d = toolDispatcher(port, inlineScreen = true)
        d.execute(Part.ToolCall("c1", "phone_observe", "{}"))
        d.execute(Part.ToolCall("c2", "phone_tap", """{"ref":"@e1","snapshotId":"p1"}"""))
        assertEquals(listOf("tapRef @e1 p1"), calls)
    }
}
