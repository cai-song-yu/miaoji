package com.example.miaoji.diagnostics

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build

object AppCatalog {
    val automaticApps = linkedMapOf(
        "com.tencent.mm" to "微信", "com.eg.android.AlipayGphone" to "支付宝",
        "com.jingdong.app.mall" to "京东", "com.xunmeng.pinduoduo" to "拼多多", "com.taobao.taobao" to "淘宝"
    )
    private val knownApps = listOf(
        TargetApp("支付宝", "com.eg.android.AlipayGphone", true),
        TargetApp("微信", "com.tencent.mm", true),
        TargetApp("淘宝", "com.taobao.taobao", false),
        TargetApp("美团", "com.sankuai.meituan", false),
        TargetApp("淘宝闪购", "me.ele", false),
        TargetApp("拼多多", "com.xunmeng.pinduoduo", false),
        TargetApp("京东", "com.jingdong.app.mall", false),
        TargetApp("闲鱼", "com.taobao.idlefish", false),
        TargetApp("得物", "com.shizhuang.duapp", false)
    )
    val orderPackages = knownApps.filterNot { it.priority }.map { it.packageName }.toSet()
    fun orderName(pkg: String): String? = knownApps.firstOrNull { it.packageName == pkg && !it.priority }?.name

    @Suppress("DEPRECATION")
    fun load(context: Context): List<TargetApp> = knownApps.map { spec ->
        try {
            val pm = context.packageManager
            val info = pm.getPackageInfo(spec.packageName, 0)
            spec.copy(
                installed = true,
                versionName = info.versionName ?: "未提供版本名",
                versionCode = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong(),
                launcherActivity = pm.getLaunchIntentForPackage(spec.packageName)?.component?.flattenToShortString().orEmpty()
            )
        } catch (_: PackageManager.NameNotFoundException) { spec }
        catch (_: SecurityException) { spec }
    }

    fun launcherIntent(context: Context, app: TargetApp): Intent? =
        context.packageManager.getLaunchIntentForPackage(app.packageName)?.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
}
