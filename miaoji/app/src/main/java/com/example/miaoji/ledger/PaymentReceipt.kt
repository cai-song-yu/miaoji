package com.example.miaoji.ledger

import java.math.BigDecimal
import java.text.Normalizer
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.UUID
import com.example.miaoji.diagnostics.AppCatalog
import com.example.miaoji.diagnostics.OrderProbe

enum class Direction(val label: String) { EXPENSE("支出"), INCOME("收入") }
enum class EntrySource(val label: String) { MANUAL("手动"), PAGE("支付页面"), NOTIFICATION("支付通知"), ORDER("订单页面"), IMPORT("账单导入") }
enum class AmountBasis { PAID, DEAL }
enum class Book(val label: String) { DAILY("日常账本"), TRAVEL("旅行账本") }
enum class Category(val label: String, children: String = "") {
    EDUCATION("教育", "学费 教材 网课 培训 考试 托育 书籍 资料"),
    HOUSING("住房", "房租 房贷 水费 电费 燃气 物业 维修 家具"),
    FOOD("饮食", "早餐 午餐 晚餐 夜宵 奶茶 咖啡 食材 零食"),
    SHOPPING("购物", "日用 服饰 鞋包 数码 美妆 家电 饰品 文具"),
    TRANSPORT("交通", "地铁 公交 打车 单车 加油 停车 高铁 机票"),
    VIDEO("影视视频", "电影 会员 点播 演出 话剧 音乐 直播 展览"),
    HEALTH("医疗", "挂号 药品 检查 治疗 住院 牙科 眼科 体检"),
    TRAVEL("旅行", "住宿 门票 租车 签证 跟团 保险 导游 纪念品"),
    SPORT("运动", "健身 游泳 球类 瑜伽 骑行 跑步 户外 装备"),
    PET("宠物", "主粮 零食 玩具 猫砂 洗护 看病 疫苗 寄养"),
    SOCIAL("人情", "红包 礼物 随礼 请客 孝亲 捐赠 节庆 探望"),
    COMMUNICATION("通讯", "话费 流量 宽带 漫游 副卡 固话 短信 套餐"),
    OTHER("待分类");

    val subcategories = children.split(' ').filter(String::isNotEmpty)
}

data class EntryDraft(
    val eventKey: String = UUID.randomUUID().toString(),
    val source: EntrySource = EntrySource.MANUAL,
    val wallet: String = "",
    val cents: Long? = null,
    val direction: Direction? = null,
    val merchant: String = "",
    val paidAt: Long? = null,
    val reference: String? = null,
    val linkedKeys: Set<String> = emptySet(),
    val basis: AmountBasis = AmountBasis.PAID,
    val category: Category = Category.OTHER,
    val book: Book = Book.DAILY,
    val orderedAt: Long? = null,
    val merchantOrderNo: String? = null
) {
    val tradeKey: String? get() = reference?.let { "$wallet/$it" }
    val identities: Set<String> get() = linkedKeys + listOfNotNull(tradeKey)
    val complete: Boolean get() = cents != null && cents in 1..Money.MAX_CENTS && direction != null
    val sourceLabel: String get() = if (source == EntrySource.PAGE && wallet in AppCatalog.orderPackages) EntrySource.ORDER.label else source.label
}

object Money {
    const val MAX_CENTS = 99_999_999_999L
    private val numeric = Regex("""\d{1,9}(?:\.\d{1,2})?""")
    fun parse(text: String): Long? {
        val trimmed = text.trim()
        if (!numeric.matches(trimmed)) return null
        return trimmed.toBigDecimal().movePointRight(2).longValueExact().takeIf { it in 1..MAX_CENTS }
    }
    fun format(cents: Long): String = BigDecimal.valueOf(cents, 2).toPlainString()
}

data class Receipt(val draft: EntryDraft, val liveResult: Boolean, val nativeResult: Boolean)

