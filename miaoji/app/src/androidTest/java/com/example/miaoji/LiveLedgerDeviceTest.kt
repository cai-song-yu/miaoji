package com.example.miaoji

import android.content.Context
import androidx.test.platform.app.InstrumentationRegistry
import com.example.miaoji.ledger.*
import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

class LiveLedgerDeviceTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val wx = PaymentReceipt.WECHAT
    private val shop = "com.jingdong.app.mall"

    @Test fun aNumberlessLiveResultBooksOnceAndAmbiguityNeverInflatesTotals() {
        LedgerDb(context, null).use { db ->
            val result = EntryDraft("visible-payment", EntrySource.PAGE, wx, 1800, Direction.EXPENSE)
            assertTrue(db.record(result, SaveMode.VERIFIED_LIVE) is Booking.Saved)
            assertTrue(db.record(result, SaveMode.VERIFIED_LIVE) is Booking.Already)
            val anotherSource = result.copy(eventKey = "fresh-notification", source = EntrySource.NOTIFICATION)
            assertTrue(db.record(anotherSource, SaveMode.VERIFIED_LIVE) is Booking.Review)
            assertEquals(1, db.visible().count { it.status == EntryStatus.SAVED })
            assertNotNull(db.visible().first { it.status == EntryStatus.SAVED }.liveObservedAt)
        }
    }

    @Test fun linkedOrderCanImproveCategoryAndKeepsUserCorrections() {
        LedgerDb(context, null).use { db ->
            val payment = EntryDraft("wallet", EntrySource.PAGE, wx, 2900, Direction.EXPENSE, reference = "420000000000001",
                category = Category.SHOPPING)
            val order = payment.copy(eventKey = "order", source = EntrySource.ORDER, wallet = shop, reference = "JD0000000001",
                linkedKeys = setOf(payment.tradeKey!!), category = Category.EDUCATION)
            db.record(payment, SaveMode.VERIFIED_LIVE)
            assertTrue(db.record(order, SaveMode.VERIFIED_LIVE) is Booking.Already)
            val one = db.visible().single()
            assertEquals(Category.EDUCATION, one.draft.category)
            assertTrue(db.edit(one, EntryEdits(category = Category.VIDEO)))
            db.record(payment, SaveMode.VERIFIED_LIVE)
            assertEquals(Category.VIDEO, db.visible().single().draft.category)
        }
    }

    @Test fun upgradingBothPriorSchemasKeepsExistingValuesAndDoesNotInventPaymentTimes() {
        for (oldVersion in listOf(3, 4)) {
            val name = "live-migration-" + UUID.randomUUID() + ".db"
            try {
                context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use {
                    it.execSQL("CREATE TABLE entry(id INTEGER PRIMARY KEY, cents INTEGER, paid_at INTEGER)")
                    it.execSQL("INSERT INTO entry(id,cents) VALUES(1,2300)")
                    it.version = oldVersion
                }
                LedgerDb(context, name).use { helper ->
                    helper.readableDatabase.rawQuery("SELECT cents,paid_at,live_observed_at FROM entry", null).use { rows ->
                        assertTrue(rows.moveToFirst()); assertEquals(2300, rows.getInt(0))
                        assertTrue(rows.isNull(1)); assertTrue(rows.isNull(2))
                    }
                }
            } finally { context.deleteDatabase(name) }
        }
    }
}
