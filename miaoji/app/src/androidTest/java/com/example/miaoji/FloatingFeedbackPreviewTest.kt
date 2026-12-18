package com.example.miaoji

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.view.ContextThemeWrapper
import android.view.Display
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inspector.WindowInspector
import android.widget.ImageButton
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.example.miaoji.ledger.FloatingShortcut
import com.example.miaoji.ledger.FloatingWindows
import com.example.miaoji.ledger.NoticeKind
import com.example.miaoji.ledger.overlayType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.Callable
import java.util.concurrent.FutureTask

@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.R)
class FloatingFeedbackPreviewTest {
    private val runner = InstrumentationRegistry.getInstrumentation()
    private val context = runner.targetContext
    private val detail = "支出  ¥12.80"

    @Test fun immediateReadResultKeepsOneFeedbackWindowAndTheShortcut() {
        assumeTrue(Settings.canDrawOverlays(context))
        val uiContext = overlayContext()
        val preexisting = onUi { WindowInspector.getGlobalWindowViews().toSet() }
        val windows = onUi { FloatingWindows(uiContext) {} }
        try {
            onUi { windows.shortcut(true) }
            val shortcut = awaitWindow("喵计快捷记账", preexisting)
            onUi {
                // An unrecognized page can return synchronously, before the first draw traversal.
                windows.notice(NoticeKind.READING, "正在识别账单")
                windows.notice(NoticeKind.UNAVAILABLE, "未识别到账单")
            }
            val feedback = awaitWindow("喵计记账反馈", preexisting)
            onUi {
                assertTrue("Shortcut vanished after feedback", shortcut.isShown)
                assertTrue(descendants(feedback).filterIsInstance<TextView>().any { it.text == "未识别到账单" && it.isShown })
                assertTrue(WindowInspector.getGlobalWindowViews().count { it !in preexisting &&
                    (it.layoutParams as? WindowManager.LayoutParams)?.title == "喵计记账反馈" } == 1)
            }
        } finally { onUi { windows.clear() } }
    }