object PaymentReceipt {
    const val ALIPAY = "com.eg.android.AlipayGphone"
    const val WECHAT = "com.tencent.mm"
    val wallets = setOf(ALIPAY, WECHAT)
    private val success = setOf("付款已完成", "支付已完成", "订单支付成功", "订单付款成功", "支付完成", "付款完成", "支付成功", "付款成功", "收款成功", "交易成功", "已支付", "已收款", "收款到账", "对方已收钱", "对方已收款", "已存入零钱", "已到账", "已转账", "转账成功")
    private val history = setOf("账单详情", "账单分类", "账单管理", "交易详情", "订单详情")
    private val unsuccessful = setOf("支付失败", "付款失败", "交易失败", "交易关闭", "待支付", "待付款", "等待付款", "未支付", "已取消", "退款成功", "已全额退款", "退款中", "已退款")
    private val refLabels = listOf("支付宝交易号", "微信支付单号", "微信支付订单号", "微信交易单号", "交易单号", "交易流水号", "转账单号", "交易号")
    private val timeLabels = listOf("支付时间", "付款时间", "收款时间", "交易时间", "转账时间", "到账时间")
    private val payeeLabels = listOf("收款方全称", "收款方", "收款商户", "商户简称", "商户全称", "商户名称", "商家名称", "交易对方")
    private val payerLabels = listOf("付款方名称", "付款方", "付款人", "交易对方")
    private val amountLabels = listOf("本次支付金额", "订单实付金额", "实际付款", "实付款", "实付总额", "扣款金额", "实付金额", "实际支付", "实付", "付款金额", "支付金额", "收款金额", "转账金额", "交易金额")
    private val products = listOf("商品说明", "商品描述", "商品名称", "商品标题", "宝贝名称", "服务名称", "交易商品", "商品")
    private val shops = listOf("商家名称", "店铺名称", "商户名称", "交易对方")
    private val referencePattern = Regex("""[A-Za-z0-9][A-Za-z0-9_-]{11,63}""")
    private val amountPattern = Regex("""^([+\-−]?)\s*([¥￥]?)\s*(\d{1,9}(?:\.\d{1,2})?|\d{1,3}(?:,\d{3})+(?:\.\d{1,2})?)\s*(元?)$""")
    private val paidSuccess = setOf("付款已完成", "支付已完成", "订单付款成功", "支付成功", "付款成功", "支付完成", "付款完成", "订单支付成功")
    private val returnActions = setOf("完成", "支付结果", "付款结果", "查看订单", "查看订单详情", "返回商家", "返回商户", "返回订单", "返回商城", "返回淘宝", "返回京东", "返回拼多多")
    private val lists = setOf("订单列表", "全部订单", "我的订单", "全部账单", "账单列表", "全部交易类型")
    private val noticeSeparator = Regex("""[，,；;。]\s*(?=订单编号|订单号|交易单号|交易号|商户订单号|商户名称|收款方|实付|实际付款|付款金额|支付金额|支付时间|交易时间|付款时间|商品说明|商品名称|已付款)""")
    private val protectedTerms = listOf("支付密码", "输入密码", "验证码", "付款码", "收款码", "人脸验证", "指纹验证", "银行卡号", "安全键盘")
    private val joinedFieldLabels = (success + unsuccessful + history + refLabels + timeLabels + payeeLabels + payerLabels + amountLabels + products + shops).toSet()
    private val datePattern = Regex("""\d{4}[-/]\d{1,2}[-/]\d{1,2}\s+\d{1,2}:\d{2}(?::\d{2})?""")

    // Normalise only payment results from WeChat. Chat windows are never a receipt source.
    private val wxPaid = Regex("""^(?:微信支付成功|付款码支付成功|扫码支付成功|已成功付款|已成功支付|成功付款|成功支付|转账成功|已成功转账)(?=$|[:\s¥￥\d])""")
    private val wxReceived = Regex("""^(?:微信支付收款到账|微信收款到账|收钱到账|收款已到账|已成功收款|成功收款|转账已到账|转账到账|已收钱|收款到账|已收款|已存入零钱)(?=$|[:\s¥￥\d])""")
    private val wxAmountReceived = Regex("""^(?:微信支付收款|微信收款)\s*:?\s*([¥￥]\s*\d[\d,.]*元?|\d[\d,.]*元)$""")
    // Some result windows expose the heading, amount and return button as a single node.
    private val wxJoinedResult = Regex("""^(支付成功|付款成功|收款成功|支付完成|付款完成|扫码支付成功|付款码支付成功|微信支付成功)\s*[:,]?\s*([¥￥]\s*[\d,]+(?:\.\d{1,2})?\s*元?|\d+(?:\.\d{1,2})?\s*元)\s*[, ]?\s*(完成|返回商户|返回商家)$""")
    private val wxHeading = Regex("""^(?:微信支付|微信收款助手|微信收款商业版)\s*:\s*""")
    private val wxVoucher = Regex("""^(?:\[|【)?(?:微信支付凭证|付款凭证)(?:】|])?[\s:,]*""")
    private val wxSeparators = Regex("""(?:[,;。]\s*|\s+)(?=实付金额|付款金额|支付金额|收款金额|转账金额|收款方|商户名称|付款方|交易单号|微信支付单号|微信交易单号|支付时间|付款时间|收款时间|交易时间|到账时间|付款方式|支付方式)""")
    private val wxDirect = Regex("""^(?:您|你)?(?:已)?(?:成功)?(?:向|在)\s*(.{1,60}?)\s*(?:成功)?(?:支付|付款|消费|转账)\s*([¥￥]\s*[\d,.]+元?|[\d,.]+元)[。!！]?$""")
    private val wxCollected = Regex("""^(?:微信支付)?(?:收款到账通知|二维码收款到账|收款二维码到账|收款到账|收款成功|转账已收款|已到账)\s*[:，,]?\s*([¥￥]\s*[\d,.]+元?|[\d,.]+元)[。!！]?$""")
    private fun wxLines(texts: List<String>): List<String> = texts.flatMap { it.lineSequence() }.flatMap { raw ->
        val value = normalize(raw).replaceFirst(wxHeading, "")
        wxJoinedResult.matchEntire(value)?.let { match ->
            return@flatMap listOf(match.groupValues[1].replaceFirst(wxPaid, "付款成功"),
                match.groupValues[2].replace(" ", ""), match.groupValues[3])
        }
        val voucher = wxVoucher.find(value)
        val body = value.removePrefix(voucher?.value.orEmpty())
        val parts = body.split(wxSeparators).map {
            it.trim().replaceFirst(wxDirect, "您已向$1支付$2").replaceFirst(wxCollected, "收款成功$1")
                .replaceFirst(wxPaid, "付款成功").replaceFirst(wxReceived, "收款成功")
                .replaceFirst(wxAmountReceived, "收款成功$1")
        }
        if (voucher == null) parts else listOf("微信支付凭证") + parts
    }

