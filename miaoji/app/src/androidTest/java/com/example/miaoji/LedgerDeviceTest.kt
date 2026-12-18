package com.example.miaoji

import android.os.Bundle
import androidx.test.platform.app.InstrumentationRegistry
import com.example.miaoji.diagnostics.DiagnosticsRepository
import com.example.miaoji.ledger.*
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

class LedgerDeviceTest {
    private val instrument = InstrumentationRegistry.getInstrumentation()
    private val sample = EntryDraft("page-A", EntrySource.PAGE, PaymentReceipt.WECHAT, 1500, Direction.EXPENSE,
        "测试商户", 1_700_000_000_000, "WX123456789012")

    @Test fun automaticManualAndNotificationShareOneDurableTransaction() {
        val name = "instrumentation-${UUID.randomUUID()}.db"
        val ctx = instrument.targetContext
        try {
            LedgerDb(ctx, name).use { db ->
                val notification = sample.copy(eventKey = "notice-A", source = EntrySource.NOTIFICATION)
                assertTrue(db.record(notification, SaveMode.SUGGEST) is Booking.Review)
                assertTrue(db.record(sample, SaveMode.AUTOMATIC) is Booking.Saved)
                assertTrue(db.record(notification, SaveMode.CONFIRM) is Booking.Already)
            }
            LedgerDb(ctx, name).use { reopened ->
                assertEquals(1, reopened.visible().size)
                assertEquals(EntryStatus.SAVED, reopened.visible().single().status)
                assertTrue(reopened.record(sample.copy(eventKey = "reopen"), SaveMode.CONFIRM) is Booking.Already)
                assertTrue(reopened.record(sample.copy(cents = 9900), SaveMode.CONFIRM) is Booking.Conflict)
            }
        } finally { ctx.deleteDatabase(name) }
    }
    @Test fun matchingAmountsDoNotMergeIndependentTrades() {
        LedgerDb(instrument.targetContext, null).use { db ->
            assertTrue(db.record(sample, SaveMode.AUTOMATIC) is Booking.Saved)
            assertTrue(db.record(sample.copy(eventKey = "B", reference = "WX222222222222"), SaveMode.AUTOMATIC) is Booking.Saved)
            val weak = sample.copy(eventKey = "C", reference = null)
            val first = db.record(weak, SaveMode.AUTOMATIC) as Booking.Review
            assertTrue(first.possibleDuplicate)
            assertTrue(db.record(weak, SaveMode.CONFIRM) is Booking.Review)
            assertTrue(db.record(weak, SaveMode.CONFIRM, confirmSimilar = true) is Booking.Saved)
            assertTrue(db.record(weak, SaveMode.CONFIRM, confirmSimilar = true) is Booking.Already)
            assertEquals(3, db.visible().count { it.status == EntryStatus.SAVED })
        }
    }
    @Test fun idlessSuccessStaysPendingAndDismissalSurvivesRedelivery() {
        LedgerDb(instrument.targetContext, null).use { db ->
            val draft = sample.copy(reference = null)
            val first = db.record(draft, SaveMode.AUTOMATIC) as Booking.Review
            assertTrue(first.changed)
            assertFalse((db.record(draft, SaveMode.AUTOMATIC) as Booking.Review).changed)
            db.dismiss(first.entry.id)
            assertEquals(Booking.Ignored, db.record(draft, SaveMode.AUTOMATIC))
            assertTrue(db.visible().isEmpty())
        }
    }
    @Test fun explicitTapCanSaveDatedWalletBillWithoutReferenceButNeverGuessAcrossVisits() {
        LedgerDb(instrument.targetContext, null).use { db ->
            val weakBill = sample.copy(reference = null)
            assertTrue(db.record(weakBill, SaveMode.TAP) is Booking.Saved)
            assertTrue(db.record(weakBill, SaveMode.TAP) is Booking.Already)
            // The same amount on another visit could also be an independent second purchase.
            val revisited = db.record(weakBill.copy(eventKey = "new-visit"), SaveMode.TAP) as Booking.Review
            assertTrue(revisited.possibleDuplicate)
            assertEquals(1, db.visible().count { it.status == EntryStatus.SAVED })
            val order = sample.copy(eventKey = "same-spending-order", wallet = "com.sankuai.meituan")
            assertTrue(db.record(order, SaveMode.TAP) is Booking.Review)
            assertEquals(1, db.visible().count { it.status == EntryStatus.SAVED })
        }
    }

