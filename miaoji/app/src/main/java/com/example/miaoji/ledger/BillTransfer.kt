package com.example.miaoji.ledger

import android.database.sqlite.SQLiteDatabase
import java.util.UUID
import kotlin.math.abs

internal data class FileBill(val row: LedgerEntry, val events: Set<String> = setOf(row.draft.eventKey))
internal data class BillBatch(
    val bills: List<FileBill>, val skipped: Int = 0, val invalid: Int = 0,
    val budgets: Map<String, Long> = emptyMap(), val backup: Boolean = false
)
internal data class ImportReport(
    val added: Int, val duplicates: Int, val similar: Int, val income: Long, val expense: Long,
    val samples: List<LedgerEntry>, val pending: Int
)

internal fun exportKey(key: String) = if (key.startsWith("file:")) key
    else "file:" + UUID.nameUUIDFromBytes(key.toByteArray())

// Preview and commit use the same checks. Recheck inside the write transaction in case
// another payment was saved while the document preview was open.
internal fun LedgerDb.transfer(batch: BillBatch, commit: Boolean): ImportReport {
    val db = writableDatabase
    db.beginTransactionNonExclusive()
    try {
        fun keys(table: String, column: String) = db.rawQuery("SELECT $column FROM $table", null).use { cursor ->
            buildSet { while (cursor.moveToNext()) add(cursor.getString(0)) }.toMutableSet()
        }
        val events = keys("evidence", "event_key")
        val identities = keys("identity_key", "token")
        val exported = events.mapTo(hashSetOf(), ::exportKey)
        val amounts = visible().filter { it.status == EntryStatus.SAVED }.groupBy { it.draft.cents to it.draft.direction }
        var duplicates = 0
        var similar = 0
        var pending = 0
        var added = 0
        var income = 0L
        var expense = 0L
        val samples = mutableListOf<LedgerEntry>()
        for (item in batch.bills) {
            val row = item.row
            val draft = row.draft
            val shown = row.displayed()
            if (item.events.any { it in events || exportKey(it) in exported } ||
                draft.identities.any { it in identities }) {
                duplicates++
                continue
            }
            if (!batch.backup && amounts[shown.draft.cents to shown.draft.direction].orEmpty().any { old ->
                val distinct = draft.tradeKey != null && old.draft.identities.any { it.substringBefore('/') == draft.wallet }
                !distinct && abs(old.date() - shown.date()) <= 120_000L &&
                    (old.draft.book == draft.book || old.draft.wallet == draft.wallet)
            }) {
                similar++
                continue
            }
            events.addAll(item.events)
            exported.addAll(item.events.map(::exportKey))
            identities.addAll(draft.identities)
            if (commit) db.appendBill(item)
            if (samples.size < 3) samples += shown
            added++
            if (row.status == EntryStatus.PENDING) pending++
            else if (shown.draft.direction == Direction.INCOME) income += requireNotNull(shown.draft.cents)
            else expense += requireNotNull(shown.draft.cents)
        }
        db.setTransactionSuccessful()
        return ImportReport(added, duplicates, similar, income, expense, samples, pending)
    } finally { db.endTransaction() }
}

private fun SQLiteDatabase.appendBill(item: FileBill) {
    val row = item.row
    val values = row.draft.values(row.edits, row.status, row.liveObservedAt)
    values.put("event_key", row.draft.eventKey)
    values.put("created_at", row.createdAt)
    val id = insertOrThrow("entry", null, values)
    for (event in item.events) execSQL("INSERT INTO evidence VALUES (?,?)", arrayOf<Any>(event, id))
    for (key in row.draft.identities) execSQL("INSERT INTO identity_key VALUES (?,?)", arrayOf<Any>(key, id))
    for (ref in row.merchantRefs) execSQL("INSERT INTO merchant_ref VALUES (?,?)", arrayOf<Any>(ref, id))
}