    fun page(pkg: String, windowClass: String, texts: List<String>, now: Long): Receipt? {
        if (pkg !in wallets) return null
        return parseWalletPage(pkg, windowClass, tokens(if (pkg == WECHAT) wxLines(texts) else texts), now)
    }

    private fun parseWalletPage(pkg: String, windowClass: String, lines: List<String>, now: Long): Receipt? {
        if (lines.any { line -> unsuccessful.any(line::startsWith) }) return null
        val stateText = field(lines, listOf("当前状态", "交易状态", "支付状态"))
        if (pkg == WECHAT && (lines.any { it in paidSuccess } && lines.any { it == "收款成功" } ||
            lines.any { it.contains("待收款") || it.contains("待确认收款") })) return null
        val status = (listOfNotNull(stateText) + lines).firstNotNullOfOrNull { line ->
            success.firstOrNull { line == it || line.removePrefix("当前状态:").trim() == it }
        }
        // A list of several orders is not a single payment even if the first row says it succeeded.
        if (values(lines, refLabels).filter(referencePattern::matches).distinct().take(2).count() > 1) return null
        val historic = lines.any { it in history }
        // Chat text and merchant mini-programs can contain the same words as a receipt.
        // The live reader additionally checks the payment context of an embedded WebView.
        val walletWindow = walletActivity(pkg, windowClass)
        val walletWeb = when (pkg) {
            WECHAT -> windowClass == "com.tencent.mm.plugin.webview.ui.tools.MMWebViewUI"
            else -> windowClass.startsWith("com.alipay.") && listOf("XRiverActivity", "H5Activity").any { it in windowClass }
        }
        val webResult = walletWeb && lines.take(16).any { it in setOf("完成", "返回商家", "返回商户", "支付结果", "付款结果", "收款结果") }
        val refs = references(lines, refLabels)
        if (refs.size > 1) return null
        val structuredBill = refs.size == 1 && field(lines, timeLabels)?.let(::parsePaymentTime) != null
        val detail = walletWindow || historic || webResult || structuredBill
        if (!detail) return null
        // A dated WeChat voucher can open in the payment WebView without a result button.
        if (pkg == WECHAT && walletWeb && !historic && status == null && structuredBill &&
            "微信支付凭证" in lines) {
            val bill = codePaymentNotice("微信支付凭证", lines)?.copy(source = EntrySource.PAGE) ?: return null
            return Receipt(bill, bill.paidAt?.let { current(it, now) } == true, false)
        }
        if (status == null && !(structuredBill && (historic || walletWindow || lines.any { it in listOf("当前状态", "账单服务") }))) return null
        val draft = fields(pkg, EntrySource.PAGE, status.orEmpty(), lines)
        if (status == null && !draft.complete) return null
        val currentTime = draft.paidAt?.let { it in now - 120_000L..now + 30_000L } ?: true
        val live = status != null && (walletWindow || webResult) && !historic && currentTime && (status != "交易成功" || "完成" in lines)
        return Receipt(draft, live, walletWindow)
    }

    internal fun walletActivity(pkg: String, windowClass: String): Boolean = when (pkg) {
        WECHAT -> listOf("wallet", "wallet_core", "wcpay", "remittance").any { windowClass.startsWith("com.tencent.mm.plugin.$it.") } ||
            windowClass == "com.tencent.mm.plugin.offline.ui.WalletOfflineOrderInfoUI"
        ALIPAY -> windowClass.startsWith("com.alipay.") && listOf("wallet.pay", "mobilecashier", "safepayapp", "wallet.cashier", "flybird", "mobile.pay.", "msp.ui").any { windowClass.contains(it, true) }
        else -> false
    }

