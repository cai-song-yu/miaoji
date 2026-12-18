package com.example.miaoji.ui

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.example.miaoji.ledger.FloatingLedgerService
import com.example.miaoji.ledger.AutomaticBooking

private enum class NotificationAccess(val detail: String, val action: String?) {
    READY("已允许。浮窗运行时，通知栏会显示「喵计记账浮窗已开启」。", "管理常驻通知"),
    REQUEST("尚未允许喵计发送通知。开启后，可以从通知栏返回账本。", "允许喵计发送通知"),
    APP_OFF("喵计的通知已关闭。进入系统设置，打开「允许通知」。", "打开喵计通知设置"),
    CHANNEL_OFF("喵计已获通知权限。请打开「记账浮窗」通知类别。", "打开记账浮窗通知设置"),
    RESTRICTED("设备管理策略已关闭喵计的通知权限。请联系设备管理员。", null)
}

private fun Context.notificationAccess(requested: Boolean, channelId: String): NotificationAccess {
    if (Build.VERSION.SDK_INT >= 33) {
        val permission = Manifest.permission.POST_NOTIFICATIONS
        if (checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED) {
            return when {
                packageManager.isPermissionRevokedByPolicy(permission, packageName) -> NotificationAccess.RESTRICTED
                requested -> NotificationAccess.APP_OFF
                else -> NotificationAccess.REQUEST
            }
        }
    }
    val manager = getSystemService(NotificationManager::class.java)
    if (!manager.areNotificationsEnabled()) return NotificationAccess.APP_OFF
    if (Build.VERSION.SDK_INT >= 26 &&
        manager.getNotificationChannel(channelId)?.importance == NotificationManager.IMPORTANCE_NONE) {
        return NotificationAccess.CHANNEL_OFF
    }
    return NotificationAccess.READY
}

private fun Context.openFloatingNotificationSettings(channel: Boolean, channelId: String) {
    val appInfo = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))
    val settings = when {
        Build.VERSION.SDK_INT >= 26 && channel ->
            Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                .putExtra(Settings.EXTRA_CHANNEL_ID, channelId)
        Build.VERSION.SDK_INT >= 26 ->
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
        else -> appInfo
    }
    if (runCatching { startActivity(settings) }.isFailure && runCatching { startActivity(appInfo) }.isFailure) {
        Toast.makeText(this, "请打开系统设置 → 应用 → 喵计 → 通知。", Toast.LENGTH_LONG).show()
    }
}

@Composable
internal fun FloatingNotificationPreference(automatic: Boolean = false) {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("notification_prompt", Context.MODE_PRIVATE) }
    val channelId = if (automatic) AutomaticBooking.CHANNEL else FloatingLedgerService.CHANNEL
    fun readAccess() = context.notificationAccess(prefs.getBoolean("requested", false), channelId)
    var access by remember(context, channelId) { mutableStateOf(readAccess()) }
    fun refresh() {
        val updated = readAccess()
        if (access != NotificationAccess.READY && updated == NotificationAccess.READY) {
            FloatingLedgerService.refreshVisibleNotification()
        }
        access = updated
    }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { refresh() }
    val lifecycle = context.hostActivity()?.lifecycle
    DisposableEffect(lifecycle, context, channelId) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) refresh() }
        lifecycle?.addObserver(observer)
        onDispose { lifecycle?.removeObserver(observer) }
    }
    Panel {
        Text(if (automatic) "入账结果通知" else "浮窗常驻通知", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Text(when {
            automatic && access == NotificationAccess.READY -> "自动入账时可收到「记账成功」提醒。"
            automatic && access == NotificationAccess.CHANNEL_OFF -> "请在系统通知设置中打开「自动记账结果」。"
            else -> access.detail
        }, style = MaterialTheme.typography.bodyMedium)
        access.action?.let { label ->
            OutlinedButton(onClick = {
                if (access == NotificationAccess.REQUEST && Build.VERSION.SDK_INT >= 33) {
                    prefs.edit().putBoolean("requested", true).apply()
                    request.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    val channelExists = Build.VERSION.SDK_INT >= 26 && context
                        .getSystemService(NotificationManager::class.java).getNotificationChannel(channelId) != null
                    context.openFloatingNotificationSettings(channelExists && access != NotificationAccess.APP_OFF, channelId)
                }
            }) { Text(if (automatic && (access == NotificationAccess.READY || access == NotificationAccess.CHANNEL_OFF)) "管理入账通知" else label) }
        }
    }
}
