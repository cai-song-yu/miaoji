package com.example.miaoji.diagnostics

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.provider.Settings
import android.view.accessibility.AccessibilityManager

data class DiagnosticPermissions(val notifications: Boolean = false, val accessibility: Boolean = false) {
    companion object {
        fun read(context: Context): DiagnosticPermissions {
            val listener = ComponentName(context, DiagnosticNotificationService::class.java)
            fun listed(setting: String, component: ComponentName) = runCatching {
                Settings.Secure.getString(context.contentResolver, setting)
                    ?.split(':')?.any { ComponentName.unflattenFromString(it) == component } == true
            }.getOrDefault(false)
            val notifications = if (Build.VERSION.SDK_INT >= 27) runCatching {
                context.getSystemService(NotificationManager::class.java).isNotificationListenerAccessGranted(listener)
            }.getOrElse { listed("enabled_notification_listeners", listener) }
            else listed("enabled_notification_listeners", listener)
            val pageService = ComponentName(context, DiagnosticAccessibilityService::class.java)
            val accessibility = listed(Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, pageService) || runCatching {
                val manager = context.getSystemService(AccessibilityManager::class.java)
                manager.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK).any {
                    val service = it.resolveInfo.serviceInfo
                    service.packageName == pageService.packageName && service.name == pageService.className
                }
            }.getOrDefault(false)
            return DiagnosticPermissions(notifications, accessibility)
        }
    }
}