    fun shoppingPage(pkg: String, texts: List<String>): Receipt? {
        if (pkg !in AppCatalog.orderPackages) return null
        val lines = tokens(texts)
        if (lines.any { line -> unsuccessful.any(line::startsWith) }) return null
        val order = OrderProbe.inspect(lines) ?: return null
        if (order.screen != "订单详情" || order.multiplePaidAmounts) return null
        val xianyu = pkg == "com.taobao.idlefish"
        if (xianyu) {
            // Xianyu repeats the action label in a comma-separated accessible button description.
            val actions = lines.flatMap { it.split(',') }.map { it.trim() }
            if ("联系卖家" !in actions || "联系买家" in actions) return null
        }
        val paidStates = setOf("支付成功", "付款成功", "已支付", "已付款", "交易成功", "已完成", "交易完成", "订单已完成", "订单完成", "订单已送达", "已送达", "已签收", "待发货", "待收货", "待评价")
        val buyerShipment = xianyu && lines.any { it.startsWith("卖家已发货") || it == "买家已付款" || it == "交易成功" }
        val paidStatus = buyerShipment || lines.any { line -> line in paidStates || line.substringAfter("订单状态:").trim() in paidStates }
        val paidAt = order.paymentTime?.let(::parsePaymentTime)
        if (!paidStatus && paidAt == null) return null
        if (paidAt == null && lines.any { line -> listOf("货到付款", "先用后付", "先享后付").any(line::contains) }) return null
        val paidAmount = order.actualPaid?.let(Money::parse)
        val dealAmount = if (xianyu && (paidAt != null || buyerShipment) && order.orderNumber != null) order.dealPrice?.let(Money::parse) else null
        // A separate shipping charge, credit or discount makes the negotiated item price insufficient.
        val adjustments = lines.any { value ->
            listOf("另付运费", "优惠券抵扣", "红包抵扣", "另收", "立减", "分期付款").any(value::contains) ||
                (value.startsWith("运费") && !value.contains("包邮") && !value.matches(Regex("""运费[:\s¥￥]*0(?:\.0{1,2})?元?""")))
        }
        val amount = paidAmount ?: dealAmount?.takeUnless { adjustments }
        if (amount == null && (order.orderNumber == null || paidAt == null)) return null
        val links = providerLinks(lines, pkg)
        return Receipt(EntryDraft(source = EntrySource.ORDER, wallet = pkg, cents = amount, direction = Direction.EXPENSE,
            merchant = field(lines, shops + products).orEmpty().take(100),
            paidAt = paidAt, reference = order.orderNumber, orderedAt = order.orderTime?.let(::parsePaymentTime),
            linkedKeys = links, basis = if (paidAmount == null && amount != null) AmountBasis.DEAL else AmountBasis.PAID,
            category = category(lines, if (pkg == "me.ele" || "外卖订单" in lines) Category.FOOD else Category.SHOPPING)),
            liveResult = false, nativeResult = false)
    }

    private fun current(at: Long, now: Long) = at in (now - 120_000L)..(now + 30_000L)

    /** A live result is a different entry point from a user choosing to read an old order. */
    internal fun livePage(pkg: String, cls: String, texts: List<String>, now: Long, checkoutOrder: String? = null, checkoutCents: Long? = null): Receipt? {
        if (!canInspectWindow(pkg, cls)) return null
        val lines = tokens(if (pkg == WECHAT) wxLines(texts) else texts)
        if (lines.isEmpty() || lines.any { it in lists || unsuccessful.any(it::startsWith) || protectedTerms.any(it::contains) }) return null
        if (pkg in wallets) {
            val receipt = parseWalletPage(pkg, cls, lines, now) ?: return null
            if (!receipt.liveResult || !receipt.draft.complete) return null
            // A generic wallet WebView may also belong to a merchant. Require a dated, identifiable receipt there.
            val identified = receipt.draft.identities.isNotEmpty() && receipt.draft.paidAt != null
            if (!receipt.nativeResult && !identified && (checkoutCents == null || checkoutCents != receipt.draft.cents)) return null
            return receipt
        }
        val successScreen = lines.take(18).any { it in paidSuccess } && lines.any { it in returnActions } &&
            lines.none { it in history || it == "订单信息" }
        val detail = shoppingPage(pkg, lines)
        if (detail != null) {
            val d = detail.draft
            if (!d.complete || d.basis != AmountBasis.PAID || d.paidAt?.let { !current(it, now) } == true) return null
            if (successScreen || d.reference != null && (d.paidAt != null || d.reference == checkoutOrder)) {
                return detail.copy(liveResult = true)
            }
            return null
        }
        if (!successScreen || lines.any { listOf("货到付款", "先用后付", "先享后付").any(it::contains) }) return null
        val order = OrderProbe.inspect(listOf("支付结果") + lines) ?: return null
        if (order.screen != "订单详情" || order.multiplePaidAmounts) return null
        val result = fields(pkg, EntrySource.ORDER, "支付成功", lines)
        if (!result.complete || result.paidAt?.let { !current(it, now) } == true) return null
        // On a sparse result screen a coupon or a suggested item can also have a currency symbol.
        // Use only an explicit paid total, or a single header amount on the payment result itself.
        val labelled = values(lines, amountLabels).mapNotNull { readAmount(it, true)?.first }.distinct().toList()
        val besideStatus = lines.mapIndexedNotNull { index, line ->
            if (line in paidSuccess) lines.getOrNull(index + 1)?.let { readAmount(it, false)?.first } else null
        }
        val amount = (labelled + besideStatus + listOfNotNull(order.actualPaid?.let(Money::parse))).distinct().singleOrNull() ?: return null
        if (result.cents != amount) return null
        return Receipt(result.copy(cents = amount, reference = order.orderNumber, linkedKeys = providerLinks(lines, pkg),
            merchant = field(lines, shops + products).orEmpty().take(100),
            category = category(lines, Category.SHOPPING)), liveResult = true, nativeResult = false)
    }

