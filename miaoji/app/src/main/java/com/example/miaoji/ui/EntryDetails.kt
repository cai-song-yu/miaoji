package com.example.miaoji.ui

import android.database.SQLException
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.miaoji.ui.theme.LocalPalette
import com.example.miaoji.diagnostics.formatTime
import com.example.miaoji.ledger.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

private enum class EntryAction { VIEW, EDIT, CATEGORY, DELETE, REPEAT }

@Composable
internal fun EntryDetails(ledger: Ledger, entry: LedgerEntry, hidden: Boolean, close: () -> Unit, notify: (String) -> Unit, editNow: Boolean = false, repeated: (Long) -> Unit = {}) {
    var action by rememberSaveable { mutableStateOf(if (editNow) EntryAction.EDIT else EntryAction.VIEW) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val d = entry.draft
    fun details() { if (!busy) { error = ""; action = EntryAction.VIEW } }
    fun change(remove: Boolean, category: Category = d.category, child: String = "") {
        if (busy) return
        busy = true
        scope.launch(Dispatchers.Main.immediate) {
            try {
                val applied = if (remove) ledger.delete(entry) else ledger.edit(entry, EntryEdits(category = category, subcategory = child))
                if (!applied) { notify("账单状态已变化，请重新查看"); close() }
                else if (remove) { notify("账单已删除"); close() }
                else { notify("分类已修改"); action = EntryAction.VIEW }
            } catch (_: SQLException) { error = "操作失败，请重试。" }
            finally { busy = false }
        }
    }
    when (action) {
        EntryAction.CATEGORY -> {
            var choice by rememberSaveable(d.category) { mutableStateOf(d.category) }
            var child by rememberSaveable(d.category) { mutableStateOf(entry.edits.subcategory.orEmpty()) }
            LedgerSheet("修改分类", ::details, closeLabel = "取消", enabled = !busy,
                footer = { SheetButton("保存分类", { change(false, choice, child) }, enabled = !busy) }) {
                if (d.direction == Direction.INCOME) IncomePicker(child) { if (!busy) child = it }
                else CategoryPicker(choice, child) { next, sub -> if (!busy) { choice = next; child = sub } }
                if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
            }
        }
        EntryAction.DELETE -> LedgerSheet("删除这笔账单？", ::details, closeLabel = "取消", enabled = !busy,
            footer = { SheetButton("确认删除", { change(true) }, enabled = !busy, destructive = true) }) {
            ReceiptHeader(entry, hidden)
            Caption(if (d.source == EntrySource.MANUAL) "删除后，这笔账单将从明细和统计中移除。"
                else "删除后，这笔账单将从账本移除。再次识别同一凭证时会提示已删除。")
            if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
        }
        EntryAction.VIEW -> LedgerSheet("账单详情", close, footer = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TextButton(onClick = { action = EntryAction.DELETE }, contentPadding = PaddingValues(horizontal = 3.dp)) {
                    Text("删除账单", color = MaterialTheme.colorScheme.error)
                }
                TextButton(onClick = { action = EntryAction.EDIT }, contentPadding = PaddingValues(horizontal = 3.dp)) {
                    Text("修改账单")
                }
                SheetButton("再记一笔", { action = EntryAction.REPEAT }, Modifier.weight(1f))
            }
        }) {
            ReceiptHeader(entry, hidden)
            LedgerGroup {
                ReceiptField(entry.timeLabel, formatTime(entry.date()))
                if (entry.edits.bookedAt != null && d.source != EntrySource.MANUAL) {
                    val original = d.paidAt ?: d.orderedAt
                    if (original != null) {
                        RowRule()
                        ReceiptField(if (d.paidAt != null) "原交易时间" else "原下单时间", formatTime(original))
                    }
                }
                RowRule()
                ReceiptField("账本", d.book.label)
                RowRule()
                if (!entry.edits.note.isNullOrBlank() && d.merchant.isNotBlank()) {
                    ReceiptField("交易对方", d.merchant)
                    RowRule()
                }
                if (entry.edits.payment != null) {
                    ReceiptField("支付方式", entry.paymentLabel)
                    RowRule()
                }
                ReceiptField("来源", listOf(walletName(d.wallet), d.sourceLabel).distinct().joinToString(" · "))
                if (d.direction != null) {
                    RowRule()
                    val glyph = entry.glyph()
                    Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { action = EntryAction.CATEGORY }
                        .heightIn(min = 48.dp).padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        Caption("分类", Modifier.weight(1f))
                        BookIcon(glyph, tint = entry.iconTint(glyph), sizeDp = if (glyph == Glyph.Income) 22.dp else 17.dp)
                        Text("修改分类 · " + entry.categoryLabel, style = MaterialTheme.typography.bodyMedium)
                        BookIcon(Glyph.Next, tint = MaterialTheme.colorScheme.onSurfaceVariant, sizeDp = 12.dp)
                    }
                }
            }
            if (entry.edits.cents != null) Caption("金额已手动修改")
            else if (d.basis == AmountBasis.DEAL) Caption("金额来自订单成交价，关联支付凭证后按实付更新。")

            val references = d.identities.sorted().map { token ->
                val issuer = token.substringBefore('/')
                (walletName(issuer) + if (issuer in PaymentReceipt.wallets) "交易号" else "订单号") to token.substringAfter('/')
            }
            val extraRefs = entry.merchantRefs - references.map { it.second }.toSet()
            val evidence = references + extraRefs.sorted().map { "商户订单号" to it }
            if (evidence.isNotEmpty()) {
                Text("交易凭证", Modifier.padding(start = 4.dp, top = 3.dp),
                    style = MaterialTheme.typography.titleSmall)
                LedgerGroup {
                    evidence.forEachIndexed { index, (label, value) ->
                        if (index > 0) RowRule()
                        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Caption(label)
                            SelectionContainer {
                                Text(value, style = MaterialTheme.typography.bodyMedium.copy(
                                    fontFeatureSettings = "tnum", letterSpacing = .35.sp))
                            }
                        }
                    }
                }
            }
        }
        EntryAction.REPEAT -> EntryForm(ledger, d.book, hidden, ::details, repeatOf = entry) { message, date ->
            notify(message)
            close()
            repeated(date)
        }
        EntryAction.EDIT -> EntryForm(ledger, d.book, hidden, ::details, entry = entry) { message, _ -> notify(message); close() }
    }
}

