package com.example.miaoji.ledger

import java.io.*
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** Logical, versioned snapshot. No SQLite files, permissions or diagnostic captures. */
internal object BookBackup {
    private val magic = "MIAOJI01".toByteArray()
    private val budgetKey = Regex("budget_(DAILY|TRAVEL)_[0-9]{1,6}")
    fun budgets(values: Map<String, *>) = values.mapNotNull { (key, value) ->
        if (key.matches(budgetKey) && value is Long && value > 0) key to value else null
    }.toMap()

    private fun cipher(password: String, salt: ByteArray, iv: ByteArray, mode: Int): Cipher {
        require(password.length in 8..128)
        // This PBKDF2 provider is also available on Android 7.
        val spec = PBEKeySpec(password.toCharArray(), salt, 1_300_000, 128)
        val key = try { SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1").generateSecret(spec).encoded }
            finally { spec.clearPassword() }
        return try {
            Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
                updateAAD(magic)
            }
        } finally { key.fill(0) }
    }

    fun encode(batch: BillBatch, password: String): ByteArray {
        val random = SecureRandom()
        val salt = ByteArray(16).also(random::nextBytes)
        val iv = ByteArray(12).also(random::nextBytes)
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).use { out ->
            fun nullable(value: Any?) { out.writeBoolean(value != null); if (value != null) out.writeUTF(value.toString()) }
            fun strings(values: Set<String>) {
                require(values.size <= 65535)
                out.writeShort(values.size)
                values.forEach(out::writeUTF)
            }
            out.writeInt(batch.budgets.size)
            batch.budgets.forEach { (key, value) -> out.writeUTF(key); out.writeLong(value) }
            out.writeInt(batch.bills.size)
            for ((row, events) in batch.bills) {
                val d = row.draft
                val e = row.edits
                out.writeUTF(d.eventKey); out.writeUTF(d.source.name); out.writeUTF(d.wallet)
                nullable(d.cents); nullable(d.direction); out.writeUTF(d.merchant); nullable(d.paidAt)
                nullable(d.reference); strings(d.linkedKeys); out.writeUTF(d.basis.name)
                out.writeUTF(d.category.name); out.writeUTF(d.book.name); nullable(d.orderedAt)
                out.writeUTF(row.status.name); out.writeLong(row.createdAt); nullable(row.liveObservedAt)
                nullable(e.cents); nullable(e.direction); nullable(e.merchant); nullable(e.category)
                nullable(e.bookedAt); nullable(e.note); nullable(e.payment); nullable(e.subcategory)
                strings(row.merchantRefs); strings(events)
                require(bytes.size() < MAX_DOCUMENT - 64)
            }
        }
        require(batch.bills.size <= 100_000 && batch.budgets.size <= 10000)
        return magic + salt + iv + cipher(password, salt, iv, Cipher.ENCRYPT_MODE).doFinal(bytes.toByteArray())
    }

    fun decode(file: ByteArray, password: String): BillBatch {
        require(file.size in 52..MAX_DOCUMENT && file.copyOf(8).contentEquals(magic))
        val plain = cipher(password, file.copyOfRange(8,24), file.copyOfRange(24,36), Cipher.DECRYPT_MODE)
            .doFinal(file, 36, file.size - 36)
        return DataInputStream(plain.inputStream()).use { input ->
            fun optional() = if (input.readBoolean()) input.readUTF() else null
            fun number() = optional()?.toLong()
            fun strings() = buildSet { repeat(input.readUnsignedShort()) { add(input.readUTF()) } }
            val budgets = buildMap {
                repeat(input.readInt().also { require(it in 0..10000) }) {
                    val key = input.readUTF()
                    require(key.matches(budgetKey))
                    put(key, input.readLong().also { require(it > 0) })
                }
            }
            val bills = buildList {
                repeat(input.readInt().also { require(it in 0..100_000) }) {
                    val draft = EntryDraft(input.readUTF(), EntrySource.valueOf(input.readUTF()), input.readUTF(),
                        number(), optional()?.let(Direction::valueOf), input.readUTF(), number(), optional(), strings(),
                        AmountBasis.valueOf(input.readUTF()), Category.valueOf(input.readUTF()), Book.valueOf(input.readUTF()), number())
                    val status = EntryStatus.valueOf(input.readUTF())
                    val created = input.readLong()
                    val observed = number()
                    val edits = EntryEdits(number(), optional()?.let(Direction::valueOf), optional(),
                        optional()?.let(Category::valueOf), number(), optional(), optional(), optional())
                    val row = LedgerEntry(0L, draft, status, created, edits, strings(), observed)
                    require(status == EntryStatus.PENDING || status == EntryStatus.SAVED && row.displayed().draft.complete)
                    add(FileBill(row, strings() + draft.eventKey))
                }
            }
            require(input.read() == -1)
            BillBatch(bills, budgets = budgets, backup = true)
        }
    }
}