    internal fun canInspectWindow(pkg: String, cls: String): Boolean {
        if (pkg !in AppCatalog.automaticApps || listOf("chatting", ".chat.", "ChatActivity", "conversation", "password", "login", "verification", "fingerprint").any { cls.contains(it, true) }) return false
        return when (pkg) {
            WECHAT -> walletActivity(pkg, cls) || cls == "com.tencent.mm.plugin.webview.ui.tools.MMWebViewUI"
            ALIPAY -> walletActivity(pkg, cls) || cls.startsWith("com.alipay.") && listOf("XRiverActivity", "H5Activity").any(cls::contains)
            else -> true
        }
    }

    internal fun resultImageAllowed(pkg: String, cls: String, texts: List<String>): Boolean {
        if (pkg !in AppCatalog.automaticApps || listOf("password", "login", "auth", "chatting").any { cls.contains(it, true) }) return false
        val lines = tokens(if (pkg == WECHAT) wxLines(texts) else texts)
        if (lines.any { it in lists || it in history || protectedTerms.any(it::contains) || unsuccessful.any(it::startsWith) }) return false
        val activity = cls.substringAfterLast('.')
        val resultClass = listOf("WalletOrderInfo", "WalletMixOrderInfo", "WalletOfflineOrderInfo", "RemittanceResult", "PayResult", "PaymentResult", "PaySuccess", "CashierResult")
            .any { activity.contains(it, true) }
        if (pkg in wallets) return walletActivity(pkg, cls) &&
            (resultClass || lines.any { it in paidSuccess } && lines.any { it in returnActions })
        return (resultClass && (cls.startsWith("$pkg.") || pkg == "com.jingdong.app.mall" && cls.startsWith("com.jd."))) ||
            lines.take(12).any { it in paidSuccess } && lines.any { it in returnActions }
    }

    internal fun checkoutAmount(pkg: String, cls: String, texts: List<String>): Long? {
        if (!walletActivity(pkg, cls)) return null
        val lines = tokens(texts)
        if (lines.none { it in setOf("确认支付", "立即支付", "确认付款", "立即付款", "支付订单", "收银台") } || lines.any { it in success }) return null
        return values(lines, listOf("支付金额", "付款金额", "应付金额", "需支付")).mapNotNull { readAmount(it, true)?.first }.distinct().singleOrNull()
    }

    internal fun checkoutId(texts: List<String>): String? {
        if (texts.none { it.trim() in setOf("确认订单", "订单确认", "提交订单", "立即付款", "确认支付", "去支付", "收银台") }) return null
        return OrderProbe.inspect(texts)?.orderNumber
    }

    internal fun freshNotice(pkg: String, title: String, body: List<String>, channel: String, conversation: Boolean,
                             posted: Long, now: Long): EntryDraft? {
        if (pkg !in AppCatalog.automaticApps || !current(posted, now)) return null
        val paymentChannel = pkg in wallets && listOf("wcpay", "wechat_pay", "weixin_pay", "wxpay", "alipay_pay", "收付款", "微信支付", "wechatpay", "weixinpay", "wx_pay")
            .any { channel.contains(it, true) }
        if (conversation && !paymentChannel) return null
        val titleAmount = pkg == WECHAT && paymentChannel && wxCollected.matches(normalize(title))
        val payload = if (pkg == WECHAT) wxLines(if (titleAmount) listOf(title) + body else body) else body
        val parts = tokens(payload.flatMap { it.split(noticeSeparator) })
        val lines = if (pkg == WECHAT && paymentChannel && title in setOf("微信支付收款到账通知", "微信收款到账通知") &&
            parts.any { it.startsWith("收款金额") }) listOf("收款成功") + parts else parts
        if (lines.any { value -> unsuccessful.any(value::contains) || protectedTerms.any(value::contains) }) return null
        if (pkg in wallets) {
            val heading = if (titleAmount || pkg == WECHAT && paymentChannel && normalize(title) in setOf("微信支付通知", "微信付款通知", "微信支付成功通知", "微信", "微信收款", "微信支付收款通知", "微信支付转账通知", "微信收款到账通知"))
                "微信支付" else normalize(title)
            if (pkg == WECHAT && (lines.any { it.contains("退款") || it.contains("待收款") || it.contains("待确认") } ||
                    references(lines, refLabels).size > 1)) return null
            if (pkg == WECHAT && lines.any { it == "微信支付凭证" } && lines.any { it.startsWith("收款成功") }) return null
            val receipt = (notification(pkg, heading, lines) ?: if (pkg == WECHAT)
                codePaymentNotice(heading, lines) else null)?.takeIf { it.complete } ?: return null
            if (receipt.paidAt?.let { !current(it, now) } == true) return null
            // On WeChat a contact can use the display name 微信支付. A title alone is insufficient.
            if (pkg == WECHAT && !paymentChannel &&
                !(receipt.reference != null && receipt.paidAt != null && receipt.merchant.isNotBlank())) return null
            return receipt
        }
        val heading = normalize(title)
        val app = AppCatalog.automaticApps.getValue(pkg)
        if (heading !in setOf(app, app + "支付", "支付成功", "付款成功", "订单支付成功", "订单付款成功", "订单支付通知")) return null
        if (lines.none { it in paidSuccess || it == "已付款" } && heading !in paidSuccess) return null
        val order = shoppingPage(pkg, listOf("支付结果", "付款成功") + lines)?.draft ?: return null
        return order.copy(source = EntrySource.NOTIFICATION).takeIf {
            it.complete && it.reference != null && it.basis == AmountBasis.PAID && it.paidAt?.let { at -> current(at, now) } != false
        }
    }

