package com.example.miaoji

import android.content.Context
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.example.miaoji.diagnostics.DiagnosticPermissions
import com.example.miaoji.diagnostics.DiagnosticsRepository
import com.example.miaoji.ledger.*
import com.example.miaoji.ui.BookApp
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.util.Calendar
import java.util.UUID

@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [35], qualifiers = "zh-rCN-w390dp-h844dp-port-xhdpi")
@org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
class BookCrudDeviceTest {
    @get:Rule val ui = createEmptyComposeRule()
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private val prefName = "ui-test-${UUID.randomUUID()}"
    private val appearance = ctx.getSharedPreferences(prefName, Context.MODE_PRIVATE)
    private val db = LedgerDb(ctx, null)
    private val ledger = Ledger(ctx, db)
    private var scenario: ActivityScenario<ComponentActivity>? = null

    @org.junit.Before fun setHostTimeout() {
        androidx.test.espresso.IdlingPolicies.setMasterPolicyTimeout(8, java.util.concurrent.TimeUnit.SECONDS)
    }

    private fun launch(request: Long = 0) {
        scenario = ActivityScenario.launch(ComponentActivity::class.java).also { activity ->
            activity.onActivity { host ->
                host.enableEdgeToEdge()
                host.setContent { BookApp(DiagnosticsRepository.get(ctx), DiagnosticPermissions(), if (request > 0) 1 else 0, ledger, appearance, request) }
            }
        }
    }
    @After fun close() {
        scenario?.close()
        db.close()
        ctx.deleteSharedPreferences(prefName)
    }

