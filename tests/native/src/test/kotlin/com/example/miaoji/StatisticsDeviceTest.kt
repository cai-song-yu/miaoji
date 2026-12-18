package com.example.miaoji

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.example.miaoji.ledger.*
import com.example.miaoji.ui.StatsPage
import com.example.miaoji.ui.theme.*
import org.junit.Assume.assumeFalse
import org.junit.Rule
import org.junit.Test

@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [35], qualifiers = "zh-rCN-w390dp-h844dp-port-xhdpi")
@org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
class StatisticsDeviceTest {
    @get:Rule val screen = createEmptyComposeRule()

    @Test fun tappingASliceFiltersTheSummaryAndTappingItAgainRestoresTheMonth() {
        val now = System.currentTimeMillis()
        fun expense(id: Long, category: Category, cents: Long, merchant: String) = LedgerEntry(id,
            EntryDraft(direction = Direction.EXPENSE, category = category, cents = cents, merchant = merchant),
            EntryStatus.SAVED, now)
        val month = monthOf(now)
        val data = BookMonth.of(listOf(expense(1, Category.FOOD, 6000, "测试午餐"),
            expense(2, Category.EDUCATION, 4000, "测试书店")), Book.DAILY, month)
        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            scenario.onActivity { host ->
                host.setContent {
                    MiaojiTheme(Palette.CLEAR, Night.LIGHT) {
                        StatsPage(data, month, false, {})
                    }
                }
            }
            val ring = screen.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.CustomActions))
            ring.performTouchInput { click(percentOffset(.92f, .50f)) }
            screen.onNodeWithText("¥60.00").assertIsDisplayed()
            screen.onNodeWithText("测试书店").assertDoesNotExist()
            screen.onNodeWithText("饮食 1 笔").assertIsDisplayed()
            ring.performTouchInput { click(percentOffset(.92f, .50f)) }
            screen.onNodeWithText("支出 2 笔").assertIsDisplayed()
            screen.onNodeWithText("测试书店").assertDoesNotExist()
            screen.onNodeWithText("单日最高").performScrollTo().assertIsDisplayed()
        }
    }

    @Test fun categoryActionsAndAmountVisibilityUseTheSelectedMonthlyTotals() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assumeFalse(context.getSystemService(android.app.KeyguardManager::class.java).isKeyguardLocked)
        val summary = BookMonth(emptyList(),
            listOf(Category.FOOD to 6000L, Category.EDUCATION to 4000L), expense = 10000L, income = 20000L)
        val month = monthOf(System.currentTimeMillis())
        val hidden = mutableStateOf(false)
        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            scenario.onActivity { host ->
                host.setContent {
                    MiaojiTheme(Palette.CLEAR, Night.LIGHT) {
                        StatsPage(summary, month, hidden.value, {})
                    }
                }
            }
            screen.onNodeWithText("¥100.00").assertIsDisplayed()
            screen.onNodeWithText("60.0%").performScrollTo().assertIsDisplayed()
            screen.onNodeWithText("教育").performScrollTo().performClick()
            screen.onNodeWithText("¥40.00").assertIsDisplayed()
            screen.runOnIdle { hidden.value = true }
            screen.onNodeWithText("¥100.00").assertDoesNotExist()
            screen.onNodeWithText("60.0%").assertDoesNotExist()
        }
    }
}

