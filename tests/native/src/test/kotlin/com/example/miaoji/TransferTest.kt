package com.example.miaoji

import androidx.test.platform.app.InstrumentationRegistry
import com.example.miaoji.ledger.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TransferTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val db = LedgerDb(context, null)
    private val sample = EntryDraft(wallet = PaymentReceipt.WECHAT, source = EntrySource.NOTIFICATION, cents = 560L,
        merchant = "模拟早餐", reference = "42000000111122223333", direction = Direction.EXPENSE, paidAt = 1760000000000L)
    @After fun finish() { db.close() }

    @Test fun previewDoesNotWriteAndCommitRechecksExactAndPossibleDuplicates() {
        fun item(key: String, ref: String?) = FileBill(LedgerEntry(0,
            sample.copy(eventKey = key, reference = ref, source = EntrySource.IMPORT), EntryStatus.SAVED, 0))
        val first = item("1", sample.reference)
        val batch = BillBatch(listOf(first, first, item("2","42000000111122224444")))
        val preview = db.transfer(batch, false)
        assertEquals(2, preview.added)
        assertTrue(db.visible().isEmpty())
        db.record(sample, SaveMode.VERIFIED_LIVE)
        val report = db.transfer(batch, true)
        assertEquals(1, report.added)
        assertEquals(2, report.duplicates)
        assertEquals(0, db.transfer(batch, true).added)
        assertEquals(1, db.transfer(BillBatch(listOf(item("3",null))), true).similar)
        assertEquals(2, db.visible().size)
    }

    @Test fun backupRecoversEditsPendingAndIdentitiesAndPreservesNewLocalChanges() {
        val result = db.record(sample.copy(merchantOrderNo = "M001122334455"), SaveMode.VERIFIED_LIVE) as Booking.Saved
        db.edit(result.entry, EntryEdits(cents = 9800, note = "示例改动", category = Category.FOOD, subcategory = "早餐"))
        db.record(sample.copy(eventKey = "pending", reference = null, cents = null), SaveMode.SUGGEST)
        val batch = BillBatch(db.snapshot(), budgets = mapOf("budget_DAILY_24300" to 80000L), backup = true)
        val file = BookBackup.encode(batch, "demo-pass")
        assertFalse(String(file).contains("示例改动"))
        val read = BookBackup.decode(file, "demo-pass")
        assertEquals(batch, read.copy(bills = read.bills.mapIndexed { i,b -> b.copy(row = b.row.copy(id = batch.bills[i].row.id)) }))
        assertTrue(runCatching { BookBackup.decode(file, "bad-pass") }.isFailure)
        file[file.lastIndex] = (file.last()+1).toByte()
        assertTrue(runCatching { BookBackup.decode(file, "demo-pass") }.isFailure)
        LedgerDb(context, null).use { target ->
            assertEquals(1, target.transfer(read, true).pending)
            assertEquals(db.visible(), target.visible())
            val row = target.visible().single { it.status == EntryStatus.SAVED }
            target.edit(row, EntryEdits(note = "保留新备注"))
            assertEquals(0, target.transfer(read, true).added)
            assertTrue(target.record(sample.copy(eventKey = "new"), SaveMode.AUTOMATIC) is Booking.Already)
            assertEquals("保留新备注", target.visible().first { it.id == row.id }.title)
        }
    }

    @Test fun failedBatchNeverLeavesPartialRecords() {
        val row = LedgerEntry(0, sample, EntryStatus.SAVED, 123)
        val invalid = row.copy(draft = sample.copy(cents = 0, eventKey = "invalid", reference = null))
        val batch = BillBatch(listOf(FileBill(row), FileBill(invalid)))
        assertTrue(runCatching { db.transfer(batch, true) }.isFailure)
        assertTrue(db.visible().isEmpty())
    }

    @Test fun incompleteAndAmbiguousCapturesDoNotLeaveUnbookedRows() {
        assertTrue(db.record(sample.copy(cents = null), SaveMode.TAP) is Booking.Review)
        assertTrue(db.visible().isEmpty())
        assertTrue(db.record(sample, SaveMode.VERIFIED_LIVE) is Booking.Saved)
        val other = sample.copy(eventKey = "different-source", reference = null)
        assertTrue(db.record(other, SaveMode.VERIFIED_LIVE) is Booking.Review)
        assertEquals(EntryStatus.SAVED, db.visible().single().status)
    }
}
