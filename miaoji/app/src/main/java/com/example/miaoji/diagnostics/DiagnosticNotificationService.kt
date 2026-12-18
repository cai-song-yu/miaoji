package com.example.miaoji.diagnostics

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.example.miaoji.ledger.AutomaticBooking
import com.example.miaoji.ledger.Ledger
import com.example.miaoji.ledger.PaymentReceipt
import java.util.UUID

class DiagnosticNotificationService : NotificationListenerService() {
    private val repository by lazy { DiagnosticsRepository.get(this) }
    private val ledger by lazy { Ledger.get(this) }

    override fun onListenerConnected() {
        connected = this
        resetRebind()
        repository.notificationConnected(true)
        if (ledger.options.value.automatic) {
            // Only recent payment notices still present at rebind may have been missed.
            runCatching { activeNotifications }.getOrNull()?.forEach { capture(it, "服务恢复", fresh = true, diagnosticRead = false) }
        }
    }

    override fun onListenerDisconnected() {
        disconnect()
        reconnectIfAllowed(this)
    }

    override fun onDestroy() {
        disconnect()
        if (ledger.options.value.automatic) reconnectIfAllowed(this)
        super.onDestroy()
    }

    private fun disconnect() {
        if (connected === this) {
            connected = null
            repository.notificationConnected(false)
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) = capture(sbn, "新通知或通知更新", fresh = true)

    private fun capture(sbn: StatusBarNotification, source: String, fresh: Boolean = false, diagnosticRead: Boolean = true) {
        if (sbn.user != Process.myUserHandle()) return
        try { readNotice(sbn, source, fresh, diagnosticRead) } catch (error: RuntimeException) {
            android.util.Log.w("MiaojiNotice", "Unreadable notification: " + error.javaClass.simpleName)
        }
    }

    private fun readNotice(sbn: StatusBarNotification, source: String, fresh: Boolean, diagnosticRead: Boolean) {
        val pkg = sbn.packageName
        val diagnostic = diagnosticRead && repository.acceptsNotification(pkg)
        val now = System.currentTimeMillis()
        val recovery = source == "服务恢复"
        val maxAge = if (recovery) 86_400_000L else 120_000L
        val automatic = fresh && ledger.options.value.watches(pkg) && sbn.postTime >= ledger.automaticSince &&
            now - sbn.postTime in -30_000L..maxAge &&
            sbn.notification.flags and Notification.FLAG_GROUP_SUMMARY == 0
        if (!diagnostic && !automatic) return
        val extras = sbn.notification.extras
        fun text(key: String) = runCatching { extras.getCharSequence(key)?.toString()?.take(2000).orEmpty() }.getOrDefault("")
        val lines = runCatching { extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.take(20)?.map { it.toString().take(1000) }.orEmpty() }.getOrDefault(emptyList())
        val sample = NotificationSample(
            packageName = sbn.packageName,
            appVersion = repository.state.value.target(sbn.packageName)?.versionLabel.orEmpty(),
            capturedAt = System.currentTimeMillis(),
            postedAt = sbn.postTime,
            key = sbn.key,
            source = source,
            title = text(Notification.EXTRA_TITLE),
            text = text(Notification.EXTRA_TEXT),
            bigText = text(Notification.EXTRA_BIG_TEXT),
            subText = text(Notification.EXTRA_SUB_TEXT),
            lines = lines,
            channel = if (Build.VERSION.SDK_INT >= 26) sbn.notification.channelId.orEmpty() else "",
            extraKeys = runCatching { extras.keySet().sorted().take(60) }.getOrDefault(emptyList())
        )
        if (diagnostic) repository.addNotification(sample)
        if (automatic) {
            val body = (listOf(sample.text, sample.bigText) + sample.lines).filter { it.isNotBlank() }.distinct()
            val notification = sbn.notification
            val conversation = notification.category in setOf(Notification.CATEGORY_MESSAGE, Notification.CATEGORY_SOCIAL) ||
                extras.containsKey(Notification.EXTRA_MESSAGES) || extras.containsKey("android.conversationTitle") ||
                extras.getString(Notification.EXTRA_TEMPLATE).orEmpty().endsWith("MessagingStyle")
            val observedAt = if (recovery) sbn.postTime else now
            @Suppress("DEPRECATION")
            val latest = (extras.getParcelableArray(Notification.EXTRA_MESSAGES)?.lastOrNull() as? android.os.Bundle)
                ?.getCharSequence("text")?.toString()?.take(2000)
            val payload = latest?.takeIf { it.isNotBlank() }?.let(::listOf) ?: body
            val heading = sample.title.ifBlank { text(Notification.EXTRA_TITLE_BIG) }
            val draft = PaymentReceipt.freshNotice(pkg, heading, payload,
                paymentChannel(sbn, sample.channel), conversation, sbn.postTime, observedAt)
            if (draft == null) {
                if (pkg == PaymentReceipt.WECHAT && heading in setOf("微信支付通知", "微信支付", "微信支付凭证", "付款凭证", "微信收款助手", "微信收款商业版", "微信支付收款到账通知") &&
                    now - sbn.postTime in 0..120_000L) {
                    ledger.reportAutomatic(pkg, when {
                        payload.none { line -> line.any(Char::isDigit) } -> "通知未显示金额，请检查微信通知详情或打开付款结果页"
                        conversation -> "消息未通过支付凭证校验，请在账单详情点猫头补记"
                        else -> "通知未能核实金额或交易状态，请在账单详情点猫头补记"
                    })
                }
                return
            }
            // Only an identifiable, dated receipt may backfill a longer service outage.
            if (recovery && now - sbn.postTime > 120_000L &&
                (draft.tradeKey == null || draft.paidAt == null || draft.paidAt < ledger.automaticSince)) return
            val issued = notification.`when`.takeIf { it > 0L } ?: sbn.postTime
            if (now - issued !in -30_000L..maxAge || kotlin.math.abs(issued - sbn.postTime) > 120_000L || issued < ledger.automaticSince) return
            val identity = draft.tradeKey ?: listOf(sbn.key, issued, draft.direction, draft.cents, draft.merchant).joinToString("|")
            val eventKey = UUID.nameUUIDFromBytes("notice|$identity".toByteArray()).toString()
            AutomaticBooking.submit(this, draft.copy(eventKey = eventKey), "支付通知")
        }
    }

    // Some versions use an opaque numeric ID. Never use a conversation's contact name as a channel.
    private fun paymentChannel(sbn: StatusBarNotification, id: String): String {
        if (sbn.packageName != PaymentReceipt.WECHAT || Build.VERSION.SDK_INT < 26) return id
        val rank = Ranking()
        val channel = runCatching { if (currentRanking.getRanking(sbn.key, rank)) rank.channel else null }
            .getOrNull() ?: return id
        if (Build.VERSION.SDK_INT >= 30 && channel.conversationId != null) return id
        return when (channel.name?.toString()?.trim()) {
            "微信支付", "微信支付通知", "微信支付凭证", "微信收款助手", "付款通知", "微信收款通知", "收付款通知", "支付通知", "收款通知", "收付款" -> "wcpay"
            else -> id
        }
    }

    private fun snapshot(): Boolean {
        try {
            val current = activeNotifications
            if (current == null) {
                disconnect()
                reconnectIfAllowed(this)
                return false
            }
            current.forEach { capture(it, "诊断开始时的当前通知") }
            return true
        } catch (_: RuntimeException) {
            disconnect()
            reconnectIfAllowed(this)
            return false
        }
    }

    companion object {
        private var connected: DiagnosticNotificationService? = null
        private val main = Handler(Looper.getMainLooper())
        private var retry: Runnable? = null
        fun readCurrent(): Boolean = connected?.snapshot() == true

        private fun resetRebind() {
            retry?.let(main::removeCallbacks)
            retry = null
        }

        fun reconnectIfAllowed(context: Context) {
            if (connected != null || retry != null) return
            val app = context.applicationContext
            val task = object : Runnable {
                var interval = 1500L
                var attempts = 0
                override fun run() {
                    if (connected != null || !DiagnosticPermissions.read(app).notifications) { resetRebind(); return }
                    runCatching { requestRebind(ComponentName(app, DiagnosticNotificationService::class.java)) }
                    attempts++
                    if (attempts >= 4 && !Ledger.get(app).options.value.automatic) { resetRebind(); return }
                    main.postDelayed(this, interval)
                    interval = (interval * 2).coerceAtMost(300_000L)
                }
            }
            retry = task
            main.post(task)
        }
    }
}
