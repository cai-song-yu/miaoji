package com.example.miaoji.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import com.example.miaoji.ledger.*
import com.example.miaoji.ui.theme.mintTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

@Composable
internal fun Category.color() = color(mintTheme)

internal fun Category.color(mint: Boolean) = Color(when (this) {
    Category.FOOD -> if (mint) 0xFF74DEBD else 0xFF387DF2
    Category.EDUCATION -> if (mint) 0xFFB6A3DC else 0xFF966ACA
    Category.SHOPPING -> if (mint) 0xFFE0BA76 else 0xFFE98D58
    Category.TRANSPORT -> if (mint) 0xFFE7A680 else 0xFF28A593
    Category.HOUSING -> if (mint) 0xFF6EB7DA else 0xFFC8973D
    Category.VIDEO -> if (mint) 0xFFDB95AE else 0xFFD46B92
    Category.HEALTH -> if (mint) 0xFFEC888B else 0xFFDA525C
    Category.TRAVEL -> if (mint) 0xFF8A9FDD else 0xFF397CCA
    Category.SPORT -> if (mint) 0xFF89CB93 else 0xFF248D81
    Category.PET -> if (mint) 0xFFD6BC91 else 0xFFC8802B
    Category.SOCIAL -> if (mint) 0xFFD58E7B else 0xFFD34C7D
    Category.COMMUNICATION -> if (mint) 0xFFAFA5E4 else 0xFF7458BC
    Category.OTHER -> if (mint) 0xFF93A7AC else 0xFF8997AD
})

internal fun Category.glyph() = when (this) {
    Category.EDUCATION -> Glyph.Education
    Category.HOUSING -> Glyph.Home
    Category.FOOD -> Glyph.Food
    Category.SHOPPING -> Glyph.Shopping
    Category.TRANSPORT -> Glyph.Transit
    Category.VIDEO -> Glyph.Video
    Category.HEALTH -> Glyph.Health
    Category.TRAVEL -> Glyph.Travel
    Category.SPORT -> Glyph.Sport
    Category.PET -> Glyph.Pet
    Category.SOCIAL -> Glyph.Gift
    Category.COMMUNICATION -> Glyph.Phone
    Category.OTHER -> Glyph.Tag
}

internal fun LedgerEntry.glyph() = if (draft.direction != Direction.INCOME) draft.category.glyph() else when (edits.subcategory) {
    "兼职" -> Glyph.SideJob
    "奖金" -> Glyph.Bonus
    "红包" -> Glyph.Packet
    "理财" -> Glyph.Invest
    "报销" -> Glyph.Claim
    else -> Glyph.Income
}

@Composable
internal fun LedgerEntry.iconTint(glyph: Glyph): Color = when {
    draft.direction != Direction.INCOME -> draft.category.color()
    glyph == Glyph.Packet -> MaterialTheme.colorScheme.error
    glyph == Glyph.Bonus -> if (mintTheme) Color(0xFFFFCE70) else Color(0xFFBA770A)
    mintTheme -> MaterialTheme.colorScheme.primary
    else -> Color(0xFF278873)
}

internal fun LedgerEntry.amountColor(hidden: Boolean, normal: Color): Color = when {
    hidden || draft.cents == null || categoryLabel != "工资" -> normal
    normal.luminance() > .5f -> Color(0xFF71E7AD)
    else -> Color(0xFF008451)
}

internal fun currency(cents: Long, hidden: Boolean) =
    if (hidden) "••••" else "¥" + moneyLabel(cents, false)

