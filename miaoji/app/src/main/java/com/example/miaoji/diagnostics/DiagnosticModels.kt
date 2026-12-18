package com.example.miaoji.diagnostics

data class TargetApp(
    val name: String,
    val packageName: String,
    val priority: Boolean,
    val installed: Boolean = false,
    val versionName: String = "",
    val versionCode: Long = 0,
    val launcherActivity: String = ""
) {
    val versionLabel: String get() = if (installed) "$versionName ($versionCode)" else "未安装"
}

data class EntryRecord(val path: String, val confirmedAt: Long, val appVersion: String)

data class CaptureSession(val packages: Set<String>, val startedElapsed: Long, val deadlineElapsed: Long)

object CapturePolicy {
    const val DURATION_MS = 120_000L
    const val MAX_NOTIFICATIONS = 40
    const val MAX_PAGES = 40

    fun permits(session: CaptureSession?, selected: Set<String>, pkg: String, now: Long): Boolean =
        session != null && now >= session.startedElapsed && now < session.deadlineElapsed &&
            pkg in session.packages && pkg in selected

    fun shouldSkipNode(password: Boolean, editable: Boolean): Boolean = password || editable
}

data class NotificationSample(
    val packageName: String,
    val appVersion: String,
    val capturedAt: Long,
    val postedAt: Long,
    val key: String,
    val source: String,
    val title: String,
    val text: String,
    val bigText: String,
    val subText: String,
    val lines: List<String>,
    val channel: String,
    val extraKeys: List<String>
) {
    val readableFields: List<String> get() = buildList {
        if (title.isNotBlank()) add("标题")
        if (text.isNotBlank()) add("正文")
        if (bigText.isNotBlank()) add("长文本")
        if (subText.isNotBlank()) add("副标题")
        if (lines.any { it.isNotBlank() }) add("多行文本")
    }
    val fingerprint: String get() = listOf(key, postedAt, appVersion, title, text, bigText, subText, lines).toString()
}

data class PageSample(
    val packageName: String,
    val appVersion: String,
    val capturedAt: Long,
    val windowClass: String,
    val nodeCount: Int,
    val skippedInputs: Int,
    val texts: List<String>,
    val viewIds: List<String>,
    val status: String,
    val truncated: Boolean = false,
    val namedProduct: Boolean = false
) {
    val fingerprint: String get() = listOf(packageName, appVersion, windowClass, texts, viewIds, status).toString()
}

data class DiagnosticState(
    val targets: List<TargetApp> = emptyList(),
    val selected: Set<String> = emptySet(),
    val entries: Map<String, EntryRecord> = emptyMap(),
    val notifications: List<NotificationSample> = emptyList(),
    val pages: List<PageSample> = emptyList(),
    val orderCoverage: Map<String, OrderCoverage> = emptyMap(),
    val notificationSession: CaptureSession? = null,
    val pageSession: CaptureSession? = null,
    val notificationConnected: Boolean = false,
    val accessibilityConnected: Boolean = false,
    val storageWarning: String? = null
) {
    fun target(pkg: String): TargetApp? = targets.find { it.packageName == pkg }
}
