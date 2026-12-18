package com.example.miaoji.ledger

import java.io.OutputStream
import java.text.ParsePosition
import java.text.SimpleDateFormat
import java.util.*
import kotlin.math.roundToLong

internal object BillSheet {
    private val columns = listOf("交易时间","收/支","金额(元)","交易对方","分类","子分类","支付方式","备注","账本","交易单号","商户单号","来源","喵计标识","渠道")
    private val complete = setOf("支付成功","付款成功","转账成功","已转账","对方已收钱","已收钱","已收款","收款成功","已到账",
        "已存入零钱","已存入零钱通","已存入银行卡","交易成功","已支付","已完成","已发放","已领取","已收取","对方已收款","对方已领取","已转入零钱","转账已收款","成功","转入成功","转出成功")
    private fun dateFormat(pattern: String = "yyyy-MM-dd HH:mm:ss") =
        SimpleDateFormat(pattern, Locale.ROOT).apply { isLenient = false }

    fun export(entries: List<LedgerEntry>, output: OutputStream, excel: Boolean) {
        val format = dateFormat()
        val rows = sequence {
            yield(columns)
            for (row in entries) {
                if (row.status != EntryStatus.SAVED) continue
                val d = row.draft
                val income = d.direction == Direction.INCOME
                fun id(text: String?) = text.orEmpty().let { if (!excel && it.isNotEmpty()) it + "\t" else it }
                yield(listOf(format.format(Date(row.date())), requireNotNull(d.direction).label,
                    Money.format(requireNotNull(d.cents)), d.merchant, if (income) row.categoryLabel else d.category.label,
                    if (income) "" else row.edits.subcategory.orEmpty(), row.paymentLabel, row.edits.note.orEmpty(),
                    d.book.label, id(d.reference), id(row.merchantRefs.firstOrNull()), d.sourceLabel, exportKey(d.eventKey), d.wallet))
            }
        }
        SheetCodec.write(rows, output, excel)
    }

    private fun header(raw: String) = raw.trim().replace(" ", "").replace('（','(').replace('）',')')
    private val numericDate = Regex("""\d{5}(?:\.\d+)?""")
    private val ref = Regex("[a-zA-Z0-9_-]{1,100}")
    private val amountPattern = Regex("""(?:\d{1,9}|\d{1,3}(?:,\d{3}){1,2})(?:\.\d+)?""")
    private fun amount(raw: String): Long? {
        val number = raw.trim().removePrefix("¥").removePrefix("￥").removeSuffix("元").trim()
        if (!amountPattern.matches(number)) return null
        return runCatching { number.replace(",", "").toBigDecimal().movePointRight(2).longValueExact() }
            .getOrNull()?.takeIf { it in 1..Money.MAX_CENTS }
    }

    fun parse(bytes: ByteArray, target: Book, requireWechat: Boolean = false): BillBatch {
        val rows = SheetCodec.rows(bytes)
        val start = rows.indexOfFirst { row ->
            val names = row.map(::header)
            "交易时间" in names && names.any { it in listOf("收/支","收支","收支类型") } &&
                names.any { it == "金额(元)" || it == "金额" }
        }
        require(start >= 0)
        val names = rows[start].map(::header)
        val own = "喵计标识" in names
        val wechat = !own && "交易类型" in names && "交易对方" in names && ("当前状态" in names || "交易状态" in names)
        require(!requireWechat || wechat && "交易单号" in names)
        val csv = bytes.first() != 0x50.toByte()
        val formats = listOf("yyyy-MM-dd HH:mm:ss","yyyy-MM-dd HH:mm","yyyy-MM-dd").map(::dateFormat)
        fun date(raw: String): Long? {
            if (numericDate.matches(raw)) {
                val seconds = (raw.toDouble()*86400).roundToLong()
                return Calendar.getInstance().apply {
                    clear(); set(1899, 11, 30)
                    add(Calendar.DATE, (seconds/86400).toInt()); add(Calendar.SECOND, (seconds%86400).toInt())
                }.timeInMillis
            }
            val text = raw.replace('/','-').replace('T',' ')
            return formats.firstNotNullOfOrNull { format ->
                val pos = ParsePosition(0)
                format.parse(text, pos)?.time?.takeIf { pos.index == text.length }
            }
        }
        var invalid = 0
        var skipped = 0
        val bills = mutableListOf<FileBill>()
        for (row in rows.drop(start+1)) {
            fun field(vararg labels: String): String {
                val index = labels.firstNotNullOfOrNull { label -> names.indexOf(label).takeIf { it >= 0 } } ?: return ""
                val raw = row.getOrNull(index).orEmpty().trim()
                return (if (own && csv) raw.removePrefix("'") else raw).takeUnless { it == "/" }.orEmpty()
            }
            val flow = field("收/支","收支","收支类型")
            val kind = field("交易类型")
            val status = field("当前状态","交易状态")
            if (flow in setOf("不计收支","中性","不计入收支") || wechat && flow.isBlank() || kind.contains("退款") ||
                (wechat || status.isNotEmpty()) && status !in complete) { skipped++; continue }
            val direction = Direction.entries.firstOrNull { it.label == flow }
            val cents = amount(field("金额(元)","金额"))
            val paidAt = date(field("交易时间"))
            val trade = field("交易单号","交易号","微信支付单号").removePrefix("'")
            val merchantRef = field("商户单号","商户订单号").removePrefix("'")
            if (direction == null || cents == null || paidAt == null || paidAt !in 0L..4102444799999L ||
                trade.isNotEmpty() && !ref.matches(trade)) { invalid++; continue }
            val merchant = field("交易对方","商户名称").take(100)
            val product = field("商品","商品说明")
            val note = field("备注").ifBlank { if (wechat && product != merchant) product else "" }.take(80)
            val label = field("分类","账单分类")
            val income = direction == Direction.INCOME
            val category = if (income) Category.OTHER else Category.entries.firstOrNull { it.label == label }
                ?: SpendingCategory.classify(label, product, merchant, Category.OTHER)
            val child = if (income) incomeTypes.firstOrNull { it == label || !own && (kind + product).contains(it) }
                else field("子分类").takeIf { it in category.subcategories }
            val payment = when {
                wechat -> PaymentReceipt.WECHAT
                field("支付方式").contains("微信") -> PaymentReceipt.WECHAT
                field("支付方式").contains("支付宝") -> PaymentReceipt.ALIPAY
                field("支付方式") == "现金" -> "cash"
                else -> "other"
            }
            val book = if (own) Book.entries.firstOrNull { it.label == field("账本") } ?: target else target
            val wallet = if (own) field("渠道").take(100) else payment
            val fingerprint = listOf(wallet, book.name, paidAt, cents, direction.name, merchant, trade, merchantRef, product, note)
                .joinToString("\u001f")
            val key = field("喵计标识").takeIf { it.matches(Regex("file:[0-9a-f-]{36}")) } ?: exportKey(fingerprint)
            val draft = EntryDraft(key, EntrySource.IMPORT, wallet, cents, direction, merchant, paidAt,
                trade.ifEmpty { null }, category = category, book = book)
            val edits = EntryEdits(note = note.ifBlank { null }, payment = payment, subcategory = child)
            val refs = setOfNotNull(merchantRef.takeIf { ref.matches(it) })
            bills += FileBill(LedgerEntry(0, draft, EntryStatus.SAVED, paidAt, edits, refs))
        }
        return BillBatch(bills, skipped, invalid)
    }
}
