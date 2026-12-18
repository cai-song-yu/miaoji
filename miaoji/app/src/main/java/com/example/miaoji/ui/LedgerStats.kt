package com.example.miaoji.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import com.example.miaoji.ledger.*
import java.util.Locale
import kotlin.math.PI
import kotlin.math.atan2

@Composable
internal fun StatsPage(
    data: BookMonth, month: Int, hidden: Boolean, chooseMonth: () -> Unit,
    bottomSpace: Dp = sectionSpace,
    selection: MutableState<Category?> = rememberSaveable(month) { mutableStateOf(null) }
) {
    val selected = selection.value?.takeIf { !hidden && data.categories.any { (cat, _) -> cat == it } }
    val now by produceState(System.currentTimeMillis(), month) {
        while (true) {
            value = System.currentTimeMillis()
            val tomorrow = java.util.Calendar.getInstance().apply {
                add(java.util.Calendar.DAY_OF_MONTH, 1)
                set(java.util.Calendar.HOUR_OF_DAY, 0)
                set(java.util.Calendar.MINUTE, 0)
                set(java.util.Calendar.SECOND, 0)
            }
            kotlinx.coroutines.delay((tomorrow.timeInMillis - value).coerceAtLeast(1000))
        }
    }
    val summary = remember(data, month, selected, now) { data.spending(month, selected, now) }
    val select: (Category?) -> Unit = { selection.value = if (selected == it) null else it }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val scale = LocalDensity.current.fontScale
        val stacked = maxWidth < 356.dp || scale > 1.2f || currency(data.expense, hidden).length > 12
        val compact = maxHeight < 380.dp || maxHeight < 300.dp * scale
        val narrow = maxHeight < 540.dp
        // Leave space for the spending summary, including on short displays.
        val limit = (maxHeight - 108.dp).coerceAtLeast(112.dp)
        val compactDiameter = minOf(limit - 14.dp, 158.dp, maxWidth * .36f)
        val scheme = MaterialTheme.colorScheme
        val tint = Brush.verticalGradient(0f to scheme.primaryContainer, .52f to scheme.surface)
        val chart: @Composable () -> Unit = {
            BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                val centered = stacked || data.categories.isEmpty()
                val diameter = if (centered) minOf(maxWidth, 232.dp)
                    else minOf(maxWidth * .59f, maxWidth - 142.dp * scale, 246.dp)
                val external = currency(data.expense, hidden).length > 12 || scale > 1.35f
                val ringSize = minOf(diameter, maxHeight - (if (external) 40.dp * scale else 0.dp)).coerceAtLeast(1.dp)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically) {
                    SpendingRing(data, month, selected, hidden, select, Modifier.size(ringSize))
                    if (!centered) Box(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                        CategoryLegend(data, selected, hidden, select)
                    }
                }
            }
        }
        PinnedLedger(bottomSpace, summary = {
            Column(Modifier.heightIn(max = limit).summaryCard().background(tint)
                .padding(horizontal = 16.dp).padding(top = if (narrow) 4.dp else 12.dp,
                    bottom = if (narrow) 10.dp else 21.dp)) {
                val controls: @Composable () -> Unit = {
                    PeriodButton(month, full = true, prominent = !compact, click = chooseMonth)
                    Box(Modifier.heightIn(min = 44.dp), contentAlignment = Alignment.Center) {
                        Caption("${selected?.label ?: "支出"} ${summary.count} 笔")
                    }
                }
                if (compact) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) { controls() }
                        SpendingRing(data, month, selected, hidden, select,
                            Modifier.size(compactDiameter))
                    }
                } else {
                    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { controls() }
                    Box(Modifier.weight(1f, fill = false).padding(top = if (narrow) 0.dp else 8.dp,
                        bottom = if (narrow) 8.dp else 16.dp)) { chart() }
                    HorizontalDivider(thickness = .5.dp, color = scheme.outlineVariant)
                    Spacer(Modifier.height(if (narrow) 8.dp else 17.dp))
                    MonthFacts(data, hidden)
                }
            }
        }) {
            if (compact || (stacked && data.categories.isNotEmpty())) item {
                LedgerGroup {
                    Column(Modifier.padding(16.dp)) {
                        CategoryLegend(data, selected, hidden, select)
                        if (compact) MonthFacts(data, hidden)
                    }
                }
                RowRule()
            }
            item {
                SpendingCard(summary, month / 12, hidden, narrow)
            }
        }
    }
}

@Composable
private fun SpendingCard(summary: SpendingSummary, year: Int, hidden: Boolean, narrow: Boolean) {
    val scheme = MaterialTheme.colorScheme
    val wash = Brush.verticalGradient(listOf(scheme.primary.copy(alpha = .065f), scheme.surface))
    BoxWithConstraints(Modifier.fillMaxWidth().background(wash).padding(horizontal = 18.dp, vertical = if (narrow) 12.dp else 16.dp)) {
        val scale = LocalDensity.current.fontScale
        val longest = currency(maxOf(summary.total, summary.year, summary.week ?: 0L), hidden).length
        val stacked = scale > 1.45f || maxWidth < maxOf(220, longest * 16 + 24).dp * scale
        Column(verticalArrangement = Arrangement.spacedBy(if (narrow) 10.dp else 15.dp)) {
            if (summary.today != null && summary.week != null) {
                SpendingPair("今日消费", summary.today, "本周消费", summary.week, hidden, stacked, Glyph.Sun, Glyph.Week)
            }
            val current = summary.today != null
            SpendingPair(if (current) "本月消费" else "当月消费", summary.total,
                if (current) "本年消费" else year.toString() + " 年消费", summary.year, hidden, stacked, Glyph.Month, Glyph.Year)
            HorizontalDivider(thickness = .5.dp, color = scheme.outlineVariant)
            SpendingPair("日均消费", summary.average, "单日最高", summary.peak, hidden, stacked)
        }
    }
}

