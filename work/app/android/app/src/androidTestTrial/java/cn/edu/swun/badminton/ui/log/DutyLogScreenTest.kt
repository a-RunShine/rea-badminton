package cn.edu.swun.badminton.ui.log

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import cn.edu.swun.badminton.duty.DutyLogDay
import cn.edu.swun.badminton.duty.DutyLogParser
import cn.edu.swun.badminton.duty.LogFilter
import cn.edu.swun.badminton.duty.LogSummary
import cn.edu.swun.badminton.ui.theme.BadmintonTheme
import java.time.LocalDate
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 日志页只吃 [DutyLogUiState]，测试不碰真实文件、不启动前台服务。
 * 断言摘要数字、筛选后的行数和「显示 N / M 行」。
 */
@RunWith(AndroidJUnit4::class)
class DutyLogScreenTest {

    @get:Rule
    val compose = createComposeRule()

    private val date = LocalDate.of(2026, 12, 9)
    private val text = """
        18:00:00.200 query acc=账号90 field=1~6号羽毛球区 seen=12 bookable=10
        18:00:00.300 query acc=账号91 field=1~6号羽毛球区 fail=NETWORK status=0
        18:00:01.000 round idle=5 assigned=4 candidates=10
        18:00:01.100 book acc=账号90 block=18:00,19:00 court=01号羽毛球场地 result=BOOKED cost=320ms
        18:00:01.200 book acc=账号91 block=18:00 court=01号羽毛球场地 result=REJECTED msg=已约满 cost=210ms
        18:00:06.000 round idle=5 assigned=0 candidates=3
    """.trimIndent() + "\n"

    private fun state(filter: LogFilter = LogFilter.ALL): DutyLogUiState {
        val lines = DutyLogParser.lines(text)
        return DutyLogUiState(
            days = listOf(date, date.minusDays(1)),
            selectedDate = date,
            day = DutyLogDay(date = date, lines = lines, summary = LogSummary.of(lines)),
            filter = filter,
        )
    }

    private fun setScreen(state: DutyLogUiState = state(), onSelectFilter: (LogFilter) -> Unit = {}) {
        compose.setContent {
            BadmintonTheme {
                DutyLogScreen(
                    state = state,
                    onBack = {},
                    onSelectDate = {},
                    onSelectFilter = onSelectFilter,
                    onRefresh = {},
                    onShare = {},
                    onCopy = {},
                )
            }
        }
        compose.waitForIdle()
    }

    @Test
    fun summaryShowsTheWholeNight() {
        setScreen()

        compose.onNodeWithTag(DutyLogTags.QUERY_COUNT).assertTextEquals("2")
        compose.onNodeWithTag(DutyLogTags.BOOKABLE_PEAK).assertTextEquals("10")
        compose.onNodeWithTag(DutyLogTags.SUBMIT_COUNT).assertTextEquals("2")
        compose.onNodeWithTag(DutyLogTags.BOOKED_COUNT).assertTextEquals("1")
        compose.onNodeWithTag(DutyLogTags.EMPTY_ROUND_COUNT).assertTextEquals("1")
        compose.onNodeWithTag(DutyLogTags.COUNT).assertTextEquals("显示 6 / 6 行")
    }

    @Test
    fun abnormalFilterKeepsTheCountsAndOnlyLeavesFailures() {
        var current by mutableStateOf(state())
        compose.setContent {
            BadmintonTheme {
                DutyLogScreen(
                    state = current,
                    onBack = {},
                    onSelectDate = {},
                    onSelectFilter = { current = current.copy(filter = it) },
                    onRefresh = {},
                    onShare = {},
                    onCopy = {},
                )
            }
        }

        compose.onNodeWithText("异常").performClick()
        compose.waitForIdle()

        compose.onNodeWithTag(DutyLogTags.COUNT).assertTextEquals("显示 2 / 6 行")
        // 摘要不随筛选变化。
        compose.onNodeWithTag(DutyLogTags.QUERY_COUNT).assertTextEquals("2")
        compose.onNodeWithTag(DutyLogTags.SUBMIT_COUNT).assertTextEquals("2")
        compose.onNodeWithText("field=1~6号羽毛球区 fail=NETWORK", substring = true).assertExists()
        compose.onNodeWithText("result=REJECTED", substring = true).assertExists()
        compose.onNodeWithText("result=BOOKED", substring = true).assertDoesNotExist()
    }

    @Test
    fun emptyRoundFilterOnlyLeavesTheRoundWithNoAssignment() {
        setScreen(state(LogFilter.EMPTY_ROUND))

        compose.onNodeWithTag(DutyLogTags.COUNT).assertTextEquals("显示 1 / 6 行")
        compose.onNodeWithText("assigned=0", substring = true).assertExists()
        compose.onNodeWithText("assigned=4", substring = true).assertDoesNotExist()
    }

    @Test
    fun noLogsYetShowsAnEmptyState() {
        setScreen(
            DutyLogUiState(
                days = emptyList(),
                selectedDate = null,
                day = null,
                filter = LogFilter.ALL,
            ),
        )

        compose.onNodeWithText("还没有运行日志").assertExists()
    }
}