    @Test fun laterWalletReferenceJoinsExistingSavedTapAndPendingNotification() {
        LedgerDb(instrument.targetContext, null).use { db ->
            assertTrue(db.record(sample.copy(reference = null), SaveMode.TAP) is Booking.Saved)
            val note = sample.copy(eventKey = "notification", source = EntrySource.NOTIFICATION)
            assertTrue(db.record(note, SaveMode.SUGGEST) is Booking.Review)
            assertTrue(db.record(sample, SaveMode.TAP) is Booking.Already)
            assertTrue(db.record(note, SaveMode.SUGGEST) is Booking.Already)
            val only = db.visible().single()
            assertEquals(EntryStatus.SAVED, only.status)
            assertEquals(sample.reference, only.draft.reference)
        }
    }
    @Test fun orderAndWalletWithSharedIdsBookOnceInEitherOrderAndAfterReopening() {
        val order = sample.copy(eventKey = "shopping", wallet = "com.taobao.idlefish", source = EntrySource.ORDER,
            cents = 2600, basis = AmountBasis.DEAL, reference = "ORDER202612040001", category = Category.SHOPPING)
        val payment = sample.copy(eventKey = "payment", linkedKeys = setOf(order.tradeKey!!), cents = 2400,
            merchantOrderNo = order.reference)
        for (ordered in listOf(listOf(order, payment), listOf(payment, order))) {
            val name = "instrumentation-${UUID.randomUUID()}.db"
            val ctx = instrument.targetContext
            try {
                LedgerDb(ctx, name).use { assertTrue(it.record(ordered.first(), SaveMode.TAP) is Booking.Saved) }
                LedgerDb(ctx, name).use { db ->
                    assertTrue(db.record(ordered.last(), SaveMode.TAP) is Booking.Already)
                    assertTrue(db.record(order.copy(eventKey = "retap"), SaveMode.TAP) is Booking.Already)
                    val only = db.visible().single()
                    assertEquals(2400L, only.draft.cents)
                    assertEquals(AmountBasis.PAID, only.draft.basis)
                    assertEquals(Category.SHOPPING, only.draft.category)
                }
            } finally { ctx.deleteDatabase(name) }
        }
    }

    @Test fun unnamedMerchantNumberNeedsMatchingIndependentEvidence() {
        val order = sample.copy(eventKey = "order", source = EntrySource.ORDER, wallet = "com.sankuai.meituan", reference = "ORDER12345678")
        val wallet = sample.copy(merchantOrderNo = order.reference)
        for (ordered in listOf(listOf(order, wallet), listOf(wallet, order))) LedgerDb(instrument.targetContext, null).use { db ->
            assertTrue(db.record(ordered.first(), SaveMode.TAP) is Booking.Saved)
            assertTrue(db.record(ordered.last(), SaveMode.TAP) is Booking.Already)
            assertEquals(1, db.visible().size)
        }
        LedgerDb(instrument.targetContext, null).use { db ->
            assertTrue(db.record(order, SaveMode.TAP) is Booking.Saved)
            assertTrue(db.record(wallet.copy(paidAt = wallet.paidAt!! + 1000), SaveMode.TAP) is Booking.Review)
            assertEquals(1, db.visible().count { it.status == EntryStatus.SAVED })
            assertTrue(db.record(wallet.copy(linkedKeys = setOf(order.tradeKey!!)), SaveMode.TAP) is Booking.Already)
            assertEquals(1, db.visible().size)
        }
    }

    @Test fun undatedOrderAndOlderWalletNeverChargeTwiceOnAmountAlone() {
        val order = sample.copy(eventKey = "untimed", source = EntrySource.ORDER, wallet = "com.taobao.taobao",
            reference = "ORDER12345678", paidAt = null)
        for (ordered in listOf(listOf(order, sample), listOf(sample, order))) LedgerDb(instrument.targetContext, null).use { db ->
            assertTrue(db.record(ordered.first(), SaveMode.TAP) is Booking.Saved)
            assertTrue(db.record(ordered.last(), SaveMode.TAP) is Booking.Review)
            assertEquals(1, db.visible().count { it.status == EntryStatus.SAVED })
        }
    }

