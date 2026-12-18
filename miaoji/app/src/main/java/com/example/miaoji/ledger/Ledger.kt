package com.example.miaoji.ledger

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.example.miaoji.diagnostics.AppCatalog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

data class FloatOptions(
    val shortcut: Boolean = false, val automatic: Boolean = false, val imageReading: Boolean = true,
    val automaticApps: Set<String> = AppCatalog.automaticApps.keys, val automaticImages: Boolean = false,
    val promptAfterBooking: Boolean = true, val rememberCategories: Boolean = true
) {
    val enabled get() = shortcut || automatic
    fun watches(pkg: String) = automatic && pkg in automaticApps && pkg in AppCatalog.automaticApps
}

internal data class AutomaticReading(val app: String, val result: String, val at: Long)

enum class EntryStatus { PENDING, SAVED, DISMISSED, DELETED }

/** User corrections are separate from receipt evidence so a later scan can still match the original trade. */
data class EntryEdits(
    val cents: Long? = null, val direction: Direction? = null, val merchant: String? = null,
    val category: Category? = null, val bookedAt: Long? = null,
    val note: String? = null, val payment: String? = null, val subcategory: String? = null
) : java.io.Serializable {
    internal fun over(older: EntryEdits) = EntryEdits(cents ?: older.cents, direction ?: older.direction,
        merchant ?: older.merchant, category ?: older.category, bookedAt ?: older.bookedAt,
        note ?: older.note, payment ?: older.payment, subcategory ?: older.subcategory.takeIf { category == null || category == older.category })

    internal fun values() = ContentValues().apply {
        cents?.let { put("user_cents", it) }
        direction?.let { put("user_direction", it.name) }
        merchant?.let { put("user_merchant", it) }
        category?.let { put("user_category", it.name) }
        bookedAt?.let { put("user_date", it) }
        note?.let { put("user_note", it) }
        payment?.let { put("user_payment", it) }
        subcategory?.let { put("user_subcategory", it) }
    }
}

data class LedgerEntry(
    val id: Long, val draft: EntryDraft, val status: EntryStatus, val createdAt: Long,
    val edits: EntryEdits = EntryEdits(), val merchantRefs: Set<String> = emptySet(), val liveObservedAt: Long? = null
) {
    internal fun displayed(): LedgerEntry {
        val direction = edits.direction ?: draft.direction
        return copy(draft = draft.copy(cents = edits.cents ?: draft.cents, direction = direction,
            merchant = edits.merchant ?: draft.merchant,
            category = if (direction == Direction.INCOME) Category.OTHER else edits.category ?: draft.category))
    }
}

sealed interface Booking {
    data class Saved(val entry: LedgerEntry) : Booking
    data class Already(val entry: LedgerEntry) : Booking
    data class Review(val entry: LedgerEntry, val possibleDuplicate: Boolean, val changed: Boolean) : Booking
    data object Conflict : Booking
    data object Ignored : Booking
    data object Deleted : Booking
}

enum class SaveMode { SUGGEST, AUTOMATIC, VERIFIED_LIVE, TAP, CONFIRM }

internal fun EntryDraft.values(edits: EntryEdits, status: EntryStatus, observed: Long?) = edits.values().apply {
    put("source", this@values.source.name)
    put("wallet", this@values.wallet)
    put("trade_key", this@values.tradeKey)
    put("direction", this@values.direction?.name)
    put("cents", this@values.cents)
    put("basis", this@values.basis.name)
    put("merchant", this@values.merchant)
    put("paid_at", this@values.paidAt)
    put("ordered_at", this@values.orderedAt)
    put("live_observed_at", observed)
    put("category", this@values.category.name)
    put("book", this@values.book.name)
    put("status", status.name)
}

private val genericNames = setOf("微信", "微信支付", "支付宝", "商户", "支付成功", "收款", "付款", "转账", "其他")

