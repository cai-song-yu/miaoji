package com.example.miaoji

import android.app.Notification
import android.os.Looper
import android.service.notification.StatusBarNotification
import com.example.miaoji.diagnostics.DiagnosticNotificationService
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.robolectric.Robolectric
import android.view.ViewConfiguration
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.example.miaoji.ledger.*
import com.example.miaoji.ui.QuickEntry
import com.example.miaoji.ui.QuickEdit
import com.example.miaoji.ui.theme.*
import kotlinx.coroutines.flow.MutableSharedFlow
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.concurrent.TimeUnit.MILLISECONDS

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "zh-rCN-w390dp-h760dp-port-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class QuickEntryTest {
    @get:Rule val ui = createEmptyComposeRule()
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private val db = LedgerDb(ctx, null)
    private val ledger = Ledger(ctx, db)
    private val bill = EntryDraft(source = EntrySource.PAGE, wallet = PaymentReceipt.WECHAT,
        merchant = "模拟食堂", cents = 2800, direction = Direction.EXPENSE, reference = "receipt-1")
    private val back = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    private var closed = 0
    private var host: ActivityScenario<ComponentActivity>? = null
    @After fun release() {
        host?.close()
        db.close()
    }

    @Test fun glassKeepsContrastWithAndWithoutSystemBlur() {
        for (theme in Palette.entries) for (dark in listOf(true, false)) {
            val scheme = theme.colors(theme.isDark(Night.SYSTEM, dark))
            val glass = GlassTint(scheme, true)
            val fallback = GlassTint(scheme, false)
            assertEquals(scheme.surface, glass.surface.copy(alpha = 1f))
            assertTrue(glass.surface.alpha < fallback.surface.alpha)
            assertEquals(scheme.surface, fallback.surface)
            val ink = if (dark || theme == Palette.MINT) Color.White else Color.Black
            assertEquals(ink, scheme.amountInk)
            assertEquals(if (ink == Color.Black) .94f else .96f, glass.surface.alpha, .01f)
            for (back in listOf(Color.Black, Color.White)) {
                val paper = glass.surface.compositeOver(back).luminance()
                fun contrast(text: Color): Float {
                    val light = text.luminance()
                    return (maxOf(light, paper) + .05f) / (minOf(light, paper) + .05f)
                }
                assertTrue(contrast(ink) >= 7f)
                assertTrue(contrast(scheme.onSurface) >= 4.5f)
            }
        }
    }

    private fun checkFrostedWindow(dialog: android.app.Dialog) {
        val window = requireNotNull(dialog.window)
        val attributes = window.attributes
        val translucent = android.util.TypedValue()
        assertTrue(dialog.context.theme.resolveAttribute(android.R.attr.windowIsTranslucent, translucent, true))
        assertTrue(translucent.data != 0)
        assertEquals(android.graphics.PixelFormat.TRANSLUCENT, attributes.format)
        assertTrue(attributes.flags and android.view.WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED != 0)
        assertEquals(0, attributes.flags and (android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND or
            android.view.WindowManager.LayoutParams.FLAG_BLUR_BEHIND))
    }

    @Test fun tapBannerReusesOnlyItsOwnSecureNonFocusableWindow() {
        org.robolectric.shadows.ShadowSettings.setCanDrawOverlays(true)
        val overlays = FloatingWindows(ctx.overlayContext()) {}
        try {
            overlays.notice(NoticeKind.READING, "正在识别账单")
            val dialog = org.robolectric.shadows.ShadowDialog.getLatestDialog()
            assertTrue(dialog.isShowing)
            val params = dialog.window!!.attributes
            assertEquals(android.view.WindowManager.LayoutParams.WRAP_CONTENT, params.height)
            assertEquals(ctx.dp(324), params.width)
            val flags = params.flags
            checkFrostedWindow(dialog)
            assertTrue(flags and android.view.WindowManager.LayoutParams.FLAG_SECURE != 0)
            assertTrue(flags and android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE != 0)
            assertTrue(flags and android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE != 0)
            overlays.notice(NoticeKind.SAVED, "记账成功", "支出 ¥28.00")
            assertSame(dialog, org.robolectric.shadows.ShadowDialog.getLatestDialog())
            overlays.hideBanner()
            assertFalse(dialog.isShowing)
        } finally {
            overlays.clear()
        }
    }

    @Test fun promptPreferenceSurvivesReopeningTheLedger() {
        val initial = ledger.options.value
        try {
            ledger.options(initial.copy(automatic = true, promptAfterBooking = false))
            val restored = Ledger(ctx, db).options.value
            assertTrue(restored.automatic)
            assertFalse(restored.promptAfterBooking)
        } finally { ledger.options(initial) }
    }

    @Test fun wechatNoticeOpensAnEditableReceiptAndItsReplayDoesNotPromptAgain() {
        org.robolectric.shadows.ShadowSettings.setCanDrawOverlays(true)
        val app = Ledger.get(ctx)
        val previous = app.options.value
        val service = Robolectric.buildService(DiagnosticNotificationService::class.java).create()
        try {
            app.options(previous.copy(automatic = true, promptAfterBooking = true, shortcut = false))
            val now = System.currentTimeMillis()
            val notification = Notification.Builder(ctx, "wcpay")
                .setContentTitle("微信支付").setCategory(Notification.CATEGORY_MESSAGE)
                .setContentText("微信支付凭证，付款金额：31.20元，收款方：模拟餐厅，交易单号：4200000000099123")
                .setWhen(now).build()
            val wx = PaymentReceipt.WECHAT
            val notice = StatusBarNotification(wx, wx, 42, null, 10001, 1, 0, notification,
                android.os.Process.myUserHandle(), now)
            service.get().onNotificationPosted(notice)
            awaitAutomatic { QuickEntryWindow.visible }
            click("饮食")
            click("午餐")
            ui.onNodeWithContentDescription("账单备注").performTextInput("午间简餐")
            click("完成")
            awaitAutomatic { !QuickEntryWindow.visible }
            service.get().onNotificationPosted(notice)
            awaitAutomatic { app.automaticReading.value?.result == "支付通知 · 这笔已记过" }
            assertFalse(QuickEntryWindow.visible)
            val row = runBlocking { app.entries.first() }.single { it.draft.reference == "4200000000099123" }
            assertEquals(3120L, row.draft.cents)
            assertEquals("饮食 / 午餐", row.categoryLabel)
            assertEquals("午间简餐", row.title)
        } finally {
            ctx.sendBroadcast(android.content.Intent(android.content.Intent.ACTION_SCREEN_OFF))
            shadowOf(Looper.getMainLooper()).idle()
            app.options(previous)
            service.destroy()
        }
    }

    private fun awaitAutomatic(done: () -> Boolean) = ui.waitUntil(5000) {
        shadowOf(Looper.getMainLooper()).idleFor(100, MILLISECONDS)
        done()
    }

    @Test fun twoAutomaticPaymentsGetSeparateEditorsWithoutReplacingTheFirstNote() {
        org.robolectric.shadows.ShadowSettings.setCanDrawOverlays(true)
        val app = Ledger.get(ctx)
        val previous = app.options.value
        try {
            app.options(previous.copy(automatic = true, promptAfterBooking = true))
            AutomaticBooking.submit(ctx, bill.copy(eventKey = "queue-1", reference = "queue-first", cents = 2700), "第一笔")
            awaitAutomatic { QuickEntryWindow.visible }
            ui.onNodeWithContentDescription("账单备注").performTextInput("早饭")
            val other = bill.copy(eventKey = "queue-2", cents = 3700, reference = "queue-second")
            AutomaticBooking.submit(ctx, other, "第二笔")
            awaitAutomatic { app.automaticReading.value?.result == "第二笔 · 已入账" }
            ui.onNodeWithText("早饭").assertExists()
            val firstWindow = org.robolectric.shadows.ShadowDialog.getLatestDialog()
            ui.onNodeWithText("完成").performClick()
            // Do not block Compose waiting for a frame of the window being dismissed.
            awaitAutomatic { QuickEntryWindow.visible && org.robolectric.shadows.ShadowDialog.getLatestDialog() !== firstWindow }
            ui.onNodeWithText("37.00").assertExists()
            ui.onNodeWithText("早饭").assertDoesNotExist()
            ui.onNodeWithContentDescription("账单备注").assertExists()
            ui.onNodeWithText("完成").performClick()
            awaitAutomatic { !QuickEntryWindow.visible }
        } finally {
            ctx.sendBroadcast(android.content.Intent(android.content.Intent.ACTION_SCREEN_OFF))
            shadowOf(Looper.getMainLooper()).idle()
            app.options(previous)
        }
    }

    @Test fun automaticSavePromptsByDefaultAndCanStaySilentWithoutDisablingBooking() {
        org.robolectric.shadows.ShadowSettings.setCanDrawOverlays(true)
        val app = Ledger.get(ctx)
        val initial = app.options.value
        assertTrue(initial.promptAfterBooking)
        try {
            app.options(initial.copy(automatic = true, shortcut = false))
            AutomaticBooking.submit(ctx, bill, "模拟付款")
            awaitAutomatic { QuickEntryWindow.visible }
            ui.onNodeWithContentDescription("账单备注").assertExists()
            ui.onNodeWithText("完成").performClick()
            awaitAutomatic { !QuickEntryWindow.visible }

            app.options(app.options.value.copy(promptAfterBooking = false))
            val second = bill.copy(eventKey = "test-second", reference = "receipt-2", cents = 3600)
            AutomaticBooking.submit(ctx, second, "模拟第二笔")
            awaitAutomatic { app.automaticReading.value?.result == "模拟第二笔 · 已入账" }
            assertFalse(QuickEntryWindow.visible)
            assertTrue(QuickEntryWindow.open(ctx, second))
            ui.onNodeWithText("保存账单").assertExists()
        } finally {
            ctx.sendBroadcast(android.content.Intent(android.content.Intent.ACTION_SCREEN_OFF))
            shadowOf(Looper.getMainLooper()).idle()
            app.options(initial)
        }
    }

    @Test fun overlayIsExclusiveAndClosesOnLock() {
        org.robolectric.shadows.ShadowSettings.setCanDrawOverlays(true)
        assertTrue(QuickEntryWindow.open(ctx, bill))
        assertFalse(QuickEntryWindow.open(ctx, bill))
        ui.onNodeWithText("保存账单").assertExists()
        val dialog = org.robolectric.shadows.ShadowDialog.getLatestDialog()
        val params = dialog.window!!.attributes
        assertEquals(ctx.dp(354), params.width)
        assertEquals(android.view.WindowManager.LayoutParams.WRAP_CONTENT, params.height)
        checkFrostedWindow(dialog)
        val tap = android.view.MotionEvent.obtain(0, 0, android.view.MotionEvent.ACTION_DOWN, -5f, -5f, 0)
        try { dialog.dispatchTouchEvent(tap) } finally { tap.recycle() }
        ui.onNodeWithText("放弃这笔记录？").assertExists()
        ctx.sendBroadcast(android.content.Intent(android.content.Intent.ACTION_SCREEN_OFF))
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(QuickEntryWindow.visible)
    }

    @Test fun everySubcategoryHasAnIconWithinTheViewport() {
        val icons = com.example.miaoji.ui.subcategoryPaths
        for (category in Category.entries - Category.OTHER) {
            val paths = icons.getValue(category)
            assertEquals(category.subcategories.size, paths.size)
            for ((index, path) in paths.withIndex()) {
                val bounds = androidx.compose.ui.graphics.vector.PathParser().parsePathString(path).toPath().getBounds()
                assertTrue("${category.subcategories[index]} $bounds", bounds.left >= -1 && bounds.top >= -1 &&
                    bounds.right <= 25 && bounds.bottom <= 25 && !bounds.isEmpty)
            }
        }
    }

    @Test fun recallRespectsCorrectionsBooksDirectionAndDuplicateEvidence() = runBlocking {
        val first = (ledger.record(bill, SaveMode.CONFIRM, details = EntryEdits(
            category = Category.FOOD, subcategory = "午餐", note = "模拟工作餐")) as Booking.Saved).entry
        assertEquals("午餐", ledger.recall(Book.DAILY, Direction.EXPENSE, " 模拟工作餐 ", "")?.subcategory)
        assertNull(ledger.recall(Book.TRAVEL, Direction.EXPENSE, "", bill.merchant))
        assertNull(ledger.recall(Book.DAILY, Direction.INCOME, "", bill.merchant))
        assertNull(ledger.recall(Book.DAILY, Direction.EXPENSE, "模拟", ""))
        assertTrue(ledger.edit(first, EntryEdits(category = Category.FOOD, subcategory = "早餐")))
        val fresh = bill.copy(eventKey = "second", reference = "receipt-2", cents = 990L)
        val saved = (ledger.record(fresh, SaveMode.VERIFIED_LIVE) as Booking.Saved).entry
        assertEquals("早餐", saved.edits.subcategory)
        assertEquals(Category.FOOD, saved.draft.category)
        assertTrue(ledger.edit(saved, EntryEdits(category = Category.SHOPPING, subcategory = "日用")))
        assertTrue(ledger.record(fresh, SaveMode.TAP) is Booking.Already)
        assertEquals("日用", db.visible().first { it.id == saved.id }.edits.subcategory)
        ledger.options(ledger.options.value.copy(rememberCategories = false))
        assertNull(ledger.recall(Book.DAILY, Direction.EXPENSE, "", bill.merchant))
        val noHint = ledger.record(fresh.copy(eventKey = "third", reference = "receipt-3", cents = 500L), SaveMode.TAP)
        assertNull((noHint as Booking.Saved).entry.edits.subcategory)
    }

    @Test fun incomeMemoryUsesOnlySavedRows() = runBlocking {
        val draft = EntryDraft(direction = Direction.INCOME, cents = 20000)
        val first = (ledger.record(draft, SaveMode.CONFIRM, details = EntryEdits(
            subcategory = "兼职", note = "Mock job")) as Booking.Saved).entry
        assertEquals("兼职", ledger.recall(Book.DAILY, Direction.INCOME, "mock job", "")?.subcategory)
        assertTrue(ledger.delete(first))
        assertNull(ledger.recall(Book.DAILY, Direction.INCOME, "Mock job", ""))
    }

    @Test fun repeatStartsANewEditableManualBillWithoutReceiptTokens() {
        val original = runBlocking {
            (ledger.record(bill.copy(paidAt = 1_700_000_000_000L), SaveMode.CONFIRM,
                details = EntryEdits(category = Category.FOOD, subcategory = "午餐", payment = "cash", note = "模拟聚餐"))
                as Booking.Saved).entry
        }
        val now = System.currentTimeMillis()
        host = ActivityScenario.launch(ComponentActivity::class.java).also { activity ->
            activity.onActivity {
                it.setContent {
                    MiaojiTheme(Palette.BUTTER, Night.LIGHT) {
                        com.example.miaoji.ui.EntryDetails(ledger, original, false, { closed++ }, {})
                    }
                }
            }
        }
        click("再记一笔")
        ui.onNodeWithText("模拟聚餐").assertExists()
        assertEquals(1, db.visible().size)
        ui.onNodeWithText("28.00").performTextReplacement("29.50")
        click("保存账单")
        waitClosed()
        val result = db.visible().single { it.id != original.id }
        assertNotEquals(original.draft.eventKey, result.draft.eventKey)
        assertEquals(EntrySource.MANUAL, result.draft.source)
        assertTrue(result.draft.identities.isEmpty())
        assertTrue(result.date() >= now)
        assertEquals("模拟聚餐", result.title)
        assertEquals("现金", result.paymentLabel)
        assertEquals("午餐", result.edits.subcategory)
        assertEquals(2950L, result.draft.cents)
        assertEquals(2800L, db.visible().single { it.id == original.id }.draft.cents)
    }

    @Test fun edgeSwipesDistinguishDragFlickAndInwardRestore() {
        for (left in listOf(true, false)) {
            val dx = if (left) -42f else 42f
            assertTrue(toggleDock(false, left, dx, 6f, 45f, 145))
            assertFalse(toggleDock(false, left, dx, 6f, 45f, 550))
            assertFalse(toggleDock(false, left, dx, 6f, 88f, 145))
            assertFalse(toggleDock(false, left, 0f, 40f, 5f, 100))
            assertTrue(toggleDock(false, left, dx, 2f, 8f, 800))
            assertTrue(toggleDock(true, left, -dx, 6f, 0f, 500))
            assertFalse(toggleDock(true, left, -dx, 70f, 0f, 500))
        }
    }

    @Test fun quickSaveBeforeTheHintAppearsStillUsesTheFinalNote() = runBlocking {
        val draft = EntryDraft(direction = Direction.EXPENSE, category = Category.FOOD, cents = 900)
        db.record(draft, SaveMode.CONFIRM, details = EntryEdits(note = "早班", subcategory = "早餐"))
        val edit = com.example.miaoji.ui.QuickEdit(EntryDraft(cents = 1200), null)
        edit.note = "早班"
        assertTrue(edit.commit(ledger))
        assertEquals("饮食 / 早餐", db.visible().first { it.draft.cents == 1200L }.categoryLabel)
    }

    @Test fun rememberedSelectionCanBeOverriddenInFloatingForm() {
        val previous = EntryDraft(direction = Direction.EXPENSE, cents = 1800, category = Category.FOOD)
        db.record(previous, SaveMode.CONFIRM, details = EntryEdits(note = bill.merchant, subcategory = "午餐"))
        launch(bill)
        ui.waitUntil(5000) { ui.onAllNodesWithText("饮食 · 午餐").fetchSemanticsNodes().isNotEmpty() }
        click("交通")
        click("地铁")
        ui.onNodeWithContentDescription("账单备注").performTextReplacement(bill.merchant)
        click("保存账单")
        waitClosed()
        assertEquals("交通 / 地铁", db.visible().first { it.draft.cents == 2800L }.categoryLabel)
    }

    @Test @Config(qualifiers = "zh-rCN-w320dp-h540dp-port-xhdpi")
    fun allMonthlyDesignsExposeAmountsAndMonthSelector() {
        val palette = androidx.compose.runtime.mutableStateOf(Palette.CLEAR)
        val hidden = androidx.compose.runtime.mutableStateOf(false)
        val long = androidx.compose.runtime.mutableStateOf(false)
        var taps = 0
        host = ActivityScenario.launch(ComponentActivity::class.java).also { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    MiaojiTheme(palette.value, Night.DARK) {
                        val data = BookMonth(emptyList(), emptyList(), if (long.value) Money.MAX_CENTS else 126850L, 458900L)
                        com.example.miaoji.ui.MonthCard(data, 2026 * 12 + 11, hidden.value) { taps++ }
                    }
                }
            }
        }
        for (theme in Palette.entries) {
            ui.runOnIdle { palette.value = theme }
            ui.onNodeWithText("2026 年 12 月支出").assertIsDisplayed().performClick()
            ui.onNodeWithText("1,268.50", substring = true).assertIsDisplayed()
            ui.onNodeWithText("3,320.50", substring = true).assertIsDisplayed()
            if (System.getenv("MIAOJI_CARD_PREVIEWS") != null) host!!.onActivity { activity ->
                val root = activity.findViewById<android.view.View>(android.R.id.content)
                val image = android.graphics.Bitmap.createBitmap(root.width, 370, android.graphics.Bitmap.Config.ARGB_8888)
                root.draw(android.graphics.Canvas(image))
                java.io.File(System.getenv("MIAOJI_CARD_PREVIEWS"), "native-$theme.png").outputStream().use {
                    image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
                }
            }
        }
        assertEquals(Palette.entries.size, taps)
        ui.runOnIdle { long.value = true }
        ui.onNodeWithText(moneyLabel(Money.MAX_CENTS, false), substring = true).assertIsDisplayed()
        ui.runOnIdle { hidden.value = true }
        ui.onAllNodesWithText("••••").assertCountEquals(3)
    }

    @Test fun tapsHoldAndCancelAreExclusive() {
        val events = mutableListOf<String>()
        val presses = ShortcutPress({ events.add("read") }, { events.add("edit") })
        fun waitMs(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(ms, MILLISECONDS)
        fun tap() { presses.down(); presses.up() }
        tap()
        assertTrue(events.isEmpty())
        waitMs(ViewConfiguration.getDoubleTapTimeout().toLong() + 1)
        tap(); waitMs(80); tap(); waitMs(1200)
        assertEquals(listOf("read", "edit"), events)
        presses.down(); waitMs(999)
        assertEquals(2, events.size)
        waitMs(1); presses.up()
        tap(); presses.cancel()
        presses.down(); presses.cancel(); presses.up()
        waitMs(1200)
        assertEquals(listOf("read", "edit", "edit"), events)
    }

    @Test fun upgradeAndDuplicatePreserveReceiptAndSearchableDetails() {
        val name = "upgrade-quick.db"
        LedgerDb(ctx, name).use { old ->
            old.record(bill, SaveMode.AUTOMATIC)
            with(old.writableDatabase) {
                for (column in listOf("user_note", "user_payment", "user_subcategory"))
                    execSQL("ALTER TABLE entry DROP COLUMN $column")
                version = 5
            }
        }
        LedgerDb(ctx, name).use { upgraded ->
            val original = upgraded.visible().single()
            assertEquals(bill.merchant, original.title)
            assertTrue(upgraded.edit(original, EntryEdits(category = Category.FOOD,
                subcategory = "午餐", note = "同事聚餐", payment = PaymentReceipt.ALIPAY)))
            assertTrue(upgraded.record(bill, SaveMode.AUTOMATIC) is Booking.Already)
            val row = searchEntries(upgraded.visible(), Book.DAILY, null, null,
                "支付宝 聚餐 午餐 模拟食堂").single()
            assertEquals("同事聚餐", row.title)
            assertEquals(bill.tradeKey, row.draft.tradeKey)
            assertTrue(upgraded.edit(row, EntryEdits(category = Category.TRANSPORT, note = "")))
            val changed = upgraded.visible().single()
            assertEquals(bill.merchant, changed.title)
            assertNull(changed.edits.subcategory)
        }
    }

    private fun launch(draft: EntryDraft, auto: Boolean = false, dark: Boolean = false) {
        val saved = if (auto) (db.record(draft, SaveMode.AUTOMATIC) as Booking.Saved).entry else null
        val edit = QuickEdit(draft, saved)
        host = ActivityScenario.launch(ComponentActivity::class.java).also { activity ->
            activity.onActivity {
                it.setContent {
                    MiaojiTheme(if (dark) Palette.PINK else Palette.CLEAR, if (dark) Night.DARK else Night.LIGHT) {
                        QuickEntry(ledger, edit, false, back) { closed++ }
                    }
                }
            }
        }
        ui.waitForIdle()
    }

    private fun click(text: String) = ui.onNodeWithText(text).performClick()
    private fun waitClosed() {
        ui.waitForIdle()
        ui.waitUntil(5000) {
            shadowOf(Looper.getMainLooper()).idle()
            closed == 1
        }
    }

    @Test fun metadataPanelsPreserveDraftAndReceiptWhenCorrectingTheMerchant() {
        val stamp = java.util.Calendar.getInstance().apply {
            clear()
            set(2026, 10, 17, 9, 31)
        }.timeInMillis
        launch(bill.copy(paidAt = stamp))
        ui.onNodeWithContentDescription("账单备注").performTextReplacement("测试备注")
        click("模拟食堂")
        ui.onNode(hasSetTextAction()).performTextReplacement("测试商店")
        click("确认商户")
        click("测试商店")
        ui.onNode(hasSetTextAction()).performTextReplacement("放弃修改")
        click("取消")
        ui.onNodeWithText("测试商店").assertExists()
        ui.onNodeWithContentDescription("修改日期").performClick()
        ui.onNodeWithText("使用日期").performScrollTo().performClick()
        ui.onNodeWithContentDescription("修改时间").performClick()
        ui.onNodeWithText("使用时间").performScrollTo().performClick()
        click("保存账单")
        waitClosed()
        val row = db.visible().single()
        assertEquals("测试商店", row.draft.merchant)
        assertEquals("测试备注", row.title)
        assertEquals(stamp, row.date())
        assertEquals(bill.identities, row.draft.identities)
    }

    @Test fun backdatedManualAndCapturedBillsUseTheChosenMonthAndPreserveEvidence() = runBlocking {
        val earlier = 1_700_000_000_000L
        val later = 1_710_000_000_000L
        val manual = QuickEdit(EntryDraft(cents = 1234), null)
        manual.date = earlier
        manual.merchant = "模拟咖啡店"
        assertTrue(manual.commit(ledger))
        val capture = QuickEdit(bill.copy(paidAt = later), null)
        capture.date = earlier
        assertTrue(capture.commit(ledger))
        val rows = db.visible()
        assertEquals(2, rows.size)
        assertTrue(rows.all { it.date() == earlier })
        val original = rows.single { it.draft.eventKey == bill.eventKey }
        assertEquals(later, original.draft.paidAt)
        assertEquals(earlier, original.edits.bookedAt)
        assertEquals("模拟咖啡店", rows.single { it.draft.source == EntrySource.MANUAL }.title)
    }

    @Test fun switchingToIncomeInTheFloatingEditorCreditsTheMonth() {
        launch(bill)
        click("收入")
        click("兼职")
        ui.onNodeWithContentDescription("账单备注").performTextReplacement("模拟收款")
        click("保存账单")
        waitClosed()
        val rows = db.visible()
        val summary = BookMonth.of(rows, bill.book, monthOf(System.currentTimeMillis()))
        assertEquals(Direction.INCOME, rows.single().draft.direction)
        assertEquals("兼职", rows.single().categoryLabel)
        assertEquals(2800L, summary.income)
        assertEquals(0L, summary.expense)
    }

    @Test fun manualExitWarningDoesNotWriteAnEntry() {
        launch(bill)
        ui.onNodeWithText("午餐").assertDoesNotExist()
        back.tryEmit(Unit)
        ui.onNodeWithText("放弃这笔记录？").assertExists()
        assertEquals(0, closed)
        click("放弃")
        waitClosed()
        assertTrue(db.visible().isEmpty())
    }

    @Test fun fallbackOnlySavesOnConfirmationAndSupportsCash() {
        launch(EntryDraft())
        ui.onNodeWithText("午餐").assertDoesNotExist()
        ui.onNodeWithText("保存账单").assertIsNotEnabled()
        ui.onNodeWithContentDescription("金额").performTextReplacement("28.00")
        click("饮食")
        click("午餐")
        click("支付方式")
        ui.onNodeWithContentDescription("现金").performClick()
        ui.onNodeWithContentDescription("账单备注").performTextInput("和朋友吃饭")
        back.tryEmit(Unit)
        click("继续编辑")
        ui.mainClock.advanceTimeBy(6200)
        assertTrue(db.visible().isEmpty())
        click("保存账单")
        waitClosed()
        val saved = db.visible().single()
        assertEquals("现金", saved.paymentLabel)
        assertEquals("饮食 / 午餐", saved.categoryLabel)
        assertEquals("和朋友吃饭", saved.title)
        assertEquals(2800L, saved.draft.cents)
    }

    @Test fun automaticCategoryAloneClosesOnlyAfterExitPromptIsDismissed() {
        launch(bill, auto = true)
        click("饮食")
        ui.mainClock.advanceTimeBy(2000)
        back.tryEmit(Unit)
        ui.onNodeWithText("退出编辑？").assertExists()
        ui.mainClock.advanceTimeBy(6100)
        assertEquals(0, closed)
        click("继续编辑")
        ui.onNodeWithText("退出编辑？").assertDoesNotExist()
        ui.mainClock.advanceTimeBy(4400)
        assertEquals(0, closed)
        ui.mainClock.advanceTimeBy(800)
        waitClosed()
        assertEquals(Category.FOOD, db.visible().single().draft.category)
    }

    private fun rememberCoffee() {
        val previous = EntryDraft(direction = Direction.EXPENSE, cents = 1800, category = Category.FOOD)
        db.record(previous, SaveMode.CONFIRM, details = EntryEdits(note = "瑞幸咖啡", subcategory = "咖啡"))
    }

    @Test fun matchedMemoAboveCategoriesStaysCollapsedUntilTapped() {
        rememberCoffee()
        launch(bill)
        val memo = ui.onNodeWithContentDescription("账单备注")
        assertTrue(memo.fetchSemanticsNode().boundsInRoot.bottom <=
            ui.onNodeWithText("饮食").fetchSemanticsNode().boundsInRoot.top)
        memo.performTextReplacement("瑞幸咖啡")
        ui.waitUntil(5000) { ui.onAllNodesWithText("饮食 · 咖啡").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("咖啡").assertDoesNotExist()
        click("饮食 · 咖啡")
        click("奶茶")
        memo.performTextReplacement("瑞幸咖啡")
        ui.mainClock.advanceTimeBy(6000)
        assertEquals(0, closed)
        click("保存账单")
        waitClosed()
        assertEquals("饮食 / 奶茶", db.visible().single { it.draft.eventKey == bill.eventKey }.categoryLabel)
    }

    @Test fun inspectingAResultKeepsRecallActiveAndScrollsToTheNextMatch() {
        rememberCoffee()
        val previous = EntryDraft(direction = Direction.EXPENSE, cents = 5000, category = Category.COMMUNICATION)
        db.record(previous, SaveMode.CONFIRM, details = EntryEdits(note = "每月话费", subcategory = "话费"))
        launch(bill, dark = true)
        val memo = ui.onNodeWithContentDescription("账单备注")
        memo.performTextReplacement("瑞幸咖啡")
        ui.waitUntil(5000) { ui.onAllNodesWithText("饮食 · 咖啡").fetchSemanticsNodes().isNotEmpty() }
        click("饮食 · 咖啡")
        ui.onNodeWithText("奶茶").assertExists()
        memo.performTextReplacement("每月话费")
        ui.waitUntil(5000) { ui.onAllNodesWithText("通讯 · 话费").fetchSemanticsNodes().isNotEmpty() }
        ui.mainClock.advanceTimeBy(800)
        ui.onNodeWithText("通讯").assertIsDisplayed()
        ui.onNodeWithText("话费").assertDoesNotExist()
        click("保存账单")
        waitClosed()
        assertEquals("通讯 / 话费", db.visible().single { it.draft.eventKey == bill.eventKey }.categoryLabel)
    }

    @Test fun automaticMemoPausesThenRestartsAndUpdatesOnlyTheCurrentBill() {
        rememberCoffee()
        launch(bill, auto = true)
        val memo = ui.onNodeWithContentDescription("账单备注")
        memo.performClick().performTextInput("瑞幸咖啡")
        ui.waitUntil(5000) { ui.onAllNodesWithText("饮食 · 咖啡").fetchSemanticsNodes().isNotEmpty() }
        ui.mainClock.advanceTimeBy(6000)
        assertEquals(0, closed)
        memo.performImeAction()
        ui.mainClock.advanceTimeBy(3000)
        memo.performClick()
        ui.mainClock.advanceTimeBy(6000)
        assertEquals(0, closed)
        memo.performImeAction()
        ui.mainClock.advanceTimeBy(4500)
        assertEquals(0, closed)
        ui.mainClock.advanceTimeBy(700)
        waitClosed()
        val rows = db.visible()
        assertEquals(2, rows.size)
        val target = rows.single { it.draft.eventKey == bill.eventKey }
        assertEquals("瑞幸咖啡", target.title)
        assertEquals("饮食 / 咖啡", target.categoryLabel)
        assertEquals(bill.cents, target.draft.cents)
    }

    @Test fun clearedMatchAndUnmatchedMemoDoNotCloseTheAutomaticEditor() {
        rememberCoffee()
        launch(bill, auto = true)
        val memo = ui.onNodeWithContentDescription("账单备注")
        memo.performClick().performTextInput("瑞幸咖啡")
        ui.waitUntil(5000) { ui.onAllNodesWithText("饮食 · 咖啡").fetchSemanticsNodes().isNotEmpty() }
        memo.performTextReplacement("未分类的备注")
        memo.performImeAction()
        ui.mainClock.advanceTimeBy(6200)
        ui.onNodeWithText("饮食 · 咖啡").assertDoesNotExist()
        assertEquals(0, closed)
        click("完成")
        waitClosed()
        assertEquals(Category.OTHER, db.visible().single { it.draft.eventKey == bill.eventKey }.draft.category)
    }

    @Test fun automaticWaitsForSelectionAndRestartsAfterEditing() {
        launch(bill, auto = true)
        ui.mainClock.advanceTimeBy(6000)
        assertEquals(0, closed)
        click("饮食")
        ui.mainClock.advanceTimeBy(3000)
        val memo = ui.onNodeWithContentDescription("账单备注")
        memo.performClick().performTextInput("午饭")
        ui.mainClock.advanceTimeBy(6300)
        assertEquals(0, closed)
        memo.performImeAction()
        memo.assertIsNotFocused()
        ui.mainClock.advanceTimeBy(4000)
        assertEquals(0, closed)
        ui.mainClock.advanceTimeBy(1100)
        waitClosed()
        val result = db.visible().single()
        assertEquals("午饭", result.title)
        assertEquals(Category.FOOD, result.draft.category)
        assertEquals("微信", result.paymentLabel)
    }

    @Test @Config(qualifiers = "zh-rCN-w320dp-h540dp-port-xhdpi")
    fun smallDarkScreenAllowsScrollingAndLongAmounts() {
        launch(bill.copy(cents = Money.MAX_CENTS), dark = true)
        ui.onNodeWithText(Money.format(Money.MAX_CENTS)).assertIsDisplayed()
        ui.onNodeWithText("通讯").performScrollTo().performClick()
        ui.onNodeWithText("流量").performScrollTo().performClick()
        ui.onNodeWithText("保存账单").performScrollTo().performClick()
        waitClosed()
        assertEquals("流量", db.visible().single().edits.subcategory)
    }
}