    @Test fun correctionsPersistAcrossReopenAndReceiptReplayThenDeletionSuppressesRedelivery() {
        val ctx = instrument.targetContext
        val name = "edit-test-${UUID.randomUUID()}.db"
        val order = "com.taobao.idlefish/ORDER123456789"
        val receipt = sample.copy(linkedKeys = setOf(order), merchantOrderNo = "M123456789012")
        val later = sample.paidAt!! + 40L * 24 * 3600 * 1000
        try {
            LedgerDb(ctx, name).use { db ->
                val saved = (db.record(receipt, SaveMode.TAP) as Booking.Saved).entry
                assertTrue(db.edit(saved, EntryEdits(2777, Direction.INCOME, "差旅报销", Category.OTHER, later)))
                val replay = db.record(receipt.copy(eventKey = "second-read"), SaveMode.TAP) as Booking.Already
                assertEquals(2777L, replay.entry.draft.cents)
                assertEquals(Direction.INCOME, replay.entry.draft.direction)
                assertEquals(saved.id, replay.entry.id)
            }
            LedgerDb(ctx, name).use { db ->
                val row = db.visible().single()
                assertEquals("差旅报销", row.draft.merchant)
                assertEquals(later, row.date())
                assertEquals(sample.paidAt, row.draft.paidAt)
                assertTrue(order in row.draft.identities)
                assertTrue("M123456789012" in row.merchantRefs)
                assertEquals(2777L, BookMonth.of(db.visible(), Book.DAILY, monthOf(later)).income)
                assertEquals(0L, BookMonth.of(db.visible(), Book.DAILY, monthOf(sample.paidAt!!)).expense)
                assertTrue(db.delete(row))
                assertFalse(db.delete(row))
                assertFalse(db.edit(row, EntryEdits(900)))
                assertTrue(db.visible().isEmpty())
            }
            LedgerDb(ctx, name).use { db ->
                assertEquals(Booking.Deleted, db.record(receipt.copy(eventKey = "notification"), SaveMode.AUTOMATIC))
                assertEquals(Booking.Deleted, db.record(receipt.copy(eventKey = "stale-form"), SaveMode.CONFIRM))
                assertTrue(db.record(sample.copy(eventKey = "different", reference = "WX987654321000"), SaveMode.TAP) is Booking.Saved)
                assertEquals(1, db.visible().size)
            }
        } finally { ctx.deleteDatabase(name) }
    }

    @Test fun pendingDeletionAndCancelledManualDuplicateDoNotCreateAnotherEntry() {
        LedgerDb(instrument.targetContext, null).use { db ->
            val pending = (db.record(sample, SaveMode.SUGGEST) as Booking.Review).entry
            assertTrue(db.delete(pending))
            assertEquals(Booking.Deleted, db.record(sample, SaveMode.CONFIRM))
            val manual = EntryDraft(cents = 1234, direction = Direction.EXPENSE, paidAt = sample.paidAt)
            assertTrue(db.record(manual, SaveMode.CONFIRM) is Booking.Saved)
            val another = manual.copy(eventKey = "another-manual")
            assertTrue(db.record(another, SaveMode.CONFIRM) is Booking.Review)
            assertEquals(1, db.visible().size)
            assertTrue(db.record(another, SaveMode.CONFIRM, true) is Booking.Saved)
            assertEquals(2, db.visible().size)
        }
    }

    @Test fun migratingVersionTwoRetainsAllExistingSearchableReferences() {
        val ctx = instrument.targetContext
        val name = "v2-test-${UUID.randomUUID()}.db"
        try {
            ctx.openOrCreateDatabase(name, android.content.Context.MODE_PRIVATE, null).use { old ->
                old.execSQL("""CREATE TABLE entry(id INTEGER PRIMARY KEY,event_key TEXT UNIQUE,source TEXT,wallet TEXT,
                    trade_key TEXT UNIQUE,cents INTEGER,direction TEXT,merchant TEXT,paid_at INTEGER,created_at INTEGER,
                    status TEXT,category TEXT,book TEXT,basis TEXT,ordered_at INTEGER)""")
                old.execSQL("CREATE TABLE evidence(event_key TEXT PRIMARY KEY,entry_id INTEGER)")
                old.execSQL("CREATE TABLE identity_key(token TEXT PRIMARY KEY,entry_id INTEGER)")
                old.execSQL("CREATE TABLE merchant_ref(ref TEXT,entry_id INTEGER,PRIMARY KEY(ref,entry_id))")
                old.execSQL("""INSERT INTO entry VALUES(7,'old','PAGE',?,?,1500,'EXPENSE','旧商家',?,3,'SAVED','FOOD','TRAVEL','PAID',NULL)""",
                    arrayOf<Any?>(sample.wallet, sample.tradeKey, sample.paidAt))
                old.execSQL("INSERT INTO evidence VALUES('old',7)")
                old.execSQL("INSERT INTO identity_key VALUES(?,7),('com.taobao.idlefish/OLDORDER12345',7)", arrayOf(sample.tradeKey))
                old.execSQL("INSERT INTO merchant_ref VALUES('OLDMERCHANT123',7)")
                old.version = 2
            }
            LedgerDb(ctx, name).use { db ->
                val old = db.visible().single()
                assertEquals(Book.TRAVEL, old.draft.book)
                assertEquals(Category.FOOD, old.draft.category)
                assertEquals(7L, old.id)
                for (q in listOf("旧商家", "15.00", "OLDORDER12345", "OLDMERCHANT123", "微信 饮食")) {
                    assertEquals(listOf(old), searchEntries(db.visible(), Book.TRAVEL, null, null,  q))
                }
                assertTrue(db.edit(old, EntryEdits(category = Category.EDUCATION)))
                assertTrue(db.record(sample, SaveMode.TAP) is Booking.Already)
                assertEquals(Category.EDUCATION, db.visible().single().draft.category)
            }
        } finally { ctx.deleteDatabase(name) }
    }

