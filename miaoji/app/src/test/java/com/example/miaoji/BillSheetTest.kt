package com.example.miaoji

import com.example.miaoji.ledger.*
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class BillSheetTest {
    private val headers = "交易时间,交易类型,交易对方,商品,收/支,金额(元),支付方式,当前状态,交易单号,商户单号,备注"
    @Test fun wechatPreambleGbAndQuotedFields() {
        val text = """微信支付账单明细
微信昵称：模拟
$headers
2025-03-01 10:05:30,商户消费,"示例,小铺",早餐,支出,￥5.60,零钱,支付成功,4200000000000000000000001234,1234567890,/
2025-03-02 08:01:00,微信红包,模拟昵称,/,收入,10.50,零钱,已存入零钱,4200000000000000000000002222,/,节日
2025-03-03 15:00:01,退款,示例,/,收入,2.00,零钱,退款成功,12345,/,/
2025-03-04 08:01:00,商户消费,示例,/,支出,20,零钱,交易关闭,12347,/,/
2025-03-05 08:01:00,提现,示例,/,不计收支,50,零钱,成功,12348,/,/
2025-02-30 00:00:00,商户消费,示例,/,支出,2.00,零钱,支付成功,12349,/,/
2025-02-20 00:00:00,商户消费,示例,/,支出,1.234,零钱,支付成功,12350,/,/"""
        for (charset in listOf(Charsets.UTF_8, charset("GB18030"))) {
            val batch = BillSheet.parse(text.toByteArray(charset), Book.TRAVEL)
            assertEquals(3, batch.skipped)
            assertEquals(2, batch.invalid)
            assertEquals(2, batch.bills.size)
            val meal = batch.bills[0].row
            assertEquals(560L, meal.draft.cents)
            assertEquals("示例,小铺", meal.draft.merchant)
            assertEquals("4200000000000000000000001234", meal.draft.reference)
            assertEquals("红包", batch.bills.last().row.categoryLabel)
            assertEquals("微信", meal.paymentLabel)
            assertEquals(Book.TRAVEL, meal.draft.book)
        }
    }

    @Test fun bothFormatsRoundTripIncludingQuotesAndNewlines() {
        val draft = EntryDraft(cents = 500050, paidAt = 1760000000000L, direction = Direction.INCOME,
            merchant = "模拟<&>商户", book = Book.TRAVEL)
        val row = LedgerEntry(1, draft, EntryStatus.SAVED, 0, EntryEdits(subcategory = "兼职", note = "=1+2,\"测试\"\n新行", payment = "cash"))
        for (excel in listOf(false,true)) {
            val output = ByteArrayOutputStream()
            BillSheet.export(listOf(row), output, excel)
            if (!excel) assertTrue(output.toString("UTF-8").contains("'=1+2"))
            val saved = BillSheet.parse(output.toByteArray(), Book.DAILY).bills.single().row
            assertEquals("兼职", saved.categoryLabel)
            assertEquals(row.edits.note, saved.edits.note)
            assertEquals(row.paymentLabel, saved.paymentLabel)
            assertEquals(draft.merchant, saved.draft.merchant)
            assertEquals(draft.cents, saved.draft.cents)
            assertEquals(draft.paidAt, saved.draft.paidAt)
            assertEquals(draft.book, saved.draft.book)
        }
    }

    @Test fun sharedStringsAndSerialDatesWithMissingCells() {
        val output = ByteArrayOutputStream()
        ZipOutputStream(output).use { zip ->
            fun part(name: String, xml: String) { zip.putNextEntry(ZipEntry(name)); zip.write(xml.toByteArray()) }
            val labels = headers.split(",") + listOf("收款","示例","收入","已收钱")
            part("xl/sharedStrings.xml", "<sst>"+labels.joinToString("") { "<si><t>$it</t></si>" }+"</sst>")
            val head = (0..10).joinToString("") { """<c t="s"><v>$it</v></c>""" }
            part("xl/worksheets/sheet1.xml", """<worksheet><sheetData><row>$head</row>
            <row><c><v>45658.5</v></c><c t="s"><v>11</v></c><c t="s"><v>12</v></c>
            <c r="E2" t="s"><v>13</v></c><c><v>9.01</v></c><c r="H2" t="s"><v>14</v></c></row></sheetData></worksheet>""")
        }
        val saved = BillSheet.parse(output.toByteArray(), Book.DAILY).bills.single().row
        assertEquals(901L, saved.draft.cents)
        assertEquals(2025*12, monthOf(saved.date()))
    }
}
