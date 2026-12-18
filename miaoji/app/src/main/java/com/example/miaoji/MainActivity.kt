package com.example.miaoji

import android.os.Bundle
import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.example.miaoji.diagnostics.DiagnosticPermissions
import com.example.miaoji.diagnostics.DiagnosticNotificationService
import com.example.miaoji.diagnostics.DiagnosticsRepository
import com.example.miaoji.ui.BookApp
import com.example.miaoji.ledger.FloatingLedgerService
import com.example.miaoji.ledger.Ledger

class MainActivity : ComponentActivity() {
    private val repository by lazy { DiagnosticsRepository.get(this) }
    private var permissions by mutableStateOf(DiagnosticPermissions())
    private var requestedEntry by mutableStateOf(0L)
    private var openLedgerRequest by mutableStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (intent.action == FloatingLedgerService.OPEN_LEDGER) {
            requestedEntry = intent.getLongExtra(com.example.miaoji.ledger.AutomaticBooking.ENTRY_ID, 0L)
            openLedgerRequest++
        }
        enableEdgeToEdge()
        setContent { BookApp(repository, permissions, openLedgerRequest, requestedEntry = requestedEntry) }
    }
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.action == FloatingLedgerService.OPEN_LEDGER) {
            requestedEntry = intent.getLongExtra(com.example.miaoji.ledger.AutomaticBooking.ENTRY_ID, 0L)
            openLedgerRequest++
        }
    }
    override fun onResume() {
        super.onResume()
        permissions = DiagnosticPermissions.read(this)
        com.example.miaoji.diagnostics.NotificationRecoveryJob.sync(this, Ledger.get(this).options.value.automatic)
        if (permissions.notifications && !repository.state.value.notificationConnected) DiagnosticNotificationService.reconnectIfAllowed(this)
        repository.refreshApps()
        if (Ledger.get(this).options.value.shortcut) FloatingLedgerService.sync(this)
    }
}
