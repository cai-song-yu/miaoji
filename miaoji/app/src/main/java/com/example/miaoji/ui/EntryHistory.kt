package com.example.miaoji.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.example.miaoji.ledger.*

@Composable
internal fun EntryHistory(
    entries: List<LedgerEntry>, book: Book, month: Int?, category: Category?, hidden: Boolean,
    query: String, setQuery: (String) -> Unit,
    open: (LedgerEntry) -> Unit
) {
    val rows = remember(entries, book, month, category, query) {
        searchEntries(entries, book, month, category, query)
    }
    val focus = LocalFocusManager.current
    val listState = rememberLazyListState()
    LaunchedEffect(query, month, category) { listState.scrollToItem(0) }
    Column(Modifier.fillMaxSize().padding(horizontal = pageInset)) {
        OutlinedTextField(query, setQuery, singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(top = 6.dp).shadow(3.dp, fieldShape)
                .semantics { contentDescription = "查询账单" },
            shape = fieldShape, colors = ledgerFieldColors(),
            placeholder = { Text("备注、分类、支付方式或单号", maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) },
            leadingIcon = { BookIcon(Glyph.Search) },
            trailingIcon = if (query.isEmpty()) null else ({ TextButton(onClick = { setQuery("") }) { Text("清空") } }),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }))
        Caption("${book.label} · ${if (month == null) "全部月份" else "${month / 12} 年 ${month % 12 + 1} 月"} · 共 ${rows.size} 笔",
            Modifier.padding(vertical = 8.dp))
        if (rows.isEmpty()) {
            Column(Modifier.fillMaxWidth().padding(vertical = 28.dp), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                BookIcon(Glyph.Search, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(if (query.isBlank()) "当前范围没有账单" else "没有匹配的账单", style = MaterialTheme.typography.titleSmall)
                Caption(if (query.isBlank()) "可以切换月份或查看其他分类。" else "试试其他关键词，或调整查询范围。")
            }
        } else LedgerGroup {
            LazyColumn(state = listState, contentPadding = PaddingValues(bottom = 4.dp)) {
                itemsIndexed(rows, key = { _, row -> row.id }) { index, row ->
                    EntryLine(row, hidden, includeYear = month == null) { focus.clearFocus(); open(row) }
                    if (index < rows.lastIndex) RowRule(62)
                }
            }
        }
    }
}