@Composable
internal fun Caption(value: String, modifier: Modifier = Modifier) =
    Text(value, modifier, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
internal fun HistoryButton(label: String, open: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Box(Modifier.clip(CircleShape).clickable(role = Role.Button, onClick = open)
        .heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
        Row(Modifier.background(scheme.primaryContainer, CircleShape)
            .padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
            BookIcon(Glyph.List, sizeDp = 15.dp, tint = scheme.primary)
            Text(label, style = MaterialTheme.typography.labelLarge, fontSize = 13.sp, color = scheme.primary)
        }
    }
}

@Composable
internal fun PeriodButton(month: Int, full: Boolean = false, prominent: Boolean = false, click: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Box(Modifier.clip(CircleShape).clickable(role = Role.Button, onClick = click).heightIn(min = 48.dp),
        contentAlignment = Alignment.Center) {
        Row(Modifier.background(if (prominent) Color.Transparent else scheme.surface, CircleShape)
            .padding(horizontal = if (prominent) 4.dp else 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Text((if (full) "${month / 12} 年 " else "") + "${month % 12 + 1} 月",
                fontSize = if (prominent) 19.sp else 14.sp, color = scheme.onSurface,
                fontWeight = if (prominent) FontWeight.SemiBold else FontWeight.Medium)
            BookIcon(Glyph.Down, tint = scheme.onSurfaceVariant, sizeDp = 13.dp)
        }
    }
}

@Composable
internal fun MonthFacts(data: BookMonth, hidden: Boolean) {
    val label = MaterialTheme.colorScheme.onSurfaceVariant
    val ink = MaterialTheme.colorScheme.onSurface
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        for ((index, fact) in listOf("本月收入" to data.income, "本月结余" to data.income - data.expense).withIndex()) {
            if (index == 1) Spacer(Modifier.width(1.dp).height(36.dp).background(label.copy(alpha = .26f)))
            Column(Modifier.weight(1f).padding(start = if (index == 0) 0.dp else 18.dp, end = 4.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(fact.first, fontSize = 14.sp, lineHeight = 20.sp, color = label)
                FittedMoney(currency(fact.second, hidden), 23.sp, Modifier.fillMaxWidth(), color = ink, smallSymbol = true)
            }
        }
    }
}

@Composable
internal fun RowRule(inset: Int = 16) = HorizontalDivider(
    Modifier.padding(start = inset.dp), thickness = .5.dp, color = MaterialTheme.colorScheme.outlineVariant)

@Composable
private fun BudgetLine(budget: Long, expense: Long, hidden: Boolean, edit: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().clickable(onClick = edit).heightIn(min = 56.dp)
        .padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.Center) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            BookIcon(Glyph.Budget, tint = scheme.primary, sizeDp = 17.dp)
            Text(if (budget == 0L) "月度预算" else if (expense > budget) "超出预算" else "预算剩余",
                Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, fontSize = 15.sp)
            Text(if (budget == 0L) "设置预算" else currency(abs(budget - expense), hidden),
                style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"))
            BookIcon(Glyph.Next, tint = scheme.onSurfaceVariant, sizeDp = 12.dp)
        }
        if (budget > 0L && !hidden) {
            Spacer(Modifier.height(9.dp))
            LinearProgressIndicator(progress = { (expense.toFloat() / budget).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(4.dp).clip(CircleShape),
                color = if (expense > budget) scheme.error else scheme.primary,
                trackColor = scheme.primaryContainer, gapSize = 0.dp, drawStopIndicator = {})
        }
    }
}

@Composable
internal fun DetailsPage(data: BookMonth, month: Int, hidden: Boolean, budget: Long,
    chooseMonth: () -> Unit, editBudget: () -> Unit, history: () -> Unit,
    entry: (LedgerEntry) -> Unit, bottomSpace: Dp = sectionSpace) {
    val days = remember(data.saved) {
        val format = SimpleDateFormat("M 月 d 日", Locale.CHINA)
        data.saved.take(8).groupBy { format.format(Date(it.date())) }.entries.toList()
    }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = pageInset, end = pageInset, top = 6.dp, bottom = bottomSpace)
    ) {
        item { MonthCard(data, month, hidden, chooseMonth) }
        item {
            LedgerGroup(Modifier.padding(top = 10.dp)) {
                BudgetLine(budget, data.expense, hidden, editBudget)
            }
        }
        item {
            Row(Modifier.fillMaxWidth().padding(start = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                val day = days.firstOrNull()?.key
                if (day == null) Spacer(Modifier.weight(1f))
                else Caption(day, Modifier.weight(1f).semantics { heading() })
                HistoryButton("全部明细", history)
            }
        }
        if (days.isEmpty()) item {
            LedgerGroup {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("本月还没有账目", style = MaterialTheme.typography.titleSmall)
                    Caption("点「记一笔」添加第一条记录。")
                }
            }
        }
        items(days.size) { index ->
            val (day, rows) = days[index]
            if (index > 0) {
                Caption(day, Modifier.padding(start = 5.dp, top = 18.dp, bottom = 9.dp).semantics { heading() })
            }
            LedgerGroup {
                rows.forEachIndexed { i, row ->
                    if (i > 0) RowRule(64)
                    EntryLine(row, hidden, timeOnly = true) { entry(row) }
                }
            }
        }
    }
}

@Composable
internal fun EntryLine(row: LedgerEntry, hidden: Boolean, includeYear: Boolean = false,
    timeOnly: Boolean = false, click: () -> Unit) {
    val d = row.draft
    val date = remember(row, includeYear, timeOnly) {
        val pattern = when { includeYear -> "yyyy年M月d日 HH:mm"; timeOnly -> "HH:mm"; else -> "M月d日 HH:mm" }
        SimpleDateFormat(pattern, Locale.CHINA).format(Date(row.date()))
    }
    val income = d.direction == Direction.INCOME
    val category = row.categoryLabel
    val merchant = row.title.ifBlank { category }
    val subtitle = listOfNotNull(category, row.paymentLabel.takeUnless { it == "手动" }, date).joinToString(" · ")
    val glyph = row.glyph()
    val tint = row.iconTint(glyph)
    val amount = if (hidden) "••••" else d.cents?.let {
        (if (income) "+" else if (d.direction == Direction.EXPENSE) "−" else "") + moneyLabel(it, false)
    } ?: "金额待补"
    BoxWithConstraints(Modifier.fillMaxWidth().clickable(onClick = click).padding(horizontal = 14.dp)) {
        val stacked = LocalDensity.current.fontScale > 1.35f || maxWidth < 228.dp || amount.length > 13
        val amountStyle = MaterialTheme.typography.titleSmall.copy(
            color = row.amountColor(hidden, LocalContentColor.current), fontFeatureSettings = "tnum"
        )
        Row(Modifier.fillMaxWidth().heightIn(min = 62.dp).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(38.dp).background(tint.copy(alpha = .13f), RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center) {
                BookIcon(glyph, tint = tint, sizeDp = if (glyph == Glyph.Income) 25.dp else 20.dp)
            }
            Column(Modifier.weight(1f).padding(start = 12.dp, end = 5.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(merchant, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Caption(subtitle)
                if (stacked) Text(amount, style = amountStyle)
            }
            if (!stacked) Text(amount, style = amountStyle)
        }
    }
}
