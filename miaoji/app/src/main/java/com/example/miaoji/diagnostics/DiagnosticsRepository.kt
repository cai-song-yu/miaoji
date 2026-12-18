package com.example.miaoji.diagnostics

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

class DiagnosticsRepository private constructor(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("local_diagnostics_v1", Context.MODE_PRIVATE)
    private val handler = Handler(Looper.getMainLooper())
    private val mutableState = MutableStateFlow(load())
    val state = mutableState.asStateFlow()

    fun refreshApps() = update { old ->
        val targets = AppCatalog.load(appContext)
        val now = SystemClock.elapsedRealtime()
        old.copy(
            targets = targets,
            selected = old.selected.intersect(targets.filter { it.installed }.map { it.packageName }.toSet()),
            notificationSession = old.notificationSession?.takeIf { now < it.deadlineElapsed },
            pageSession = old.pageSession?.takeIf { now < it.deadlineElapsed }
        )
    }

    fun select(pkg: String, enabled: Boolean) {
        if (state.value.target(pkg)?.installed != true) return
        stopSessions()
        update { it.copy(selected = if (enabled) it.selected + pkg else it.selected - pkg) }
    }

    fun saveEntry(pkg: String, path: String) = update { old ->
        val record = EntryRecord(path.trim().take(500), System.currentTimeMillis(), old.target(pkg)?.versionLabel.orEmpty())
        old.copy(entries = if (record.path.isEmpty()) old.entries - pkg else old.entries + (pkg to record))
    }

    fun startNotifications(): Boolean {
        val current = state.value
        if (!current.notificationConnected || current.selected.isEmpty()) return false
        val session = newSession(current.selected)
        update(false) { it.copy(notificationSession = session) }
        handler.postDelayed({ if (state.value.notificationSession == session) stopNotifications() }, CapturePolicy.DURATION_MS)
        if (!DiagnosticNotificationService.readCurrent()) {
            notificationConnected(false)
            return false
        }
        return true
    }

    fun startPage(pkg: String, singleApp: Boolean = false): Boolean {
        val current = state.value
        if (!current.accessibilityConnected || pkg !in current.selected) return false
        val session = newSession(if (singleApp) setOf(pkg) else current.selected)
        update(false) { it.copy(pageSession = session) }
        handler.postDelayed({ if (state.value.pageSession == session) stopPage() }, CapturePolicy.DURATION_MS)
        return true
    }

    fun stopNotifications() = update(false) { it.copy(notificationSession = null) }
    fun stopPage() = update(false) { it.copy(pageSession = null) }
    fun stopSessions() = update(false) { it.copy(pageSession = null, notificationSession = null) }
    fun notificationConnected(connected: Boolean) = update(false) {
        it.copy(notificationConnected = connected, notificationSession = if (connected) it.notificationSession else null)
    }
    fun accessibilityConnected(connected: Boolean) = update(false) {
        it.copy(accessibilityConnected = connected, pageSession = if (connected) it.pageSession else null)
    }
    fun acceptsNotification(pkg: String): Boolean = CapturePolicy.permits(
        state.value.notificationSession, state.value.selected, pkg, SystemClock.elapsedRealtime()
    )
    fun acceptsPage(pkg: String): Boolean = CapturePolicy.permits(
        state.value.pageSession, state.value.selected, pkg, SystemClock.elapsedRealtime()
    )

    fun addNotification(sample: NotificationSample) {
        if (!acceptsNotification(sample.packageName)) return
        update { old ->
            if (old.notifications.any { it.fingerprint == sample.fingerprint }) old
            else old.copy(notifications = (listOf(sample) + old.notifications).take(CapturePolicy.MAX_NOTIFICATIONS))
        }
    }

    fun addPage(sample: PageSample) {
        if (!acceptsPage(sample.packageName)) return
        update { old ->
            val previous = old.pages.firstOrNull { it.packageName == sample.packageName }
            if (previous?.fingerprint == sample.fingerprint) old
            else old.copy(pages = (listOf(sample) + old.pages).take(CapturePolicy.MAX_PAGES),
                orderCoverage = OrderProbe.update(old.orderCoverage, sample))
        }
    }

    fun clearSamples() = update { it.copy(notifications = emptyList(), pages = emptyList(), orderCoverage = emptyMap(), notificationSession = null, pageSession = null, storageWarning = null) }

    private fun newSession(packages: Set<String>): CaptureSession {
        val now = SystemClock.elapsedRealtime()
        return CaptureSession(packages, now, now + CapturePolicy.DURATION_MS)
    }

    private fun update(persist: Boolean = true, transform: (DiagnosticState) -> DiagnosticState) {
        // Activity, service callbacks and expiry handlers all run on the main looper.
        val previous = mutableState.value
        val next = transform(previous)
        if (next == previous) return
        mutableState.value = next
        if (persist) prefs.edit().putString("state", encode(next).toString()).apply()
    }

    private fun load(): DiagnosticState {
        val targets = AppCatalog.load(appContext)
        val raw = prefs.getString("state", null)
        if (raw == null) return DiagnosticState(targets = targets, selected = targets.filter { it.priority && it.installed }.map { it.packageName }.toSet())
        return try {
            val json = JSONObject(raw)
            val entries = json.optJSONObject("entries") ?: JSONObject()
            val coverage = json.optJSONObject("orderCoverage")
            DiagnosticState(
                targets = targets,
                selected = json.optJSONArray("selected").strings().toSet().intersect(targets.filter { it.installed }.map { it.packageName }.toSet()),
                entries = entries.keys().asSequence().associateWith { key ->
                    val entry = entries.getJSONObject(key)
                    EntryRecord(entry.optString("path"), entry.optLong("at"), entry.optString("version"))
                },
                notifications = json.optJSONArray("notifications").objects().take(CapturePolicy.MAX_NOTIFICATIONS).map { n ->
                    NotificationSample(n.getString("pkg"), n.optString("version"), n.getLong("at"), n.optLong("posted"), n.optString("key"), n.optString("source"), n.optString("title"), n.optString("text"), n.optString("big"), n.optString("sub"), n.optJSONArray("lines").strings(), n.optString("channel"), n.optJSONArray("keys").strings())
                },
                pages = json.optJSONArray("pages").objects().take(CapturePolicy.MAX_PAGES).map { p ->
                    PageSample(p.getString("pkg"), p.optString("version"), p.getLong("at"), p.optString("window"), p.optInt("nodes"), p.optInt("inputs"), p.optJSONArray("texts").strings(), p.optJSONArray("ids").strings(), p.optString("status"), p.optBoolean("truncated"), p.optBoolean("productNameNode"))
                }
                // Sessions deliberately do not survive process death or phone restart.
            ).let { state ->
                val stored = coverage?.keys()?.asSequence()?.associateWith { pkg ->
                    val c = coverage.getJSONObject(pkg)
                    OrderCoverage(c.getString("version"), c.optJSONArray("screens").strings().toSet(), c.optJSONArray("fields").strings().toSet())
                }.orEmpty()
                val summary = state.pages.asReversed().fold(stored) { result, page ->
                    // Re-evaluate retained samples after a parser update, while keeping newer version summaries.
                    if (stored[page.packageName]?.version?.let { it != page.appVersion } == true) result
                    else OrderProbe.update(result, page)
                }
                state.copy(orderCoverage = summary)
            }
        } catch (_: Exception) {
            DiagnosticState(targets = targets, storageWarning = "历史诊断数据未能恢复。请清除样本后重新诊断。")
        }
    }

    private fun encode(state: DiagnosticState): JSONObject = JSONObject().apply {
        put("selected", JSONArray(state.selected.toList()))
        put("orderCoverage", JSONObject().apply {
            state.orderCoverage.forEach { (pkg, c) -> put(pkg, JSONObject().put("version", c.version)
                .put("screens", JSONArray(c.screens.toList())).put("fields", JSONArray(c.fields.toList()))) }
        })
        put("entries", JSONObject().apply {
            state.entries.forEach { (pkg, e) -> put(pkg, JSONObject().put("path", e.path).put("at", e.confirmedAt).put("version", e.appVersion)) }
        })
        put("notifications", JSONArray().apply {
            state.notifications.forEach { n -> put(JSONObject().put("pkg", n.packageName).put("version", n.appVersion).put("at", n.capturedAt).put("posted", n.postedAt).put("key", n.key).put("source", n.source).put("title", n.title).put("text", n.text).put("big", n.bigText).put("sub", n.subText).put("lines", JSONArray(n.lines)).put("channel", n.channel).put("keys", JSONArray(n.extraKeys))) }
        })
        put("pages", JSONArray().apply {
            state.pages.forEach { p -> put(JSONObject().put("pkg", p.packageName).put("version", p.appVersion).put("at", p.capturedAt).put("window", p.windowClass).put("nodes", p.nodeCount).put("inputs", p.skippedInputs).put("texts", JSONArray(p.texts)).put("ids", JSONArray(p.viewIds)).put("status", p.status).put("truncated", p.truncated).put("productNameNode", p.namedProduct)) }
        })
    }

    companion object {
        @Volatile private var instance: DiagnosticsRepository? = null
        fun get(context: Context): DiagnosticsRepository = instance ?: synchronized(this) {
            instance ?: DiagnosticsRepository(context).also { instance = it }
        }
    }
}

private fun JSONArray?.strings(): List<String> = if (this == null) emptyList() else (0 until length()).map { getString(it) }
private fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).map { getJSONObject(it) }
