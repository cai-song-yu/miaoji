package com.example.miaoji.ledger

import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import android.view.ContextThemeWrapper
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.miaoji.MainActivity
import com.example.miaoji.R
import com.example.miaoji.diagnostics.DiagnosticAccessibilityService
import com.example.miaoji.diagnostics.DiagnosticsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.CancellationException

class FloatingLedgerService : Service() {
    private val ledger by lazy { Ledger.get(this) }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val windowContext by lazy {
        ContextThemeWrapper(overlayContext(), android.R.style.Theme_DeviceDefault_Dialog_Alert)
    }
    private val windowHolder = lazy { FloatingWindows(windowContext, { shortcutTapped(true) }) { shortcutTapped(false) } }
    private val windows by windowHolder
    private var readingShortcut = false
    private var started = false
    private var foregroundNotice: Notification? = null
    private val screen = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_SCREEN_OFF) {
                windows.clear()
            } else refreshWindows()
        }
    }

    override fun onCreate() {
        super.onCreate()
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        ContextCompat.registerReceiver(this, screen, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
    }
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) ledger.options(ledger.options.value.copy(shortcut = false))
        if (!ledger.options.value.shortcut || !Settings.canDrawOverlays(this)) {
            ledger.running.value = false
            stopSelf()
            return START_NOT_STICKY
        }
        if (!started) {
            try {
                val manager = getSystemService(NotificationManager::class.java)
                if (Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(
                    NotificationChannel(CHANNEL, "记账浮窗", NotificationManager.IMPORTANCE_LOW))
                val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java)
                    .setAction(OPEN_LEDGER).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
                val stop = PendingIntent.getService(this, 1, Intent(this, FloatingLedgerService::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE)
                val notification = NotificationCompat.Builder(this, CHANNEL)
                    .setSmallIcon(R.drawable.ic_ledger).setColor(getColor(R.color.brand_ink))
                    .setContentTitle("喵计记账浮窗已开启").setContentText("轻触查看账本")
                    .setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true)
                    .addAction(0, "关闭浮窗", stop).build()
                val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
                ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type)
                foregroundNotice = notification
                started = true
                current = this
                ledger.running.value = true
            } catch (error: RuntimeException) {
                logFailure("foreground.start", error)
                stopWithNotice("系统暂未允许启动浮窗，请回到喵计后重试。")
                return START_NOT_STICKY
            }
        }
        refreshWindows()
        return START_STICKY
    }

    private fun unlocked() = !getSystemService(KeyguardManager::class.java).isKeyguardLocked &&
        getSystemService(PowerManager::class.java).isInteractive

    private fun refreshWindows() {
        if (!started) return
        if (!Settings.canDrawOverlays(this)) { stopWithNotice(PERMISSION_HINT); return }
        try {
            if (unlocked()) {
                windows.shortcut(ledger.options.value.shortcut)
                if (!ledger.options.value.automatic) windows.hideBanner()
            } else windows.clear()
        } catch (error: RuntimeException) {
            logFailure("shortcut.refresh", error)
            stopWithNotice(if (Settings.canDrawOverlays(this)) "浮标未能显示，请回到喵计后重试。" else PERMISSION_HINT)
        }
    }

    private fun stopWithNotice(message: String) {
        ledger.running.value = false
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
        stopSelf()
    }

    private suspend fun openManualEntry() {
        windows.hideBanner()
        val read = try {
            withTimeoutOrNull(2200) {
                DiagnosticAccessibilityService.receiptForTap(this@FloatingLedgerService).receipt?.draft
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: RuntimeException) {
            logFailure("manual.read", error)
            null
        }
        val draft = (read ?: EntryDraft()).copy(book = ledger.currentBook.value)
        if (ledger.options.value.shortcut && unlocked() &&
            !QuickEntryWindow.open(this@FloatingLedgerService, draft)) {
            show(NoticeKind.ERROR, "无法打开记账面板", "请确认浮窗权限或稍后重试")
        }
    }

    private fun shortcutTapped(manual: Boolean) {
        if (readingShortcut || QuickEntryWindow.visible || !unlocked()) return
        readingShortcut = true
        scope.launch {
            try {
                if (manual) return@launch openManualEntry()
                val ready = DiagnosticsRepository.get(this@FloatingLedgerService).state.value.accessibilityConnected
                if (!ready && !com.example.miaoji.diagnostics.DiagnosticPermissions.read(this@FloatingLedgerService).accessibility) {
                    show(NoticeKind.UNAVAILABLE, "需要首次授权", "请在喵计「设置 → 识别诊断」开启页面读取")
                    return@launch
                }
                if (ready) show(NoticeKind.READING, "正在识别账单", "读取当前详情，检查是否已经入账")
                else show(NoticeKind.READING, "正在连接页面服务", "授权已保留，接通后会继续这次识别")
                val reading = DiagnosticAccessibilityService.receiptForTap(this@FloatingLedgerService)
                val receipt = reading.receipt
                if (receipt == null) {
                    show(NoticeKind.UNAVAILABLE, if (reading.hint.startsWith("授权仍有效")) "页面服务尚未就绪" else "未识别到账单", reading.hint)
                } else if (receipt.draft.cents == null && receipt.draft.reference == null && receipt.draft.paidAt == null) {
                    show(NoticeKind.UNAVAILABLE, "账单信息不足", "展开交易详情，显示实付金额后再点猫头")
                } else {
                    processTap(receipt.draft)
                }
            } catch (error: SecurityException) {
                logFailure("receipt.read", error)
                show(NoticeKind.UNAVAILABLE, "当前页面无法读取", "请检查页面服务，并重新打开账单详情")
            } catch (error: CancellationException) {
                throw error
            } catch (error: RuntimeException) {
                logFailure("receipt.process", error)
                show(NoticeKind.ERROR, "本次识别未完成", "请在单笔详情页稍后再点猫头")
            } finally { readingShortcut = false }
        }
    }

    private fun show(kind: NoticeKind, title: String, detail: String) {
        if (!unlocked() || !ledger.options.value.enabled) return
        if (!Settings.canDrawOverlays(this)) { stopWithNotice(PERMISSION_HINT); return }
        try {
            windows.notice(kind, title, detail)
        } catch (error: RuntimeException) {
            logFailure("feedback.${kind.name}", error)
            if (!Settings.canDrawOverlays(this)) {
                stopWithNotice(PERMISSION_HINT)
            } else {
                if (windowHolder.isInitialized()) windows.hideBanner()
                if (kind != NoticeKind.READING) Toast.makeText(this, title, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private suspend fun processTap(draft: EntryDraft) {
        if (!ledger.options.value.shortcut) return
        try {
            when (val result = ledger.record(draft, SaveMode.TAP)) {
                is Booking.Saved -> {
                    windows.hideBanner()
                    if (!ledger.options.value.promptAfterBooking ||
                        !QuickEntryWindow.open(this, result.entry.draft, result.entry)) {
                        show(NoticeKind.SAVED, "记账成功", amountLabel(result.entry))
                    }
                }
                is Booking.Already -> show(NoticeKind.ALREADY, "这笔已记过", amountLabel(result.entry))
                is Booking.Review -> {
                    val detail = if (result.possibleDuplicate) "附近已有同额账单，请核对明细" else "交易信息不足，双击猫头手动补记"
                    show(NoticeKind.REVIEW, "未入账", detail)
                }
                Booking.Conflict -> show(NoticeKind.REVIEW, "交易信息有冲突", "已有记录的金额或方向不同，请到账本核对")
                Booking.Ignored -> show(NoticeKind.REVIEW, "这笔已忽略", "此记录先前已被忽略")
                Booking.Deleted -> show(NoticeKind.REVIEW, "这笔已删除", "此凭证对应的账单已从账本移除")
            }
        } catch (_: android.database.SQLException) {
            show(NoticeKind.ERROR, "保存失败", "请检查可用空间，再点猫头重试")
        }
    }

    private fun amountLabel(entry: LedgerEntry): String =
        if (getSharedPreferences("book_appearance", Context.MODE_PRIVATE).getBoolean("hideAmounts", false)) "金额已隐藏"
        else "${entry.draft.direction!!.label}  ¥${Money.format(entry.draft.cents!!)}" +
            if (entry.edits.cents == null && entry.draft.basis == AmountBasis.DEAL) " · 成交价" else ""

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (windowHolder.isInitialized()) windows.configurationChanged()
    }

    override fun onDestroy() {
        if (current === this) current = null
        ledger.running.value = false
        unregisterReceiver(screen)
        if (windowHolder.isInitialized()) windows.clear()
        scope.cancel()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    companion object {
        private const val PERMISSION_HINT = "请在系统设置中允许喵计显示在其他应用上层。"
        private fun logFailure(stage: String, error: RuntimeException) {
            val origin = error.stackTrace.firstOrNull()
            Log.w("MiaojiFloat", "$stage ${error.javaClass.simpleName} at ${origin?.className}.${origin?.methodName}")
        }
        internal const val CHANNEL = "miaoji_float"
        private const val NOTIFICATION_ID = 204
        private const val STOP = "com.example.miaoji.STOP_FLOAT"
        const val OPEN_LEDGER = "com.example.miaoji.OPEN_LEDGER"
        private var current: FloatingLedgerService? = null

        fun refreshVisibleNotification() {
            val service = current ?: return
            val notice = service.foregroundNotice ?: return
            val manager = service.getSystemService(NotificationManager::class.java)
            if (manager.areNotificationsEnabled()) {
                try { manager.notify(NOTIFICATION_ID, notice) } catch (_: SecurityException) {
                    // Notification access may be revoked between the check and publication.
                }
            }
        }

        // Called from a visible activity after the user's selection, or when restoring that selection.
        fun sync(context: Context) {
            val ledger = Ledger.get(context)
            val intent = Intent(context, FloatingLedgerService::class.java)
            if (ledger.options.value.shortcut && Settings.canDrawOverlays(context)) {
                try { ContextCompat.startForegroundService(context, intent) }
                catch (error: RuntimeException) {
                    logFailure("service.start", error)
                    Toast.makeText(context, "系统暂未允许启动浮窗，请回到喵计后重试。", Toast.LENGTH_LONG).show()
                }
            } else {
                context.stopService(intent)
            }
        }
        private val promptLock = Mutex()

        // Keep the editor single-instance. Never replace a note being typed or show on a locked screen.
        suspend fun showAutomatic(context: Context, entry: LedgerEntry): Boolean {
            val ledger = Ledger.get(context)
            fun enabled() = ledger.options.value.run { automatic && promptAfterBooking } &&
                Settings.canDrawOverlays(context)
            if (!enabled()) return false
            val lock = context.getSystemService(KeyguardManager::class.java)
            val power = context.getSystemService(PowerManager::class.java)
            return withTimeoutOrNull(120_000L) {
                promptLock.withLock {
                    var waited = false
                    while (enabled()) {
                        if (QuickEntryWindow.visible || current?.readingShortcut == true ||
                            lock.isKeyguardLocked || !power.isInteractive) {
                            waited = true
                            delay(400)
                            continue
                        }
                        val row = if (!waited) entry else ledger.entries.first().firstOrNull {
                            it.id == entry.id && it.status == EntryStatus.SAVED && it.edits == entry.edits
                        } ?: return@withLock true // Deleted or edited while waiting.
                        if (!enabled()) return@withLock false
                        if (QuickEntryWindow.open(context, row.draft, row)) return@withLock true
                        if (waited) return@withLock false
                        waited = true
                        delay(400)
                    }
                    false
                }
            } ?: false
        }
    }
}
