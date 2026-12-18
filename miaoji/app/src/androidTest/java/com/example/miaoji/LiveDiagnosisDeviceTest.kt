package com.example.miaoji

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.app.KeyguardManager
import android.app.UiAutomation
import android.content.ComponentName
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.os.PowerManager
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.miaoji.diagnostics.AppCatalog
import com.example.miaoji.diagnostics.DiagnosticPermissions
import com.example.miaoji.diagnostics.DiagnosticsRepository
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LiveDiagnosisDeviceTest {
    private val runner = InstrumentationRegistry.getInstrumentation()
    private val context = runner.targetContext
    private val repo by lazy { DiagnosticsRepository.get(context) }
    private lateinit var ui: UiAutomation

    @Test fun startAndStopFromDashboardAndOpenAnInstalledOrderSource() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("diagnosis") == "yes")
        assertTrue("Unlock the test phone to run the diagnostic buttons",
            context.getSystemService(PowerManager::class.java).isInteractive &&
                !context.getSystemService(KeyguardManager::class.java).isKeyguardLocked)
        // The default automation connection would disable the very service under test.
        ui = runner.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
        ui.serviceInfo = ui.serviceInfo.apply { flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS }
        waitFor("Unlock the phone before starting the live diagnostic test") { foreground() != null }
        val previousPackage = requireNotNull(foreground())
        val original = repo.state.value
        assertTrue("A diagnostic session is already active", original.notificationSession == null && original.pageSession == null)
        val requestedPackage = InstrumentationRegistry.getArguments().getString("shop")
        val target = original.targets.filter {
            it.installed && it.launcherActivity.isNotBlank() && it.packageName in AppCatalog.orderPackages &&
                (requestedPackage == null || it.packageName == requestedPackage)
        }
            .minByOrNull { app -> original.pages.count { it.packageName == app.packageName } }
            ?: throw AssertionError("No installed shopping source with a launcher for ${requestedPackage ?: "default selection"}")
        try {
            showDashboard()
            val permissions = DiagnosticPermissions.read(context)
            assertTrue("Notification access must be granted on the test phone", permissions.notifications)
            assertTrue("Page accessibility access must be granted on the test phone", permissions.accessibility)
            if (original.selected.isEmpty()) runner.runOnMainSync { repo.select(target.packageName, true) }

            click("开始通知诊断 · 2 分钟")
            waitFor("Notification service did not bind and start an active session") {
                val state = repo.state.value
                state.notificationConnected && state.selected.any(repo::acceptsNotification)
            }
            click("停止通知诊断")
            waitFor("Notification session did not stop") { repo.state.value.notificationSession == null }
            click("选择 App 开始页面诊断")
            val since = System.currentTimeMillis()
            click(target.name, scroll = true)
            waitFor("Page service did not bind and start a single-source session") {
                val state = repo.state.value
                state.accessibilityConnected && state.pageSession?.packages == setOf(target.packageName) && repo.acceptsPage(target.packageName)
            }
            waitFor("Shopping source did not reach the foreground") { foreground() == target.packageName }
            fun newPage() = repo.state.value.pages.firstOrNull { it.packageName == target.packageName && it.capturedAt >= since }
            val readableSample = poll(8_000) { newPage()?.texts?.isNotEmpty() == true }
            // An unchanged home page can be suppressed by the repository's persistent sample deduplication.
            val readableWindow = foregroundRoot()?.let { it.packageName == target.packageName && it.childCount > 0 } == true
            runner.sendStatus(2, Bundle().apply {
                putString("diagnosis", "notificationBound=${repo.state.value.notificationConnected} pageBound=${repo.state.value.accessibilityConnected} package=${target.packageName} newPage=${newPage() != null} sampleReadable=$readableSample windowReadable=$readableWindow")
            })
            assertTrue("Page service disconnected during the capture", repo.state.value.accessibilityConnected && repo.acceptsPage(target.packageName))
            assertTrue("Shopping source supplied neither a readable sample nor a readable active window", readableSample || readableWindow)
            showDashboard()
            click("全部停止")
            waitFor("Page session did not stop") { repo.state.value.pageSession == null && repo.state.value.notificationSession == null }
        } finally {
            clickIfVisible("取消诊断")
            runner.runOnMainSync {
                repo.stopSessions()
                val selected = repo.state.value.selected
                (selected - original.selected).forEach { repo.select(it, false) }
                (original.selected - selected).forEach { repo.select(it, true) }
            }
            restoreForeground(previousPackage)
            assertEquals("Source selection was not restored", original.selected, repo.state.value.selected)
        }
    }

    private fun foregroundRoot(): AccessibilityNodeInfo? {
        val applications = ui.windows.filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
        return applications.firstOrNull { it.isFocused }?.root ?: applications.firstOrNull { it.isActive }?.root
            ?: ui.rootInActiveWindow
    }

    private fun foreground() = foregroundRoot()?.packageName?.toString()

    private fun showDashboard() {
        bringMiaojiToFront()
        if (!clickIfVisible("诊断台")) {
            click("设置")
            click("识别诊断")
            click("诊断台")
        }
    }

    private fun bringMiaojiToFront() {
        launchFromShell(ComponentName(context, MainActivity::class.java))
        waitFor("Miaoji did not reach the foreground") { foreground() == context.packageName }
    }

    private fun launchFromShell(component: ComponentName) {
        val name = component.flattenToShortString()
        require(Regex("[A-Za-z0-9_.$]+/[A-Za-z0-9_.$]+").matches(name))
        // am start runs as the test shell, which can launch a backgrounded activity on recent Android/MIUI.
        val command = "am start -W -f 0x10020000 -n $name"
        val result = ParcelFileDescriptor.AutoCloseInputStream(ui.executeShellCommand(command)).bufferedReader().use { it.readText() }
        assertFalse("Could not start ${component.packageName}", result.contains("Error:") || result.contains("Exception"))
    }

    private fun restoreForeground(pkg: String) {
        if (foreground() == pkg) return
        if (pkg == context.packageName) {
            bringMiaojiToFront()
            return
        }
        val launcher = context.packageManager.getLaunchIntentForPackage(pkg)?.component
        if (launcher != null) launchFromShell(launcher)
        else {
            ui.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
            if (!poll(900) { foreground() == pkg }) ui.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
        }
        waitFor("Could not restore original foreground package $pkg") { foreground() == pkg }
    }

    private fun click(label: String, scroll: Boolean = false) {
        var scrollAt = SystemClock.elapsedRealtime() + 800
        waitFor("Expected a clickable Miaoji control: $label") {
            if (clickIfVisible(label)) return@waitFor true
            if (scroll && SystemClock.elapsedRealtime() >= scrollAt) {
                val root = foregroundRoot()?.takeIf { it.packageName == context.packageName }
                root?.let { findNode(it) { node -> node.isScrollable }?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) }
                scrollAt = SystemClock.elapsedRealtime() + 500
            }
            false
        }
    }

    private fun clickIfVisible(label: String): Boolean {
        val root = foregroundRoot()?.takeIf { it.packageName == context.packageName } ?: return false
        val labelNode = findNode(root) { it.isVisibleToUser && (it.text?.toString() == label || it.contentDescription?.toString() == label) }
            ?: return false
        val control = generateSequence(labelNode) { it.parent }.firstOrNull { it.isClickable && it.isEnabled && it.isVisibleToUser }
        return control?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
    }

    private fun findNode(node: AccessibilityNodeInfo, matches: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        if (matches(node)) return node
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            val found = findNode(child, matches)
            if (found != null) return found
        }
        return null
    }

    private fun waitFor(message: String, ready: () -> Boolean) = assertTrue(message, poll(12_000, ready))

    private fun poll(timeout: Long, ready: () -> Boolean): Boolean {
        val deadline = SystemClock.elapsedRealtime() + timeout
        do {
            if (ready()) return true
            SystemClock.sleep(100)
        } while (SystemClock.elapsedRealtime() < deadline)
        return false
    }
}
