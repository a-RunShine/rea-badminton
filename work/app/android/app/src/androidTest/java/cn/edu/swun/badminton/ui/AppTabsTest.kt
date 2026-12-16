package cn.edu.swun.badminton.ui

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import cn.edu.swun.badminton.ui.results.ResultOrderRow
import cn.edu.swun.badminton.ui.results.ResultsScreen
import cn.edu.swun.badminton.ui.results.ResultsUiState
import cn.edu.swun.badminton.ui.theme.BadmintonTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** 底部 tab 的选中语义、图标内容描述，以及取消弹窗默认焦点在「再想想」。 */
@RunWith(AndroidJUnit4::class)
class AppTabsTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun selectedTabIsExposedToAccessibility() {
        compose.setContent {
            BadmintonTheme {
                AppBottomBar(selected = MainTab.DUTY, onSelect = {})
            }
        }

        compose.onNodeWithContentDescription("值守").assertIsSelected()
        compose.onNodeWithContentDescription("账号").assertIsNotSelected()
        compose.onNodeWithContentDescription("结果").assertIsNotSelected()
        compose.onNodeWithContentDescription("历史").assertIsNotSelected()
    }

    @Test
    fun tappingATabReportsTheNewSelection() {
        var selected = MainTab.DUTY
        compose.setContent {
            BadmintonTheme {
                AppBottomBar(selected = selected, onSelect = { selected = it })
            }
        }

        compose.onNodeWithContentDescription("结果").performClick()
        assert(selected == MainTab.RESULTS)
    }

    @Test
    fun settingsButtonHasAContentDescription() {
        compose.setContent {
            BadmintonTheme {
                cn.edu.swun.badminton.ui.components.SettingsButton(onClick = {})
            }
        }
        compose.onNodeWithContentDescription("设置").assertExists()
    }

    @Test
    fun cancelDialogPutsFocusOnKeepThinking() {
        compose.setContent {
            BadmintonTheme {
                ResultsScreen(
                    state = ResultsUiState(
                        orders = listOf(
                            ResultOrderRow(
                                orderId = "o-1",
                                time = "19:00-20:00",
                                court = "1 号场",
                                accountName = "阿凯",
                                paid = false,
                            ),
                        ),
                        sessionCount = 1,
                    ),
                    onCancel = {},
                    onMessageShown = {},
                )
            }
        }

        compose.onNodeWithText("取消").performClick()
        compose.waitUntil(2_000) {
            compose.onAllNodesWithText("再想想").fetchSemanticsNodes().any { node ->
                node.config.getOrNull(SemanticsProperties.Focused) == true
            }
        }
        compose.onNodeWithText("再想想").assertIsFocused()
    }
}
