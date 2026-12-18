package com.example.miaoji.ui

import kotlinx.coroutines.flow.first
import android.content.Context
import android.content.SharedPreferences
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.example.miaoji.diagnostics.DiagnosticPermissions
import com.example.miaoji.diagnostics.DiagnosticsRepository
import com.example.miaoji.ledger.*
import com.example.miaoji.ui.theme.*

internal enum class MainTab(val title: String, val icon: Glyph) {
    DETAILS("明细", Glyph.Detail), STATS("统计", Glyph.Stats), SETTINGS("设置", Glyph.Settings)
}
private enum class Section { HOME, HISTORY, CATEGORIES, AUTO, DIAGNOSIS, FILES }
private enum class DialogPage { BOOK, APPEARANCE, MONTH, BUDGET, ABOUT }

@Composable
internal fun BookApp(
    repository: DiagnosticsRepository, permissions: DiagnosticPermissions, openLedgerRequest: Int,
    ledger: Ledger = Ledger.get(LocalContext.current),
    prefs: SharedPreferences = LocalContext.current.getSharedPreferences("book_appearance", Context.MODE_PRIVATE),
    requestedEntry: Long = 0L
) {
    val context = LocalContext.current
    val version = remember(context) { context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty() }
    val entries by ledger.entries.collectAsState(initial = emptyList())
    val book by ledger.currentBook.collectAsState()
    val diag by repository.state.collectAsState()
    val options by ledger.options.collectAsState()
    var palette by remember { mutableStateOf(prefs.bookPalette) }
    var night by remember { mutableStateOf(prefs.bookNight) }
    var hidden by remember { mutableStateOf(prefs.getBoolean("hideAmounts", false)) }
    var tab by rememberSaveable { mutableStateOf(MainTab.DETAILS) }
    var section by rememberSaveable { mutableStateOf(Section.HOME) }
    var dialog by rememberSaveable { mutableStateOf<DialogPage?>(null) }
    var month by rememberSaveable { mutableIntStateOf(monthOf(System.currentTimeMillis())) }
    val chartSelection = rememberSaveable(book, month) { mutableStateOf<Category?>(null) }
    var filter by rememberSaveable { mutableStateOf<Category?>(null) }
    var historyFrom by rememberSaveable { mutableStateOf(Section.HOME) }
    var allMonths by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var adding by rememberSaveable { mutableStateOf(false) }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var editTarget by rememberSaveable { mutableStateOf<String?>(null) }
    val prompts by ledger.unfinishedPrompts.collectAsState()
    val outstanding = remember(prompts, entries, book) {
        if (prompts.isEmpty()) emptyList() else entries.filter {
            it.draft.book == book && it.status == EntryStatus.SAVED && it.draft.eventKey in prompts
        }
    }
    val active = selected?.let { key -> entries.firstOrNull { it.status == EntryStatus.SAVED && it.draft.eventKey == key } }
    val data = remember(entries, book, month) { BookMonth.of(entries, book, month) }
    val budgetKey = "budget_${book.name}_$month"
    var budget by remember(budgetKey) { mutableLongStateOf(prefs.getLong(budgetKey, 0L)) }
    val changeTab: (MainTab) -> Unit = { tab = it; section = Section.HOME; selected = null; adding = false }
    fun history(category: Category? = null, acrossMonths: Boolean = false) {
        historyFrom = section
        filter = category
        allMonths = acrossMonths
        query = ""
        section = Section.HISTORY
    }
    fun back() { section = if (section == Section.HISTORY) historyFrom else Section.HOME }
    fun openEntry(row: LedgerEntry) { selected = row.draft.eventKey }
    fun notify(message: String) { Toast.makeText(context, message, Toast.LENGTH_SHORT).show() }
    fun annotate(row: LedgerEntry) {
        if (row.draft.book != ledger.currentBook.value) ledger.switchBook(row.draft.book)
        month = monthOf(row.date())
        editTarget = row.draft.eventKey
        openEntry(row)
    }
    var handledRequest by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(openLedgerRequest) {
        if (openLedgerRequest > handledRequest) {
            handledRequest = openLedgerRequest
            changeTab(MainTab.DETAILS); dialog = null
            if (requestedEntry > 0) {
                val row = ledger.entries.first().firstOrNull { it.id == requestedEntry && it.status == EntryStatus.SAVED }
                if (row != null) annotate(row) else notify("这笔账单已不存在")
            }
        }
    }
    BackHandler(section != Section.HOME || tab != MainTab.DETAILS) {
        if (section != Section.HOME) back() else changeTab(MainTab.DETAILS)
    }
    MiaojiTheme(palette, night) {
        val backgroundSemantics = if (dialog != null || adding || active != null) Modifier.clearAndSetSemantics {} else Modifier
        Surface(Modifier.fillMaxSize().then(backgroundSemantics), color = MaterialTheme.colorScheme.background) {
            if (section == Section.DIAGNOSIS) {
                DiagnosticApp(repository, permissions, ::back)
            } else Column(Modifier.fillMaxSize().safeDrawingPadding().wrapContentWidth(Alignment.CenterHorizontally)
                .widthIn(max = 720.dp).fillMaxWidth()) {
                if (section == Section.HOME) {
                    BrandHeader(book, { dialog = DialogPage.BOOK }, { history(acrossMonths = true) })
                    if (tab == MainTab.DETAILS && outstanding.isNotEmpty() && options.promptAfterBooking) {
                        val row = outstanding.first()
                        Row(Modifier.fillMaxWidth().padding(horizontal = pageInset), verticalAlignment = Alignment.CenterVertically) {
                            TextButton({ annotate(row) }, Modifier.weight(1f)) { Text("${outstanding.size} 笔已入账 · 补充分类和备注") }
                            TextButton({ ledger.prompt(row, false) }) { Text("跳过这笔") }
                        }
                    }
                    if (options.automatic && (!diag.accessibilityConnected || !diag.notificationConnected)) {
                        val missing = buildList {
                            if (!diag.accessibilityConnected) add("付款页面" + if (permissions.accessibility) "待连接" else "未授权")
                            if (!diag.notificationConnected) add("支付通知" + if (permissions.notifications) "待连接" else "未授权")
                        }
                        TextButton(onClick = { section = Section.AUTO }, modifier = Modifier.fillMaxWidth()) {
                            Text(missing.joinToString(" · ") + "　查看")
                        }
                    }
                } else Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = ::back) { BookIcon(Glyph.Back, "返回") }
                    Text(when (section) {
                        Section.FILES -> "账单与备份"
                        Section.AUTO -> "自动记账"
                        Section.CATEGORIES -> "分类设置"
                        else -> filter?.let { it.label + "明细" } ?: "账单查询"
                    }, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    if (section == Section.HISTORY && allMonths) {
                        TextButton(onClick = { dialog = DialogPage.MONTH }) { Text("全部月份"); BookIcon(Glyph.Down, sizeDp = 14.dp) }
                    } else if (section == Section.HISTORY || section == Section.CATEGORIES) {
                        PeriodButton(month, full = true) { dialog = DialogPage.MONTH }
                    }
                }
                Scaffold(
                    modifier = Modifier.weight(1f), containerColor = MaterialTheme.colorScheme.background,
                    contentWindowInsets = WindowInsets(0, 0, 0, 0),
                    bottomBar = {
                        BookNavigation(tab, changeTab, manual = if (section == Section.HOME) ({ adding = true }) else null)
                    }
                ) { insets ->
                    val bottomSpace = 10.dp
                    Box(Modifier.fillMaxSize().padding(insets)) {
                        when (section) {
                            Section.FILES -> BillFiles(ledger, prefs, book, hidden,
                                refreshBudget = { budget = prefs.getLong(budgetKey, 0L) },
                                view = { history(acrossMonths = true) })
                            Section.AUTO -> AutoSettings(diag, permissions) { section = Section.DIAGNOSIS }
                            Section.HISTORY -> EntryHistory(entries, book, month.takeUnless { allMonths }, filter, hidden,
                                query, { query = it }, ::openEntry)
                            Section.CATEGORIES -> CategorySettings(data, hidden) { history(category = it) }
                            Section.HOME -> when (tab) {
                                MainTab.DETAILS -> DetailsPage(data, month, hidden, budget, { dialog = DialogPage.MONTH },
                                    { dialog = DialogPage.BUDGET }, { history() },
                                    ::openEntry, bottomSpace)
                                MainTab.STATS -> key(book, month) {
                                    StatsPage(data, month, hidden, { dialog = DialogPage.MONTH }, bottomSpace, chartSelection)
                                }
                                MainTab.SETTINGS -> BookSettings(palette, night, hidden, budget, options.automatic, version,
                                    setHidden = { hidden = it; prefs.edit().putBoolean("hideAmounts", it).apply() },
                                    appearance = { dialog = DialogPage.APPEARANCE }, auto = { section = Section.AUTO },
                                    editBudget = { dialog = DialogPage.BUDGET }, categories = { section = Section.CATEGORIES },
                                    diagnosis = { section = Section.DIAGNOSIS }, about = { dialog = DialogPage.ABOUT },
                                    files = { section = Section.FILES }, memory = options.rememberCategories,
                                    setMemory = { ledger.options(options.copy(rememberCategories = it)) }, bottomSpace = bottomSpace)
                            }
                            Section.DIAGNOSIS -> Unit
                        }
                    }
                }
            }
        }
        when (dialog) {
            DialogPage.APPEARANCE -> LedgerSheet("主题与外观", { dialog = null }, iconClose = true) {
                Text("配色", style = MaterialTheme.typography.titleSmall)
                LedgerGroup {
                    Palette.entries.forEach { item ->
                        if (item != Palette.entries.first()) RowRule()
                        Choice(item.label, palette == item, item.artwork) {
                            palette = item
                            prefs.edit().putString("palette", item.name).apply()
                        }
                    }
                }
                if (palette != Palette.MINT) {
                    Text("明暗模式", style = MaterialTheme.typography.titleSmall)
                    LedgerGroup {
                        Night.entries.forEach { item ->
                            if (item != Night.entries.first()) RowRule()
                            Choice(item.label, night == item) {
                                night = item
                                prefs.edit().putString("night", item.name).apply()
                            }
                        }
                    }
                }
            }
            DialogPage.BOOK -> LedgerSheet("切换账本", { dialog = null }) {
                LedgerGroup { Book.entries.forEach { Choice(it.label, it == book) { ledger.switchBook(it); dialog = null } } }
            }
            DialogPage.MONTH -> MonthPicker(month, { month = it; allMonths = false; dialog = null }, { dialog = null },
                if (section == Section.HISTORY) ({ allMonths = true; dialog = null }) else null)
            DialogPage.BUDGET -> key(budgetKey) {
                BudgetSheet(budget, { dialog = null }) { value ->
                    budget = value
                    prefs.edit().putLong(budgetKey, value).apply()
                    dialog = null
                }
            }
            DialogPage.ABOUT -> LedgerSheet("关于喵计", { dialog = null }) {
                LedgerGroup {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        BrandTile(48.dp)
                        Column {
                            Text("喵计", style = MaterialTheme.typography.titleMedium)
                            Caption("版本 $version · 本机自动记账")
                        }
                    }
                }
            }
            null -> Unit
        }
        if (adding) EntryForm(ledger, book, hidden, { adding = false }) { message, date ->
            adding = false
            month = monthOf(date)
            notify(message)
        }
        if (active != null) key(active.draft.eventKey) { EntryDetails(ledger, active, hidden, { selected = null; editTarget = null }, ::notify, editTarget == active.draft.eventKey) { date ->
            month = monthOf(date)
            changeTab(MainTab.DETAILS)
        } }
    }
}