    @Test fun migratingVersionOnePreservesSavedPendingEvidenceAndBook() {
        val name = "v1-test-${UUID.randomUUID()}.db"
        val ctx = instrument.targetContext
        try {
            ctx.openOrCreateDatabase(name, android.content.Context.MODE_PRIVATE, null).use { old ->
                old.execSQL("""CREATE TABLE entry (id INTEGER PRIMARY KEY,event_key TEXT NOT NULL UNIQUE, source TEXT NOT NULL,
                    wallet TEXT NOT NULL,trade_key TEXT UNIQUE,cents INTEGER,direction TEXT,merchant TEXT NOT NULL,
                    paid_at INTEGER,created_at INTEGER NOT NULL,status TEXT NOT NULL)""")
                old.execSQL("CREATE TABLE evidence(event_key TEXT PRIMARY KEY,entry_id INTEGER NOT NULL REFERENCES entry(id) ON DELETE CASCADE)")
                old.execSQL("INSERT INTO entry VALUES(1,'v1','PAGE',?, ?,1500,'EXPENSE','旧商家',12,13,'SAVED')", arrayOf(sample.wallet, sample.tradeKey))
                old.execSQL("INSERT INTO entry VALUES(2,'v1pending','ORDER','com.taobao.idlefish','com.taobao.idlefish/ORDER12345678',NULL,'EXPENSE','',NULL,14,'PENDING')")
                old.execSQL("INSERT INTO evidence VALUES('v1',1),('v1-other',1),('v1pending',2)")
                old.version = 1
            }
            LedgerDb(ctx, name).use { db ->
                val rows = db.visible()
                assertEquals(2, rows.size)
                val saved = rows.single { it.status == EntryStatus.SAVED }
                assertEquals("旧商家", saved.draft.merchant)
                assertEquals(Book.DAILY, saved.draft.book); assertEquals(Category.OTHER, saved.draft.category)
                assertTrue(db.record(sample.copy(eventKey = "v1-other", reference = null), SaveMode.TAP) is Booking.Already)
                assertTrue(db.record(sample.copy(eventKey = "new"), SaveMode.TAP) is Booking.Already)
                val order = sample.copy(eventKey = "new order", source = EntrySource.ORDER, wallet = "com.taobao.idlefish",
                    cents = 2500L, basis = AmountBasis.DEAL, reference = "ORDER12345678")
                assertTrue(db.record(order, SaveMode.TAP) is Booking.Saved)
                assertEquals(2, db.visible().count { it.status == EntryStatus.SAVED })
            }
        } finally { ctx.deleteDatabase(name) }
    }

    @Test fun historicalReceiptReplayOnlyReportsFieldPresence() {
        if (InstrumentationRegistry.getArguments().getString("replay") != "yes") return
        val state = DiagnosticsRepository.get(instrument.targetContext).state.value
        for (pkg in PaymentReceipt.wallets) {
            val receipts = state.pages.filter { it.packageName == pkg }.mapNotNull {
                PaymentReceipt.page(pkg, it.windowClass, it.texts, it.capturedAt)
            }
            val counts = "receipts=${receipts.size} amounts=${receipts.count { it.draft.cents != null }} " +
                "directions=${receipts.count { it.draft.direction != null }} times=${receipts.count { it.draft.paidAt != null }} " +
                "parties=${receipts.count { it.draft.merchant.isNotEmpty() }} refs=${receipts.count { it.draft.reference != null }}"
            instrument.sendStatus(2, Bundle().apply { putString("field-presence-$pkg", counts) })
        }
        state.orderCoverage.forEach { (pkg, coverage) ->
            instrument.sendStatus(2, Bundle().apply { putString("order-fields-$pkg", coverage.fields.sorted().joinToString()) })
        }
    }
}
