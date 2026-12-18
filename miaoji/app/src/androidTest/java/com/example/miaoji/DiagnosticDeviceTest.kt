package com.example.miaoji

import android.Manifest
import android.content.pm.PackageManager
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performScrollToIndex
import androidx.test.platform.app.InstrumentationRegistry
import com.example.miaoji.diagnostics.AppCatalog
import com.example.miaoji.diagnostics.DiagnosticState
import com.example.miaoji.diagnostics.NotificationSample
import com.example.miaoji.diagnostics.PageSample
import com.example.miaoji.diagnostics.ReportBuilder
import com.example.miaoji.diagnostics.TargetApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class DiagnosticDeviceTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun coreScreensOpenWithoutGrantingSensitivePermissions() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        org.junit.Assume.assumeTrue("The real book remains private on a locked phone",
            !context.getSystemService(android.app.KeyguardManager::class.java).isKeyguardLocked)
        ActivityScenario.launch(MainActivity::class.java).use {
            compose.onNodeWithText("记一笔").assertIsDisplayed()
            compose.onNodeWithText("收支明细").assertDoesNotExist()
            compose.onNodeWithText("最近记录").assertDoesNotExist()
            compose.onNodeWithText("统计").performClick()
            compose.onNodeWithText("本月支出").assertIsDisplayed()
            compose.onNodeWithText("支出构成").assertDoesNotExist()
            compose.onNodeWithText("支出明细").assertDoesNotExist()
            compose.onNodeWithText("设置").performClick()
            compose.onNodeWithText("主题与外观").assertIsDisplayed()
            compose.onNodeWithText("账本设置").assertDoesNotExist()
            compose.onNodeWithText("主题").assertDoesNotExist()
            compose.onNodeWithText("识别诊断").performScrollTo().performClick()
            compose.onNodeWithText("诊断台").assertIsDisplayed()
            compose.onNode(hasScrollToIndexAction()).performScrollToIndex(0)
            // Both actions are valid for a real device with an existing session.
            compose.onNode(hasText("开始通知诊断 · 2 分钟") or hasText("停止通知诊断")).assertIsDisplayed()
            compose.onNodeWithText("选择 App 开始页面诊断").assertIsDisplayed().performClick()
            compose.onNodeWithText("测试已有订单").assertIsDisplayed()
            compose.onNodeWithText("拼多多").assertIsDisplayed()
            compose.onNodeWithText("诊断记录").performClick()
            compose.onNodeWithText("导出本机诊断报告").assertIsDisplayed()
            compose.onNodeWithContentDescription("返回设置").performClick()
            compose.onNodeWithText("自动记账").performScrollTo().performClick()
            compose.onNodeWithText("支付后自动记账").assertIsDisplayed()
            compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("显示快捷浮窗"))
            compose.onNodeWithText("显示快捷浮窗").assertIsDisplayed()
        }
    }

    @Suppress("DEPRECATION")
    @Test fun diagnosticBuildHasNoNetworkPermissionAndServicesRequireSystemBinding() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val info = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS or PackageManager.GET_SERVICES)
        assertFalse(info.requestedPermissions.orEmpty().contains(Manifest.permission.INTERNET))
        assertTrue("The user must be able to allow the floating service notification",
            Manifest.permission.POST_NOTIFICATIONS in info.requestedPermissions.orEmpty())
        val services = info.services.orEmpty().associateBy { it.name }
        assertEquals(Manifest.permission.BIND_NOTIFICATION_LISTENER_SERVICE, services["com.example.miaoji.diagnostics.DiagnosticNotificationService"]?.permission)
        assertEquals(Manifest.permission.BIND_ACCESSIBILITY_SERVICE, services["com.example.miaoji.diagnostics.DiagnosticAccessibilityService"]?.permission)
    }

    @Test fun installedTargetVersionsAreReadFromDevice() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val apps = AppCatalog.load(context)
        assertEquals(9, apps.size)
        assertTrue(apps.map { it.name }.containsAll(listOf("拼多多", "京东", "闲鱼", "得物")))
        assertTrue(apps.any { it.priority && it.installed })
        apps.filter { it.installed }.forEach { app ->
            assertTrue(app.versionName.isNotBlank())
            assertTrue(app.versionCode > 0)
        }
    }

    @Test fun summaryExportOmitsRawTextsUntilExplicitlyIncluded() {
        val app = TargetApp("测试 App", "test.app", true, true, "1", 1)
        val notification = NotificationSample("test.app", "1", 1, 1, "key", "测试", "private_title", "private_body", "", "", emptyList(), "", emptyList())
        val page = PageSample("test.app", "1", 1, "TestActivity", 1, 0, listOf("private_page_text"), listOf("private_view_id"), "已取得可见文本")
        val state = DiagnosticState(targets = listOf(app), notifications = listOf(notification), pages = listOf(page))
        val summary = ReportBuilder.build(state, false)
        val detailed = ReportBuilder.build(state, true)
        listOf("private_title", "private_body", "private_page_text", "private_view_id").forEach {
            assertFalse(summary.contains(it))
            assertTrue(detailed.contains(it))
        }
    }
}
