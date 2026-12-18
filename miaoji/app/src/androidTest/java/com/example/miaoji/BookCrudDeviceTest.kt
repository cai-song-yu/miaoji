package com.example.miaoji

import android.content.Context
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.semantics.SemanticsActions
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

class BookCrudDeviceTest {
    @get:Rule val ui = createEmptyComposeRule()
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private val prefName = "ui-test-${UUID.randomUUID()}"
    private val appearance = ctx.getSharedPreferences(prefName, Context.MODE_PRIVATE)
    private val db = LedgerDb(ctx, null)
    private val ledger = Ledger(ctx, db)
    private var scenario: ActivityScenario<ComponentActivity>? = null

    private fun launch() {
        scenario = ActivityScenario.launch(ComponentActivity::class.java).also { activity ->
            activity.onActivity { host ->
                host.enableEdgeToEdge()
                host.setContent { BookApp(DiagnosticsRepository.get(ctx), DiagnosticPermissions(), 0, ledger, appearance) }
            }
        }
    }
    @After fun close() {
        scenario?.close()
        db.close()
        ctx.deleteSharedPreferences(prefName)
    }

    private fun click(text: String) = ui.onNodeWithText(text).performClick()
    private fun field(label: String, value: String) =
        ui.onNode(hasSetTextAction() and (hasText(label) or hasContentDescription(label))).performTextReplacement(value)
    private fun visible(text: String) {
        try {
            ui.waitUntil(6000) { ui.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
        } catch (error: ComposeTimeoutException) {
            throw AssertionError("Expected $text. " + ui.onRoot().printToString(maxDepth = 6), error)
        }
        ui.onNodeWithText(text).assertIsDisplayed()
    }
    private fun openQuery(value: String) { click("查询"); field("查询账单", value) }
    private fun record(draft: EntryDraft, mode: SaveMode = SaveMode.CONFIRM) = runBlocking {
        ledger.record(draft.copy(book = ledger.currentBook.value), mode)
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

    @Test fun receiptShowsBothReferencesAndRespectsTheHiddenAmountSetting() {
        val wx = "42000020261207450091"
        val jd = "1000002612074591"
        record(EntryDraft(source = EntrySource.PAGE, wallet = PaymentReceipt.WECHAT,
            cents = 4500, merchant = "会计视频课程", direction = Direction.EXPENSE, category = Category.EDUCATION,
            paidAt = System.currentTimeMillis(), reference = wx, linkedKeys = setOf("com.jingdong.app.mall/$jd")), SaveMode.TAP)
        launch()
        click("会计视频课程")
        visible("账单详情")
        visible("已入账")
        visible("修改账单")
        if (InstrumentationRegistry.getArguments().getString("preview") == "yes") {
            ui.waitForIdle()
            val image = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
            File(ctx.getExternalFilesDir(null), "receipt-detail.png").outputStream().use {
                assertTrue(image.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
            image.recycle()
        }
        ui.onNodeWithText(wx).performScrollTo().assertIsDisplayed()
        ui.onNodeWithText(jd).performScrollTo().assertIsDisplayed()
        click("关闭")
        click("设置")
        click("隐藏金额")
        click("明细")
        click("会计视频课程")
        visible("••••")
        ui.onNodeWithText("45.00", substring = true).assertDoesNotExist()
        visible("修改账单")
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
        ui.onNodeWithText("分类设置").performScrollTo().performClick()
        visible("60.0%")
        visible("40.0%")
        if (InstrumentationRegistry.getArguments().getString("preview") == "yes") {
            val image = ui.onRoot().captureToImage().asAndroidBitmap()
            File(ctx.getExternalFilesDir(null), "category-settings.png").outputStream().use {
                assertTrue(image.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
        }
        ui.onNodeWithText("饮食").performScrollTo().performClick()
        visible("饮食明细")
        visible("示例午餐")
        ui.onNodeWithText("示例书店").assertDoesNotExist()
        ui.onNodeWithContentDescription("返回").performSemanticsAction(SemanticsActions.OnClick)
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
}
