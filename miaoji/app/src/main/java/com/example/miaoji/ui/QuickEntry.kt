package com.example.miaoji.ui

import android.database.SQLException
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import com.example.miaoji.ledger.*
import com.example.miaoji.ui.theme.GlassTint
import com.example.miaoji.ui.theme.amountInk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal enum class Prompt { PAYMENT, EXIT, MERCHANT, DAY, TIME }

internal class QuickEdit(
    val draft: EntryDraft,
    private val saved: LedgerEntry?,
    val editing: Boolean = false,
    private val repeatOf: LedgerEntry? = null
) {
    private val initial = (saved ?: repeatOf)?.edits
    private val originalDate: Long = saved?.date() ?: draft.paidAt ?: draft.orderedAt ?: System.currentTimeMillis()
    var date by mutableLongStateOf(originalDate)
    var merchant by mutableStateOf(draft.merchant)
    var amount by mutableStateOf(draft.cents?.let(Money::format).orEmpty())
    var direction by mutableStateOf(draft.direction ?: Direction.EXPENSE)
    var note by mutableStateOf(initial?.note.orEmpty())
    var payment by mutableStateOf((repeatOf?.draft ?: draft).paymentKey(initial))
    var category by mutableStateOf(draft.category)
    var child by mutableStateOf(initial?.subcategory.orEmpty())
    var changes by mutableIntStateOf(0)
    var busy by mutableStateOf(false)
    var issue by mutableStateOf("")
    private var similar by mutableStateOf<Triple<Long, Direction, Long>?>(null)
    val confirmSimilar get() = similar != null && similar == Triple(Money.parse(amount), direction, date)
    val automatic get() = saved != null && !editing
    // An automatic bill already carries the merchant's category. Only a new note may refine it.
    val recallMerchant get() = if (automatic) "" else merchant
    val canRecall get() = !editing && repeatOf == null && changes == 0 && (!automatic ||
        note.isNotBlank() && note.trim() != saved?.edits?.note.orEmpty().trim())

    fun changeDirection(next: Direction) {
        if (automatic || next == direction) return
        direction = next
        category = if (next == Direction.EXPENSE) draft.category else Category.OTHER
        child = ""
        changes = 0
    }
    fun select(next: Category, sub: String) {
        category = next
        child = sub
        changes++
    }

    suspend fun commit(ledger: Ledger, hint: EntryEdits? = null): Boolean {
        val cents = Money.parse(amount) ?: return false
        try {
            val match = if (canRecall) hint ?: ledger.recall(draft.book, direction, note, recallMerchant) else null
            val chosen = if (direction == Direction.INCOME) Category.OTHER else match?.category ?: category
            val selectedChild = if (match == null) child else match.subcategory.orEmpty()
            val party = merchant.trim()
            val annotations = saved.annotationChanges(note, payment, chosen, selectedChild, direction)
            val corrections = annotations.copy(
                merchant = party.takeIf { it != draft.merchant },
                bookedAt = date.takeIf { it != originalDate })
            if (saved != null) {
                val details = if (!editing) corrections else corrections.copy(
                    cents = cents.takeIf { it != draft.cents },
                    direction = direction.takeIf { it != draft.direction })
                if (ledger.edit(saved, details)) return true
                issue = "账单状态已变化，请返回明细查看"
            } else {
                // Preserve captured merchant and timestamps for later receipt reconciliation.
                val manual = draft.source == EntrySource.MANUAL
                val bill = draft.copy(cents = cents, direction = direction, category = chosen,
                    merchant = if (manual) party else draft.merchant,
                    paidAt = if (manual) date else draft.paidAt)
                when (val result = ledger.record(bill, SaveMode.CONFIRM, confirmSimilar,
                    if (manual) annotations else corrections)) {
                    is Booking.Saved -> {
                        date = result.entry.date()
                        return true
                    }
                    is Booking.Review -> {
                        similar = Triple(cents, direction, date)
                        issue = "附近已有同额账单，请确认是另一笔。"
                    }
                    is Booking.Already -> issue = "这笔已记过，请在明细中修改。"
                    Booking.Conflict -> issue = "交易信息有冲突，请核对原账单。"
                    Booking.Deleted -> issue = "这笔账单已删除。"
                    Booking.Ignored -> issue = "这笔账单已忽略。"
                }
            }
        } catch (_: SQLException) {
            issue = "保存失败，请检查可用空间后重试。"
        }
        return false
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun QuickEntry(ledger: Ledger, edit: QuickEdit, hidden: Boolean,
    back: Flow<Unit>, blur: Boolean = false, close: (Boolean) -> Unit) {
    val hint = rememberedCategory(ledger, edit.draft.book, edit.direction, edit.note, edit.recallMerchant, edit.canRecall)
    val selectedChild = if (hint == null) edit.child else hint.subcategory.orEmpty()
    val focus = LocalFocusManager.current
    var prompt by remember { mutableStateOf<Prompt?>(null) }
    var typing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun exit() {
        if (edit.busy) return
        focus.clearFocus()
        prompt = if (prompt == null) Prompt.EXIT else null
    }
    fun save() {
        if (edit.busy) return
        edit.busy = true
        scope.launch(Dispatchers.Main.immediate) {
            if (edit.commit(ledger, hint)) close(true) else edit.busy = false
        }
    }
    LaunchedEffect(back) { back.collect { exit() } }
    val keyboard = WindowInsets.isImeVisible
    LaunchedEffect(keyboard) { if (!keyboard && typing) focus.clearFocus() }
    val countdown = edit.automatic && (edit.changes > 0 || hint != null) &&
        !typing && prompt == null && !edit.busy && edit.issue.isEmpty()
    LaunchedEffect(countdown, edit.changes, edit.note, hint) {
        if (countdown) { delay(5000); save() }
    }
    val scheme = MaterialTheme.colorScheme
    val glass = remember(scheme, blur) { GlassTint(scheme, blur) }
    val shape = RoundedCornerShape(28.dp)
    Box(Modifier.fillMaxWidth().clip(shape).background(glass.surface)
        .border(1.dp, glass.rim, shape)) {
        val panel = prompt
        if (panel == Prompt.MERCHANT || panel == Prompt.DAY || panel == Prompt.TIME) {
            EntryMetadata(edit, panel) { prompt = null }
            return@Box
        }
        Column(Modifier.fillMaxWidth()
            .pointerInput(Unit) { detectTapGestures { focus.clearFocus() } }
            .verticalScroll(rememberScrollState()).padding(18.dp)) {
            QuickHeader(edit, hidden, { focus.clearFocus(); prompt = it }, ::exit)
            Spacer(Modifier.height(16.dp))
            BasicTextField(edit.note, { if (it.length <= 80) edit.note = it },
                Modifier.fillMaxWidth().heightIn(min = 48.dp).entryField(typing)
                    .onFocusChanged { typing = it.isFocused }.semantics { contentDescription = "账单备注" },
                enabled = !edit.busy, singleLine = true,
                textStyle = TextStyle(fontSize = 16.sp, color = scheme.onSurface),
                cursorBrush = SolidColor(scheme.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { focus.clearFocus() })) { field ->
                Row(Modifier.padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    BookIcon(Glyph.Book, tint = if (typing) scheme.primary else scheme.onSurfaceVariant)
                    Box {
                        if (edit.note.isEmpty()) Text("添加备注", color = scheme.onSurfaceVariant)
                        field()
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            if (edit.direction == Direction.EXPENSE) {
                QuickCategories(hint?.category ?: edit.category, selectedChild, matched = hint != null) { category, sub ->
                    focus.clearFocus()
                    edit.select(category, sub)
                }
            } else {
                IncomePicker(selectedChild) { focus.clearFocus(); edit.select(Category.OTHER, it) }
            }
            if (edit.issue.isNotBlank()) Text(edit.issue, Modifier.padding(top = 8.dp),
                color = scheme.error, style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(14.dp))
            val enabled = !edit.busy && Money.parse(edit.amount) != null
            Button(::save, Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = enabled) {
                Text(if (edit.automatic) "完成" else if (edit.editing) "保存修改" else if (edit.confirmSimilar) "确认另记一笔" else "保存账单",
                    fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        if (prompt != null) {
            Box(Modifier.matchParentSize().background(scheme.scrim.copy(alpha = .36f))
                .pointerInput(Unit) { detectTapGestures { exit() } }, contentAlignment = Alignment.Center) {
                Surface(Modifier.padding(16.dp).widthIn(max = 306.dp).fillMaxWidth()
                    .pointerInput(Unit) { detectTapGestures {} }, shape = RoundedCornerShape(24.dp)) {
                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        if (prompt == Prompt.PAYMENT) {
                            Text("支付方式", style = MaterialTheme.typography.titleMedium)
                            PaymentChoices(edit.payment) { edit.payment = it; prompt = null }
                        } else {
                            Text(if (edit.automatic) "退出编辑？" else "放弃这笔记录？", style = MaterialTheme.typography.titleMedium)
                            Text(if (edit.automatic) "账单、分类和备注都会保留。" else "退出后将丢失未保存的内容。")
                            Row {
                                TextButton(::exit, Modifier.weight(1f)) { Text("继续编辑") }
                                TextButton({
                                    prompt = null
                                    if (edit.automatic) save() else close(false)
                                }, Modifier.weight(1f)) { Text(if (edit.automatic) "退出" else "放弃", color = scheme.error) }
                            }
                        }
                    }
                }
            }
        }
    }
}


@Composable
private fun QuickHeader(edit: QuickEdit, hidden: Boolean, open: (Prompt) -> Unit, close: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val pill = RoundedCornerShape(50)
    val focus = LocalFocusManager.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween) {
        if (edit.automatic) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                BookIcon(Glyph.Check, tint = scheme.primary)
                Text("已入账 · ${edit.direction.label}", color = scheme.primary, fontSize = 14.sp)
            }
        } else {
            Row(Modifier.background(scheme.primary.copy(alpha = .09f), pill).padding(3.dp)) {
                for (item in Direction.entries) {
                    val selected = item == edit.direction
                    Box(Modifier.width(56.dp).heightIn(min = 28.dp).clip(pill)
                        .then(if (selected) Modifier.background(scheme.surface) else Modifier)
                        .clickable(enabled = !edit.busy) { edit.changeDirection(item) }, contentAlignment = Alignment.Center) {
                        Text(item.label, fontSize = 14.sp, color = if (selected) scheme.primary else scheme.onSurfaceVariant,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal)
                    }
                }
            }
        }
        Box(Modifier.size(34.dp).clip(pill).background(scheme.surface.copy(alpha = .8f))
            .clickable(onClickLabel = "关闭", onClick = close), contentAlignment = Alignment.Center) {
            Text("×", fontSize = 21.sp, color = scheme.onSurfaceVariant)
        }
    }
    Spacer(Modifier.height(10.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        var masked by remember { mutableStateOf(hidden && edit.amount.isNotEmpty()) }
        Text("¥", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = scheme.onSurface)
        Spacer(Modifier.width(4.dp))
        val area = Modifier.weight(1f).heightIn(min = 56.dp)
        if (masked) {
            Row(area.clickable { masked = false }, verticalAlignment = Alignment.CenterVertically) {
                Text("•••• ", fontSize = 26.sp, color = scheme.onSurface)
                BookIcon(Glyph.Eye, "显示金额", scheme.primary)
            }
        } else BoxWithConstraints(area.padding(end = 6.dp), contentAlignment = Alignment.CenterStart) {
            val units = edit.amount.length.coerceAtLeast(4) * .60f * LocalDensity.current.fontScale
            val size = (maxWidth.value / units).coerceIn(14f, 44f).sp
            BasicTextField(edit.amount, {
                if (it.matches(amountInput)) { edit.amount = it; edit.issue = "" }
            }, Modifier.fillMaxWidth().heightIn(min = 56.dp).semantics { contentDescription = "金额" },
                singleLine = true, readOnly = edit.automatic || edit.busy,
                cursorBrush = SolidColor(scheme.primary),
                textStyle = TextStyle(color = scheme.amountInk, fontSize = size,
                    fontWeight = FontWeight.ExtraBold, fontFeatureSettings = "tnum"),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { focus.clearFocus() })) { field ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (edit.amount.isEmpty()) Text("0.00", color = scheme.onSurfaceVariant, fontSize = size, fontWeight = FontWeight.Bold)
                    field()
                }
            }
        }
        Row(Modifier.clip(pill).clickable(enabled = !edit.busy, onClick = { open(Prompt.PAYMENT) }).padding(vertical = 6.dp)
            .heightIn(min = 36.dp).background(scheme.surface.copy(alpha = .32f), pill)
            .border(1.dp, scheme.primary.copy(alpha = .21f), pill)
            .padding(horizontal = 10.dp).semantics { contentDescription = walletName(edit.payment) },
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("支付方式", color = scheme.onSurface, fontSize = 13.sp)
            PaymentMark(edit.payment)
        }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        val caption = LocalTextStyle.current.copy(color = scheme.onSurfaceVariant, fontSize = 13.sp)
        fun Modifier.target(label: String, panel: Prompt) = heightIn(min = 40.dp)
            .clip(RoundedCornerShape(10.dp)).clickable(enabled = !edit.busy) { open(panel) }
            .semantics { contentDescription = label }.wrapContentHeight()
        Text(edit.merchant.ifBlank { "添加商户" },
            Modifier.weight(1f).target("修改商户", Prompt.MERCHANT), style = caption,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        val stamp = remember(edit.date) { Date(edit.date) }
        Text(remember(stamp) { SimpleDateFormat("yyyy年M月d日", Locale.CHINA).format(stamp) },
            Modifier.target("修改日期", Prompt.DAY).padding(horizontal = 6.dp), style = caption)
        Text(remember(stamp) { SimpleDateFormat("HH:mm", Locale.CHINA).format(stamp) },
            Modifier.target("修改时间", Prompt.TIME).padding(start = 4.dp), style = caption)
    }
}

private val amountInput = Regex("""\d{0,9}(?:\.\d{0,2})?""")
