package com.example.miaoji.ledger

import android.app.KeyguardManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.database.SQLException
import android.os.Build
import android.widget.Toast
import androidx.core.app.NotificationCompat
import com.example.miaoji.MainActivity
import com.example.miaoji.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException

/** Both system-bound readers write to the same ledger, even when the optional shortcut is stopped. */
internal object AutomaticBooking {
    const val ENTRY_ID = "miaoji.openEntry"
    const val CHANNEL = "miaoji_booked"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    fun submit(context: Context, draft: EntryDraft, origin: String, onStoreError: () -> Unit = {}) {
        val app = context.applicationContext
        val ledger = Ledger.get(app)
        scope.launch {
            try {
                val result = ledger.recordLive(draft) ?: return@launch
                val status = when (result) {
                    is Booking.Saved -> "已入账"
                    is Booking.Already -> "这笔已记过"
                    is Booking.Review -> if (result.possibleDuplicate) "疑似重复，未入账" else "交易信息不足，未入账"
                    Booking.Conflict -> "凭证的金额或方向有冲突"
                    Booking.Deleted -> "这笔已删除"
                    Booking.Ignored -> "这笔已忽略"
                }
                ledger.reportAutomatic(draft.wallet, "$origin · $status")
                if (result is Booking.Saved) try { notifySaved(app, result.entry) }
                catch (error: CancellationException) { throw error }
                catch (error: RuntimeException) {
                    android.util.Log.w("MiaojiNotice", "Result notification unavailable: " + error.javaClass.simpleName)
                }
            } catch (_: SQLException) {
                onStoreError()
                ledger.reportAutomatic(draft.wallet, "账本保存失败")
                Toast.makeText(app, "喵计未能保存本次账目，请检查设备存储空间", Toast.LENGTH_LONG).show()
            }
        }
    }

    private suspend fun notifySaved(context: Context, entry: LedgerEntry) {
        val ledger = Ledger.get(context)
        val wanted = ledger.options.value.promptAfterBooking
        // Persist before opening so interruption (screen off, process death) is recoverable.
        if (wanted) ledger.prompt(entry, true)
        val opened = try { wanted && FloatingLedgerService.showAutomatic(context, entry) }
        catch (error: CancellationException) { throw error }
        catch (_: RuntimeException) { false }
        if (opened) {
            ledger.reportAutomatic(entry.draft.wallet, "已入账 · 已打开备注面板")
            return
        }
        if (wanted) ledger.reportAutomatic(entry.draft.wallet, "已入账 · 可在明细补充分类和备注")
        val manager = context.getSystemService(NotificationManager::class.java)
        if (!manager.areNotificationsEnabled()) {
            if (!context.getSystemService(KeyguardManager::class.java).isKeyguardLocked)
                Toast.makeText(context, "喵计 · 记账成功", Toast.LENGTH_SHORT).show()
            return
        }
        if (Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "自动记账结果", NotificationManager.IMPORTANCE_HIGH))
        val open = PendingIntent.getActivity(context, entry.id.toInt(), Intent(context, MainActivity::class.java)
            .putExtra(ENTRY_ID, entry.id)
            .setAction(FloatingLedgerService.OPEN_LEDGER).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notice = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_ledger).setContentTitle("记账成功").setContentText(if (wanted) "点按补充分类和备注" else "已存入" + entry.draft.book.label)
            .setContentIntent(open).setAutoCancel(true).setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH).setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
        // Notification permission can change between the system callback and the database commit.
        try { manager.notify("entry/" + entry.id, 205, notice.build()) } catch (_: SecurityException) { }
    }
}
