package com.example.miaoji

import com.example.miaoji.diagnostics.OrderProbe
import com.example.miaoji.ledger.Direction
import com.example.miaoji.ledger.EntrySource
import com.example.miaoji.ledger.Money
import com.example.miaoji.ledger.PaymentReceipt
import org.junit.Assert.*
import org.junit.Test

class ReceiptTest {
    private val wallet = "com.tencent.mm.plugin.wallet.pay.ui.WalletOrderInfoUI"
    private fun page(vararg lines: String) = PaymentReceipt.page(PaymentReceipt.WECHAT, wallet, lines.toList(), System.currentTimeMillis())

    @Test fun alipayHistoryUsesSignedAmountAndLabeledTimeOnly() {
        val receipt = PaymentReceipt.page(PaymentReceipt.ALIPAY, "com.alipay.mobile.nebulax.xriver.activity.XRiverActivity",
            listOf("示例商户", "-18.50", "交易成功", "支付时间", "2026年11月30日 10:05:01", "交易详情", "UNLABELED00000001", "账单分类", "账单详情"), 0)!!
        assertFalse(receipt.liveResult)
        assertEquals(1850L, receipt.draft.cents)
        assertEquals(Direction.EXPENSE, receipt.draft.direction)
        assertNotNull(receipt.draft.paidAt)
        assertNull(receipt.draft.reference)
    }
    @Test fun explicitPaymentReferenceOnNativeSuccessCanBook() {
        val receipt = page("付款成功", "￥18.50", "收款方：示例商家", "交易单号", "WX123456789012", "完成")!!
        assertTrue(receipt.liveResult && receipt.nativeResult)
        assertEquals("WX123456789012", receipt.draft.reference)
        assertEquals("示例商家", receipt.draft.merchant)
    }
    @Test fun historyChatWebAndRefundDoNotAutomaticallyBook() {
        assertFalse(page("付款成功", "￥1.00", "账单详情")!!.liveResult)
        assertNull(page("付款成功", "￥1.00", "已退款 1.00元"))
        val fake = listOf("支付成功", "￥18.50", "交易单号", "WX123456789012", "完成")
        assertNull(PaymentReceipt.page(PaymentReceipt.WECHAT, "com.tencent.mm.ui.LauncherUI", fake, 0))
        val web = PaymentReceipt.page(PaymentReceipt.WECHAT, "com.tencent.mm.plugin.webview.ui.tools.MMWebViewUI", fake, 0)!!
        assertTrue(web.liveResult)
        assertFalse(web.nativeResult)
        assertNull(PaymentReceipt.page("com.xunmeng.pinduoduo", wallet, fake, 0))
    }
    @Test fun discountAndContradictoryDirectionCannotPost() {
        assertNull(page("支付成功", "优惠", "¥5.00", "完成")!!.draft.cents)
        assertNull(page("支付成功", "+18.50", "完成")!!.draft.direction)
        assertEquals(850L, page("支付成功", "原价", "¥10.00", "实付金额", "8.50")!!.draft.cents)
        assertNull(page("支付成功", "¥8.50", "¥9.50")!!.draft.cents)
    }
    @Test fun notificationRequiresPaymentTitleAndPaymentContent() {
        assertNull(PaymentReceipt.notification(PaymentReceipt.WECHAT, "普通聊天", listOf("收款成功18.50元")))
        assertNull(PaymentReceipt.notification(PaymentReceipt.WECHAT, "微信支付", listOf("红包优惠18.50元")))
        val n = PaymentReceipt.notification(PaymentReceipt.WECHAT, "微信支付", listOf("收款到账18.50元"))!!
        assertEquals(Direction.INCOME, n.direction)
        assertEquals(1850L, n.cents)
    }
    @Test fun historicWechatWebviewRecognizesSplitAmountsAndBothReferences() {
        val detail = listOf("账单详情", "示例商户", "-", "¥", "18.50", "当前状态支付成功",
            "支付时间2026年12月04日 10:15:30", "交易单号42000000123456789012", "商户订单号", "ORDER202612040001", "商品说明", "闲鱼订单")
        val bill = PaymentReceipt.page(PaymentReceipt.WECHAT, "com.tencent.mm.ui.LauncherUI", detail, 0)!!
        assertFalse(bill.liveResult)
        assertEquals(1850L, bill.draft.cents); assertEquals(Direction.EXPENSE, bill.draft.direction)
        assertNotNull(bill.draft.paidAt); assertEquals("42000000123456789012", bill.draft.reference)
        assertTrue("com.taobao.idlefish/ORDER202612040001" in bill.draft.identities)
        val refund = detail + "退款成功"
        assertNull(PaymentReceipt.page(PaymentReceipt.WECHAT, wallet, refund, 0))
    }
    @Test fun supportedCommerceReceiptsRequirePaidEvidenceAndSkipCatalogPrices() {
        val sets = listOf("com.taobao.taobao", "com.sankuai.meituan", "me.ele", "com.xunmeng.pinduoduo", "com.jingdong.app.mall", "com.shizhuang.duapp")
        val lines = listOf("订单详情", "交易成功", "商品价格", "¥80.00", "实付款", "￥65.00", "订单号", "20261204000001", "微信支付单号", "42000000123456789012")
        for (pkg in sets) {
            val bill = PaymentReceipt.shoppingPage(pkg, lines)!!.draft
            assertEquals(6500L, bill.cents); assertNull(bill.paidAt)
            assertTrue("${PaymentReceipt.WECHAT}/42000000123456789012" in bill.identities)
            assertNull(PaymentReceipt.shoppingPage(pkg, lines + "待付款"))
            assertNull(PaymentReceipt.shoppingPage(pkg, listOf("订单详情", "商品", "¥80.00")))
        }
    }

