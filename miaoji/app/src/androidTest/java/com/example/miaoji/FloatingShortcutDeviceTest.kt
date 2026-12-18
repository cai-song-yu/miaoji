package com.example.miaoji

import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inspector.WindowInspector
import android.widget.EditText
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.miaoji.diagnostics.DiagnosticsRepository
import com.example.miaoji.ledger.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FloatingShortcutDeviceTest {
    private val runner = InstrumentationRegistry.getInstrumentation()
    private val context = runner.targetContext

    @Test fun tappingOnAnUnrelatedScreenShowsFeedbackWithoutOpeningAnAmountEditor() {
        assumeTrue(Build.VERSION.SDK_INT >= 29 && Settings.canDrawOverlays(context))
        val ledger = Ledger.get(context)
        val original = ledger.options.value
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            try {
                scenario.onActivity {
                    ledger.options(FloatOptions(shortcut = true))
                    FloatingLedgerService.sync(it)
                }
                waitForUi {
                    val root = window("喵计快捷记账") ?: return@waitForUi false
                    val target = views(root).firstOrNull { it.isClickable && it.isShown } ?: return@waitForUi false
                    val expanding = target.contentDescription == "展开喵计浮窗"
                    target.performClick() && !expanding
                }
                waitForUi {
                    val root = window("喵计记账反馈") ?: return@waitForUi false
                    val messages = views(root).filterIsInstance<TextView>().map { it.text.toString() }.toList()
                    messages.any { it in setOf("未识别到账单", "页面服务尚未就绪", "需要首次授权", "当前页面无法读取") } &&
                        WindowInspector.getGlobalWindowViews().none { win -> views(win).any { it is EditText && it.isShown } }
                }
            } finally {
                scenario.onActivity {
                    ledger.options(original)
                    FloatingLedgerService.sync(it)
                }
            }
        }
    }

    @Test fun replayCapturedDetailAndRetapInAnIsolatedLedger() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("replay") == "yes")
        val pages = DiagnosticsRepository.get(context).state.value.pages
        val wallet = pages.firstNotNullOfOrNull { page ->
            PaymentReceipt.page(page.packageName, page.windowClass, page.texts, page.capturedAt)?.draft?.takeIf { it.complete && it.reference != null }
        }
        val orders = pages.mapNotNull { page ->
            PaymentReceipt.shoppingPage(page.packageName, page.texts)?.draft?.takeIf { it.reference != null }
        }.distinctBy { it.wallet }
        val examples = listOfNotNull(wallet) + orders
        assumeTrue("No retained wallet or shopping detail with an identifier", examples.isNotEmpty())
        for (first in examples) LedgerDb(context, null).use { db ->
            val initial = db.record(first, SaveMode.TAP)
            val revisit = db.record(first.copy(eventKey = "another-visit"), SaveMode.TAP)
            val outcome = if (first.complete) {
                val row = db.visible().single()
                assertTrue(initial is Booking.Saved && revisit is Booking.Already && row.status == EntryStatus.SAVED)
                "saved once"
            } else {
                assertTrue(initial is Booking.Review && !initial.changed && revisit is Booking.Review && !revisit.changed)
                assertTrue(db.visible().isEmpty())
                "incomplete capture skipped"
            }
            runner.sendStatus(2, Bundle().apply { putString("replay", "${first.wallet}: $outcome after two visits") })
        }
    }

    @androidx.annotation.RequiresApi(29)
    private fun window(title: String) = WindowInspector.getGlobalWindowViews().firstOrNull {
        (it.layoutParams as? WindowManager.LayoutParams)?.title?.toString() == title
    }

    private fun views(root: View): Sequence<View> = sequence {
        yield(root)
        if (root is ViewGroup) for (i in 0 until root.childCount) yieldAll(views(root.getChildAt(i)))
    }
    private fun waitForUi(predicate: () -> Boolean) {
        // The page service is allowed eight seconds to reconnect before reporting its result.
        val deadline = SystemClock.elapsedRealtime() + 12_000
        do {
            var ready = false
            runner.runOnMainSync { ready = predicate() }
            if (ready) return
            SystemClock.sleep(60)
        } while (SystemClock.elapsedRealtime() < deadline)
        fail("Expected floating window state was not displayed")
    }
}
