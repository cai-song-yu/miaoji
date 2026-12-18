package com.example.miaoji.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.example.miaoji.ledger.*
import java.util.Locale

@Composable
internal fun CategoryIcon(category: Category) {
    Box(Modifier.size(36.dp).background(category.color().copy(alpha = .13f), RoundedCornerShape(11.dp)),
        contentAlignment = Alignment.Center) {
        BookIcon(category.glyph(), tint = category.color(), sizeDp = 21.dp)
    }
}

@Composable
internal fun CategoryResult(category: Category, child: String, modifier: Modifier = Modifier, expand: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val label = if (child.isBlank()) category.label else "${category.label} · $child"
    Box(modifier.heightIn(min = 44.dp).clip(CircleShape).clickable(
        role = Role.Button, onClickLabel = "修改分类", onClick = expand), contentAlignment = Alignment.Center) {
        Row(Modifier.background(scheme.primaryContainer, CircleShape).padding(horizontal = 14.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(label, style = MaterialTheme.typography.labelLarge, color = scheme.primary)
            BookIcon(Glyph.Down, tint = scheme.primary, sizeDp = 13.dp)
        }
    }
}

@Composable
internal fun CategoryPicker(selected: Category, child: String, choose: (Category, String) -> Unit) {
    Column(Modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Category.entries.chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (category in pair) {
                    val checked = selected == category
                    Row(Modifier.weight(1f).clip(RoundedCornerShape(12.dp))
                        .background(if (checked) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface)
                        .selectable(checked, role = Role.RadioButton) { if (!checked) choose(category, "") }
                        .heightIn(min = 48.dp).padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        BookIcon(category.glyph(), tint = category.color(), sizeDp = 18.dp)
                        Text(category.label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        if (checked) BookIcon(Glyph.Check, tint = MaterialTheme.colorScheme.primary, sizeDp = 14.dp)
                    }
                }
            }
        }
        Subcategories(selected, child) { choose(selected, it) }
    }
}

@Composable
internal fun CategorySummaryRow(category: Category, cents: Long, data: BookMonth, hidden: Boolean, open: () -> Unit) {
    val count = remember(data, category) { data.saved.count { it.draft.direction == Direction.EXPENSE && it.draft.category == category } }
    val share = if (data.expense == 0L) 0.0 else cents.toDouble() / data.expense
    Row(Modifier.fillMaxWidth().clickable(onClick = open).heightIn(min = 72.dp).padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        CategoryIcon(category)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(category.label, style = MaterialTheme.typography.titleSmall)
                Caption("${count} 笔")
            }
            if (!hidden) {
                Box(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant)) {
                    Spacer(Modifier.fillMaxHeight().fillMaxWidth(share.toFloat().coerceIn(0f, 1f)).background(category.color()))
                }
            }
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(currency(cents, hidden), style = MaterialTheme.typography.titleSmall)
            if (!hidden) Caption(String.format(Locale.ROOT, "%.1f%%", share * 100))
        }
        BookIcon(Glyph.Next, tint = MaterialTheme.colorScheme.onSurfaceVariant, sizeDp = 13.dp)
    }
}

@Composable
internal fun CategorySettings(data: BookMonth, hidden: Boolean, open: (Category) -> Unit) {
    val totals = remember(data) { data.categories.toMap() }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = pageInset, end = pageInset, bottom = sectionSpace)) {
        item {
            LedgerSectionTitle("支出分类") { Caption("本月已入账") }
            Caption("点分类查看账单，点账单可调整分类。", Modifier.padding(bottom = 12.dp))
            LedgerGroup {
                val categories = totals.keys + Category.entries
                categories.forEachIndexed { index, category ->
                    if (index > 0) RowRule(60)
                    CategorySummaryRow(category, totals[category] ?: 0L, data, hidden) { open(category) }
                }
            }
        }
    }
}

@Composable
internal fun IncomePicker(selected: String, choose: (String) -> Unit) {
    FlowRow(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        incomeTypes.forEach { label ->
            FilterChip(selected == label, onClick = { choose(if (selected == label) "" else label) },
                label = { Text(label) }, shape = RoundedCornerShape(16.dp))
        }
    }
}
