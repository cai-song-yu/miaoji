package com.example.miaoji.diagnostics

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.app.KeyguardManager
import android.os.PowerManager
import com.example.miaoji.ledger.AutomaticBooking
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.example.miaoji.ledger.FloatingLedgerService
import com.example.miaoji.ledger.Ledger
import com.example.miaoji.ledger.PaymentReceipt
import com.example.miaoji.ledger.Receipt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import java.util.UUID

data class TapReading(val receipt: Receipt? = null, val hint: String = "请打开一笔已付款的账单或订单详情，再点猫头")

class DiagnosticAccessibilityService : AccessibilityService() {
    private val repository by lazy { DiagnosticsRepository.get(this) }
    private val ledger by lazy { Ledger.get(this) }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val handler = Handler(Looper.getMainLooper())
    private var pending: Runnable? = null
    private var pendingPackage = ""
    private var lastCapture = 0L
    private var windowClass = ""
    private var windowPackage = ""
    private var stateWindowId = -1
    private var configuration: Job? = null
    private var lastReceipt: Receipt? = null
    private var lastWindow = -1
    private var lastTapSignature: UUID? = null
    private var episode = ""
    private var lastOffered: Receipt? = null
    private val checkouts = mutableMapOf<String, Pair<String, Long>>()
    private val walletCheckouts = mutableMapOf<String, Pair<Long, Long>>()
    private var imageJob: Job? = null
    private var imageWindow: Pair<String, Int>? = null
    private var lastImageAttempt = 0L
    private var imageAttempts = 0

    override fun onServiceConnected() {
        connected = this
        if (ledger.options.value.automatic) DiagnosticNotificationService.reconnectIfAllowed(this)
        if (ledger.options.value.shortcut && !ledger.running.value) FloatingLedgerService.sync(this)
        configuration?.cancel()
        configuration = scope.launch {
            combine(repository.state, ledger.options, ledger.running) { state, options, running ->
                val shortcut = options.shortcut && running
                val sources = if (options.automatic) options.automaticApps.intersect(AppCatalog.automaticApps.keys) else emptySet()
                val packages = state.pageSession?.packages.orEmpty() + sources + if (shortcut) state.selected else emptySet()
                packages to (shortcut || sources.isNotEmpty())
            }.distinctUntilChanged().collectLatest { (packages, needWindows) ->
                cancelPending()
                checkouts.clear()
                walletCheckouts.clear()
                resetImage()
                forgetReceipt()
                windowPackage = ""
                windowClass = ""
                stateWindowId = -1
                // A vendor service can be bound before it supplies its AccessibilityServiceInfo.
                // Reconfigure this binding without touching the user's system permission.
                var backoff = 250L
                while (connected === this@DiagnosticAccessibilityService) {
                    val ready = runCatching {
                        val info = serviceInfo ?: return@runCatching false
                        info.packageNames = packages.ifEmpty { setOf(packageName) }.toTypedArray()
                        val flag = AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
                        info.flags = if (needWindows) info.flags or flag else info.flags and flag.inv()
                        serviceInfo = info
                        true
                    }.getOrDefault(false)
                    repository.accessibilityConnected(ready)
                    if (ready) break
                    delay(backoff)
                    backoff = (backoff * 2).coerceAtMost(15_000L)
                }
            }
        }
    }

