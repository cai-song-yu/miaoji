package com.example.miaoji.ledger

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Settings
import com.example.miaoji.diagnostics.DiagnosticNotificationService

class RestoreFloatingService : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action !in setOf(Intent.ACTION_MY_PACKAGE_REPLACED, Intent.ACTION_BOOT_COMPLETED)) return
        val ledger = Ledger.get(context)
        com.example.miaoji.diagnostics.NotificationRecoveryJob.sync(context, ledger.options.value.automatic)
        if (ledger.options.value.automatic) DiagnosticNotificationService.reconnectIfAllowed(context)
        if (ledger.options.value.shortcut && !ledger.running.value && Settings.canDrawOverlays(context)) {
            FloatingLedgerService.sync(context)
        }
    }
}