    @Test fun dockOnBothEdgesAndRestoreWithoutReadingTheBill() {
        assumeTrue(Settings.canDrawOverlays(context))
        val uiContext = overlayContext()
        val prefName = "dock-test-" + java.util.UUID.randomUUID()
        val prefs = context.getSharedPreferences(prefName, Context.MODE_PRIVATE)
        val before = onUi { WindowInspector.getGlobalWindowViews().toSet() }
        val width = uiContext.getSystemService(WindowManager::class.java).currentWindowMetrics.bounds.width()
        var reads = 0
        var manual = 0
        fun newShortcut() = FloatingShortcut(uiContext, { reads++ }, prefs) { manual++ }
        var shortcut = onUi { newShortcut() }
        fun icon() = descendants(awaitWindow("喵计快捷记账", before)).filterIsInstance<ImageButton>().single()
        fun gesture(button: View, endX: Int? = null, at: Float = .5f) {
            val (x, y) = onUi {
                val location = IntArray(2)
                button.getLocationOnScreen(location)
                (location[0] + button.width * at) to (location[1] + button.height / 2f)
            }
            val down = SystemClock.uptimeMillis()
            fun inject(action: Int, px: Float) {
                val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, px, y, 0)
                try {
                    event.source = InputDevice.SOURCE_TOUCHSCREEN
                    assertTrue(runner.uiAutomation.injectInputEvent(event, true))
                } finally { event.recycle() }
            }
            inject(MotionEvent.ACTION_DOWN, x)
            if (endX != null) {
                inject(MotionEvent.ACTION_MOVE, (x + endX) / 2f)
                inject(MotionEvent.ACTION_MOVE, endX.toFloat())
            }
            inject(MotionEvent.ACTION_UP, endX?.toFloat() ?: x)
            runner.waitForIdleSync()
        }
        try {
            onUi { shortcut.show() }
            gesture(icon(), width / 2)
            assertTrue(!prefs.getBoolean("docked", false))
            for (left in listOf(true, false)) {
                gesture(icon(), if (left) 2 else width - 2)
                assertEquals(true, prefs.getBoolean("docked", false))
                assertEquals(left, prefs.getBoolean("left", !left))
                onUi { shortcut.hide(); shortcut = newShortcut(); shortcut.show() }
                val line = icon()
                onUi {
                    assertEquals("展开喵计浮窗", line.contentDescription)
                    val x = IntArray(2)
                    line.getLocationOnScreen(x)
                    assertTrue(if (left) x[0] <= 2 else x[0] + line.width >= width - 2)
                    val pixels = Bitmap.createBitmap(line.width, line.height, Bitmap.Config.ARGB_8888)
                    line.draw(Canvas(pixels))
                    val painted = (0 until pixels.width).filter { Color.alpha(pixels.getPixel(it, pixels.height / 2)) > 0 }
                    assertTrue(painted.isNotEmpty() && painted.size < line.width / 2)
                    assertTrue(if (left) painted.last() < line.width / 2 else painted.first() > line.width / 2)
                }
                gesture(line, at = if (left) .14f else .86f)
                assertEquals(false, prefs.getBoolean("docked", true))
                assertEquals(0, reads)
            }
            gesture(icon())
            android.os.SystemClock.sleep(android.view.ViewConfiguration.getDoubleTapTimeout() + 50L)
            assertEquals(1, onUi { reads })
            val floating = icon()
            gesture(floating)
            gesture(floating)
            SystemClock.sleep(android.view.ViewConfiguration.getDoubleTapTimeout() + 50L)
            assertEquals(1, onUi { manual })
            assertEquals(1, onUi { reads })
        } finally {
            onUi { shortcut.hide() }
            context.deleteSharedPreferences(prefName)
        }
    }

    @Test fun renderSavedAndDuplicateFeedback() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("preview") == "yes")
        assumeTrue("Grant overlay access on the phone before rendering", Settings.canDrawOverlays(context))
        val uiContext = overlayContext()
        val preexisting = onUi { WindowInspector.getGlobalWindowViews().toSet() }
        val windows = onUi { FloatingWindows(uiContext) {} }
        try {
            onUi { windows.shortcut(true) }
            val shortcut = awaitWindow("喵计快捷记账", preexisting)
            val icons = onUi { compareLauncher(shortcut) }
            val saved = capture(windows, NoticeKind.SAVED, "记账成功", preexisting)
            val duplicate = capture(windows, NoticeKind.ALREADY, "这笔已记过", preexisting)
            val output = File(checkNotNull(context.getExternalFilesDir(null)), "miaoji-floating-feedback.png")
            val gap = (context.resources.displayMetrics.density * 12).toInt().coerceAtLeast(1)
            val image = Bitmap.createBitmap(maxOf(saved.width, duplicate.width) + gap * 2,
                saved.height + duplicate.height + gap * 3, Bitmap.Config.ARGB_8888)
            Canvas(image).apply {
                drawColor(Color.rgb(240, 242, 244))
                drawBitmap(saved, gap.toFloat(), gap.toFloat(), null)
                drawBitmap(duplicate, gap.toFloat(), (saved.height + gap * 2).toFloat(), null)
            }
            output.outputStream().use { assertTrue(image.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            runner.sendStatus(2, Bundle().apply {
                putString("feedback-preview", output.absolutePath)
                putString("launcher-comparison", icons.file.absolutePath)
                putString("launcher-diagnostics", icons.summary)
            })
            assertTrue(icons.summary, icons.matches)
        } finally {
            onUi { windows.clear() }
        }
    }

    private fun overlayContext(): Context {
        val display = checkNotNull(context.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY))
        val window = context.createDisplayContext(display).createWindowContext(overlayType, null)
        return ContextThemeWrapper(window, android.R.style.Theme_DeviceDefault_Dialog_Alert)
    }

    private fun capture(windows: FloatingWindows, kind: NoticeKind, title: String, preexisting: Set<View>): Bitmap {
        onUi { windows.notice(kind, title, detail) }
        val root = awaitWindow("喵计记账反馈", preexisting)
        return onUi {
            val visible = descendants(root).filterIsInstance<TextView>()
                .filter { it.isShown && it.getGlobalVisibleRect(Rect()) }
                .map { it.text.toString() }.toSet()
            assertTrue("Missing visible feedback title", title in visible)
            assertTrue("Missing visible fixture amount", detail in visible)
            Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888).also { root.draw(Canvas(it)) }
        }
    }

    private fun awaitWindow(title: String, preexisting: Set<View>): View {
        val deadline = SystemClock.uptimeMillis() + 3000
        do {
            val view = onUi {
                WindowInspector.getGlobalWindowViews().firstOrNull { root ->
                    root !in preexisting && (root.layoutParams as? WindowManager.LayoutParams)?.title?.toString() == title &&
                        root.isShown && root.width > 0 && root.height > 0 && !root.isLayoutRequested
                }
            }
            if (view != null) return view
            SystemClock.sleep(24)
        } while (SystemClock.uptimeMillis() < deadline)
        throw AssertionError("Window did not become visible: $title")
    }

    private data class IconComparison(val file: File, val matches: Boolean, val summary: String)

    @Suppress("DEPRECATION")
    private fun compareLauncher(root: View): IconComparison {
        val button = descendants(root).filterIsInstance<ImageButton>().single()
        val size = button.width
        val pm = context.packageManager
        val component = checkNotNull(pm.getLaunchIntentForPackage(context.packageName)?.component)
        val launcher = pm.getActivityInfo(component, 0)
        val resources = pm.getResourcesForApplication(launcher.applicationInfo)
        val declaredId = launcher.iconResource
        val declared = pixels(resources.getDrawable(declaredId, null), size)
        val actual = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).also { button.draw(Canvas(it)) }
        val furnishedIcon = launcher.applicationInfo.loadIcon(pm)
        val furnished = pixels(furnishedIcon, size)
        val differences = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        var buttonDiff = 0
        var providerDiff = 0
        val bounds = Rect()
        val colors = mutableSetOf<Int>()
        for (y in 0 until size) for (x in 0 until size) {
            val expected = declared.getPixel(x, y)
            if (Color.alpha(expected) == 255) colors.add(expected)
            if (actual.getPixel(x, y) != expected) {
                buttonDiff++
                bounds.union(Rect(x, y, x + 1, y + 1))
                differences.setPixel(x, y, Color.MAGENTA)
            }
            if (furnished.getPixel(x, y) != expected) providerDiff++
        }
        val columns = listOf("Floating" to actual, "Manifest" to declared, "System PM" to furnished, "Difference" to differences)
        val sheet = Bitmap.createBitmap(size * columns.size, size + 32, Bitmap.Config.ARGB_8888)
        Canvas(sheet).apply {
            drawColor(Color.LTGRAY)
            val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; textSize = 16f }
            columns.forEachIndexed { index, (label, bitmap) ->
                drawBitmap(bitmap, (index * size).toFloat(), 0f, null)
                drawText(label, (index * size + 4).toFloat(), (size + 21).toFloat(), pen)
            }
        }
        val file = File(checkNotNull(context.getExternalFilesDir(null)), "miaoji-launcher-comparison.png")
        file.outputStream().use { assertTrue(sheet.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        val summary = "Launcher=${resources.getResourceName(declaredId)}, size=$size, buttonDiff=$buttonDiff, " +
            "bounds=$bounds, opaqueColors=${colors.size}, pmDiff=$providerDiff, pmDrawable=${furnishedIcon.javaClass.name}"
        return IconComparison(file, buttonDiff == 0 && colors.size > 1, summary)
    }

    private fun pixels(icon: Drawable, size: Int): Bitmap {
        val original = Rect(icon.bounds)
        return try {
            Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).also {
                icon.setBounds(0, 0, it.width, it.height)
                icon.draw(Canvas(it))
            }
        } finally { icon.bounds = original }
    }

    private fun descendants(view: View): Sequence<View> = sequence {
        yield(view)
        if (view is ViewGroup) for (index in 0 until view.childCount) yieldAll(descendants(view.getChildAt(index)))
    }

    private fun <T> onUi(block: () -> T): T {
        val task = FutureTask(Callable { block() })
        runner.runOnMainSync(task)
        return task.get()
    }
}
