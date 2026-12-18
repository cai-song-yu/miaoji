package com.example.miaoji.diagnostics

import android.os.Build
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

object ReportBuilder {
    fun build(state: DiagnosticState, includeText: Boolean): String = buildString {
        appendLine("喵计 · 本地诊断报告 / 0.4.2")
        appendLine("导出时间：${formatTime(System.currentTimeMillis())} (${TimeZone.getDefault().id})")
        appendLine("设备：${Build.MANUFACTURER} ${Build.MODEL} / Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
        appendLine("原始文本：${if (includeText) "用户选择包含" else "未包含"}")
        appendLine("说明：通知发布时间是系统通知时间；正文中的交易时间需另行核对。未取得样本不代表该 App 不支持读取。")
        appendLine()
        state.targets.forEach { app ->
            appendLine("【${app.name}】${if (app.priority) "优先验证" else "可选订单来源"}")
            appendLine("包名：${app.packageName}")
            appendLine("当前版本：${app.versionLabel}")
            appendLine("本次选择：${if (app.packageName in state.selected) "已选" else "未选"}")
            appendLine("系统启动入口：${app.launcherActivity.ifBlank { "未取得" }}")
            val entry = state.entries[app.packageName]
            appendLine("实际操作路径：${entry?.path ?: "待实机确认"}")
            if (entry != null) appendLine("入口确认时间：${formatTime(entry.confirmedAt)}；当时版本：${entry.appVersion}")
            val notifications = state.notifications.filter { it.packageName == app.packageName }
            val pages = state.pages.filter { it.packageName == app.packageName }
            appendLine("通知样本：${notifications.size} 条；页面样本：${pages.size} 条")
            appendLine("通知已见字段：${notifications.flatMap { it.readableFields }.distinct().joinToString("、").ifBlank { "待采样或内容为空" }}")
            appendLine("页面文本可读样本：${pages.count { it.texts.isNotEmpty() }} 条")
            if (app.packageName in AppCatalog.orderPackages) {
                val coverage = state.orderCoverage[app.packageName]
                appendLine(coverage?.let { "订单字段实测版本 ${it.version}\n${it.summary()}" } ?: "订单字段待采样")
            } else appendLine("支付结果请在账本中核对金额、收支方向、交易时间和交易对方。")
            notifications.forEachIndexed { index, n ->
                appendLine("  通知 ${index + 1}：${formatTime(n.capturedAt)} / ${n.source} / 版本 ${n.appVersion}")
                appendLine("  系统发布时间：${formatTime(n.postedAt)}；可读字段：${n.readableFields.joinToString("、").ifBlank { "无文本" }}")
                appendLine("  通知通道：${n.channel.ifBlank { "未提供" }}；附加字段名：${n.extraKeys.joinToString()}")
                if (includeText) {
                    appendLine("  标题：${n.title}")
                    appendLine("  正文：${n.text}")
                    appendLine("  长文本：${n.bigText}")
                    appendLine("  副标题：${n.subText}")
                    appendLine("  多行文本：${n.lines.joinToString(" | ")}")
                }
            }
            pages.forEachIndexed { index, p ->
                appendLine("  页面 ${index + 1}：${formatTime(p.capturedAt)} / ${p.status} / 版本 ${p.appVersion}")
                appendLine("  窗口类名：${p.windowClass.ifBlank { "未提供" }}")
                if (p.packageName in AppCatalog.orderPackages) OrderProbe.inspect(p.texts, p.namedProduct)?.let { order ->
                    appendLine("  ${order.screen} · 已见字段 ${order.fields.joinToString("、").ifEmpty { "待核对" }}")
                    if (includeText) appendLine("  下单时间 ${order.orderTime ?: "未见"}；支付时间 ${order.paymentTime ?: "未见"}")
                }
                appendLine("  节点 ${p.nodeCount}；跳过输入框 ${p.skippedInputs}；文本 ${p.texts.size}；控件标识 ${p.viewIds.size}；达到采样上限 ${p.truncated}")
                if (includeText) {
                    appendLine("  可见文本与描述：\n${p.texts.joinToString("\n")}")
                    appendLine("  控件标识：\n${p.viewIds.joinToString("\n")}")
                }
            }
            appendLine()
        }
        appendLine("诊断台负责授权与采样，App 与入口保留各版本的实测字段，诊断记录可以导出报告，账本显示待确认与已入账的记录。")
        appendLine("采样范围：用户手动开始、每次两分钟、仅选定 App；通知和页面各保留最新 40 条；页面最多 600 个节点。")
    }
}

fun formatTime(timestamp: Long): String = if (timestamp <= 0) "未提供" else
    SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA).format(Date(timestamp))