@Composable
private fun SpendingPair(
    left: String, first: Long, right: String, second: Long, hidden: Boolean, stacked: Boolean,
    leftIcon: Glyph? = null, rightIcon: Glyph? = null
) {
    @Composable fun Metric(label: String, amount: Long, icon: Glyph?, modifier: Modifier) {
        Column(modifier.semantics(mergeDescendants = true) {}) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                if (icon != null) BookIcon(icon, tint = MaterialTheme.colorScheme.primary, sizeDp = 16.dp)
                Text(label, fontSize = 13.sp, lineHeight = 18.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            FittedMoney(currency(amount, hidden), if (icon == null) 18.sp else 22.sp,
                Modifier.fillMaxWidth().padding(top = 4.dp), smallSymbol = true)
        }
    }
    FlowRow(maxItemsInEachRow = if (stacked) 1 else 2, horizontalArrangement = Arrangement.spacedBy(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Metric(left, first, leftIcon, Modifier.weight(1f))
        Metric(right, second, rightIcon, Modifier.weight(1f))
    }
}

@Composable
private fun CategoryLegend(data: BookMonth, selected: Category?, hidden: Boolean, open: (Category) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth()) {
        data.categories.forEachIndexed { index, (cat, cents) ->
            Row(Modifier.fillMaxWidth().clickable(enabled = !hidden, role = Role.Button) { open(cat) }.heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Spacer(Modifier.size(9.dp).background(cat.color(), CircleShape))
                Text(cat.label, Modifier.weight(1f), fontSize = 15.sp,
                    fontWeight = if (selected == cat) FontWeight.Bold else FontWeight.Medium)
                Text(if (hidden) "••" else String.format(Locale.ROOT, "%.1f%%",
                    if (data.expense > 0) cents * 100.0 / data.expense else 0.0),
                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                    color = scheme.onSurfaceVariant)
                if (selected == cat) BookIcon(Glyph.Check, tint = scheme.primary, sizeDp = 14.dp)
            }
            if (index < data.categories.lastIndex) RowRule(14)
        }
    }
}

@Composable
private fun SpendingRing(data: BookMonth, month: Int, selected: Category?, hidden: Boolean,
    select: (Category?) -> Unit, modifier: Modifier) {
    val neutral = MaterialTheme.colorScheme.outlineVariant
    val groups = remember(data.categories, data.expense) {
        data.categories.filter { it.second > 0 && data.expense > 0 }.map { (cat, cents) ->
            cat to (360.0 * cents / data.expense).toFloat()
        }
    }
    val inspection = LocalInspectionMode.current
    val reveal = remember(month, groups) { Animatable(if (inspection) 1f else 0f) }
    LaunchedEffect(reveal) { if (!inspection) reveal.animateTo(1f, tween(460)) }
    val sliceColors = groups.map { (cat, _) -> cat.color() }
    val colorStrength = groups.map { (cat, _) ->
        animateFloatAsState(if (selected == null || selected == cat) 1f else .28f, tween(170), label = "扇区强调")
    }
    val label = selected?.label ?: "本月支出"
    val amount = currency(data.categories.firstOrNull { it.first == selected }?.second ?: data.expense, hidden)
    val external = amount.length > 12 || LocalDensity.current.fontScale > 1.35f
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(modifier.semantics(mergeDescendants = true) {
            if (!hidden) customActions = groups.map { (cat, _) ->
                CustomAccessibilityAction(if (cat == selected) "显示整月" else "筛选${cat.label}支出") { select(cat); true }
            }
        }, contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize().pointerInput(groups, hidden, selected) {
                if (hidden || groups.isEmpty()) return@pointerInput
                detectTapGestures { tap ->
                    val delta = tap - Offset(size.width / 2f, size.height / 2f)
                    val radius = minOf(size.width, size.height) / 2f
                    val distance = delta.getDistance() / radius
                    if (distance < .68f) { select(null); return@detectTapGestures }
                    if (distance > 1f) return@detectTapGestures
                    val angle = ((atan2(delta.y, delta.x) * 180 / PI + 450) % 360).toFloat()
                    var end = 0f
                    val slice = groups.firstOrNull { (_, sweep) -> end += sweep; angle < end }
                    select((slice ?: groups.last()).first)
                }
            }) {
                val radius = size.minDimension / 2f
                val stroke = radius * .29f
                val inset = stroke / 2f + 2.dp.toPx()
                val arcSize = Size(size.width - 2 * inset, size.height - 2 * inset)
                if (hidden || groups.isEmpty()) {
                    drawArc(neutral, -90f, 360f, false, Offset(inset, inset), arcSize, style = Stroke(stroke))
                } else {
                    var start = 0f
                    groups.forEachIndexed { index, (_, sweep) ->
                        val gap = if (groups.size == 1) 0f else minOf(2.4f, sweep * .20f)
                        val drawn = minOf(sweep, (360f * reveal.value - start).coerceAtLeast(0f)) - gap
                        if (drawn > 0f) drawArc(sliceColors[index].copy(alpha = colorStrength[index].value),
                            -90f + start + gap / 2, drawn, false, Offset(inset, inset), arcSize, style = Stroke(stroke))
                        start += sweep
                    }
                }
            }
            Column(Modifier.fillMaxWidth(.66f), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(label, fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (!external) FittedMoney(amount, 28.sp, Modifier.fillMaxWidth(), centered = true)
            }
        }
        if (external) FittedMoney(amount, 28.sp, Modifier.fillMaxWidth().padding(top = 4.dp), centered = true)
    }
}
