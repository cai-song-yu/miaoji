package com.example.miaoji.diagnostics

import java.text.Normalizer

/** Evidence from a single order screen. The diagnostic capture clock is never a field input. */
data class OrderFields(
    val screen: String, val fields: Set<String>, val orderTime: String?, val paymentTime: String?,
    val actualPaid: String?, val orderNumber: String?, val dealPrice: String?, val multiplePaidAmounts: Boolean
)

data class OrderCoverage(val version: String, val screens: Set<String>, val fields: Set<String>) {
    fun summary(): String {
        val seen = OrderProbe.labels.filter { it in fields }.joinToString("、").ifEmpty { "暂未识别" }
        val missing = OrderProbe.labels.filterNot { it in fields }.joinToString("、").ifEmpty { "无" }
        return "${screens.sorted().joinToString("、")}\n已见字段　$seen\n样本中未见　$missing"
    }
}

object OrderProbe {
    val labels = listOf("商品名称", "页面价格", "实付金额", "下单时间", "支付时间", "订单号")
    private val created = listOf("订单创建时间", "下单时间", "购买时间", "创建时间", "成交时间", "拍下时间", "订单时间")
    private val paid = listOf("支付完成时间", "付款成功时间", "付款时间", "支付时间")
    private val ids = listOf("订单编号", "订单号码", "订单号", "订单序号", "主订单号")
    private val product = listOf("商品名称", "商品标题", "商品名", "宝贝名称")
    private val total = listOf("订单实付金额", "本次支付金额", "实付总金额", "实际支付金额", "实际付款金额", "实际付款", "实际支付", "实付款金额", "实付金额", "实付总额", "实付合计", "订单实付", "合计实付", "实付款", "实付", "实支付", "已付金额", "在线支付金额", "已支付金额")
    private val price = Regex("""(?:[¥￥]\s*\d[\d,]*(?:\.\d{1,2})?|\d[\d,]*(?:\.\d{1,2})?\s*元)""")
    private const val AMOUNT = """(?:\d{1,3}(?:,\d{3}){1,2}|\d{1,9})(?:\.\d{1,2})?"""
    private val valueAmount = Regex("""^[¥￥]?\s*($AMOUNT)\s*元?$""")
    // Some order details expose a single accessibility label with several comma-separated prices.
    private val inlinePaid = Regex("""(?:^|[,、;\s])(?:${total.joinToString("|")})\s*:?\s*,?\s*[¥￥]?\s*($AMOUNT)\s*元?(?=\s*(?:$|[,;(]))""")
    private val time = Regex("""\d{4}[-/.年]\d{1,2}[-/.月]\d{1,2}日?\s+\d{1,2}:\d{2}(?::\d{2})?""")
    private val timeLabels = created + paid
    private val knownLabels = (timeLabels + ids + product + total).toSet()
    private val listTitles = setOf("我的订单", "订单列表", "全部订单", "我买到的", "买到的", "购买订单")
    private val listMarkers = setOf("待付款", "待发货", "待收货", "待评价", "已完成", "再次购买", "再来一单", "确认收货", "查看物流")
    private val detailTitles = setOf("支付结果", "付款结果", "订单详情", "订单信息", "订单明细", "交易详情", "交易快照", "订单详细信息")
    // Xianyu separates digits in accessible order numbers and timestamps with zero-width spaces.
    private val invisibleSpacing = Regex("[\u200B\uFEFF]")

    fun inspect(texts: List<String>, namedProduct: Boolean = false): OrderFields? {
        val lines = texts.flatMap { it.lines() }.map {
            Normalizer.normalize(it, Normalizer.Form.NFKC).replace(invisibleSpacing, "").trim()
        }.filter(String::isNotEmpty)
        val orderIds = values(lines, ids).map { it.substringBefore("复制").trimEnd(' ', ',') }
            .filter { it.matches(Regex("""[A-Za-z0-9_-]{8,64}""")) && it.any(Char::isDigit) }.distinct().take(2).toList()
        val orderId = orderIds.singleOrNull()
        val orderTime = value(lines, created)?.let { time.matchAt(it, 0)?.value }
        val payTime = value(lines, paid)?.let { time.matchAt(it, 0)?.value }
        val separateAmounts = values(lines, total).mapNotNull { valueAmount.matchEntire(it)?.groupValues?.get(1) }
        val inlineAmounts = lines.asSequence().flatMap { line -> inlinePaid.findAll(line).map { it.groupValues[1] } }
        val paidAmounts = (separateAmounts + inlineAmounts).map { it.replace(",", "").toBigDecimal().stripTrailingZeros().toPlainString() }.distinct().take(2).toList()
        val actualPaid = paidAmounts.singleOrNull()
        val dealPrice = values(lines, listOf("成交价")).mapNotNull { valueAmount.matchEntire(it)?.groupValues?.get(1) }
            .map { it.replace(",", "") }.distinct().singleOrNull()
        val detailTitle = lines.any { it in detailTitles }
        val list = orderIds.size > 1 || (!detailTitle && lines.take(12).any { it in listTitles } && lines.any { it in listMarkers })
        val detail = !list && (detailTitle || orderId != null || orderTime != null)
        if (!detail && !list) return null
        val fields = buildSet {
            val named = value(lines, product)
            if (namedProduct || named != null && named !in knownLabels && named !in listMarkers && !valueAmount.matches(named)) add("商品名称")
            if (lines.any { price.containsMatchIn(it) } || value(lines, listOf("单价", "商品价格", "商品金额", "价格", "成交价"))?.let(valueAmount::matches) == true) add("页面价格")
            if (actualPaid != null) add("实付金额")
            if (orderTime != null) add("下单时间")
            if (payTime != null) add("支付时间")
            if (orderId != null) add("订单号")
        }
        return OrderFields(if (detail) "订单详情" else "订单列表", fields, orderTime, payTime, actualPaid, orderId, dealPrice, paidAmounts.size > 1)
    }

    private fun value(lines: List<String>, labels: List<String>) = values(lines, labels).firstOrNull()

    private fun values(lines: List<String>, labels: List<String>): Sequence<String> = sequence {
        for (label in labels) {
            for ((i, line) in lines.withIndex()) {
                val separateLabel = line.removeSuffix(":").trimEnd() == label
                val rest = when {
                    separateLabel -> lines.getOrNull(i + 1)
                    line.startsWith("$label:") || line.startsWith("$label ") -> line.removePrefix(label).trimStart(' ', ':')
                    line.startsWith("${label}¥") || line.startsWith("${label}￥") -> line.removePrefix(label)
                    else -> null
                }?.trim()
                if (!rest.isNullOrEmpty() && rest !in knownLabels) {
                    if (rest in setOf("¥", "￥")) {
                        lines.getOrNull(i + if (separateLabel) 2 else 1)?.let { yield(rest + it) }
                    } else yield(rest)
                }
            }
        }
    }

    fun update(coverage: Map<String, OrderCoverage>, page: PageSample): Map<String, OrderCoverage> {
        if (page.packageName !in AppCatalog.orderPackages) return coverage
        val observed = inspect(page.texts, page.namedProduct) ?: return coverage
        val old = coverage[page.packageName]?.takeIf { it.version == page.appVersion }
        return coverage + (page.packageName to OrderCoverage(page.appVersion, old?.screens.orEmpty() + observed.screen, old?.fields.orEmpty() + observed.fields))
    }
}
