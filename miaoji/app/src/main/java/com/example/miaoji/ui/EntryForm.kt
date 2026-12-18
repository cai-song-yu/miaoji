package com.example.miaoji.ui

import android.database.SQLException
import android.graphics.drawable.GradientDrawable
import android.view.WindowManager
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.*
import com.example.miaoji.ledger.*
import kotlinx.coroutines.flow.MutableSharedFlow
import java.util.Calendar
import java.util.TimeZone
import java.util.UUID

@Composable
internal fun rememberedCategory(ledger: Ledger, book: Book, flow: Direction?, note: String,
    merchant: String, enabled: Boolean): EntryEdits? {
    if (!enabled || flow == null || (note.isBlank() && merchant.isBlank())) return null
    // Reset immediately on a changed key. A late lookup must never replace a tap.
    return key(book, flow, note, merchant) {
        val match by produceState<EntryEdits?>(null) {
            if (note.isNotBlank()) kotlinx.coroutines.delay(140)
            value = try { ledger.recall(book, flow, note, merchant) } catch (_: SQLException) { null }
        }
        match
    }
}

// The in-app host needs no overlay permission. Only the window and completion callback differ.
@Composable
internal fun EntryForm(
    ledger: Ledger, book: Book, hidden: Boolean, cancel: () -> Unit,
    entry: LedgerEntry? = null, repeatOf: LedgerEntry? = null, committed: (String, Long) -> Unit
) {
    val key = rememberSaveable { UUID.randomUUID().toString() }
    val original = repeatOf?.draft
    fun create() = QuickEdit(entry?.draft ?: EntryDraft(eventKey = key, book = book,
        cents = original?.cents, direction = original?.direction, category = original?.category ?: Category.OTHER,
        merchant = original?.merchant.orEmpty()), entry, editing = entry != null, repeatOf = repeatOf)
    val edit = rememberSaveable(saver = listSaver<QuickEdit, Any>(
        save = { listOf(it.amount, it.direction, it.note, it.payment, it.category, it.child,
            it.changes, it.date, it.merchant) },
        restore = { fields -> create().apply {
            amount = fields[0] as String
            direction = fields[1] as Direction
            note = fields[2] as String
            payment = fields[3] as String
            category = fields[4] as Category
            child = fields[5] as String
            changes = fields[6] as Int
            date = fields[7] as Long
            merchant = fields[8] as String
        } }
    )) { create() }
    val back = remember { MutableSharedFlow<Unit>(extraBufferCapacity = 1) }
    Dialog(onDismissRequest = { back.tryEmit(Unit) }, properties = DialogProperties(
        usePlatformDefaultWidth = false, securePolicy = SecureFlagPolicy.SecureOn)) {
        val view = LocalView.current
        var blur by remember { mutableStateOf(false) }
        DisposableEffect(view) {
            val window = (view.parent as DialogWindowProvider).window
            val context = view.context
            window.setLayout(minOf(context.dp(354), (context.resources.displayMetrics.widthPixels - context.dp(24))
                .coerceAtLeast(1)), WindowManager.LayoutParams.WRAP_CONTENT)
            window.setDimAmount(.16f)
            window.setBackgroundDrawable(GradientDrawable().apply {
                cornerRadius = context.dp(28).toFloat()
                setColor(android.graphics.Color.TRANSPARENT)
            })
            val stop = window.observeGlass { blur = it }
            onDispose { stop() }
        }
        QuickEntry(ledger, edit, hidden, back, blur) { success ->
            if (success) committed(if (entry == null) "记账成功" else "账单已修改", edit.date)
            else cancel()
        }
    }
}

// Keep the picker in the existing secure window, including when hosted over a payment app.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun EntryMetadata(edit: QuickEdit, panel: Prompt, close: () -> Unit) {
    val local = remember { Calendar.getInstance().apply { timeInMillis = edit.date } }
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        val title = when (panel) {
            Prompt.MERCHANT -> "商户名称"
            Prompt.DAY -> "选择日期"
            else -> "选择时间"
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            TextButton(onClick = close) { Text("取消") }
        }
        val action = Modifier.fillMaxWidth().padding(horizontal = 18.dp).heightIn(min = 48.dp)
        when (panel) {
            Prompt.MERCHANT -> {
                var value by rememberSaveable { mutableStateOf(edit.merchant) }
                OutlinedTextField(value, { if (it.length <= 100) value = it },
                    Modifier.fillMaxWidth().padding(18.dp), singleLine = true, label = { Text("交易对方") },
                    shape = fieldShape, colors = ledgerFieldColors())
                Button({ edit.merchant = value.trim(); close() }, action) { Text("确认商户") }
            }
            Prompt.DAY -> {
                val year = local.get(Calendar.YEAR)
                // Convert the civil day only. The picker uses midnight UTC.
                val utc = remember { Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
                    clear()
                    set(year, local.get(Calendar.MONTH), local.get(Calendar.DAY_OF_MONTH))
                } }
                val state = rememberDatePickerState(initialSelectedDateMillis = utc.timeInMillis,
                    yearRange = minOf(1900, year)..maxOf(2200, year))
                DatePicker(state, title = null, headline = null, showModeToggle = false,
                    colors = DatePickerDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent))
                Button({
                    utc.timeInMillis = requireNotNull(state.selectedDateMillis)
                    local.set(utc.get(Calendar.YEAR), utc.get(Calendar.MONTH), utc.get(Calendar.DAY_OF_MONTH))
                    edit.date = local.timeInMillis
                    close()
                }, action, enabled = state.selectedDateMillis != null) { Text("使用日期") }
            }
            Prompt.TIME -> {
                val state = rememberTimePickerState(initialHour = local.get(Calendar.HOUR_OF_DAY),
                    initialMinute = local.get(Calendar.MINUTE), is24Hour = true)
                TimeInput(state, Modifier.padding(vertical = 16.dp))
                Button({
                    local.set(Calendar.HOUR_OF_DAY, state.hour)
                    local.set(Calendar.MINUTE, state.minute)
                    local.set(Calendar.SECOND, 0)
                    local.set(Calendar.MILLISECOND, 0)
                    edit.date = local.timeInMillis
                    close()
                }, action) { Text("使用时间") }
            }
            else -> error("Unsupported editor panel")
        }
    }
}
