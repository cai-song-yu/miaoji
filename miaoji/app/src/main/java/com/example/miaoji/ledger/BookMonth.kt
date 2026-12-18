package com.example.miaoji.ledger

import java.util.Calendar
import java.util.Locale

internal fun LedgerEntry.date() = edits.bookedAt ?: draft.paidAt ?: draft.orderedAt ?: createdAt

internal fun monthOf(time: Long): Int = Calendar.getInstance().run {
    timeInMillis = time
    get(Calendar.YEAR) * 12 + get(Calendar.MONTH)
}

internal fun moneyLabel(cents: Long, hidden: Boolean): String =
    if (hidden) "••••" else String.format(Locale.US, "%,.2f", java.math.BigDecimal.valueOf(cents, 2))

internal data class BookMonth(
    val saved: List<LedgerEntry>,
    val categories: List<Pair<Category, Long>>, val expense: Long, val income: Long,
    val bookExpenses: List<LedgerEntry> = saved.filter { it.draft.direction == Direction.EXPENSE }
) {
    companion object {
        fun of(entries: List<LedgerEntry>, book: Book, month: Int): BookMonth {
            val calendar = Calendar.getInstance().apply { clear(); set(month / 12, month % 12, 1) }
            val start = calendar.timeInMillis
            calendar.add(Calendar.MONTH, 1)
            val end = calendar.timeInMillis
            val saved = entries.filter {
                it.status == EntryStatus.SAVED && it.draft.book == book && it.date() in start until end
            }.sortedByDescending { it.date() }
            val expenses = entries.filter {
                it.draft.book == book && it.status == EntryStatus.SAVED && it.draft.direction == Direction.EXPENSE
            }
            val categories = saved.filter { it.draft.direction == Direction.EXPENSE }.groupBy { it.draft.category }.mapValues { (_, rows) ->
                rows.sumOf { it.draft.cents ?: 0 }
            }.toList().sortedWith(compareByDescending<Pair<Category, Long>> { it.second }.thenBy { it.first.ordinal })
            return BookMonth(saved, categories, categories.sumOf { it.second },
                saved.filter { it.draft.direction == Direction.INCOME }.sumOf { it.draft.cents ?: 0 }, expenses)
        }
    }
}

internal data class SpendingSummary(
    val today: Long?, val week: Long?, val total: Long, val year: Long,
    val average: Long, val peak: Long, val count: Int
)

internal fun BookMonth.spending(month: Int, category: Category?, now: Long): SpendingSummary {
    val calendar = Calendar.getInstance().apply { timeInMillis = now }
    val current = month == monthOf(now)
    val today = calendar.get(Calendar.DAY_OF_MONTH)
    // Use local midnights, including when a week straddles two calendar years.
    val sinceMonday = (calendar.get(Calendar.DAY_OF_WEEK) - Calendar.MONDAY + 7) % 7
    fun midnight(year: Int, monthIndex: Int, day: Int = 1): Long {
        calendar.clear()
        calendar.set(year, monthIndex, day)
        return calendar.timeInMillis
    }
    val year = month / 12
    val index = month % 12
    val weekRange = midnight(year, index, today - sinceMonday) until midnight(year, index, today - sinceMonday + 7)
    val yearRange = midnight(year, 0) until midnight(year + 1, 0)
    val monthStart = midnight(year, index)
    val days = if (current) today else calendar.getActualMaximum(Calendar.DAY_OF_MONTH)
    val monthRange = monthStart until midnight(year, index + 1)
    var weekly = 0L
    var yearly = 0L
    val daily = LongArray(32)
    var count = 0
    for (entry in bookExpenses) {
        if (category != null && entry.draft.category != category) continue
        val date = entry.date()
        val amount = entry.draft.cents ?: 0L
        if (current && date in weekRange) weekly += amount
        if (date in yearRange) yearly += amount
        if (date !in monthRange) continue
        calendar.timeInMillis = date
        daily[calendar.get(Calendar.DAY_OF_MONTH)] += amount
        count++
    }
    val total = daily.sum()
    return SpendingSummary(daily[today].takeIf { current }, weekly.takeIf { current }, total, yearly,
        (total + days / 2) / days, daily.max(), count)
}