    @Test fun moneyRejectsInvalidPrecisionZeroAndNegative() {
        listOf("1.001", "0.00", "-1", "1e2", "9999999999.99").forEach { assertNull(Money.parse(it)) }
        assertEquals(1L, Money.parse("0.01"))
    }
    @Test fun ordersKeepPriceAndPurchaseTimeIndependent() {
        val page = OrderProbe.inspect(listOf("订单详情", "商品名称", "示例杯子", "¥28.00", "预计送达", "2026-11-30 09:30:00"))!!
        assertTrue(page.fields.containsAll(listOf("商品名称", "页面价格")))
        assertFalse("实付金额" in page.fields)
        assertNull(page.orderTime)
        assertNull(page.paymentTime)
        assertNull(OrderProbe.inspect(listOf("为你推荐", "示例杯子", "¥28.00")))
    }
    @Test fun labelledOrderTimesRemainDistinctAndCanBeMissingEvenWithLabels() {
        val order = OrderProbe.inspect(listOf("订单信息", "创建时间：2026-11-30 10:01", "支付时间", "2026-11-30 10:04",
            "商品金额", "45.00", "实付金额", "¥38.50", "订单编号", "100000000001"))!!
        assertEquals("2026-11-30 10:01", order.orderTime)
        assertEquals("2026-11-30 10:04", order.paymentTime)
        assertTrue(order.fields.containsAll(listOf("实付金额", "页面价格", "订单号")))
        val empty = OrderProbe.inspect(listOf("订单信息", "下单时间", "支付时间", "联系客服"))!!
        assertNull(empty.orderTime)
        assertNull(empty.paymentTime)
    }
    @Test fun shoppingShortcutRequiresActualPaidAndCompletedPayment() {
        val pkg = "com.xunmeng.pinduoduo"
        val base = listOf("订单详情", "订单编号", "100000000001", "商品价格", "¥35.50")
        assertNull(PaymentReceipt.shoppingPage(pkg, base + "已付款"))
        assertNull(PaymentReceipt.shoppingPage(pkg, base + listOf("实付", "20.00", "待付款")))
        val read = PaymentReceipt.shoppingPage(pkg, base + listOf("实付", "20.00", "已付款"))!!
        assertFalse(read.liveResult)
        assertEquals(2000L, read.draft.cents)
        assertEquals("100000000001", read.draft.reference)
        assertNull(read.draft.paidAt)
    }
    @Test fun multipleTransactionIdsNeverPostTheFirstVisibleRow() {
        assertNull(page("付款成功", "¥20.00", "交易单号", "WX123400000011", "交易单号", "WX123400000012"))
        val orderList = listOf("全部订单", "已完成", "订单编号", "100000000001", "实付", "20.00")
        assertNull(PaymentReceipt.shoppingPage("com.sankuai.meituan", orderList))
        assertNull(PaymentReceipt.shoppingPage("com.sankuai.meituan", orderList + listOf("订单详情", "订单编号", "100000000002")))
    }

