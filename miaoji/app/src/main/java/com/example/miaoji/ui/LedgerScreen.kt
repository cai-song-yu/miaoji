package com.example.miaoji.ui

import android.app.ActivityManager
import android.os.Build
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import com.example.miaoji.diagnostics.AppCatalog
import com.example.miaoji.diagnostics.DiagnosticPermissions
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.miaoji.diagnostics.DiagnosticState
import com.example.miaoji.diagnostics.formatTime
import com.example.miaoji.ledger.*
import kotlinx.coroutines.launch

@Composable
internal fun AutoSettings(state: DiagnosticState, permissions: DiagnosticPermissions, onPermissions: () -> Unit) {
    val context = LocalContext.current
    val ledger = remember { Ledger.get(context) }
    val options by ledger.options.collectAsState()
    val running by ledger.running.collectAsState()
    val lastReading by ledger.automaticReading.collectAsState()
    val scope = rememberCoroutineScope()
    var canOverlay by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    var wantedShortcut by rememberSaveable { mutableStateOf(false) }
    val access = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        canOverlay = Settings.canDrawOverlays(context)
        if (canOverlay) {
            ledger.options(ledger.options.value.copy(shortcut = wantedShortcut))
            FloatingLedgerService.sync(context)
        } else Toast.makeText(context, "开启“显示在其他应用上层”后即可使用浮窗。", Toast.LENGTH_LONG).show()
    }
    fun requestOverlay(shortcut: Boolean) {
        wantedShortcut = shortcut
        val settings = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))
        if (runCatching { access.launch(settings) }.isFailure &&
            runCatching { access.launch(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION)) }.isFailure) {
            Toast.makeText(context, "请在系统设置中搜索悬浮窗，允许喵计显示在其他应用上层。", Toast.LENGTH_LONG).show()
        }
    }
    fun change(next: FloatOptions) {
        if (next.shortcut && !options.shortcut && !Settings.canDrawOverlays(context)) {
            requestOverlay(true)
        } else {
            val autoChanged = next.automatic != options.automatic
            ledger.options(next)
            if (autoChanged) com.example.miaoji.diagnostics.NotificationRecoveryJob.sync(context, next.automatic)
            if (next.shortcut != options.shortcut || next.shortcut != running) FloatingLedgerService.sync(context)
            if (next.automatic && !state.notificationConnected) {
                com.example.miaoji.diagnostics.DiagnosticNotificationService.reconnectIfAllowed(context)
            }
        }
    }
    fun bookSample(draft: EntryDraft) {
        scope.launch {
            val message = try {
                when (val result = ledger.record(draft, SaveMode.TAP)) {
                    is Booking.Saved, is Booking.Already -> bookingMessage(result)
                    is Booking.Review -> if (result.possibleDuplicate) "疑似重复，未入账，请核对明细。" else "交易信息不足，请手动补记。"
                    Booking.Conflict -> "交易号与已有账目冲突，请核对。"
                    Booking.Ignored -> "这笔账单已被忽略。"
                    Booking.Deleted -> "这笔账单已删除。"
                }
            } catch (_: android.database.SQLException) { "未能保存，请重试。" }
            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
        }
    }
    val sampleDrafts = remember(state.pages) {
        state.pages.asSequence().filter { it.packageName in PaymentReceipt.wallets }.mapNotNull { page ->
            PaymentReceipt.page(page.packageName, page.windowClass, page.texts, page.capturedAt)?.draft
                ?.takeIf { it.cents != null }?.copy(eventKey = "sample/${page.packageName}/${page.capturedAt}")
        }.distinctBy { it.wallet }.toList()
    }
    val list = rememberLazyListState()
    LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Panel {
            LedgerSwitch("支付后自动记账", "付款结果或支付通知出现时，喵计在本机识别并查重。", options.automatic) {
                change(options.copy(automatic = it))
            }
            if (options.automatic) {
                HorizontalDivider()
                LedgerSwitch("入账后弹出备注", "自动记账成功后，可直接选分类、写备注。关闭后仍会记账。", options.promptAfterBooking) {
                    ledger.options(options.copy(promptAfterBooking = it))
                }
                if (options.promptAfterBooking && !canOverlay) {
                    Caption("需要悬浮窗权限才能在其他应用上显示。")
                    TextButton(onClick = { requestOverlay(options.shortcut) }) { Text("允许弹出记账面板") }
                }
                Text("自动识别的 App", style = MaterialTheme.typography.titleSmall)
                Caption("商家扫微信付款码后，喵计可识别付款结果页或带实付金额的支付通知。仅在微信内部送达的消息，后台无法读取。")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AppCatalog.automaticApps.forEach { (pkg, label) ->
                        FilterChip(selected = pkg in options.automaticApps, onClick = {
                            val selected = options.automaticApps
                            change(options.copy(automaticApps = if (pkg in selected) selected - pkg else selected + pkg))
                        }, label = { Text(label) })
                    }
                }
                if (options.automaticApps.isEmpty()) Text("请选择至少一个 App。")
                lastReading?.let { reading ->
                    Caption("最近识别　" + AppCatalog.automaticApps[reading.app].orEmpty() + " · " + reading.result + " · " + formatTime(reading.at))
                }
                if (Build.VERSION.SDK_INT >= 34) LedgerSwitch("支付结果图像识别",
                    "在能确定是付款结果、但文字不足的窗口，自动用本机图像识别。图像随即释放。",
                    options.automaticImages) { change(options.copy(automaticImages = it)) }
            }
        } }
        item {
            LedgerGroup {
                Row(Modifier.fillMaxWidth().clickable(role = Role.Button) {
                    scope.launch { list.animateScrollToItem(2) }
                }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("系统服务与快捷浮窗", color = MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.titleSmall)
                        Caption("识别权限、点按图像识别、入账结果通知")
                    }
                    BookIcon(Glyph.Next, tint = MaterialTheme.colorScheme.primary, sizeDp = 14.dp)
                }
            }
        }
        item { Panel {
            Text("系统服务", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text("付款页面　" + permissionStatus(permissions.accessibility, state.accessibilityConnected))
            if (!state.accessibilityConnected) TextButton(onClick = { openSettings(context, Settings.ACTION_ACCESSIBILITY_SETTINGS) }) {
                Text(if (permissions.accessibility) "查看页面服务连接" else "允许读取付款页面")
            }
            Text("支付通知　" + permissionStatus(permissions.notifications, state.notificationConnected))
            if (!state.notificationConnected) TextButton(onClick = { openSettings(context, Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS) }) {
                Text(if (permissions.notifications) "查看通知服务连接" else "允许读取支付通知")
            }
            if (permissions.accessibility && !state.accessibilityConnected || permissions.notifications && !state.notificationConnected) {
                Caption("授权已保留，系统接通服务后会继续识别。已连接的另一项可独立记账。")
            }
            val vivo = listOf(Build.MANUFACTURER, Build.BRAND).any { it.equals("vivo", true) || it.equals("iQOO", true) }
            val xiaomi = Build.MANUFACTURER.equals("Xiaomi", true)
            val restricted = Build.VERSION.SDK_INT >= 28 && context.getSystemService(ActivityManager::class.java).isBackgroundRestricted
            if ((vivo || xiaomi || restricted) && (!state.accessibilityConnected || !state.notificationConnected || restricted)) {
                Caption(if (vivo) "vivo / iQOO 若锁屏后反复断开，可在系统设置搜索「自启动」和「后台耗电管理」，查看喵计的后台限制。" else if (xiaomi) "小米手机若锁屏后反复断开，可在系统设置搜索「后台自启动」，并在喵计的应用信息里查看省电策略。" else "系统限制了喵计的后台活动，可在应用信息的电池设置查看。")
                TextButton(onClick = { openSettings(context, Settings.ACTION_SETTINGS) }) { Text("查看系统设置") }
            }
            val manager = context.getSystemService(android.app.NotificationManager::class.java)
            val noticeAllowed = manager.areNotificationsEnabled() && (Build.VERSION.SDK_INT < 26 ||
                manager.getNotificationChannel(AutomaticBooking.CHANNEL)?.importance != android.app.NotificationManager.IMPORTANCE_NONE)
            Text("备注弹窗　" + when {
                !options.promptAfterBooking -> "已关闭"
                !canOverlay -> "缺少悬浮窗权限"
                else -> "已允许"
            })
            Text("入账结果通知　" + if (noticeAllowed) "已允许" else "未开启")
            if (!noticeAllowed) Caption("无法弹窗时，可在明细页补充分类与备注。")
            TextButton(onClick = onPermissions) { Text("查看识别诊断") }
        } }
        item { Panel {
            LedgerSwitch("显示快捷浮窗", "单击猫头识别入账，双击或长按 1 秒手动记账。拖到边缘或向近侧快划收起，点竖线或向内划展开。", options.shortcut) { change(options.copy(shortcut = it)) }
            if (options.shortcut && Build.VERSION.SDK_INT >= 34) {
                HorizontalDivider()
                LedgerSwitch("点按图像识别", "点猫头后从当前账单窗口补读文字。", options.imageReading) {
                    ledger.options(options.copy(imageReading = it))
                }
            }
            if (options.shortcut && !running) Caption("快捷浮窗暂未连接。")
        } }
        item { FloatingNotificationPreference(automatic = options.automatic) }
        if (sampleDrafts.isNotEmpty()) item { Panel {
            Text("从已采账单补记", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text("每个按钮使用该 App 最近一笔可识别的详情，自动查重并记账。", style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                sampleDrafts.forEach { draft -> OutlinedButton(onClick = { bookSample(draft) }) { Text("补记${walletName(draft.wallet)}") } }
            }
        } }
    }
}

@Composable
private fun LedgerSwitch(title: String, hint: String, checked: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().toggleable(checked, role = Role.Switch, onValueChange = change).heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.SemiBold)
            Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        LedgerToggle(checked)
    }
}

