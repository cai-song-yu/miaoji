package com.example.miaoji.ui

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.ComponentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.draw.alpha
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.miaoji.diagnostics.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val NOTIFICATION_REQUEST = "notifications"
internal tailrec fun Context.hostActivity(): ComponentActivity? = when (this) {
    is ComponentActivity -> this
    is ContextWrapper -> baseContext.hostActivity()
    else -> null
}

@Composable
internal fun DiagnosticApp(repository: DiagnosticsRepository, permissions: DiagnosticPermissions, onBack: () -> Unit) {
    val state by repository.state.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    androidx.activity.compose.BackHandler(onBack = onBack)
    var entryTarget by remember { mutableStateOf<TargetApp?>(null) }
    var clearDialog by remember { mutableStateOf(false) }
    var includeText by rememberSaveable { mutableStateOf(false) }
    var elapsed by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(state.notificationSession, state.pageSession) {
        elapsed = SystemClock.elapsedRealtime()
        while (state.notificationSession != null || state.pageSession != null) {
            delay(1000)
            elapsed = SystemClock.elapsedRealtime()
        }
    }
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null) {
            val report = ReportBuilder.build(repository.state.value, includeText)
            scope.launch {
                val success = withContext(Dispatchers.IO) {
                    runCatching {
                        checkNotNull(context.contentResolver.openOutputStream(uri, "w")).bufferedWriter(Charsets.UTF_8).use { it.write(report) }
                    }.isSuccess
                }
                toast(context, if (success) "诊断报告已保存" else "报告保存失败，请重新选择位置")
            }
        }
    }

    var startRequest by rememberSaveable { mutableStateOf<String?>(null) }
    var singleSource by rememberSaveable { mutableStateOf(false) }
    fun launchTarget(app: TargetApp, diagnose: Boolean) {
        val intent = AppCatalog.launcherIntent(context, app)
        if (intent == null || runCatching { context.startActivity(intent) }.isFailure) {
            if (diagnose) repository.stopPage()
            toast(context, "无法打开 ${app.name}，请检查是否已安装")
        }
    }
    fun openTarget(app: TargetApp, diagnose: Boolean, singleApp: Boolean = false) {
        if (!diagnose) { launchTarget(app, false); return }
        singleSource = singleApp
        startRequest = app.packageName
    }
    LaunchedEffect(startRequest) {
        val request = startRequest ?: return@LaunchedEffect
        val notifications = request == NOTIFICATION_REQUEST
        context.hostActivity()?.lifecycle?.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            if (startRequest != request) return@repeatOnLifecycle
            if (notifications) DiagnosticNotificationService.reconnectIfAllowed(context)
            val bound = repository.state.map {
                if (notifications) it.notificationConnected else it.accessibilityConnected
            }.distinctUntilChanged()
            startWhenBound(bound) {
                if (startRequest != request) return@startWhenBound true
                if (notifications) {
                    if (!repository.startNotifications()) return@startWhenBound false
                    startRequest = null
                } else {
                    val app = repository.state.value.target(request)
                    if (app == null || !app.installed) {
                        startRequest = null
                        toast(context, "该 App 当前未安装")
                        return@startWhenBound true
                    }
                    if (request !in repository.state.value.selected) repository.select(request, true)
                    if (!repository.startPage(request, singleSource)) return@startWhenBound false
                    startRequest = null
                    launchTarget(app, true)
                }
                true
            }
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Column(Modifier.statusBarsPadding().fillMaxWidth().padding(horizontal = 16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onBack) { BookIcon(Glyph.Back, "返回设置") }
                    Text("识别诊断", style = MaterialTheme.typography.titleMedium)
                }
                Box(Modifier.padding(bottom = 8.dp)) {
                    LedgerTabs(listOf("诊断台", "App 与入口", "诊断记录"), tab) { tab = it }
                }
            }
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (state.notificationSession != null || state.pageSession != null) {
                Surface(color = MaterialTheme.colorScheme.primaryContainer) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            state.notificationSession?.let { Text("通知诊断中 · 剩余 ${seconds(it, elapsed)} 秒", style = MaterialTheme.typography.labelLarge) }
                            state.pageSession?.let { Text("页面诊断中 · 剩余 ${seconds(it, elapsed)} 秒", style = MaterialTheme.typography.labelLarge) }
                        }
                        TextButton(onClick = { repository.stopSessions() }) { Text("全部停止") }
                    }
                }
            }
            when (tab) {
                0 -> OverviewScreen(state, permissions,
                    onNotificationSettings = { openSettings(context, Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS) },
                    onAccessibilitySettings = { openSettings(context, Settings.ACTION_ACCESSIBILITY_SETTINGS) },
                    onStartNotifications = {
                        if (repository.state.value.selected.isEmpty()) {
                            tab = 1
                            toast(context, "请选择至少一个要诊断的 App")
                        } else startRequest = NOTIFICATION_REQUEST
                    },
                    onStopNotifications = { repository.stopNotifications() },
                    onApps = { tab = 1 }, onRecords = { tab = 2 })
                1 -> AppsScreen(state, onSelect = repository::select, onEntry = { entryTarget = it },
                    onOpen = { openTarget(it, false) }, onDiagnose = { openTarget(it, true) }, onOrder = { openTarget(it, true, singleApp = true) },
                    onRefresh = { repository.refreshApps() })
                2 -> RecordsScreen(state, includeText, onIncludeText = { includeText = it },
                    onExport = {
                        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(Date())
                        exporter.launch("喵计诊断-$stamp.txt")
                    }, onClear = { clearDialog = true })
            }
        }
    }
    startRequest?.let { request ->
        val notification = request == NOTIFICATION_REQUEST
        val granted = if (notification) permissions.notifications else permissions.accessibility
        val connected = if (notification) state.notificationConnected else state.accessibilityConnected
        if (!connected) {
            val service = if (notification) "通知诊断" else "页面诊断"
            val guidance = when {
                !granted && notification -> "在系统的通知使用权中允许喵计读取通知，然后返回喵计。"
                !granted -> "在系统无障碍设置的“已下载的服务”中开启“喵计 · 付款页面识别”，然后返回喵计。"
                notification -> "原有通知授权有效，正在等系统接通通知服务。"
                else -> "原有页面读取授权有效，正在等系统接通页面服务。"
            }
            LedgerSheet(if (granted) "连接${service}服务" else "开启$service", { startRequest = null },
                closeLabel = "取消诊断", footer = if (granted) null else ({
                    SheetButton("打开系统设置", {
                        openSettings(context, if (notification) Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS else Settings.ACTION_ACCESSIBILITY_SETTINGS)
                    })
                })) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (granted) CircularProgressIndicator(Modifier.size(23.dp), strokeWidth = 2.dp)
                    Text("$guidance 连接后会自动继续这次诊断。")
                }
            }
        }
    }
    entryTarget?.let { app -> EntryDialog(app, state.entries[app.packageName], onDismiss = { entryTarget = null }) {
        repository.saveEntry(app.packageName, it)
        entryTarget = null
    } }
    if (clearDialog) LedgerSheet("清除诊断样本？", { clearDialog = false }, closeLabel = "取消",
        footer = { SheetButton("清除样本", { repository.clearSamples(); clearDialog = false }, destructive = true) }) {
        Text("将删除本机的通知和页面样本，并停止采样。已选 App、入口备注和已导出的报告会保留。")
    }
}