    @Test fun xianyuBuyerShipmentBooksItsPaidDealOnceByOrderKey() {
        val pkg = "com.taobao.idlefish"
        val lines = listOf("订单详情", "联系卖家", "卖家已发货，等待确认收货", "成交价", "¥38.00",
            "订单编号", "100000000001", "付款时间", "2026-11-30 10:04:01")
        val first = PaymentReceipt.shoppingPage(pkg, lines)!!.draft
        assertEquals(3800L, first.cents)
        assertEquals(com.example.miaoji.ledger.AmountBasis.DEAL, first.basis)
        assertTrue(first.complete)
        assertNull(PaymentReceipt.shoppingPage(pkg, lines + "另付运费5元")!!.draft.cents)
        assertEquals("订单页面", first.source.label)
        assertEquals("$pkg/100000000001", first.tradeKey)
        assertEquals(first.tradeKey, PaymentReceipt.shoppingPage(pkg, lines + "查看物流")!!.draft.tradeKey)
        assertNull(PaymentReceipt.shoppingPage(pkg, lines - "联系卖家" + "联系买家"))
        assertNull(PaymentReceipt.shoppingPage(pkg, lines + "联系买家"))
        val shipped = PaymentReceipt.shoppingPage(pkg, lines - "2026-11-30 10:04:01")!!.draft
        assertEquals(3800L, shipped.cents); assertNull(shipped.paidAt)
        assertNull(PaymentReceipt.shoppingPage(pkg, (lines - "2026-11-30 10:04:01") + "先用后付"))
        assertNull(PaymentReceipt.shoppingPage(pkg, lines - "100000000001"))
        assertNull(PaymentReceipt.shoppingPage(pkg, lines + "待付款"))
    }

    @Test fun paidFieldInsideACombinedOrderSummaryUsesOnlyTheExplicitTotal() {
        val fields = listOf("交易成功", "已签收", "订单编号: 123456-123450000000000", "下单时间: 2026-11-30 10:01:02")
        val page = fields + "共1件商品24.00元，实付：，20.00元，（含运费）"
        val result = PaymentReceipt.shoppingPage("com.xunmeng.pinduoduo", page)!!
        assertEquals(2000L, result.draft.cents)
        assertNull(result.draft.paidAt)
        assertNull(PaymentReceipt.shoppingPage("com.xunmeng.pinduoduo", page + "实付金额: 25.00"))
    }

    @Test fun xianyuMergedRoleButtonInShippedOrderResolvesOnlyForBuyer() {
        val pkg = "com.taobao.idlefish"
        val detail = listOf("卖家已发货,等待你确认收货", "确认收货,确认收货, 按钮", "成交价", "￥40.50",
            "订单编号", "2026\u200B00112233445", "付款时间", "2026-11-30 09:14:22")
        val buyer = PaymentReceipt.shoppingPage(pkg, detail + "联系卖家,联系卖家, 按钮")!!.draft
        assertEquals("202600112233445", buyer.reference)
        assertEquals(4050L, buyer.cents)
        assertTrue(buyer.complete)
        assertEquals("订单页面", buyer.copy(source = EntrySource.PAGE).sourceLabel)
        assertEquals("支付页面", buyer.copy(source = EntrySource.PAGE, wallet = PaymentReceipt.ALIPAY).sourceLabel)
        assertNotNull(PaymentReceipt.shoppingPage(pkg, detail + "联系卖家，\n联系卖家， 按钮"))
        assertNull(PaymentReceipt.shoppingPage(pkg, detail + "联系买家,联系买家, 按钮"))
        assertNull(PaymentReceipt.shoppingPage(pkg, detail + listOf("联系卖家, 按钮", "联系买家, 按钮")))
        assertNull(PaymentReceipt.shoppingPage(pkg, detail + "如有疑问请联系卖家"))
    }
}