    // The listener also validates the source, delivery time and notification type before posting.
    private fun codePaymentNotice(title: String, lines: List<String>): EntryDraft? {
        val headings = setOf("微信支付凭证", "付款凭证")
        if (title !in headings && (title != "微信支付" || lines.none { it.trim('[', ']') in headings })) return null
        if (lines.any { it.contains("退款") || it.contains("收款到账") || it.contains("收款成功") || it.contains("待支付") || it.contains("优惠券") }) return null
        val paid = values(lines, listOf("付款金额", "实付金额", "实际付款", "支付金额"))
            .mapNotNull { readAmount(it, true)?.first }.distinct().singleOrNull() ?: return null
        if (lines.any { readAmount(it, false)?.first?.let { cents -> cents != paid } == true }) return null
        val draft = fields(WECHAT, EntrySource.NOTIFICATION, "付款成功", lines)
        return draft.takeIf { it.direction == Direction.EXPENSE && it.cents == paid && it.merchant.isNotBlank() }
    }

    fun notification(pkg: String, title: String, body: List<String>): EntryDraft? {
        if (pkg !in wallets) return null
        val heading = normalize(title)
        val titles = if (pkg == WECHAT) setOf("微信支付", "微信支付凭证", "微信收款助手", "微信收款商业版", "微信支付收款到账通知")
            else setOf("支付宝", "支付宝支付助手", "支付成功", "付款成功", "收钱到账通知", "收款到账通知")
        if (heading !in titles) return null
        val lines = tokens(body)
        if (lines.any { line -> unsuccessful.any { it in line } }) return null
        val paymentText = Regex("""^(?:(?:你|您)已(?:成功)?(?:付款|支付)|(?:你|您)已成功收款|(?:微信支付|支付宝)?(?:收款到账|收款成功|付款成功|支付成功|成功付款|成功收款))\s*[:，, ]?\s*([¥￥]?\s*\d[\d,.]*\s*元?)(?:[，,。\s].*)?$""")
        val paidTo = Regex("""^(?:你|您)(?:已(?:成功)?|成功)(?:向|在)(.{1,60}?)(?:成功)?(?:支付|付款|消费|转账)\s*([¥￥]\s*\d[\d,.]*\s*元?|\d[\d,.]*\s*元)(?:[，,。\s].*)?$""")
        val directs = lines.mapNotNull(paidTo::matchEntire)
        val matches = lines.mapNotNull(paymentText::matchEntire)
        val direct = directs.firstOrNull()
        val match = matches.firstOrNull()
        val amounts = directs.map { it.groupValues[2] } + matches.map { it.groupValues[1] }
        if (amounts.mapNotNull { readAmount(it.trim(), true)?.first }.distinct().size > 1) return null
        val income = lines.any { it in setOf("收款成功", "已收款", "收款到账", "已到账") } || matches.any { it.value.contains("收款") }
        if (income && (direct != null || matches.any { !it.value.contains("收款") } || lines.any { it in paidSuccess })) return null
        val status = (listOf(heading) + lines).firstOrNull { it in success }
            ?: if (direct != null) "支付成功" else match?.value?.let { if (it.contains("收款")) "收款成功" else "支付成功" } ?: return null
        val stated = direct?.groupValues?.get(2) ?: match?.groupValues?.get(1)
        val extras = listOfNotNull(stated?.let { "交易金额:" + it }, direct?.groupValues?.get(1)?.let { "收款方: " + it })
        if (pkg == WECHAT) {
            val totals = lines.mapNotNull { readAmount(it, false)?.first } +
                values(lines, amountLabels).mapNotNull { readAmount(it, true)?.first } +
                amounts.mapNotNull { readAmount(it.trim(), true)?.first }
            if (totals.distinct().size > 1) return null
        }
        val result = fields(pkg, EntrySource.NOTIFICATION, status, extras + lines)
        return result.takeIf { it.cents != null && (stated == null || readAmount(stated.trim(), true)?.first == it.cents) }
    }

