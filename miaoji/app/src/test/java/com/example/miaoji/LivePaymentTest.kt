package com.example.miaoji

import com.example.miaoji.diagnostics.AppCatalog
import com.example.miaoji.ledger.*
import org.junit.Assert.*
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Locale

class LivePaymentTest {
    private val wx = PaymentReceipt.WECHAT
    private val ali = PaymentReceipt.ALIPAY
    private val wxResult = "com.tencent.mm.plugin.wallet.pay.ui.WalletOrderInfoUI"
    private val aliResult = "com.alipay.android.msp.ui.views.PayResultActivity"
    private val web = "com.tencent.mm.plugin.webview.ui.tools.MMWebViewUI"
    private val shops = listOf("com.jingdong.app.mall", "com.xunmeng.pinduoduo", "com.taobao.taobao")
    private val now = System.currentTimeMillis()
    private val date = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT)
    private val purchase = listOf("支付成功", "实付金额", "￥25.60", "返回商家")
    private val detail = listOf("订单详情", "待发货", "订单编号:100000000008", "实付:25.60")

    @Test fun fiveSourcesAreIndependentOfFloatingAndDiagnosticSelections() {
        val options = FloatOptions(automatic = true, shortcut = false)
        assertEquals((shops + wx + ali).toSet(), AppCatalog.automaticApps.keys)
        for (pkg in AppCatalog.automaticApps.keys) assertTrue(options.watches(pkg))
        assertFalse(options.copy(automatic = false).watches(wx))
        assertFalse(options.copy(automaticApps = setOf(ali)).watches(wx))
        assertFalse(options.watches("com.sankuai.meituan"))
    }

    @Test fun bothWalletResultsReadWithoutAVisibleTransactionNumber() {
        for ((pkg, cls) in listOf(wx to wxResult, ali to aliResult)) {
            val draft = PaymentReceipt.livePage(pkg, cls, purchase, now)!!.draft
            assertEquals(2560L, draft.cents)
            assertEquals(Direction.EXPENSE, draft.direction)
            assertNull(draft.reference)
            assertNull(PaymentReceipt.livePage(pkg, cls, purchase + "账单详情", now))
            assertNull(PaymentReceipt.livePage(pkg, cls, purchase + "支付失败", now))
        }
        assertNull(PaymentReceipt.livePage(wx, "com.tencent.mm.ui.LauncherUI", purchase, now))
        assertNotNull(PaymentReceipt.livePage(wx, "com.tencent.mm.plugin.offline.ui.WalletOfflineOrderInfoUI", purchase, now))
        assertFalse(PaymentReceipt.canInspectWindow(wx, "com.tencent.mm.plugin.offline.ui.WalletOfflineCoinPurseUI"))
    }

    @Test fun genericWebNeedsADatedReceiptOrObservedNativeCashier() {
        assertNull(PaymentReceipt.livePage(wx, web, purchase, now))
        assertNull(PaymentReceipt.livePage(wx, web, purchase, now, checkoutCents = 2561))
        val cents = PaymentReceipt.checkoutAmount(wx, wxResult, listOf("确认付款", "付款金额:25.60"))
        assertEquals(2560L, cents)
        assertNotNull(PaymentReceipt.livePage(wx, web, purchase, now, checkoutCents = cents))
        val dated = purchase + listOf("交易单号:4200000000008211", "支付时间:" + date.format(now))
        assertNotNull(PaymentReceipt.livePage(wx, web, dated, now))
    }

    @Test fun allThreeShopsRecognizeResultsAndOnlyCurrentPaidOrderReturns() {
        for (pkg in shops) {
            assertEquals(2560L, PaymentReceipt.livePage(pkg, "Cashier", purchase, now)!!.draft.cents)
            assertNull(PaymentReceipt.livePage(pkg, "Cashier", detail, now))
            assertNotNull(PaymentReceipt.livePage(pkg, "Cashier", detail + ("支付时间:" + date.format(now)), now))
            assertNull(PaymentReceipt.livePage(pkg, "Cashier", detail + ("支付时间:" + date.format(now - 600_000L)), now))
            assertNotNull(PaymentReceipt.livePage(pkg, "Cashier", detail, now, checkoutOrder = "100000000008"))
            assertNull(PaymentReceipt.livePage(pkg, "Cashier", detail, now, checkoutOrder = "100000000099"))
            for (bad in listOf("全部订单", "待付款", "退款成功", "先用后付"))
                assertNull(PaymentReceipt.livePage(pkg, "Cashier", purchase + bad, now))
            assertNull(PaymentReceipt.livePage(pkg, "Cashier", listOf("支付成功", "商品价格", "￥45.00", "查看订单"), now))
            assertNull(PaymentReceipt.livePage(pkg, "Cashier", purchase + "实付金额:60.00", now))
        }
    }

    @Test fun financialNoticesRejectChatsPromotionsAndStaleDeliveries() {
        fun notice(pkg: String, title: String, body: List<String>, channel: String = "", chat: Boolean = false, age: Long = 0) =
            PaymentReceipt.freshNotice(pkg, title, body, channel, chat, now - age, now)
        val body = listOf("您已向示例书店付款25.60元")
        val voucher = listOf("微信支付凭证", "付款金额:25.60元", "收款方:示例书店")
        assertEquals(2560L, notice(wx, "微信支付", voucher, "wcpay", chat = true)!!.cents)
        val compact = (voucher + "交易单号:4200000000008211").joinToString("，")
        assertEquals("4200000000008211", notice(wx, "微信支付", listOf(compact), "wcpay", chat = true)!!.reference)
        assertNull(notice(wx, "微信支付", voucher, "new_msg", chat = true))
        assertNull(notice(wx, "微信支付", listOf("微信支付凭证"), "wcpay"))
        assertNull(notice(wx, "微信支付", voucher + "退款中", "wcpay"))
        assertEquals(2560L, notice(ali, "支付宝", listOf("您已成功支付25.60元"))!!.cents)
        assertEquals("示例书店", notice(ali, "支付宝", listOf("您成功向示例书店支付25.60元"))!!.merchant)
        assertEquals("示例书店", notice(ali, "支付宝", body)!!.merchant)
        assertNull(notice(ali, "支付宝", body + "实付金额:90.00"))
        assertNull(notice(wx, "微信支付", body, "new_msg", chat = true))
        assertNull(notice(wx, "微信支付", body, "new_msg"))
        assertEquals(2560L, notice(wx, "微信支付", body, "wcpay", chat = true)!!.cents)
        assertEquals(Direction.INCOME, notice(wx, "微信收款助手", listOf("收款到账25.60元"), "wcpay")!!.direction)
        assertNull(notice(ali, "支付宝", listOf("优惠券25.60元")))
        assertNull(notice(ali, "支付宝", body, age = 180_000))
        for (shop in shops) {
            val named = AppCatalog.automaticApps.getValue(shop)
            assertEquals(2560L, notice(shop, named, listOf("已付款，订单编号:100000000008，实付:25.60"))!!.cents)
            assertNull(notice(shop, named, listOf("已发货", "商品价格:25.60")))
            assertNull(notice(shop, named, listOf("已付款", "订单编号:100000000008", "实付:25.60"), chat = true))
        }
    }

    @Test fun mergedLabelsAndPlatformReturnButtonsStillBelongToOneResult() {
        val joined = listOf("付款成功￥29.80，订单编号:100000000076，返回京东")
        assertEquals(2980L, PaymentReceipt.livePage(shops[0], "Cashier", joined, now)!!.draft.cents)
        assertNotNull(PaymentReceipt.livePage(wx, "com.tencent.mm.plugin.wallet_core.ui.WalletOrderInfoUI", purchase, now))
        assertNull(PaymentReceipt.livePage(shops[0], "com.jd.chat.ChatActivity", joined, now))
    }

    @Test fun aMisreadCurrencySymbolIsCorrectedOnlyBesideAPaidAmountLabel() {
        val image = listOf("支付成功", "实付金额", "Y1590.09", "商品名祢", "会计视频课程", "完成")
        val lines = PaymentReceipt.cleanImageFields(image)
        val draft = PaymentReceipt.livePage(wx, wxResult, lines, now)!!.draft
        assertEquals(159009L, draft.cents)
        assertEquals(Category.EDUCATION, draft.category)
        assertEquals(listOf("实付金额:¥1,590.09"), PaymentReceipt.cleanImageFields(listOf("实付金额：Y1,590.09")))
        assertEquals(listOf("实付金额", "¥1590.09", "商品名称:会计视频课程"),
            PaymentReceipt.cleanImageFields(listOf("实付金颌", "Y1590.09", "商品各称：会计视频课程")))
        val ambiguous = listOf("交易单号", "Y1590.09", "实付金额", "Y159O.09")
        assertEquals(ambiguous, PaymentReceipt.cleanImageFields(ambiguous))
        assertNull(PaymentReceipt.livePage(wx, wxResult, image, now)?.draft?.cents)
    }

    @Test fun imageCaptureIsOnlyForIdentifiablePaymentResults() {
        assertTrue(PaymentReceipt.resultImageAllowed(wx, wxResult, emptyList()))
        assertTrue(PaymentReceipt.resultImageAllowed(shops[0], "com.jd.pay.PayResultActivity", emptyList()))
        assertFalse(PaymentReceipt.resultImageAllowed(wx, web, emptyList()))
        assertFalse(PaymentReceipt.resultImageAllowed(wx, wxResult, listOf("输入支付密码")))
        assertFalse(PaymentReceipt.resultImageAllowed(wx, wxResult, listOf("账单详情")))
        assertFalse(PaymentReceipt.resultImageAllowed(shops[0], "Home", listOf("为你推荐")))
    }

    @Test fun categoriesUseWhatWasBoughtAndIgnoreRecommendations() {
        fun category(vararg fields: String) = PaymentReceipt.livePage(shops.first(), "Cashier", purchase + fields, now)!!.draft.category
        assertEquals(Category.EDUCATION, category("商品名称:会计视频课程", "店铺名称:腾讯视频"))
        assertEquals(Category.VIDEO, category("商品名称:连续包月VIP会员", "店铺名称:爱奇艺"))
        assertEquals(Category.SHOPPING, category("商品名称:高清视频线", "推荐商品", "视频会员"))
        assertEquals(Category.SHOPPING, category("商品名称:教育优惠笔记本电脑"))
        assertEquals(Category.SHOPPING, category("商品名称:超市会员"))
        assertEquals(Category.EDUCATION, PaymentReceipt.livePage(wx, wxResult, purchase + "收款方:新东方培训学校", now)!!.draft.category)
    }

    @Test fun wechatPaymentsTransfersAndIncomingReceiptsKeepTheirDirection() {
        fun notice(text: String, channel: String = "wx_pay") =
            PaymentReceipt.freshNotice(wx, "微信支付", listOf(text), channel, true, now, now)
        val paid = notice("微信支付：【微信支付凭证】付款金额：¥28.00 收款方：示例早餐 付款方式：零钱")!!
        assertEquals(Direction.EXPENSE, paid.direction)
        assertEquals(2800L, paid.cents)
        assertEquals("示例早餐", paid.merchant)
        assertEquals(Direction.EXPENSE, notice("您已向示例商店转账200.00元")!!.direction)
        for (message in listOf("微信收款到账200元", "微信支付收款￥200.00", "转账已到账200.00元")) {
            val row = notice(message)!!
            assertEquals(Direction.INCOME, row.direction)
            assertEquals(20000L, row.cents)
            assertNull(notice(message, "new_msg"))
        }
        assertNull(notice("转账已到账200元，退款中"))
        assertNull(notice("付款成功10元，付款成功20元"))
        assertNull(notice("微信支付凭证"))
        val result = listOf("付款码支付成功", "￥28.00", "完成")
        assertEquals(2800L, PaymentReceipt.livePage(wx, wxResult, result, now)!!.draft.cents)
        assertNull(PaymentReceipt.livePage(wx, wxResult, result + "付款码", now))
        assertNull(PaymentReceipt.livePage(wx, wxResult, result + "待收款", now))
        assertNull(PaymentReceipt.livePage(wx, "com.tencent.mm.ui.chatting.ChattingUI", result, now))
    }

    @Test fun currentWechatVoucherRequiresMerchantTimeReferenceAndUnambiguousTotal() {
        val voucher = listOf("微信支付凭证", "支付金额：28.00元", "收款方：示例店", "微信交易单号：4200000000099999")
        fun scan(time: Long, lines: List<String> = voucher) = PaymentReceipt.livePage(wx, web,
            lines + ("支付时间:" + date.format(time)), now)
        assertEquals(2800L, scan(now)!!.draft.cents)
        assertNull(scan(now - 600000L))
        assertNull(scan(now, voucher.dropLast(1)))
        assertNull(scan(now, voucher + "账单详情"))
        assertNull(scan(now, voucher + "¥31.00"))
        assertNull(scan(now, voucher + "退款中"))
        assertEquals(Direction.INCOME, PaymentReceipt.freshNotice(wx, "微信支付收款到账通知",
            listOf("收款金额:8.30元"), "wcpay", true, now, now)!!.direction)
    }

    @Test fun wechatTitleAndCompressedFieldsRequireAPaymentChannelAndConsistentAmount() {
        fun notice(title: String, message: String, channel: String = "wcpay") =
            PaymentReceipt.freshNotice(wx, title, listOf(message), channel, false, now, now)
        val joined = listOf("付款码支付成功 ￥ 5.60 元 完成")
        assertEquals(560L, PaymentReceipt.livePage(wx, wxResult, joined, now)!!.draft.cents)
        assertNull(PaymentReceipt.livePage(wx, wxResult, joined + "支付失败", now))
        assertNull(PaymentReceipt.livePage(wx, "com.tencent.mm.ui.chatting.ChattingUI", joined, now))
        assertEquals(560L, notice("微信支付通知", "向 示例超市 付款￥5.60")!!.cents)
        assertEquals(Direction.INCOME, notice("微信支付收款到账￥123.45", "付款方：示例")!!.direction)
        assertEquals(2300L, notice("微信收款助手", "二维码收款到账 23.00元")!!.cents)
        assertNull(notice("微信支付收款到账￥123.45", "收款金额：20元"))
        assertNull(notice("微信支付收款到账￥123.45", "退款中"))
        assertNull(notice("微信支付通知", "向 示例超市 付款￥5.60", "new_msg"))
    }
}
