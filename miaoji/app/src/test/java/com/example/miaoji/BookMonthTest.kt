package com.example.miaoji

import com.example.miaoji.ledger.*
import org.junit.Assert.*
import org.junit.Test
import java.util.Calendar

class BookMonthTest {
    private val month = 2026 * 12 + 10
    private val start = Calendar.getInstance().apply { clear(); set(2026, 10, 1, 0, 0) }.timeInMillis
    private val end = Calendar.getInstance().apply { clear(); set(2026, 11, 1, 0, 0) }.timeInMillis
    private val meal = EntryDraft(cents = 6000, category = Category.FOOD, direction = Direction.EXPENSE, paidAt = start)

    @Test fun bothMainScreensUseOnlySavedEntriesInTheSelectedLocalMonthAndBook() {
        fun row(id: Long, draft: EntryDraft, status: EntryStatus = EntryStatus.SAVED) = LedgerEntry(id, draft, status, end)
        val rows = listOf(row(1, meal), row(2, meal.copy(cents = 4000, category = Category.EDUCATION, paidAt = end - 1)),
            row(3, meal.copy(cents = 20000, direction = Direction.INCOME)), row(4, meal.copy(cents = 2000), EntryStatus.PENDING),
            row(5, meal, EntryStatus.DISMISSED), row(6, meal.copy(paidAt = end)), row(7, meal.copy(book = Book.TRAVEL)))
        val current = BookMonth.of(rows, Book.DAILY, month)
        assertEquals(10000L, current.expense)
        assertEquals(20000L, current.income)
        assertEquals(listOf(Category.FOOD to 6000L, Category.EDUCATION to 4000L), current.categories)
        assertTrue(current.saved.none { it.id == 4L })
        assertEquals(6000L, BookMonth.of(rows, Book.DAILY, month + 1).expense)
        assertEquals(6000L, BookMonth.of(rows, Book.TRAVEL, month).expense)
        assertTrue(BookMonth.of(rows, Book.TRAVEL, month + 1).saved.isEmpty())
        assertEquals("••••", moneyLabel(current.expense, true))
    }

    @Test fun dailyFiguresUseCalendarDaysAndSumAllExpensesOnThePeakDay() {
        fun date(day: Int) = Calendar.getInstance().apply { clear(); set(2026, 10, day) }.timeInMillis
        fun bill(id: Long, day: Int, amount: Long, cat: Category = Category.FOOD) =
            LedgerEntry(id, meal.copy(paidAt = date(day), cents = amount, category = cat), EntryStatus.SAVED, start)
        val data = BookMonth.of(listOf(bill(1, 1, 1000), bill(2, 1, 1001, Category.EDUCATION), bill(3, 4, 1501)), Book.DAILY, month)
        assertEquals(SpendingSummary(1501, 1501, 3502, 3502, 876, 2001, 3), data.spending(month, null, date(4)))
        assertEquals(SpendingSummary(0, 0, 1001, 1001, 250, 1001, 1), data.spending(month, Category.EDUCATION, date(4)))
        assertEquals(SpendingSummary(null, null, 3502, 3502, 117, 2001, 3), data.spending(month, null, end))
    }

    @Test fun mondayThroughSundayCanCrossYearsWithoutChangingTheAnnualTotal() {
        fun date(day: Int) = Calendar.getInstance().apply { clear(); set(2027, 0, day) }.timeInMillis
        fun row(id: Long, day: Int, status: EntryStatus = EntryStatus.SAVED, draft: EntryDraft = meal) =
            LedgerEntry(id, draft.copy(paidAt = date(day), cents = id * 100), status, start)
        val rows = listOf(
            row(1, -4), // Sunday, Dec 27
            row(2, -3), // Monday, Dec 28
            row(3, 1, draft = meal.copy(category = Category.EDUCATION)),
            row(4, 3), // Sunday, Jan 3
            row(5, 4).copy(edits = EntryEdits(bookedAt = date(2))),
            row(6, 32), row(7, 366),
            row(8, 2, EntryStatus.DELETED), row(9, 2, EntryStatus.PENDING),
            row(10, 2, draft = meal.copy(book = Book.TRAVEL)),
            row(11, 2, draft = meal.copy(direction = Direction.INCOME))
        )
        val jan = 2027 * 12
        val data = BookMonth.of(rows, Book.DAILY, jan)
        assertEquals(SpendingSummary(400, 1400, 1200, 1800, 400, 500, 3), data.spending(jan, null, date(3)))
        assertEquals(SpendingSummary(400, 1100, 900, 1500, 300, 500, 2), data.spending(jan, Category.FOOD, date(3)))
        assertEquals(0L, data.spending(jan, null, date(4)).week)
        val december = BookMonth.of(rows, Book.DAILY, jan - 1).spending(jan - 1, null, date(3))
        assertEquals(SpendingSummary(null, null, 300, 300, 10, 200, 2), december)
    }
}