@Composable
private fun Choice(label: String, checked: Boolean, artwork: Int? = null, select: () -> Unit) {
    Row(Modifier.fillMaxWidth().selectable(checked, role = Role.RadioButton, onClick = select)
        .heightIn(min = 50.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        if (artwork != null) {
            CardBackground(artwork, Modifier.size(58.dp, 31.dp).clip(RoundedCornerShape(6.dp)))
            Spacer(Modifier.width(12.dp))
        }
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        if (checked) BookIcon(Glyph.Check, tint = MaterialTheme.colorScheme.primary, sizeDp = 18.dp)
    }
}

@Composable
private fun MonthPicker(current: Int, pick: (Int) -> Unit, dismiss: () -> Unit, all: (() -> Unit)? = null) {
    var year by rememberSaveable { mutableIntStateOf(current / 12) }
    val scheme = MaterialTheme.colorScheme
    LedgerSheet("选择月份", dismiss, closeLabel = "取消",
        footer = { SheetButton("本月", { pick(monthOf(System.currentTimeMillis())) }) }) {
        LedgerGroup {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
                IconButton(onClick = { year-- }, enabled = year > 1900) { BookIcon(Glyph.Back, "上一年") }
                Text("${year} 年", style = MaterialTheme.typography.titleSmall)
                IconButton(onClick = { year++ }, enabled = year < 2200) { BookIcon(Glyph.Next, "下一年") }
            }
            RowRule(0)
            Column(Modifier.fillMaxWidth().padding(6.dp)) {
                for (row in 0..3) Row(Modifier.fillMaxWidth()) {
                    for (col in 0..2) {
                        val month = year * 12 + row * 3 + col
                        val active = month == current
                        TextButton(onClick = { pick(month) }, modifier = Modifier.weight(1f), shape = fieldShape,
                            colors = ButtonDefaults.textButtonColors(
                                containerColor = if (active) scheme.primaryContainer else Color.Transparent,
                                contentColor = if (active) scheme.primary else scheme.onSurface)) {
                            Text("${month % 12 + 1} 月")
                        }
                    }
                }
            }
        }
        if (all != null) TextButton(onClick = all, modifier = Modifier.fillMaxWidth()) { Text("全部月份") }
    }
}