class LedgerDb(context: Context, name: String? = "miaoji_ledger.db") : SQLiteOpenHelper(context, name, null, 6) {
    override fun onConfigure(db: SQLiteDatabase) { db.setForeignKeyConstraintsEnabled(true) }
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE entry (
            id INTEGER PRIMARY KEY, event_key TEXT NOT NULL UNIQUE, source TEXT NOT NULL,
            wallet TEXT NOT NULL, trade_key TEXT UNIQUE, cents INTEGER CHECK (cents > 0),
            direction TEXT, merchant TEXT NOT NULL, paid_at INTEGER, created_at INTEGER NOT NULL,
            status TEXT NOT NULL, category TEXT NOT NULL DEFAULT 'OTHER', book TEXT NOT NULL DEFAULT 'DAILY',
            basis TEXT NOT NULL DEFAULT 'PAID', ordered_at INTEGER, live_observed_at INTEGER
        )""")
        db.execSQL("CREATE TABLE evidence (event_key TEXT PRIMARY KEY, entry_id INTEGER NOT NULL REFERENCES entry(id) ON DELETE CASCADE)")
        db.execSQL("CREATE INDEX entry_amount ON entry(status, direction, cents)")
        createIdentities(db)
        addEditColumns(db)
        addDetails(db)
    }
    private fun addDetails(db: SQLiteDatabase) {
        for (column in listOf("user_note", "user_payment", "user_subcategory")) {
            db.execSQL("ALTER TABLE entry ADD COLUMN $column TEXT")
        }
    }
    private fun createIdentities(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE identity_key (token TEXT PRIMARY KEY, entry_id INTEGER NOT NULL REFERENCES entry(id) ON DELETE CASCADE)")
        db.execSQL("CREATE INDEX identity_by_entry ON identity_key(entry_id)")
        db.execSQL("CREATE TABLE merchant_ref (ref TEXT NOT NULL, entry_id INTEGER NOT NULL REFERENCES entry(id) ON DELETE CASCADE, PRIMARY KEY(ref,entry_id))")
    }
    private fun addEditColumns(db: SQLiteDatabase) {
        for (column in listOf("user_cents INTEGER", "user_direction TEXT", "user_merchant TEXT", "user_category TEXT", "user_date INTEGER")) {
            db.execSQL("ALTER TABLE entry ADD COLUMN $column")
        }
        db.execSQL("CREATE INDEX merchant_ref_by_entry ON merchant_ref(entry_id)")
    }
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE entry ADD COLUMN category TEXT NOT NULL DEFAULT 'OTHER'")
            db.execSQL("ALTER TABLE entry ADD COLUMN book TEXT NOT NULL DEFAULT 'DAILY'")
            db.execSQL("ALTER TABLE entry ADD COLUMN basis TEXT NOT NULL DEFAULT 'PAID'")
            db.execSQL("ALTER TABLE entry ADD COLUMN ordered_at INTEGER")
            createIdentities(db)
            db.execSQL("INSERT INTO identity_key(token,entry_id) SELECT trade_key,id FROM entry WHERE trade_key IS NOT NULL")
        }
        if (oldVersion < 3) addEditColumns(db)
        // Version 4 of the earlier build added indexes only.
        if (oldVersion < 5) db.execSQL("ALTER TABLE entry ADD COLUMN live_observed_at INTEGER")
        if (oldVersion < 6) addDetails(db)
    }

    internal fun snapshot(): List<FileBill> {
        val db = readableDatabase
        db.beginTransactionNonExclusive()
        try {
            fun links(table: String, field: String): Map<Long, Set<String>> {
                val links = mutableMapOf<Long, MutableSet<String>>()
                db.rawQuery("SELECT entry_id, $field FROM $table", null).use { rows ->
                    while (rows.moveToNext()) links.getOrPut(rows.getLong(0)) { mutableSetOf() }.add(rows.getString(1))
                }
                return links
            }
            val identities = links("identity_key", "token")
            val events = links("evidence", "event_key")
            val refs = links("merchant_ref", "ref")
            val result = db.rawQuery("SELECT * FROM entry WHERE status IN ('PENDING','SAVED') ORDER BY id", null).use { rows ->
                buildList {
                    while (rows.moveToNext()) {
                        val row = rows.entry()
                        val draft = row.draft.copy(linkedKeys = identities[row.id].orEmpty() - listOfNotNull(row.draft.tradeKey))
                        add(FileBill(row.copy(draft = draft, merchantRefs = refs[row.id].orEmpty()),
                            events[row.id].orEmpty() + draft.eventKey))
                    }
                }
            }
            db.setTransactionSuccessful()
            return result
        } finally { db.endTransaction() }
    }

    // Look up annotations on saved rows only. No separate history survives a deletion.
    internal fun recall(book: Book, flow: Direction, note: String, merchant: String): EntryEdits? {
        val keys = listOf(note.trim(), merchant.trim()).distinct().filter {
            it.isNotBlank() && it !in genericNames
        }
        for (key in keys) {
            readableDatabase.rawQuery("""
                SELECT COALESCE(user_category,category), user_subcategory FROM entry
                WHERE status='SAVED' AND book=? AND COALESCE(user_direction,direction)=?
                  AND (trim(user_note)=? COLLATE NOCASE OR trim(COALESCE(user_merchant,merchant))=? COLLATE NOCASE)
                  AND (user_category IS NOT NULL OR user_subcategory IS NOT NULL OR source='MANUAL')
                ORDER BY id DESC LIMIT 1
            """, arrayOf(book.name, flow.name, key, key)).use { rows ->
                if (rows.moveToFirst()) {
                    val child = rows.getString(1)
                    if (flow == Direction.INCOME)
                        return child?.takeIf { it in incomeTypes }?.let { EntryEdits(subcategory = it) }
                    val category = Category.valueOf(rows.getString(0))
                    return if (category == Category.OTHER) null else EntryEdits(category = category,
                        subcategory = child?.takeIf { it in category.subcategories })
                }
            }
        }
        return null
    }

    fun visible(): List<LedgerEntry> = readableDatabase.rawQuery(
        """SELECT e.*,
            (SELECT group_concat(token) FROM identity_key WHERE entry_id=e.id) AS linked,
            (SELECT group_concat(ref) FROM merchant_ref WHERE entry_id=e.id) AS merchant_refs
            FROM entry e WHERE status IN ('PENDING','SAVED')
            ORDER BY COALESCE(user_date, paid_at, ordered_at, created_at) DESC, id DESC""", null
    ).use { cursor -> buildList {
        while (cursor.moveToNext()) {
            fun keys(column: String) = cursor.getString(cursor.getColumnIndexOrThrow(column))?.split(',')?.toSet().orEmpty()
            val row = cursor.entry().displayed()
            add(row.copy(draft = row.draft.copy(linkedKeys = keys("linked") - listOfNotNull(row.draft.tradeKey)),
                merchantRefs = keys("merchant_refs")))
        }
    } }

    fun dismiss(id: Long) {
        writableDatabase.execSQL("UPDATE entry SET status = 'DISMISSED' WHERE id = ? AND status = 'PENDING'", arrayOf(id))
    }

    fun edit(entry: LedgerEntry, edits: EntryEdits): Boolean {
        require(edits.cents == null || edits.cents in 1..Money.MAX_CENTS)
        require(edits.merchant == null || edits.merchant.length <= 100)
        val values = edits.values()
        if (edits.category != null && edits.category != entry.draft.category && edits.subcategory == null)
            values.putNull("user_subcategory")
        val where = "id=? AND event_key=? AND status='SAVED'"
        val args = arrayOf(entry.id.toString(), entry.draft.eventKey)
        if (values.size() == 0) return readableDatabase.rawQuery("SELECT 1 FROM entry WHERE $where", args).use { it.moveToFirst() }
        return writableDatabase.update("entry", values, where, args) == 1
    }

    fun delete(entry: LedgerEntry): Boolean = writableDatabase.update("entry",
        ContentValues().apply { put("status", EntryStatus.DELETED.name) },
        "id=? AND event_key=? AND status IN ('SAVED','PENDING')", arrayOf(entry.id.toString(), entry.draft.eventKey)) == 1

    fun record(draft: EntryDraft, mode: SaveMode, confirmSimilar: Boolean = false,
        details: EntryEdits = EntryEdits()): Booking {
        require(mode != SaveMode.CONFIRM || draft.complete)
        val db = writableDatabase
        db.beginTransaction()
        try {
            val outcome = recordInside(db, draft, mode, confirmSimilar, details)
            db.setTransactionSuccessful()
            return outcome
        } finally {
            // A return reaches the caller only after the commit succeeds.
            db.endTransaction()
        }
    }

    private fun recordInside(db: SQLiteDatabase, draft: EntryDraft, mode: SaveMode, confirmSimilar: Boolean, details: EntryEdits): Booking {
        val rows = linkedMapOf<Long, LedgerEntry>()
        one(db, "SELECT e.* FROM entry e JOIN evidence k ON e.id=k.entry_id WHERE k.event_key=?", draft.eventKey)
            ?.let { rows[it.id] = it }
        for (key in draft.identities) {
            one(db, "SELECT e.* FROM entry e JOIN identity_key k ON e.id=k.entry_id WHERE k.token=?", key)
                ?.let { rows[it.id] = it }
        }
        matchingMerchantOrder(db, draft)?.let { rows[it.id] = it }
        val existing = rows.values.sortedWith(compareByDescending<LedgerEntry> { it.status == EntryStatus.SAVED }.thenBy { it.id })
        val primary = existing.firstOrNull()
        val prior = primary?.draft
        val saved = primary?.status == EntryStatus.SAVED
        if (existing.any { it.status == EntryStatus.DISMISSED } && mode != SaveMode.CONFIRM) return Booking.Ignored

        val keys = draft.identities + existing.flatMap { identityKeys(db, it.id) }
        // Different numbers from one issuer are distinct trades, even for the same amount and second.
        if (keys.groupBy { it.substringBefore('/') }.any { it.value.size > 1 }) return Booking.Conflict
        existing.firstOrNull { it.status == EntryStatus.DELETED }?.let { removed ->
            bindReceipt(db, draft, keys, removed.id)
            return Booking.Deleted
        }
        val observations = existing.map { it.draft } + draft
        val withMoney = observations.filter { it.cents != null }
        val authoritative = withMoney.filter { it.basis == AmountBasis.PAID }.ifEmpty { withMoney }
        val editing = mode == SaveMode.CONFIRM && !saved
        if (!editing && (observations.mapNotNull { it.direction }.distinct().size > 1 ||
                authoritative.mapNotNull { it.cents }.distinct().size > 1)) return Booking.Conflict

        val issuer = prior?.wallet ?: draft.wallet
        val amount = if (editing) draft else authoritative.lastOrNull()
        val merged = draft.copy(
            eventKey = prior?.eventKey ?: draft.eventKey,
            wallet = issuer, source = prior?.source ?: draft.source,
            reference = keys.firstOrNull { it.substringBefore('/') == issuer }?.substringAfter('/'),
            linkedKeys = emptySet(), merchantOrderNo = null, cents = amount?.cents, basis = amount?.basis ?: draft.basis,
            direction = if (editing) draft.direction else observations.firstNotNullOfOrNull { it.direction },
            paidAt = observations.filter { it.wallet in PaymentReceipt.wallets }.firstNotNullOfOrNull { it.paidAt }
                ?: observations.firstNotNullOfOrNull { it.paidAt },
            orderedAt = observations.firstNotNullOfOrNull { it.orderedAt },
            merchant = if (editing) draft.merchant.trim().take(100) else observations.firstOrNull { it.merchant.isNotBlank() }?.merchant.orEmpty().take(100),
            category = if (editing) draft.category else observations.map { it.category }.firstOrNull { it != Category.OTHER && it != Category.SHOPPING }
                ?: observations.firstOrNull { it.category == Category.SHOPPING }?.category ?: Category.OTHER,
            book = prior?.book ?: draft.book
        )
        val now = System.currentTimeMillis()
        val observed = existing.firstNotNullOfOrNull { it.liveObservedAt } ?: now.takeIf { mode == SaveMode.VERIFIED_LIVE }
        val similar = !saved && similarSaved(db, merged, primary?.createdAt ?: now, keys, observed)
        val mayBook = when (mode) {
            SaveMode.SUGGEST -> false
            SaveMode.CONFIRM -> true
            SaveMode.AUTOMATIC -> keys.isNotEmpty()
            SaveMode.VERIFIED_LIVE -> draft.wallet in AppCatalog.automaticApps && draft.source != EntrySource.MANUAL
            SaveMode.TAP -> keys.isNotEmpty() || merged.wallet in PaymentReceipt.wallets && merged.paidAt != null
        }
        val save = saved || (merged.complete && mayBook && (!similar || editing && confirmSimilar))
        val status = if (save) EntryStatus.SAVED else EntryStatus.PENDING
        // Incomplete captures and ambiguous duplicates must not create a queue of bills.
        if (!save && (mode == SaveMode.TAP || mode == SaveMode.VERIFIED_LIVE || mode == SaveMode.CONFIRM)) {
            return Booking.Review(LedgerEntry(0, merged, status, now), possibleDuplicate = similar, changed = false)
        }
        val changed = primary == null || status != primary.status || merged != prior || observed != primary.liveObservedAt || existing.size > 1
        val previous = existing.fold(EntryEdits()) { preferred, row -> preferred.over(row.edits) }
        // Attach annotations at commit, never overwrite an existing bill on a duplicate scan.
        val edits = when {
            editing && save -> details.over(previous)
            save && primary == null && (mode == SaveMode.TAP || mode == SaveMode.VERIFIED_LIVE) ->
                EntryEdits(category = details.category, subcategory = details.subcategory)
            else -> previous
        }
        val values = merged.values(edits, status, observed)
        val id = if (primary == null) {
            values.put("event_key", merged.eventKey)
            values.put("created_at", now)
            db.insertOrThrow("entry", null, values)
        } else {
            // Move every original observation before retiring a row joined by newly visible identifiers.
            for (other in existing.drop(1)) {
                db.execSQL("UPDATE evidence SET entry_id=? WHERE entry_id=?", arrayOf(primary.id, other.id))
                db.execSQL("UPDATE identity_key SET entry_id=? WHERE entry_id=?", arrayOf(primary.id, other.id))
                db.execSQL("INSERT OR IGNORE INTO merchant_ref(ref,entry_id) SELECT ref,? FROM merchant_ref WHERE entry_id=?", arrayOf(primary.id, other.id))
                db.delete("entry", "id=?", arrayOf(other.id.toString()))
            }
            if (changed) db.update("entry", values, "id=?", arrayOf(primary.id.toString()))
            primary.id
        }
        bindReceipt(db, draft, keys, id)
        val entry = LedgerEntry(id, merged, status, primary?.createdAt ?: now, edits).displayed()
        return when {
            saved -> Booking.Already(entry)
            save -> Booking.Saved(entry)
            else -> Booking.Review(entry, similar, changed)
        }
    }

    private fun identityKeys(db: SQLiteDatabase, id: Long): Set<String> =
        db.rawQuery("SELECT token FROM identity_key WHERE entry_id=?", arrayOf(id.toString())).use { cursor ->
            buildSet { while (cursor.moveToNext()) add(cursor.getString(0)) }
        }

    // Wallet merchant references can be local to a shop. Without a named platform, also require
    // a unique order, identical amount, direction and independently read payment timestamp.
    private fun matchingMerchantOrder(db: SQLiteDatabase, draft: EntryDraft): LedgerEntry? {
        if (!draft.complete || draft.paidAt == null) return null
        val candidates: List<LedgerEntry> = if (draft.wallet in PaymentReceipt.wallets && draft.merchantOrderNo != null) {
            AppCatalog.orderPackages.mapNotNull { pkg ->
                one(db, "SELECT e.* FROM entry e JOIN identity_key k ON e.id=k.entry_id WHERE k.token=?", "$pkg/${draft.merchantOrderNo}")
            }
        } else if (draft.wallet in AppCatalog.orderPackages && draft.reference != null) {
            db.rawQuery("SELECT e.* FROM entry e JOIN merchant_ref m ON e.id=m.entry_id WHERE m.ref=?", arrayOf(draft.reference)).use { c ->
                buildList { while (c.moveToNext()) add(c.entry()) }
            }
        } else return null
        return candidates.distinctBy { it.id }.singleOrNull {
            it.draft.cents == draft.cents && it.draft.direction == draft.direction && it.draft.paidAt == draft.paidAt
        }
    }

    private fun similarSaved(db: SQLiteDatabase, draft: EntryDraft, createdAt: Long, keys: Set<String>, liveAt: Long?): Boolean {
        if (!draft.complete) return false
        val time = draft.paidAt ?: liveAt ?: draft.orderedAt ?: createdAt
        val issuers = keys.map { it.substringBefore('/') }.toSet()
        val args = arrayOf(draft.cents.toString(), draft.direction!!.name, (time - 120_000).toString(), (time + 120_000).toString(),
            if (liveAt == null && draft.source == EntrySource.ORDER && draft.paidAt == null && draft.orderedAt == null) "1" else "0", draft.wallet)
        return db.rawQuery("""SELECT id FROM entry WHERE status='SAVED' AND cents=? AND direction=?
            AND (COALESCE(paid_at,live_observed_at,ordered_at,created_at) BETWEEN CAST(? AS INTEGER) AND CAST(? AS INTEGER)
                OR ((paid_at IS NULL AND live_observed_at IS NULL AND ordered_at IS NULL AND source='ORDER') OR ?='1') AND wallet != ?)""", args).use { cursor ->
            while (cursor.moveToNext()) {
                // A shared issuer with different identifiers proves these are two separate transactions.
                if (identityKeys(db, cursor.getLong(0)).none { it.substringBefore('/') in issuers }) return@use true
            }
            false
        }
    }

    private fun bindReceipt(db: SQLiteDatabase, draft: EntryDraft, keys: Set<String>, id: Long) {
        db.execSQL("INSERT OR IGNORE INTO evidence(event_key,entry_id) VALUES (?,?)", arrayOf<Any>(draft.eventKey, id))
        draft.merchantOrderNo?.let { db.execSQL("INSERT OR IGNORE INTO merchant_ref(ref,entry_id) VALUES (?,?)", arrayOf<Any>(it, id)) }
        for (key in keys) db.execSQL("INSERT OR IGNORE INTO identity_key(token,entry_id) VALUES (?,?)", arrayOf<Any>(key, id))
    }
    private fun one(db: SQLiteDatabase, sql: String, arg: String) =
        db.rawQuery(sql, arrayOf(arg)).use { if (it.moveToFirst()) it.entry() else null }

    private fun Cursor.entry(): LedgerEntry {
        fun string(key: String): String? = getString(getColumnIndexOrThrow(key))
        fun number(key: String): Long? = getColumnIndexOrThrow(key).let { if (isNull(it)) null else getLong(it) }
        val draft = EntryDraft(
            eventKey = string("event_key")!!, source = EntrySource.valueOf(string("source")!!), wallet = string("wallet")!!,
            cents = number("cents"), direction = string("direction")?.let(Direction::valueOf), merchant = string("merchant").orEmpty(),
            paidAt = number("paid_at"), reference = string("trade_key")?.substringAfter('/'),
            category = Category.valueOf(string("category")!!), book = Book.valueOf(string("book")!!),
            basis = AmountBasis.valueOf(string("basis")!!), orderedAt = number("ordered_at")
        )
        val edits = EntryEdits(number("user_cents"), string("user_direction")?.let(Direction::valueOf),
            string("user_merchant"), string("user_category")?.let(Category::valueOf), number("user_date"),
            string("user_note"), string("user_payment"), string("user_subcategory"))
        return LedgerEntry(number("id")!!, draft, EntryStatus.valueOf(string("status")!!), number("created_at")!!, edits, liveObservedAt = number("live_observed_at"))
    }
}

class Ledger internal constructor(context: Context, private val db: LedgerDb = LedgerDb(context.applicationContext)) {
    private val prefs = context.getSharedPreferences("floating_ledger", Context.MODE_PRIVATE)
    private val optionsState = MutableStateFlow(FloatOptions(
        shortcut = prefs.getBoolean("shortcut", false), automatic = prefs.getBoolean("automatic", false),
        imageReading = prefs.getBoolean("imageReading", true), automaticImages = prefs.getBoolean("automaticImages", false),
        promptAfterBooking = prefs.getBoolean("promptAfterBooking", true),
        rememberCategories = prefs.getBoolean("rememberCategories", true),
        automaticApps = prefs.getStringSet("automaticApps", null)?.intersect(AppCatalog.automaticApps.keys) ?: run {
            val defaults = AppCatalog.automaticApps.keys.toSet()
            if (!prefs.getBoolean("automatic", false)) defaults else {
                // Keep any previously deselected installed wallet out of automatic monitoring.
                val legacy = com.example.miaoji.diagnostics.DiagnosticsRepository.get(context).state.value
                defaults - legacy.targets.filter { it.installed && it.priority && it.packageName !in legacy.selected }.map { it.packageName }.toSet()
            }
        }
    ))
    var automaticSince = prefs.getLong("automaticSince", 0L)
        private set
    val options = optionsState.asStateFlow()
    private val lastReading = MutableStateFlow(prefs.getString("lastAutoApp", null)?.let {
        AutomaticReading(it, prefs.getString("lastAutoResult", "").orEmpty(), prefs.getLong("lastAutoAt", 0))
    })
    internal val automaticReading = lastReading.asStateFlow()

    internal fun reportAutomatic(pkg: String, result: String) {
        if (!options.value.watches(pkg)) return
        val now = System.currentTimeMillis()
        val previous = lastReading.value
        if (previous?.app == pkg && previous.result == result && now - previous.at in 0..5000) return
        lastReading.value = AutomaticReading(pkg, result, now)
        prefs.edit().putString("lastAutoApp", pkg).putString("lastAutoResult", result).putLong("lastAutoAt", now).apply()
    }
    private val reminders = MutableStateFlow(prefs.getStringSet("unfinishedPrompts", emptySet()).orEmpty().toSet())
    internal val unfinishedPrompts = reminders.asStateFlow()

    @Synchronized internal fun prompt(entry: LedgerEntry, pending: Boolean) {
        val key = entry.draft.eventKey
        val updated = if (pending) reminders.value + key else reminders.value - key
        if (updated != reminders.value) {
            prefs.edit().putStringSet("unfinishedPrompts", updated).apply()
            reminders.value = updated
        }
    }

    val running = MutableStateFlow(false)
    val currentBook = MutableStateFlow(Book.valueOf(prefs.getString("book", Book.DAILY.name)!!))
    private val revision = MutableStateFlow(0L)
    val entries = revision.map { withContext(Dispatchers.IO) { db.visible() } }

    fun options(value: FloatOptions) {
        if (value.automatic && !optionsState.value.automatic) automaticSince = System.currentTimeMillis()
        prefs.edit().putBoolean("shortcut", value.shortcut).putBoolean("automatic", value.automatic)
            .putBoolean("imageReading", value.imageReading).putBoolean("automaticImages", value.automaticImages)
            .putBoolean("promptAfterBooking", value.promptAfterBooking)
            .putBoolean("rememberCategories", value.rememberCategories)
            .putStringSet("automaticApps", value.automaticApps.toSet()).putLong("automaticSince", automaticSince).apply()
        optionsState.value = value
    }
    fun switchBook(book: Book) {
        prefs.edit().putString("book", book.name).apply()
        currentBook.value = book
    }
    suspend fun edit(entry: LedgerEntry, edits: EntryEdits) = withContext(Dispatchers.IO) {
        db.edit(entry, edits).also { if (it) { prompt(entry, false); revision.update { version -> version + 1 } } }
    }
    suspend fun delete(entry: LedgerEntry) = withContext(Dispatchers.IO) {
        db.delete(entry).also { if (it) { prompt(entry, false); revision.update { version -> version + 1 } } }
    }
    internal suspend fun recall(book: Book, flow: Direction, note: String, merchant: String) =
        withContext(Dispatchers.IO) {
            if (options.value.rememberCategories) db.recall(book, flow, note, merchant) else null
        }

    internal suspend fun recordLive(draft: EntryDraft): Booking? = withContext(Dispatchers.IO) {
        if (!options.value.watches(draft.wallet) || !draft.complete) return@withContext null
        record(draft, SaveMode.VERIFIED_LIVE)
    }
    suspend fun record(draft: EntryDraft, mode: SaveMode, confirmSimilar: Boolean = false,
        details: EntryEdits = EntryEdits()): Booking = withContext(Dispatchers.IO) {
        val scoped = if (mode == SaveMode.CONFIRM) draft else draft.copy(book = currentBook.value)
        val memory = if (options.value.rememberCategories && scoped.direction != null &&
            (mode == SaveMode.TAP || mode == SaveMode.VERIFIED_LIVE) && details == EntryEdits())
            db.recall(scoped.book, scoped.direction, "", scoped.merchant) else null
        db.record(scoped, mode, confirmSimilar, memory ?: details).also {
            if (it is Booking.Saved || it is Booking.Already || it is Booking.Review && it.changed) revision.update { version -> version + 1 }
        }
    }
    internal suspend fun snapshot() = withContext(Dispatchers.IO) { db.snapshot() }
    internal suspend fun transfer(batch: BillBatch, commit: Boolean) = withContext(Dispatchers.IO) {
        db.transfer(batch, commit).also { if (commit && it.added > 0) revision.update { n -> n + 1 } }
    }

    suspend fun dismiss(id: Long) = withContext(Dispatchers.IO) {
        db.dismiss(id)
        revision.update { it + 1 }
    }
    companion object {
        @Volatile private var instance: Ledger? = null
        fun get(context: Context) = instance ?: synchronized(this) { instance ?: Ledger(context.applicationContext).also { instance = it } }
    }
}
