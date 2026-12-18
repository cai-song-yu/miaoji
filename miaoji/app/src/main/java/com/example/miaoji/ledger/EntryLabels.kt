package com.example.miaoji.ledger

import android.content.Context
import com.example.miaoji.diagnostics.AppCatalog
import kotlin.math.roundToInt

internal fun Context.dp(size: Int) = (size * resources.displayMetrics.density).roundToInt()

internal fun walletName(pkg: String): String = when (pkg) {
    PaymentReceipt.ALIPAY -> "支付宝"
    PaymentReceipt.WECHAT -> "微信"
    "cash" -> "现金"
    "other" -> "其他"
    else -> AppCatalog.orderName(pkg) ?: "手动"
}

internal fun bookingMessage(result: Booking): String = when (result) {
    is Booking.Saved -> "记账成功"
    is Booking.Already -> "这笔已记过"
    else -> error("A confirmation requires a committed ledger entry")
}

internal val LedgerEntry.timeLabel: String get() = when {
    edits.bookedAt != null || draft.source == EntrySource.MANUAL -> "记账时间"
    draft.paidAt != null -> "交易时间"
    draft.orderedAt != null -> "下单时间"
    else -> "记录时间"
}

internal val LedgerEntry.title get() = edits.note.orEmpty().ifBlank { draft.merchant }
internal val LedgerEntry.paymentLabel get() = walletName(edits.payment ?: draft.wallet)
internal val incomeTypes = listOf("工资", "兼职", "奖金", "红包", "理财", "报销", "收款", "其他收入")
internal val LedgerEntry.categoryLabel get() = if (draft.direction == Direction.INCOME)
    edits.subcategory?.takeIf { it in incomeTypes } ?: "收入"
else listOfNotNull(draft.category.label,
    edits.subcategory?.takeIf { it in draft.category.subcategories }).joinToString(" / ")

internal fun EntryDraft?.paymentKey(edits: EntryEdits?) =
    edits?.payment ?: this?.wallet?.takeIf { it in PaymentReceipt.wallets } ?: "other"

internal fun LedgerEntry?.annotationChanges(note: String, payment: String, category: Category, child: String, direction: Direction) =
    EntryEdits(
        note = note.trim().takeIf { it != this?.edits?.note.orEmpty() },
        payment = payment.takeIf { this == null || it != draft.paymentKey(edits) },
        category = category.takeIf { it != this?.draft?.category },
        subcategory = child.takeIf { if (direction == Direction.INCOME) it in incomeTypes else it in category.subcategories }.orEmpty()
            .takeIf { it != this?.edits?.subcategory.orEmpty() }
    )
