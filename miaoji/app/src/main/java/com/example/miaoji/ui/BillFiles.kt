package com.example.miaoji.ui

import android.content.SharedPreferences
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.miaoji.ledger.*
import kotlinx.coroutines.*
import java.text.SimpleDateFormat
import java.util.*

private const val EXCEL = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
private enum class Document { CSV, XLSX, BACKUP, RESTORE }

@Composable
internal fun BillFiles(ledger: Ledger, prefs: SharedPreferences, book: Book, hidden: Boolean,
                       refreshBudget: () -> Unit, view: () -> Unit) {
    val resolver = LocalContext.current.contentResolver
    val scope = rememberCoroutineScope()
    var dialog by remember { mutableStateOf<Document?>(null) }
    var restore by remember { mutableStateOf<Uri?>(null) }
    var password by remember { mutableStateOf("") }
    var repeat by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var preview by remember { mutableStateOf<Pair<BillBatch, ImportReport>?>(null) }
    val stamp = remember { SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(Date()) }
    fun reset() { dialog = null; password = ""; repeat = ""; restore = null }
    fun runTask(failure: String, work: suspend () -> String) {
        if (busy) return
        busy = true
        message = ""
        scope.launch {
            try { message = work() }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { message = failure }
            finally { busy = false }
        }
    }
    fun read(uri: Uri, secret: String? = null, wechat: Boolean = false) {
        runTask(if (wechat) "请解压微信导出的账单，选择包含交易单号、交易类型和当前状态的 CSV 或 XLSX 原表（20 MB 以内）。"
            else if (secret == null) "未能读取账单。请先解压，选择含交易时间、收支、金额列的 CSV 或 XLSX 文件（20 MB 以内）。"
            else "密码错误或备份文件不完整，未恢复。") {
            val batch = withContext(Dispatchers.IO) {
                val bytes = requireNotNull(resolver.openInputStream(uri)).use { it.limited() }
                if (secret == null) BillSheet.parse(bytes, book, wechat) else BookBackup.decode(bytes, secret)
            }
            preview = batch to ledger.transfer(batch, false)
            ""
        }
    }
    fun write(uri: Uri?, type: Document) {
        val secret = password
        reset()
        if (uri == null) return
        runTask("保存未完成，请检查存储空间或重新选择位置。") {
            withContext(Dispatchers.IO) {
                val rows = ledger.snapshot()
                val data = if (type == Document.BACKUP)
                    BookBackup.encode(BillBatch(rows, budgets = BookBackup.budgets(prefs.all)), secret) else null
                val saved = rows.filter { it.row.status == EntryStatus.SAVED }.map { it.row.displayed() }
                requireNotNull(resolver.openOutputStream(uri, "wt")).use { output ->
                    if (data != null) output.write(data) else BillSheet.export(saved, output, type == Document.XLSX)
                }
                if (data != null) "已备份 ${rows.size} 笔账单和月度预算" else "已导出 ${saved.size} 笔已入账记录"
            }
        }
    }
    val wechat = rememberLauncherForActivityResult(OpenDocument()) { uri -> if (uri != null) read(uri, wechat = true) }
    val sheet = rememberLauncherForActivityResult(OpenDocument()) { uri -> if (uri != null) read(uri) }
    val backup = rememberLauncherForActivityResult(OpenDocument()) { uri ->
        if (uri != null) { restore = uri; dialog = Document.RESTORE }
    }
    val csv = rememberLauncherForActivityResult(CreateDocument("text/csv")) { write(it, Document.CSV) }
    val excel = rememberLauncherForActivityResult(CreateDocument(EXCEL)) { write(it, Document.XLSX) }
    val archive = rememberLauncherForActivityResult(CreateDocument("application/octet-stream")) { write(it, Document.BACKUP) }
    val all = arrayOf("*/*")
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = pageInset)) {
        LedgerSectionTitle("导入")
        LedgerGroup {
            SettingRow(Glyph.ImportFile, "微信账单", book.label) { if (!busy) wechat.launch(all) }
            RowRule(60)
            SettingRow(Glyph.List, "导入账单表格", "CSV / Excel") { if (!busy) sheet.launch(all) }
        }
        Caption("微信账单请先解压，选择 CSV 或 XLSX。导入前可核对笔数和金额。喵计导出的表格会保留原账本。", Modifier.padding(10.dp))
        LedgerSectionTitle("导出")
        LedgerGroup {
            SettingRow(Glyph.ExportFile, "Excel 工作簿", ".xlsx") { if (!busy) dialog = Document.XLSX }
            RowRule(60)
            SettingRow(Glyph.ExportFile, "CSV 表格", ".csv") { if (!busy) dialog = Document.CSV }
        }
        LedgerSectionTitle("本地备份")
        LedgerGroup {
            SettingRow(Glyph.Archive, "创建加密备份", ".miaoji") { if (!busy) dialog = Document.BACKUP }
            RowRule(60)
            SettingRow(Glyph.ImportFile, "从备份恢复", "合并到账本") { if (!busy) backup.launch(all) }
        }
        Caption("包含所有账本的账单、分类、备注、交易凭证及月度预算。恢复只补充缺失数据。", Modifier.padding(10.dp))
        TextButton(view) { Text("查看全部月份的账单") }
    }
    if (busy) LedgerSheet("正在处理账单", {}, enabled = false, secure = true) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
    }
    if (message.isNotEmpty()) LedgerSheet("处理结果", { message = "" }, secure = true) {
        Text(message)
        TextButton({ message = ""; view() }) { Text("查看全部月份的账单") }
    }
    dialog?.let { type ->
        val restoring = type == Document.RESTORE
        val encrypted = restoring || type == Document.BACKUP
        val label = when (type) {
            Document.CSV -> "导出 CSV"
            Document.XLSX -> "导出 Excel"
            Document.BACKUP -> "创建加密备份"
            Document.RESTORE -> "解锁备份"
        }
        LedgerSheet(label, ::reset, secure = true, footer = {
            SheetButton(if (restoring) "预览恢复内容" else "选择保存位置", {
                when (type) {
                    Document.CSV -> { reset(); csv.launch("喵计账单-$stamp.csv") }
                    Document.XLSX -> { reset(); excel.launch("喵计账单-$stamp.xlsx") }
                    Document.BACKUP -> { dialog = null; repeat = ""; archive.launch("喵计-$stamp.miaoji") }
                    Document.RESTORE -> { restore?.let { read(it, password) }; reset() }
                }
            }, enabled = !encrypted || password.length >= 8 && (restoring || password == repeat))
        }) {
            if (!encrypted) Text("将导出所有账本的已入账记录，包含真实金额、备注和交易单号。表格未加密，请妥善保管。")
            else {
                Caption(if (restoring) "请输入创建备份时设置的密码。" else "请牢记密码（至少 8 位）。忘记密码将无法解锁文件。")
                PasswordField(password, "备份密码") { password = it }
                if (!restoring) {
                    PasswordField(repeat, "确认密码") { repeat = it }
                    if (repeat.isNotEmpty() && repeat != password) Caption("两次密码不一致")
                }
            }
        }
    }
    preview?.let { (batch, report) ->
        val restoreMode = batch.backup
        val missing = batch.budgets.filterKeys { !prefs.contains(it) }
        LedgerSheet(if (restoreMode) "恢复预览" else "导入预览", { preview = null }, secure = true,
            footer = {
                SheetButton(if (restoreMode) "确认恢复" else "确认导入", {
                    preview = null
                    runTask("未能完成写入，请核对文件后重试。") {
                        val result = ledger.transfer(batch, true)
                        val restored = withContext(Dispatchers.IO) {
                            val values = missing.filterKeys { !prefs.contains(it) }
                            if (values.isEmpty()) true else prefs.edit().apply {
                                values.forEach { (k,v) -> putLong(k,v) }
                            }.commit()
                        }
                        refreshBudget()
                        "新增 ${result.added - result.pending} 笔，跳过重复 ${result.duplicates} 笔、疑似重复 ${result.similar} 笔。" +
                            if (restored) "" else "月度预算未能保存，请重试恢复。"
                    }
                }, enabled = report.added > 0 || missing.isNotEmpty())
            }) {
            if (report.pending > 0) Caption("另保留 ${report.pending} 条旧版未入账数据，不计入收支。")
            Text("可新增 ${report.added - report.pending} 笔", style = MaterialTheme.typography.titleLarge)
            Text("收入 ${currency(report.income, hidden)}　支出 ${currency(report.expense, hidden)}")
            Caption("重复 ${report.duplicates} 笔 · 疑似重复 ${report.similar} 笔，均跳过，保留现有记录。")
            if (restoreMode) Caption("可补充 ${missing.size} 项预算。")
            else Caption("退款、非收支或状态未确认 ${batch.skipped} 笔 · 格式异常 ${batch.invalid} 笔，均不计入。")
            report.samples.forEach { item ->
                val label = if (hidden) item.categoryLabel else item.title.ifBlank { item.categoryLabel }
                val amount = item.draft.cents?.let { currency(it, hidden) } ?: "待补"
                Caption("${item.draft.book.label} · ${label.take(14)} · ${item.draft.direction?.label.orEmpty()} $amount")
            }
        }
    }
}

@Composable
private fun PasswordField(value: String, name: String, change: (String) -> Unit) {
    OutlinedTextField(value, { if (it.length <= 128) change(it) }, Modifier.fillMaxWidth(),
        label = { Text(name) }, visualTransformation = PasswordVisualTransformation(), singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), shape = fieldShape)
}