    private fun click(text: String) {
        ui.onNodeWithText(text).performClick()
        if (text in setOf("记一笔", "修改账单")) {
            ui.mainClock.advanceTimeBy(96)
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            scenario?.onActivity {
                val window = org.robolectric.shadows.ShadowDialog.getLatestDialog()?.window
                val width = (350 * ctx.resources.displayMetrics.density).toInt()
                val height = (756 * ctx.resources.displayMetrics.density).toInt()
                window?.setLayout(width, height)
                window?.decorView?.let { decor ->
                    decor.measure(android.view.View.MeasureSpec.makeMeasureSpec(width, android.view.View.MeasureSpec.EXACTLY),
                        android.view.View.MeasureSpec.makeMeasureSpec(height, android.view.View.MeasureSpec.EXACTLY))
                    decor.layout(0, 0, width, height)
                }
            }
        }
    }
    private fun field(label: String, value: String) =
        ui.onNode(hasSetTextAction() and (hasText(label) or hasContentDescription(label))).performTextReplacement(value)
    private fun visible(text: String) {
        ui.waitUntil(6000) { ui.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText(text).assertIsDisplayed()
    }
    private fun openQuery(value: String) { click("查询"); field("查询账单", value) }
    private fun record(draft: EntryDraft, mode: SaveMode = SaveMode.CONFIRM) = runBlocking {
        ledger.record(draft.copy(book = ledger.currentBook.value), mode)
    }

    @Test fun budgetInDarkModeValidatesAndOnlyCommitsOnSave() {
        appearance.edit().putString("night", "DARK").apply()
        launch()
        click("设置预算")
        val amount = ui.onNodeWithContentDescription("预算金额（元）")
        ui.onNodeWithText("预算金额（元）").assertDoesNotExist()
        amount.performTextReplacement("999999999.99")
        ui.onNodeWithText("保存预算").assertIsEnabled()
        amount.performTextReplacement("12.345")
        ui.onNodeWithText("保存预算").assertIsNotEnabled()
        amount.performTextReplacement("4000.00")
        click("保存预算")
        visible("预算剩余")
        click("预算剩余")
        amount.assertTextContains("4000.00").performTextReplacement("500")
        ui.onNodeWithContentDescription("取消").performClick()
        visible("预算剩余")
        val key = "budget_DAILY_${monthOf(System.currentTimeMillis())}"
        assertEquals(400000L, appearance.getLong(key, 0L))
    }

    @Test fun promptSwitchHidesOnlyTheAutomaticOverlayRequest() {
        org.robolectric.shadows.ShadowSettings.setCanDrawOverlays(false)
        val app = Ledger.get(ctx)
        val previous = app.options.value
        try {
            app.options(previous.copy(automatic = true))
            launch()
            click("设置")
            click("自动记账")
            visible("允许弹出记账面板")
            click("入账后弹出备注")
            ui.onNodeWithText("允许弹出记账面板").assertDoesNotExist()
            assertTrue(app.options.value.automatic)
            assertFalse(app.options.value.promptAfterBooking)
            click("入账后弹出备注")
            visible("允许弹出记账面板")
            ui.onNodeWithText("系统服务与快捷浮窗").performScrollTo().performClick()
            ui.waitForIdle()
            visible("系统服务")
            ui.onNodeWithText("显示快捷浮窗").performScrollTo().assertIsDisplayed()
        } finally { app.options(previous) }
    }

    @Test fun removedPaletteFallsBackWithoutChangingNightMode() {
        appearance.edit().putString("palette", "MONO").putString("night", "DARK").apply()
        launch()
        click("设置")
        visible("清透白 · 深色")
        click("主题与外观")
        ui.onNodeWithText("黑白").assertDoesNotExist()
        for (name in listOf("清透白", "薄荷夜", "樱花粉")) visible(name)
    }

    @Test fun mintIsDarkAndPreservesThePreviousMode() {
        appearance.edit().putString("palette", "CLEAR").putString("night", "LIGHT").apply()
        listOf(Category.FOOD, Category.EDUCATION, Category.TRANSPORT).forEachIndexed { index, category ->
            record(EntryDraft(merchant = listOf("青禾食堂", "弧光书店", "地铁出行")[index], cents = listOf(2800L, 6800L, 600L)[index],
                paidAt = System.currentTimeMillis() - index * 60000L, direction = Direction.EXPENSE, category = category))
        }
        launch()
        click("设置")
        click("主题与外观")
        click("薄荷夜")
        ui.onNodeWithText("明暗模式").assertDoesNotExist()
        ui.onNodeWithText("保存外观").assertDoesNotExist()
        assertEquals("MINT", appearance.getString("palette", null))
        ui.onNodeWithContentDescription("关闭").performClick()
        visible("薄荷夜 · 深色")
        scenario?.close()
        launch()
        visible("青禾食堂")
        click("设置")
        visible("薄荷夜 · 深色")
        click("主题与外观")
        ui.onNodeWithText("薄荷夜").assertIsSelected()
        click("清透白")
        ui.onNodeWithText("浅色").assertIsSelected()
        click("深色")
        assertEquals("DARK", appearance.getString("night", null))
        ui.onNodeWithContentDescription("关闭").performClick()
        visible("清透白 · 深色")
    }

    @Test fun detailsScrollByDayWhileStatisticsStayPinned() {
        val date = Calendar.getInstance().apply {
            set(Calendar.DAY_OF_MONTH, 20)
            set(Calendar.HOUR_OF_DAY, 12)
            set(Calendar.MINUTE, 18)
        }
        val month = date.get(Calendar.MONTH) + 1
        repeat(8) { i ->
            date.set(Calendar.DAY_OF_MONTH, 20 - i / 2)
            record(EntryDraft(merchant = "滚动测试$i", paidAt = date.timeInMillis - i * 60000L,
                cents = 1200L + i, direction = Direction.EXPENSE, category = Category.entries[i % 5]))
        }
        launch()
        visible("全部明细")
        visible("$month 月 20 日")
        visible("滚动测试0")
        visible("滚动测试1")
        val list = ui.onNode(hasScrollToIndexAction())
        list.performScrollToNode(hasText("$month 月 19 日"))
        visible("$month 月 19 日")
        list.performScrollToNode(hasText("滚动测试7"))
        visible("滚动测试7")
        ui.onNodeWithText("本月收入").assertIsNotDisplayed()
        list.performScrollToIndex(0)
        visible("本月收入")
        visible("月度预算")

        click("统计")
        visible("支出 8 笔")
        val label = ui.onNodeWithText("本月收入")
        val y = label.fetchSemanticsNode().boundsInRoot.top
        ui.onNodeWithText("单日最高").performScrollTo().assertIsDisplayed()
        ui.waitForIdle()
        label.assertIsDisplayed()
        assertEquals(y, label.fetchSemanticsNode().boundsInRoot.top, .5f)
    }

    @Test fun compactNavigationKeepsTheMonthHistoryAndEntryFormReachable() {
        record(EntryDraft(merchant = "示例早餐", cents = 1200, direction = Direction.EXPENSE, category = Category.FOOD))
        launch()
        visible("示例早餐")
        ui.onNodeWithText("收支明细").assertDoesNotExist()
        ui.onNodeWithText("最近记录").assertDoesNotExist()
        click("全部明细")
        visible("账单查询")
        visible("示例早餐")
        ui.onNodeWithContentDescription("返回").performClick()
        click("统计")
        visible("支出 1 笔")
        ui.onNodeWithText("支出构成").assertDoesNotExist()
        ui.onNodeWithText("支出明细").assertDoesNotExist()
        ui.onNodeWithText("示例早餐").assertDoesNotExist()
        ui.onNodeWithText("今日消费").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("本周消费").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("本月消费").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("本年消费").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("日均消费").performScrollTo().assertIsDisplayed()
        click("设置")
        visible("主题与外观")
        ui.onNodeWithText("账本设置").assertDoesNotExist()
        ui.onNodeWithText("主题").assertDoesNotExist()
        click("记一笔")
        visible("添加备注")
        click("×")
        click("放弃")
        visible("主题与外观")
    }

    @Test fun manualIncomeUpdatesDetailsAndStatisticsWithoutIncreasingExpenses() {
        record(EntryDraft(merchant = "模拟午餐", cents = 2800, direction = Direction.EXPENSE))
        launch()
        visible("模拟午餐")
        click("记一笔")
        click("收入")
        field("金额", "125.50")
        field("账单备注", "模拟收入")
        ui.onNodeWithText("保存账单").performScrollTo().performClick()
        visible("模拟收入")
        visible("¥ 125.50")
        visible("¥ 97.50")
        click("统计")
        visible("¥ 125.50")
        visible("¥ 97.50")
        visible("支出 1 笔")
    }

    @Test fun createFindEditRecategorizeAndDeleteFromTheActualLedgerScreens() {
        launch()
        click("记一笔")
        field("金额", "18.60")
        field("账单备注", "早餐小店")
        ui.onNodeWithText("饮食").performScrollTo().performClick()
        ui.onNodeWithText("保存账单").performScrollTo().performClick()
        visible("早餐小店")
        val id = db.visible().single().id

        openQuery("￥18.60")
        visible("早餐小店")
        field("查询账单", "不存在的商户")
        visible("没有匹配的账单")
        click("清空")
        click("早餐小店")
        click("删除账单")
        click("取消")
        visible("账单详情")
        click("修改账单")
        field("金额", "23.40")
        field("账单备注", "通勤车票")
        ui.onNodeWithText("交通").performScrollTo().performClick()
        click("保存修改")
        visible("通勤车票")
        assertEquals(id, db.visible().single().id)
        assertEquals(2340L, db.visible().single().draft.cents)
        ui.onNodeWithText("早餐小店").assertDoesNotExist()
        field("查询账单", "交通 ￥23.40")
        click("通勤车票")
        click("修改分类 · 交通")
        click("教育")
        click("保存分类")
        visible("修改分类 · 教育")
        click("关闭")
        visible("没有匹配的账单")
        field("查询账单", "教育 23.40")
        click("通勤车票")
        click("删除账单")
        click("确认删除")
        visible("没有匹配的账单")
        assertTrue(db.visible().isEmpty())
        click("统计")
        visible("¥0.00")
    }

    @Test fun globalSearchFindsOlderLinkedPaymentAndExcludesLegacyUnbookedRows() {
        val previous = Calendar.getInstance().apply { add(Calendar.MONTH, -2) }.timeInMillis
        val draft = EntryDraft(cents = 3150, direction = Direction.EXPENSE, category = Category.SHOPPING,
            wallet = "com.taobao.idlefish", merchant = "旧月订单", reference = "ORDER123456789",
            linkedKeys = setOf("${PaymentReceipt.WECHAT}/WX123456789012"), paidAt = previous)
        record(draft, SaveMode.TAP)
        record(EntryDraft(cents = 1450, direction = Direction.EXPENSE, merchant = "待关联车票"), SaveMode.SUGGEST)
        launch()
        openQuery("微信 WX12345")
        visible("旧月订单")
        click("全部月份")
        click("本月")
        visible("没有匹配的账单")
        click("清空")
        visible("当前范围没有账单")
        ui.onNodeWithText("等待关联").assertDoesNotExist()
        ui.onNodeWithText("已入账").assertDoesNotExist()
        ui.onNodeWithText("待关联车票").assertDoesNotExist()
        assertEquals(1, db.visible().count { it.status == EntryStatus.SAVED })
        assertEquals(1, db.visible().count { it.status == EntryStatus.PENDING })
    }

    @Test fun chartsDrillIntoOnlyTheirCategoryAndAppearanceSurvivesClosingAndReopening() {
        val now = System.currentTimeMillis()
        val base = EntryDraft(direction = Direction.EXPENSE, paidAt = now)
        record(base.copy(eventKey = "meal", cents = 6000, category = Category.FOOD, merchant = "示例午餐"))
        record(base.copy(eventKey = "book", cents = 4000, category = Category.EDUCATION, merchant = "示例书店"))
        record(base.copy(eventKey = "income", cents = 20000, direction = Direction.INCOME, merchant = "示例收入"))
        launch()
        click("统计")
        visible("¥100.00")
        ui.onNodeWithText("教育").performScrollTo().performClick()
        visible("教育 1 笔")
        visible("¥40.00")
        ui.onNodeWithText("示例书店").assertDoesNotExist()
        ui.onNodeWithText("示例午餐").assertDoesNotExist()
        ui.onNodeWithText("示例收入").assertDoesNotExist()
        click("设置")
        click("分类设置")
        visible("60.0%")
        visible("40.0%")
        if (InstrumentationRegistry.getArguments().getString("preview") == "yes") {
            val image = ui.onRoot().captureToImage().asAndroidBitmap()
            File(ctx.getExternalFilesDir(null), "category-settings.png").outputStream().use {
                assertTrue(image.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
        }
        click("饮食")
        visible("示例午餐")
        ui.onNodeWithText("示例书店").assertDoesNotExist()
        ui.onNodeWithContentDescription("返回").performClick()
        visible("分类设置")
        ui.onNodeWithContentDescription("返回").performClick()
        click("主题与外观")
        click("樱花粉")
        ui.onNodeWithText("保存外观").assertDoesNotExist()
        ui.onNodeWithContentDescription("关闭").performClick()
        visible("樱花粉 · 跟随系统")
        click("主题与外观")
        click("浅色")
        ui.onNodeWithContentDescription("关闭").performClick()
        visible("樱花粉 · 浅色")
        scenario?.close()
        launch()
        click("设置")
        visible("樱花粉 · 浅色")
        click("主题与外观")
        ui.onNodeWithText("樱花粉").assertIsSelected()
        ui.onNodeWithText("浅色").assertIsSelected()
    }

    @Test fun darkDataScreenReachesExportAndBackupOnSmallDisplays() {
        appearance.edit().putString("palette", "MINT").apply()
        launch()
        click("设置")
        ui.onNodeWithText("账单与备份").performScrollTo().performClick()
        visible("微信账单")
        ui.onNodeWithText("从备份恢复").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Excel 工作簿").performScrollTo().performClick()
        visible("导出 Excel")
        visible("选择保存位置")
    }

    @Test fun missedPromptOpensTheRightEntryFromNotificationAndSavingClearsReminder() {
        val draft = EntryDraft(cents = 8888, direction = Direction.INCOME, source = EntrySource.NOTIFICATION,
            wallet = PaymentReceipt.WECHAT, merchant = "测试收款", paidAt = System.currentTimeMillis())
        val entry = (record(draft) as Booking.Saved).entry
        ledger.prompt(entry, true)
        assertTrue(entry.draft.eventKey in Ledger(ctx, db).unfinishedPrompts.value)
        launch(entry.id)
        visible("保存修改")
        visible("测试收款")
        ui.onNodeWithText("工资").performScrollTo().performClick()
        click("保存修改")
        ui.waitUntil(4000) { entry.draft.eventKey !in ledger.unfinishedPrompts.value }
        assertEquals("工资", db.visible().single().categoryLabel)
    }
}