    private fun fields(pkg: String, source: EntrySource, status: String, lines: List<String>): EntryDraft {
        val header = lines.take(16).mapNotNull { readAmount(it, labelled = false) }.distinct()
        val labelled = values(lines, amountLabels).mapNotNull { readAmount(it, labelled = true) }.toList()
        // A discount or list price near the heading is not proof of the amount paid.
        val nonPaymentPrice = lines.take(7).any { line -> listOf("原价", "商品原价", "优惠", "抵扣", "返现").any(line::startsWith) }
        val amounts = labelled.ifEmpty { if (nonPaymentPrice) emptyList() else header }
        val cents = amounts.map { it.first }.distinct().singleOrNull()
        val signs = amounts.mapNotNull { it.second }.distinct()
        val sign = signs.singleOrNull() ?: header.filter { it.first == cents }.mapNotNull { it.second }.distinct().singleOrNull()
        val implied = when (status) {
            "付款已完成", "支付已完成", "订单支付成功", "订单付款成功", "支付完成", "付款完成", "付款成功", "支付成功", "已支付", "对方已收钱", "对方已收款" -> Direction.EXPENSE
            "收款成功", "已收款", "收款到账", "已存入零钱", "已到账" -> Direction.INCOME
            else -> null
        }
        val direction = if (signs.size > 1 || sign != null && implied != null && implied != sign) null else sign ?: implied
        val ref = references(lines, refLabels).singleOrNull()
        val party = field(lines, if (direction == Direction.INCOME) payerLabels else payeeLabels)
            ?.takeIf { !it.all(Char::isDigit) && it.length <= 100 }.orEmpty()
        val paidAt = field(lines, timeLabels)?.let(::parsePaymentTime)
        return EntryDraft(source = source, wallet = pkg, cents = cents, direction = direction, merchant = party,
            paidAt = paidAt, reference = ref, linkedKeys = providerLinks(lines, pkg), category = category(lines),
            merchantOrderNo = merchantNumber(lines))
    }

    private fun category(lines: List<String>, fallback: Category = Category.OTHER): Category {
        val label = field(lines, listOf("账单分类", "交易分类", "消费分类", "商品类别")).orEmpty()
        val item = values(lines, products).joinToString(" ")
        val party = values(lines, payeeLabels + shops + "商户简称").joinToString(" ")
        return SpendingCategory.classify(label, item, party, fallback)
    }

    private fun references(lines: List<String>, labels: List<String>): Set<String> = values(lines, labels)
        .map { it.substringBefore("复制").trimEnd(' ', ',') }
        .filter { referencePattern.matches(it) && it.any(Char::isDigit) }.toSet()

    private fun providerLinks(lines: List<String>, pkg: String): Set<String> = buildSet {
        if (pkg in AppCatalog.orderPackages) {
            mapOf(WECHAT to listOf("微信支付单号", "微信支付订单号", "微信交易单号"),
                ALIPAY to listOf("支付宝交易号", "支付宝交易单号")).forEach { (wallet, labels) ->
                references(lines, labels).singleOrNull()?.let { add("$wallet/$it") }
            }
        } else {
            val merchantRef = merchantNumber(lines) ?: return@buildSet
            // Scope the merchant number to the named platform. Two unrelated merchants may issue the same number.
            val parties = values(lines, payeeLabels + listOf("商品说明", "交易平台", "订单来源", "商品", "商户简称")).toList()
            val platform = AppCatalog.orderPackages.filter { orderPkg ->
                val name = AppCatalog.orderName(orderPkg) ?: return@filter false
                parties.any { it.contains(name) }
            }.singleOrNull()
            if (platform != null) add("$platform/$merchantRef")
        }
    }

    private fun merchantNumber(lines: List<String>) =
        values(lines, listOf("商户单号", "商户订单号", "商家订单号", "商户订单编号"))
            .map { it.substringBefore("复制").trimEnd(' ', ',') }
            .filter { it.matches(Regex("""[A-Za-z0-9_-]{8,64}""")) && it.any(Char::isDigit) }.distinct().singleOrNull()

    private fun readAmount(line: String, labelled: Boolean): Pair<Long, Direction?>? {
        val match = amountPattern.matchEntire(line) ?: return null
        val (sign, currency, number, unit) = match.destructured
        if (!labelled && sign.isEmpty() && currency.isEmpty() && unit.isEmpty() && '.' !in number) return null
        val cents = Money.parse(number.replace(",", "")) ?: return null
        val direction = when (sign) {
            "+" -> Direction.INCOME
            "-", "−" -> Direction.EXPENSE
            else -> null
        }
        return cents to direction
    }