@Composable
private fun ReceiptField(label: String, value: String) {
    Row(Modifier.fillMaxWidth().heightIn(min = 46.dp).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Caption(label)
        Text(value, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.End)
    }
}

@Composable
private fun ReceiptHeader(entry: LedgerEntry, hidden: Boolean) {
    val d = entry.draft
    val amount = d.cents?.let { currency(it, hidden) } ?: "金额待补"
    Box(Modifier.fillMaxWidth().clip(panelShape)) {
        Spacer(Modifier.matchParentSize().background(LocalPalette.current.receipt))
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(d.direction?.label ?: "交易金额", Modifier.weight(1f),
                    style = MaterialTheme.typography.labelLarge, color = Color.White.copy(alpha = .86f))
                Row(Modifier.background(Color.Black.copy(alpha = .24f), CircleShape)
                    .padding(horizontal = 9.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    BookIcon(Glyph.Check, tint = Color.White, sizeDp = 13.dp)
                    Text("已入账", style = MaterialTheme.typography.bodySmall, color = Color.White)
                }
            }
            FittedMoney(amount, 39.sp, Modifier.fillMaxWidth(), color = entry.amountColor(hidden, Color.White), smallSymbol = true)
            if (entry.title.isNotBlank()) Text(entry.title, style = MaterialTheme.typography.titleSmall, color = Color.White)
        }
    }
}