@Composable
private fun OverviewScreen(
    state: DiagnosticState, permissions: DiagnosticPermissions,
    onNotificationSettings: () -> Unit, onAccessibilitySettings: () -> Unit,
    onStartNotifications: () -> Unit, onStopNotifications: () -> Unit,
    onApps: () -> Unit, onRecords: () -> Unit
) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item { Panel {
            Text("开始诊断", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Text("通知服务　${permissionStatus(permissions.notifications, state.notificationConnected)}", style = MaterialTheme.typography.bodySmall)
            if (state.notificationSession == null) {
                Button(onClick = onStartNotifications, modifier = Modifier.fillMaxWidth()) { Text("开始通知诊断 · 2 分钟") }
            } else {
                OutlinedButton(onClick = onStopNotifications, modifier = Modifier.fillMaxWidth()) { Text("停止通知诊断") }
            }
            Text("页面服务　${permissionStatus(permissions.accessibility, state.accessibilityConnected)}", style = MaterialTheme.typography.bodySmall)
            OutlinedButton(onClick = onApps, modifier = Modifier.fillMaxWidth()) { Text("选择 App 开始页面诊断") }
        } }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Metric("${state.selected.size}", "已选 App", Modifier.weight(1f))
                Metric("${state.notifications.size}", "通知样本", Modifier.weight(1f))
                Metric("${state.pages.size}", "页面样本", Modifier.weight(1f))
            }
        }
        state.storageWarning?.let { warning -> item { Text(warning, color = MaterialTheme.colorScheme.error) } }
        item { Text("授权设置", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold) }
        item { PermissionPanel(
            "读取支付通知", permissionStatus(permissions.notifications, state.notificationConnected),
            "在系统的「通知使用权」中授权。开始诊断后两分钟内，读取已选 App 的现有通知和新通知。", onNotificationSettings
        ) }
        item { PermissionPanel(
            "页面诊断", permissionStatus(permissions.accessibility, state.accessibilityConnected),
            "你开始诊断并手动浏览时，记录已选 App 的可见文字和控件。输入框、密码内容会跳过。", onAccessibilitySettings
        ) }
        item { Panel {
            Text("找不到授权开关？", fontWeight = FontWeight.SemiBold)
            Text("通知设置里选择“喵计”或“喵计 · 支付通知识别”；无障碍的“已下载的应用 / 更多已下载的服务”里选择“喵计 · 付款页面识别”。授权后返回这里。", style = MaterialTheme.typography.bodySmall)
            Text("若系统提示“受限设置”，在系统的喵计应用信息页检查是否提供“允许受限设置”，确认用途后由你手动开启。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } }
        item { Panel {
            Text("诊断结果", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text("核对哪些字段有文本，再决定识别规则。通知与页面各保留最新 40 条，数据保存在本机，可自行导出报告。", style = MaterialTheme.typography.bodyMedium)
            TextButton(onClick = onRecords) { Text("查看诊断记录  →") }
        } }
    }
}

@Composable
private fun AppsScreen(
    state: DiagnosticState, onSelect: (String, Boolean) -> Unit, onEntry: (TargetApp) -> Unit,
    onOpen: (TargetApp) -> Unit, onDiagnose: (TargetApp) -> Unit, onOrder: (TargetApp) -> Unit, onRefresh: () -> Unit
) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("App 与入口", fontSize = 25.sp, fontWeight = FontWeight.Bold)
                    Text("支付来源优先，订单来源按需加入。", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                TextButton(onClick = onRefresh) { Text("刷新") }
            }
        }
        item { Panel {
            Text("测试已有订单", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text("点名称选中该 App，开始两分钟单独采样。打开一笔旧订单，展开订单信息，再回来查看结果。", style = MaterialTheme.typography.bodySmall)
            val orders = state.targets.filterNot { it.priority }.sortedBy { if (it.name in listOf("拼多多", "京东", "闲鱼", "得物")) 0 else 1 }
            orders.chunked(3).forEach { group -> Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                group.forEach { app -> TextButton(onClick = { onOrder(app) }, enabled = app.installed) { Text(app.name) } }
            } }
        } }
        item { Panel {
            Text("闪购从哪里打开，就记录哪里", fontWeight = FontWeight.SemiBold)
            Text("从淘宝内进入闪购时选中淘宝；使用独立闪购 App 时选中淘宝闪购。页面诊断会记录已选 App 之间的切换，便于后续核对同一笔消费。", style = MaterialTheme.typography.bodySmall)
            Text("切换 App 选择会停止当前诊断。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("测购物 App 时，可打开一笔已有订单，再展开订单信息。下单时间和支付时间将分别核对。", style = MaterialTheme.typography.bodySmall)
        } }
        items(state.targets, key = { it.packageName }) { app ->
            val selected = app.packageName in state.selected
            val entry = state.entries[app.packageName]
            var details by remember(app.packageName) { mutableStateOf(false) }
            Panel {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AppBadge(app)
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(app.name, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                        Text(if (app.priority) "优先验证 · 支付来源" else "可选验证 · 订单来源", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Box(Modifier.size(48.dp).alpha(if (app.installed) 1f else .45f)
                        .toggleable(selected, enabled = app.installed, role = Role.Switch) { onSelect(app.packageName, it) },
                        contentAlignment = Alignment.Center) { LedgerToggle(selected) }
                }
                Text("版本  ${app.versionLabel}", style = MaterialTheme.typography.bodyMedium)
                if (!app.priority) {
                    val coverage = state.orderCoverage[app.packageName]
                    Text(coverage?.let { "订单测试 · ${it.version}\n${it.summary()}" } ?: "订单测试 · 待采订单页",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text("实际路径  ${entry?.path ?: "待你在手机上确认并记录"}", style = MaterialTheme.typography.bodyMedium)
                if (entry != null && entry.appVersion != app.versionLabel) Text("App 版本已变化，请复核入口。", color = MaterialTheme.colorScheme.tertiary, style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { onEntry(app) }, enabled = app.installed) { Text("记录入口") }
                    TextButton(onClick = { onOpen(app) }, enabled = app.installed) { Text("打开 App") }
                }
                Button(onClick = { onDiagnose(app) }, enabled = app.installed, modifier = Modifier.fillMaxWidth()) {
                    Text(if (selected) "开始页面诊断 · 2 分钟" else "选中并开始页面诊断")
                }
                Text("开始后自动打开${app.name}，请手动浏览目标页面。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = { details = !details }, contentPadding = PaddingValues(0.dp)) { Text(if (details) "收起启动信息" else "查看启动信息") }
                if (details) SelectionContainer { Text("包名：${app.packageName}\n系统启动入口：${app.launcherActivity.ifBlank { "未取得" }}\n启动入口与实际点击路径分别记录。", style = MaterialTheme.typography.bodySmall) }
            }
        }
    }
}

@Composable
private fun RecordsScreen(state: DiagnosticState, includeText: Boolean, onIncludeText: (Boolean) -> Unit, onExport: () -> Unit, onClear: () -> Unit) {
    var pagesTab by rememberSaveable { mutableStateOf(false) }
    var filter by rememberSaveable { mutableStateOf("") }
    val notifications = state.notifications.filter { filter.isEmpty() || it.packageName == filter }
    val pages = state.pages.filter { filter.isEmpty() || it.packageName == filter }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            Text("诊断记录", fontSize = 25.sp, fontWeight = FontWeight.Bold)
            Text("以实际样本判断可读范围。", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        item { Panel {
            Text("导出本机诊断报告", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text("包含 ${state.targets.size} 个 App 的版本、入口和订单字段实测结果。默认导出摘要。", style = MaterialTheme.typography.bodyMedium)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = includeText, onCheckedChange = onIncludeText)
                Text("包含原始文本样本（可能含账单信息）", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
            }
            Button(onClick = onExport, modifier = Modifier.fillMaxWidth()) { Text("保存诊断报告") }
        } }
        item {
            LedgerTabs(listOf("通知 ${state.notifications.size}", "页面 ${state.pages.size}"), if (pagesTab) 1 else 0) {
                pagesTab = it == 1
            }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = filter.isEmpty(), onClick = { filter = "" }, label = { Text("全部") })
                state.targets.forEach { app -> FilterChip(selected = filter == app.packageName, onClick = { filter = app.packageName }, label = { Text(app.name) }) }
            }
        }
        if ((!pagesTab && notifications.isEmpty()) || (pagesTab && pages.isEmpty())) item { Panel {
            Text("还没有${if (pagesTab) "页面" else "通知"}样本", fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Text(if (pagesTab) "完成页面授权，在 App 卡片开始诊断，再手动进入已有账单或订单页。" else "完成通知授权，开始通知诊断。已有通知或两分钟内的新通知会出现在这里。", style = MaterialTheme.typography.bodyMedium)
            Text("当前状态：待验证", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)
        } }
        if (pagesTab) {
            items(pages, key = { "${it.capturedAt}-${it.fingerprint}" }) { sample -> PageSampleCard(sample, state.target(sample.packageName)?.name.orEmpty()) }
        } else {
            items(notifications, key = { "${it.capturedAt}-${it.fingerprint}" }) { sample -> NotificationSampleCard(sample, state.target(sample.packageName)?.name.orEmpty()) }
        }
        item {
            Text("采样使用系统实际开放的内容。空文本、未产生通知、页面尚未打开等情况，需要分别核对。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(onClick = onClear, enabled = state.pages.isNotEmpty() || state.notifications.isNotEmpty()) { Text("清除本机样本", color = MaterialTheme.colorScheme.error) }
        }
    }
}

@Composable
private fun NotificationSampleCard(sample: NotificationSample, appName: String) {
    var expanded by remember(sample.fingerprint) { mutableStateOf(false) }
    Panel {
        Text(appName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Text(formatTime(sample.capturedAt), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(if (sample.readableFields.isEmpty()) "收到通知，但没有可读文本" else "可读字段：${sample.readableFields.joinToString("、")}")
        Text("${sample.source}\n采样时版本 ${sample.appVersion}", style = MaterialTheme.typography.bodySmall)
        TextButton(onClick = { expanded = !expanded }) { Text(if (expanded) "收起文本样本" else "展开文本样本") }
        if (expanded) SelectionContainer { Text(
            "标题：${sample.title.ifBlank { "（空）" }}\n正文：${sample.text.ifBlank { "（空）" }}\n长文本：${sample.bigText.ifBlank { "（空）" }}\n副标题：${sample.subText.ifBlank { "（空）" }}\n多行文本：${sample.lines.joinToString("\n").ifBlank { "（空）" }}\n系统发布时间：${formatTime(sample.postedAt)}\n通道：${sample.channel}\n附加字段名：${sample.extraKeys.joinToString()}", style = MaterialTheme.typography.bodySmall
        ) }
    }
}

@Composable
private fun PageSampleCard(sample: PageSample, appName: String) {
    var expanded by remember(sample.fingerprint) { mutableStateOf(false) }
    Panel {
        Text(appName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Text(formatTime(sample.capturedAt), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(sample.status)
        if (sample.packageName in AppCatalog.orderPackages) {
            val order = remember(sample) { OrderProbe.inspect(sample.texts, sample.namedProduct) }
            if (order != null) Text("${order.screen} · 下单时间 ${order.orderTime ?: "未见"}\n支付时间 ${order.paymentTime ?: "未见"}",
                style = MaterialTheme.typography.bodyMedium)
        }
        Text("节点 ${sample.nodeCount} · 文本 ${sample.texts.size} · 跳过输入框 ${sample.skippedInputs}", style = MaterialTheme.typography.bodySmall)
        Text("采样时版本 ${sample.appVersion}", style = MaterialTheme.typography.bodySmall)
        if (sample.truncated) Text("此页面已达到采样上限。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
        TextButton(onClick = { expanded = !expanded }) { Text(if (expanded) "收起文本样本" else "展开文本样本") }
        if (expanded) SelectionContainer { Text("窗口类名：${sample.windowClass}\n\n可见文本与描述：\n${sample.texts.joinToString("\n").ifBlank { "（空）" }}\n\n控件标识：\n${sample.viewIds.joinToString("\n").ifBlank { "（空）" }}", style = MaterialTheme.typography.bodySmall) }
    }
}

@Composable
private fun EntryDialog(app: TargetApp, entry: EntryRecord?, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var path by remember(app.packageName) { mutableStateOf(entry?.path.orEmpty()) }
    LedgerSheet("记录${app.name}的实际入口", onDismiss, closeLabel = "取消",
        footer = { SheetButton("保存入口", { onSave(path) }) }) {
        Text("填写这次操作经过的 App 和支付方式，或写下浏览账单的路径。")
        OutlinedTextField(value = path, onValueChange = { path = it.take(500) },
            label = { Text("实际点击路径") }, placeholder = { Text("从打开 App 开始，用 → 连接每一步") },
            minLines = 3, maxLines = 6, modifier = Modifier.fillMaxWidth(), shape = fieldShape, colors = ledgerFieldColors())
        Caption("保存时会同时记录当前版本和确认时间。")
    }
}

@Composable
private fun PermissionPanel(title: String, status: String, description: String, onSettings: () -> Unit) = Panel {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, modifier = Modifier.weight(1f), fontSize = 19.sp, fontWeight = FontWeight.Bold)
        Tag(status)
    }
    Text(description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    OutlinedButton(onClick = onSettings) { Text(if (status == "未授权") "去授权" else "查看系统设置") }
}

@Composable
internal fun Panel(content: @Composable ColumnScope.() -> Unit) {
    LedgerGroup {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
    }
}

@Composable
private fun Metric(value: String, label: String, modifier: Modifier) {
    Surface(modifier, shape = RoundedCornerShape(19.dp), color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.padding(vertical = 15.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(value, fontSize = 25.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun Tag(text: String) {
    Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.surfaceVariant) {
        Text(text, Modifier.padding(horizontal = 10.dp, vertical = 5.dp), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun AppBadge(app: TargetApp) {
    val color = when (app.packageName) {
        "com.eg.android.AlipayGphone" -> Color(0xFF2377CE)
        "com.tencent.mm" -> Color(0xFF278A4A)
        "com.taobao.taobao" -> Color(0xFFD85D2A)
        "com.sankuai.meituan" -> Color(0xFFA88012)
        else -> Color(0xFFD06925)
    }
    Box(Modifier.size(45.dp).background(color.copy(alpha = 0.12f), RoundedCornerShape(14.dp)), contentAlignment = Alignment.Center) {
        Text(if (app.name == "淘宝闪购") "闪" else app.name.take(1), color = color, fontSize = 22.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun TabIcon(index: Int, color: Color) {
    Canvas(Modifier.size(23.dp)) {
        val unit = size.width / 24f
        if (index == 0) {
            listOf(3f to 3f, 14f to 3f, 3f to 14f, 14f to 14f).forEach { (x, y) -> drawRoundRect(color, Offset(x * unit, y * unit), Size(7 * unit, 7 * unit), CornerRadius(2 * unit)) }
        } else if (index == 1) {
            drawRoundRect(color, Offset(5 * unit, unit), Size(14 * unit, 22 * unit), CornerRadius(3 * unit), style = androidx.compose.ui.graphics.drawscope.Stroke(2 * unit))
            drawLine(color, Offset(10 * unit, 19 * unit), Offset(14 * unit, 19 * unit), 2 * unit)
        } else if (index == 3) {
            drawRoundRect(color, Offset(3 * unit, 5 * unit), Size(18 * unit, 15 * unit), CornerRadius(3 * unit), style = androidx.compose.ui.graphics.drawscope.Stroke(2 * unit))
            drawLine(color, Offset(7 * unit, 10 * unit), Offset(17 * unit, 10 * unit), 2 * unit)
        } else {
            for (y in listOf(5f, 12f, 19f)) {
                drawCircle(color, 1.5f * unit, Offset(4 * unit, y * unit))
                drawLine(color, Offset(9 * unit, y * unit), Offset(21 * unit, y * unit), 2 * unit)
            }
        }
    }
}

internal fun permissionStatus(granted: Boolean, connected: Boolean): String = when {
    connected -> "已连接"
    granted -> "已授权 · 待连接"
    else -> "未授权"
}

private fun seconds(session: CaptureSession, elapsed: Long) = ((session.deadlineElapsed - elapsed + 999) / 1000).coerceAtLeast(0)
private fun toast(context: Context, text: String) { Toast.makeText(context, text, Toast.LENGTH_SHORT).show() }
internal fun openSettings(context: Context, action: String) {
    if (runCatching { context.startActivity(Intent(action)) }.isFailure) {
        runCatching { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))) }
            .onFailure { toast(context, "请在系统设置中搜索喵计，手动打开相应权限") }
    }
}