    private fun field(lines: List<String>, labels: List<String>): String? = values(lines, labels).firstOrNull()

    private fun values(lines: List<String>, labels: List<String>): Sequence<String> = sequence {
        for (label in labels) {
            for ((index, text) in lines.withIndex()) {
                val value = when {
                    text.removeSuffix(":") == label -> lines.getOrNull(index + 1)
                    text.startsWith("$label:") -> text.substringAfter(':')
                    text.startsWith("$label ") -> text.substringAfter(' ')
                    text.startsWith(label) && (label in refLabels || label in timeLabels || label in amountLabels ||
                        label in listOf("商户单号", "商户订单号", "微信交易单号", "支付宝交易单号")) ->
                        text.removePrefix(label).takeIf { it.firstOrNull()?.let { ch -> ch.isDigit() || ch in "¥￥+-−" } == true }
                    label in listOf("当前状态", "交易状态", "支付状态") && text.removePrefix(label) in success -> text.removePrefix(label)
                    else -> null
                }?.trim()
                if (!value.isNullOrEmpty() && value !in joinedFieldLabels) yield(value)
            }
        }
    }

    private fun parsePaymentTime(raw: String): Long? {
        val text = raw.replace('年', '-').replace('月', '-').replace('.', '-').replace("日", " ").replace(Regex("""\s*([-/:])\s*"""), "$1").trim().replace(Regex("""\s+"""), " ")
        if (!datePattern.matches(text)) return null
        val format = if (text.count { it == ':' } == 2) "yyyy-M-d H:mm:ss" else "yyyy-M-d H:mm"
        return runCatching {
            SimpleDateFormat(format, Locale.ROOT).apply { isLenient = false }.parse(text.replace('/', '-'))?.time
        }.getOrNull()
    }

    private fun normalize(text: String) = Normalizer.normalize(text, Normalizer.Form.NFKC).replace(Regex("[\\u200B\\uFEFF]"), "").trim()
    private val receiptBreak = Regex("""\s*[,;、]\s*(?=支付成功|付款成功|订单编号|订单号|交易单号|实付款?|支付金额|支付时间|付款时间|商品名称|收款方|查看订单|返回商|返回淘宝|返回京东|返回拼多多|完成$|[¥￥])""")
    private val successWithAmount = Regex("""^(支付成功|付款成功|收款成功|支付完成|付款完成)\s*:?\s*([+−-]?[¥￥]\s*\d[\d,.]*元?|\d[\d,.]*元)$""")
    private val imageLabels = mapOf("实付金颌" to "实付金额", "商品名祢" to "商品名称", "商品各称" to "商品名称")
    private val imageYuan = Regex("""[+−-]?Y\s*(?:\d{1,9}|\d{1,3}(?:,\d{3})+)\.\d{2}元?""")

    // The local recognizer sometimes reads ¥ as Y. Correct the symbol only in a labelled
    // money field. Digits, decimal points and transaction identifiers are never inferred.
    internal fun cleanImageFields(lines: List<String>): List<String> {
        val normalized = lines.map { raw ->
            val line = normalize(raw)
            val label = line.substringBefore(':')
            imageLabels[label]?.let { it + line.removePrefix(label) } ?: line
        }
        return normalized.mapIndexed { index, line ->
            val label = amountLabels.firstOrNull { line.startsWith("$it:") }
            val previous = normalized.getOrNull(index - 1)?.removeSuffix(":")?.trim()
            if (label == null && previous !in amountLabels) return@mapIndexed line
            val value = if (label == null) line else line.substringAfter(':').trim()
            if (imageYuan.matches(value)) line.replaceFirst('Y', '¥') else line
        }
    }

    internal fun tokens(texts: List<String>): List<String> {
        val parts = texts.asSequence().flatMap { it.lineSequence() }.map(::normalize).flatMap { line ->
            line.split(receiptBreak).asSequence().flatMap { piece ->
                val joined = successWithAmount.matchEntire(piece.trim())
                if (joined == null) sequenceOf(piece.trim()) else sequenceOf(joined.groupValues[1], joined.groupValues[2])
            }
        }.filter(String::isNotEmpty).toList()
        val result = ArrayList<String>(parts.size)
        var i = 0
        while (i < parts.size) {
            val part = parts[i++]
            if (part in setOf("+", "-", "−", "¥", "￥", "-¥", "+¥")) {
                val prefix = if (i < parts.size && parts[i] in setOf("¥", "￥") && part in setOf("+", "-", "−")) part + parts[i++] else part
                if (i < parts.size && parts[i].matches(Regex("""\d[\d,.]*元?"""))) result.add(prefix + parts[i++])
                else result.add(prefix)
            } else result.add(part)
        }
        return result
    }
}
