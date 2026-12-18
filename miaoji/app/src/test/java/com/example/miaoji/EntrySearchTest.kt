package com.example.miaoji

import com.example.miaoji.ledger.*
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Calendar

class EntrySearchTest {
    private val date = Calendar.getInstance().apply { clear(); set(2026, 1, 13, 9, 30) }.timeInMillis
    private val meal = EntryDraft(source = EntrySource.PAGE, wallet = PaymentReceipt.WECHAT, cents = 123456,
        direction = Direction.EXPENSE, merchant = "南门小馆", category = Category.FOOD, paidAt = date,
        reference = "WX1234567890", linkedKeys = setOf("com.taobao.idlefish/ORDER8888"))
    private val saved = LedgerEntry(1, meal, EntryStatus.SAVED, date, merchantRefs = setOf("MREF654"))
    private val pending = LedgerEntry(2, meal.copy(wallet = "", reference = null, linkedKeys = emptySet()), EntryStatus.PENDING, date)
    private val income = LedgerEntry(3, meal.copy(direction = Direction.INCOME, category = Category.OTHER), EntryStatus.SAVED, date)
    private val rows = listOf(saved, pending, income, saved.copy(id = 4, draft = meal.copy(book = Book.TRAVEL)),
        saved.copy(id = 5, status = EntryStatus.DELETED), saved.copy(id = 6, status = EntryStatus.DISMISSED))
    private fun ids(q: String, month: Int? = null, category: Category? = null) =
        searchEntries(rows, Book.DAILY, month, category, q).map { it.id }

    @Test fun queryMatchesDisplayFieldsAmountsDatesAndAllReceiptNumbersWithinTheBook() {
        for (q in listOf("小馆 微信 饮食", "￥1,234.56 支出 微信", "闲鱼 order8888 饮食", "wx123456 饮食", "mref654"))
            assertEquals(q, listOf(1L), ids(q))
        assertEquals(listOf(1L), ids("-1234.56"))
        assertEquals(listOf(3L), ids("+1234.56"))
        assertEquals(listOf(1L, 3L), ids("2026/02/13 09:30"))
        assertEquals(emptyList<Long>(), ids("1234.57"))
        assertEquals(emptyList<Long>(), ids("13"))
        assertEquals(listOf(1L, 3L), ids("   "))
    }

    @Test fun onlySavedBillsAreSearchableWithinMonthAndCategory() {
        val month = monthOf(date)
        assertEquals(listOf(1L), ids("小馆", month, Category.FOOD))
        assertEquals(listOf(1L, 3L), ids("小馆", month))
        assertEquals(emptyList<Long>(), ids("小馆", month + 1))
        assertEquals(emptyList<Long>(), ids("小馆", month, Category.OTHER))
    }
}