    private fun automatic(pkg: String) = ledger.options.value.watches(pkg)
    private fun unlocked() = !getSystemService(KeyguardManager::class.java).isKeyguardLocked &&
        getSystemService(PowerManager::class.java).isInteractive

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString() ?: return
        if (!automatic(pkg) && pkg !in repository.state.value.selected) return
        if (pkg != windowPackage) {
            forgetReceipt()
            resetImage()
            windowPackage = pkg
            windowClass = ""
            stateWindowId = -1
        }
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            val cls = event.className?.toString().orEmpty()
            if (event.windowId != stateWindowId || cls != windowClass && !cls.startsWith("android.")) {
                cancelPending()
                resetImage()
                forgetReceipt()
                windowClass = cls
                stateWindowId = event.windowId
            }
        }
        if (!repository.acceptsPage(pkg) && !automatic(pkg)) return
        if (pending != null && pendingPackage == pkg) return
        cancelPending()
        scheduleRead(pkg, event.windowId, event.className?.toString().orEmpty(), retries = if (pkg == PaymentReceipt.WECHAT) 3 else 2,
            delayMs = if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) 16L
                else maxOf(40L, 180L - (SystemClock.elapsedRealtime() - lastCapture)))
    }

    private fun scheduleRead(pkg: String, expectedId: Int, fallbackClass: String, retries: Int, delayMs: Long) {
        pendingPackage = pkg
        pending = Runnable {
            pending = null
            val diagnostic = repository.acceptsPage(pkg)
            if (windowPackage != pkg || !diagnostic && (!automatic(pkg) || !unlocked() ||
                    !PaymentReceipt.canInspectWindow(pkg, windowClass.ifBlank { fallbackClass }))) return@Runnable
            val root = rootForPackage(pkg, expectedId)
            if (root == null) {
                if (retries > 0) scheduleRead(pkg, expectedId, fallbackClass, retries - 1, if (retries >= 2) 180L else 420L)
                else if (diagnostic) repository.addPage(emptyPage(pkg, windowClass, "未取得当前付款窗口"))
                return@Runnable
            }
            try {
                lastCapture = SystemClock.elapsedRealtime()
                val cls = if (root.windowId == stateWindowId) windowClass.ifBlank { fallbackClass } else fallbackClass
                if (!diagnostic && !PaymentReceipt.canInspectWindow(pkg, cls)) return@Runnable
                val page = readPage(root, pkg, cls)
                if (diagnostic) repository.addPage(page)
                if (automatic(pkg) && unlocked() && page.skippedInputs == 0) {
                    observePayment(page, root.windowId)
                    if (retries == 0 && pkg == PaymentReceipt.WECHAT && lastOffered == null &&
                        PaymentReceipt.resultImageAllowed(pkg, cls, page.texts) && imageJob?.isActive != true &&
                        (Build.VERSION.SDK_INT < 34 || !ledger.options.value.automaticImages)) {
                        ledger.reportAutomatic(pkg, "付款结果页信息不足，可在账单详情点猫头补记")
                    }
                    // A payment activity can deliver its only content-change event before its receipt is laid out.
                    if (retries > 0 && lastOffered == null && (PaymentReceipt.walletActivity(pkg, cls) ||
                            pkg == PaymentReceipt.WECHAT && PaymentReceipt.canInspectWindow(pkg, cls) ||
                            PaymentReceipt.resultImageAllowed(pkg, cls, page.texts))) {
                        scheduleRead(pkg, root.windowId, cls, retries - 1, when (retries) { 3 -> 120L; 2 -> 250L; else -> 600L })
                    }
                }
            } catch (_: IllegalStateException) {
                if (diagnostic) repository.addPage(emptyPage(pkg, windowClass, "窗口已切换"))
            } finally { release(root) }
        }.also { handler.postDelayed(it, delayMs) }
    }

    // Overlays, keyboards and payment transitions can briefly own the active root. Only fall
    // back to the focused application matching the event, never an arbitrary visible window.
    private fun rootForPackage(pkg: String, id: Int): AccessibilityNodeInfo? {
        fun matches(node: AccessibilityNodeInfo?) = node != null && node.packageName?.toString() == pkg &&
            (id < 0 || node.windowId == id)
        val active = runCatching { rootInActiveWindow }.getOrNull()
        if (matches(active)) return active
        active?.let(::release)
        val visible = runCatching { windows }.getOrNull().orEmpty()
        return try {
            val focused = visible.singleOrNull { it.isFocused && it.type == AccessibilityWindowInfo.TYPE_APPLICATION && (id < 0 || it.id == id) }
            val node = runCatching { focused?.root }.getOrNull()
            if (matches(node)) node else { node?.let(::release); null }
        } finally {
            @Suppress("DEPRECATION")
            visible.forEach { it.recycle() }
        }
    }

    private fun observePayment(page: PageSample, windowId: Int) {
        val pkg = page.packageName
        if (!PaymentReceipt.canInspectWindow(pkg, page.windowClass)) return
        val elapsed = SystemClock.elapsedRealtime()
        if (pkg !in PaymentReceipt.wallets) PaymentReceipt.checkoutId(page.texts)?.let { checkouts[pkg] = it to elapsed }
        val checkout = checkouts[pkg]?.takeIf { elapsed - it.second in 0..120_000L }?.first
        PaymentReceipt.checkoutAmount(pkg, page.windowClass, page.texts)?.let { walletCheckouts[pkg] = it to elapsed }
        val walletAmount = walletCheckouts[pkg]?.takeIf { elapsed - it.second in 0..120_000L }?.first
        fun parse(texts: List<String>) = PaymentReceipt.livePage(pkg, page.windowClass, texts, page.capturedAt, checkout, walletAmount)
        fun offer(receipt: Receipt, origin: String) {
            val tracked = track(receipt, windowId) ?: return
            if (tracked != lastOffered) {
                lastOffered = tracked
                AutomaticBooking.submit(this, tracked.draft, origin) { if (lastOffered == tracked) lastOffered = null }
            }
        }
        val receipt = parse(page.texts)
        if (receipt != null) { offer(receipt, "付款页面"); return }
        if (!PaymentReceipt.resultImageAllowed(pkg, page.windowClass, page.texts)) {
            if (page.texts.isNotEmpty()) { forgetReceipt(); resetImage() }
            return
        }
        if (Build.VERSION.SDK_INT < 34 || !ledger.options.value.automaticImages || imageJob?.isActive == true) return
        val key = pkg to windowId
        if (imageWindow != key) { imageWindow = key; imageAttempts = 0 }
        if (imageAttempts >= 2) return
        imageJob = scope.launch {
            fun active() = connected === this@DiagnosticAccessibilityService && automatic(pkg) &&
                ledger.options.value.automaticImages && unlocked() && windowPackage == pkg && imageWindow == key
            while (imageAttempts < 2 && active()) {
                if (imageAttempts > 0) delay((1800L - (SystemClock.elapsedRealtime() - lastImageAttempt)).coerceAtLeast(0L))
                if (!active()) return@launch
                val current = rootForPackage(pkg, windowId) ?: return@launch
                val before = try { readPage(current, pkg, page.windowClass) } finally { release(current) }
                if (before.skippedInputs != 0 || !PaymentReceipt.resultImageAllowed(pkg, page.windowClass, before.texts)) return@launch
                parse(before.texts)?.let { offer(it, "付款页面"); return@launch }
                imageAttempts++
                lastImageAttempt = SystemClock.elapsedRealtime()
                val image = WindowBillText.read(this@DiagnosticAccessibilityService, windowId)
                if (!active()) return@launch
                val same = rootForPackage(pkg, windowId) ?: return@launch
                release(same)
                parse(image.lines)?.let { offer(it, "付款页图像"); return@launch }
                if (image.error != null && !image.retryable || imageAttempts >= 2) {
                    ledger.reportAutomatic(pkg, image.error ?: "付款页图像未读到完整的支付结果")
                    return@launch
                }
            }
        }
    }

    private fun resetImage() {
        imageJob?.cancel()
        imageJob = null
        imageWindow = null
        imageAttempts = 0
    }

    // A non-focusable shortcut may briefly be the active (last touched) window.
    // In that case read only the currently input-focused application, never a background window.
    private fun rootForTap(): AccessibilityNodeInfo? {
        val active = runCatching { rootInActiveWindow }.getOrNull()
        if (active != null && active.packageName?.toString() != packageName) return active
        active?.let(::release)
        val visible = runCatching { windows }.getOrNull().orEmpty()
        return try {
            visible.singleOrNull { it.isFocused && it.type == AccessibilityWindowInfo.TYPE_APPLICATION }?.root
        } finally {
            @Suppress("DEPRECATION")
            visible.forEach { it.recycle() }
        }
    }

    private suspend fun readForTap(): TapReading {
        var candidate = rootForTap()
        if (candidate == null) {
            delay(160)
            if (connected !== this) return TapReading(hint = "页面服务已断开，请在喵计设置检查连接")
            candidate = rootForTap()
        }
        val root = candidate ?: return TapReading(hint = "当前窗口没有可读内容，请打开完整账单详情")
        val pkg = root.packageName?.toString().orEmpty()
        val windowId = root.windowId
        val cls = if (pkg == windowPackage && windowId == stateWindowId) windowClass else ""
        val page = try {
            if (pkg !in repository.state.value.selected) return TapReading(hint = "请在已选支付或购物 App 的单笔详情页点猫头")
            readPage(root, pkg, cls)
        } finally { release(root) }

        fun parse(lines: List<String>) = if (pkg in AppCatalog.orderPackages) PaymentReceipt.shoppingPage(pkg, lines)
            else PaymentReceipt.page(pkg, cls, lines, page.capturedAt)
        fun usable(receipt: Receipt?) = receipt?.draft?.let { it.complete && (it.identities.isNotEmpty() || it.paidAt != null) } == true
        var lines = page.texts
        var receipt = parse(lines)
        var route = "text"
        var imageCount = 0
        fun isList() = lines.any { it.trim() in setOf("全部账单", "全部交易类型", "全部订单", "订单列表") } &&
            lines.none { it.trim() in setOf("账单详情", "订单详情", "交易详情") }
        var hint = if (isList()) "这是账单列表，请先打开要记的那一笔" else "请展开单笔详情中的金额、状态和订单信息，再点猫头"
        if (!usable(receipt) && !isList() && page.skippedInputs == 0) {
            if (Build.VERSION.SDK_INT >= 34 && ledger.options.value.imageReading) {
                val image = WindowBillText.read(this, windowId)
                route = if (image.error == null) "image" else image.error
                imageCount = image.lines.size
                val latest = rootForTap()
                val stillHere = try { latest?.windowId == windowId && latest.packageName?.toString() == pkg } finally { latest?.let(::release) }
                if (!stillHere || pkg !in repository.state.value.selected || connected !== this) return TapReading(hint = "页面已切换，请在要记的账单上重新点猫头")
                val visual = parse(image.lines)
                if (usable(visual) || receipt == null && visual != null) {
                    receipt = visual
                    lines = image.lines
                }
                hint = image.error ?: if (image.lines.any { it.contains("全部账单") }) "请从微信账单列表点开一笔详情，再点猫头"
                    else "已读取画面，仍缺少单笔交易信息；请展开账单详情"
            } else if (lines.isEmpty()) {
                hint = if (Build.VERSION.SDK_INT < 34) "页面没有公开文字；当前系统不支持单窗口图像识别"
                    else "页面没有公开文字，可在「设置 → 自动记账」开启点按图像识别"
            }
        }
        val signature = if (receipt != null && receipt.draft.reference == null)
            UUID.nameUUIDFromBytes(lines.joinToString("\u001f").toByteArray()) else null
        android.util.Log.i("MiaojiRead", "app=$pkg route=$route nodes=${page.nodeCount} texts=${page.texts.size} imageLines=$imageCount amount=${receipt?.draft?.cents != null} direction=${receipt?.draft?.direction != null} time=${receipt?.draft?.paidAt != null} id=${receipt?.draft?.reference != null}")
        return TapReading(track(receipt, windowId, signature), hint)
    }

    private fun track(receipt: Receipt?, windowId: Int, tapSignature: UUID? = null): Receipt? {
        if (receipt == null) { forgetReceipt(); return null }
        val previous = lastReceipt?.draft
        val next = receipt.draft
        val newTrade = previous == null || lastWindow != windowId || previous.wallet != next.wallet ||
            (previous.reference != null && next.reference != null && previous.reference != next.reference) ||
            (previous.merchant.isNotBlank() && next.merchant.isNotBlank() && previous.merchant != next.merchant) ||
            (previous.direction != null && next.direction != null && previous.direction != next.direction) ||
            (lastTapSignature != null && tapSignature != null && lastTapSignature != tapSignature) ||
            (previous.cents != null && next.cents != null && previous.cents != next.cents) ||
            (previous.paidAt != null && next.paidAt != null && previous.paidAt != next.paidAt)
        if (newTrade) {
            episode = UUID.randomUUID().toString()
            lastOffered = null
            lastTapSignature = null
        }
        if (tapSignature != null) lastTapSignature = tapSignature
        lastWindow = windowId
        return receipt.copy(draft = next.copy(eventKey = episode)).also { lastReceipt = it }
    }

    private fun forgetReceipt() {
        lastReceipt = null
        lastOffered = null
        lastWindow = -1
        lastTapSignature = null
    }

    private fun emptyPage(pkg: String, cls: String, reason: String) = PageSample(pkg,
        repository.state.value.target(pkg)?.versionLabel.orEmpty(), System.currentTimeMillis(), cls, 0, 0, emptyList(), emptyList(), reason)

    private fun readPage(root: AccessibilityNodeInfo, pkg: String, cls: String): PageSample {
        val texts = linkedSetOf<String>()
        val ids = linkedSetOf<String>()
        var count = 0
        var inputs = 0
        var truncated = false
        var namedProduct = false

        fun visit(node: AccessibilityNodeInfo, depth: Int) {
            if (count >= 600 || depth > 32) { truncated = true; return }
            count++
            if (node.packageName != null && node.packageName.toString() != pkg) return
            if (CapturePolicy.shouldSkipNode(node.isPassword, node.isEditable)) { inputs++; return }
            if (node.isVisibleToUser && pkg in AppCatalog.orderPackages && !node.text.isNullOrBlank() &&
                productId.containsMatchIn(node.viewIdResourceName.orEmpty().substringAfterLast('/'))) namedProduct = true
            if (node.isVisibleToUser && texts.size < 140) {
                listOfNotNull(node.text, node.contentDescription).forEach { value ->
                    value.toString().trim().takeIf { it.isNotEmpty() }?.let { texts.add(it.take(1400)) }
                }
            } else if (texts.size >= 140) truncated = true
            node.viewIdResourceName?.takeIf { it.isNotBlank() && ids.size < 80 }?.let(ids::add)
            for (i in 0 until node.childCount) {
                if (count >= 600) { truncated = true; break }
                val child = node.getChild(i) ?: continue
                try { visit(child, depth + 1) } finally { release(child) }
            }
        }

        return try {
            visit(root, 0)
            emptyPage(pkg, cls, if (texts.isEmpty()) "取得控件树，但没有可读文本" else "已取得可见文本").copy(
                nodeCount = count, skippedInputs = inputs, texts = texts.toList(), viewIds = ids.toList(), truncated = truncated, namedProduct = namedProduct)
        } catch (_: RuntimeException) { emptyPage(pkg, cls, "页面读取中断，请重新打开目标页面") }
    }

    private fun cancelPending() {
        pending?.let(handler::removeCallbacks)
        pending = null
    }
    @Suppress("DEPRECATION")
    private fun release(node: AccessibilityNodeInfo) = node.recycle()
    override fun onInterrupt() { cancelPending(); resetImage(); forgetReceipt() }
    private fun disconnected() {
        configuration?.cancel()
        cancelPending()
        resetImage()
        checkouts.clear()
        walletCheckouts.clear()
        forgetReceipt()
        if (connected === this) {
            connected = null
            repository.accessibilityConnected(false)
        }
    }
    override fun onUnbind(intent: Intent?): Boolean {
        disconnected()
        return super.onUnbind(intent)
    }
    override fun onDestroy() {
        disconnected()
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private val productId = Regex("(?:goods|product|item|sku|ware|auction)[_a-z]*(?:title|name)", RegexOption.IGNORE_CASE)
        private var connected: DiagnosticAccessibilityService? = null
        internal suspend fun receiptForTap(context: android.content.Context): TapReading {
            connected?.takeIf { it.repository.state.value.accessibilityConnected }?.let { return it.readForTap() }
            if (!DiagnosticPermissions.read(context).accessibility) return TapReading(hint = "首次使用请在「设置 → 识别诊断」开启页面读取")
            val repository = DiagnosticsRepository.get(context)
            val service = kotlinx.coroutines.withTimeoutOrNull(8000) {
                repository.state.first { it.accessibilityConnected && connected != null }
                connected
            }
            return service?.readForTap() ?: TapReading(hint = "授权仍有效，系统暂未接通页面服务，恢复后即可继续记账")
        }
    }
}
