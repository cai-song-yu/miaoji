package com.example.miaoji.ledger

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private class QueryWord(val text: String) {
    val digits = text.all { it in '0'..'9' }
    val lookInNumbers = !digits || text.length >= 4
    val lookInDates = text.any { it in "年/月日:" } || '-' in text.drop(1) || digits && text.length == 4
    val dateFragment = text.replace('/', '-')
    private val number = text.removePrefix("¥").removePrefix("￥").removeSuffix("元")
    private val cents = Money.parse(number.trimStart('-', '−', '+').removePrefix("¥").removePrefix("￥").replace(",", ""))
    private val direction = when (number.firstOrNull()) {
        '-', '−' -> Direction.EXPENSE
        '+' -> Direction.INCOME
        else -> null
    }
    fun matchesAmount(draft: EntryDraft) = cents != null && cents == draft.cents && (direction == null || direction == draft.direction)
}

internal fun searchEntries(
    entries: List<LedgerEntry>, book: Book, month: Int?, category: Category?, query: String
): List<LedgerEntry> {
    val words = query.trim().split(Regex("\\s+")).filter(String::isNotEmpty).map(::QueryWord)
    val dateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA)
    val chineseDate = SimpleDateFormat("yyyy年M月d日", Locale.CHINA)
    val period = month?.let {
        val calendar = Calendar.getInstance().apply { clear(); set(it / 12, it % 12, 1) }
        val start = calendar.timeInMillis
        calendar.add(Calendar.MONTH, 1)
        start until calendar.timeInMillis
    }
    return entries.filter { row ->
        val d = row.draft
        if (d.book != book || row.status != EntryStatus.SAVED ||
            period != null && row.date() !in period ||
            category != null && (d.direction != Direction.EXPENSE || d.category != category)) return@filter false
        if (words.isEmpty()) return@filter true
        val fields = buildList {
            add(d.merchant)
            add(row.edits.note.orEmpty())
            add(row.paymentLabel)
            add(walletName(d.wallet))
            add(d.sourceLabel)
            d.direction?.let { add(it.label) }
            add(row.categoryLabel)
            add("已入账")
            for (key in d.identities) {
                add(walletName(key.substringBefore('/')))
            }
        }
        val references = d.identities.map { it.substringAfter('/') } + row.merchantRefs
        val dates = if (words.any { it.lookInDates }) Date(row.date()).let { listOf(dateFormat.format(it), chineseDate.format(it)) } else emptyList()
        words.all { word ->
            word.matchesAmount(d) || fields.any { it.contains(word.text, ignoreCase = true) } ||
                word.lookInNumbers && references.any { it.contains(word.text, ignoreCase = true) } ||
                word.lookInDates && dates.any { it.contains(word.dateFragment) }
        }
    }
}
