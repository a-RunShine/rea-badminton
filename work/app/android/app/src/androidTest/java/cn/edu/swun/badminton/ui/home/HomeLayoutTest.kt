package cn.edu.swun.badminton.ui.home

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpRect
import androidx.test.ext.junit.runners.AndroidJUnit4
import cn.edu.swun.badminton.engine.TargetDate
import cn.edu.swun.badminton.ui.theme.AppColors
import cn.edu.swun.badminton.ui.theme.BadmintonTheme
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 四块卡在六种状态下（等待 / 正在抢 / 收工 / 没抢到 / 全部失效 / 关闭值守）
 * 上边缘和高度必须完全一致；结果卡 0 / 2 / 4 条时高度不变；字体放大后槽位等比放大且字不截断。
 * 测试在真机或模拟器上跑，直接读 Compose 布局树的实际边界（dp）。
 */
@RunWith(AndroidJUnit4::class)
class HomeLayoutTest {

    @get:Rule
    val compose = createComposeRule()

    private val nowMillis: Long = LocalDateTime.of(2026, 12, 8, 17, 0)
        .toInstant(TargetDate.schoolZone)
        .toEpochMilli()

    private val accounts = listOf(HomeAccountChip("阿凯", invalid = false))
    private val invalidAccounts = listOf(HomeAccountChip("阿凯", invalid = true))

    private fun state(
        phase: HomePhase,
        dutyOn: Boolean = true,
        accounts: List<HomeAccountChip> = this.accounts,
        resultRows: List<HomeOrderRow> = emptyList(),
        inBookingWindow: Boolean = false,
        resultSessionCount: Int = 0,
        missedReason: String? = null,
    ) = HomeUiState(
        dutyOn = dutyOn,
        accounts = accounts,
        phase = phase,
        countdownMillis = 3_723_000L,
        nowMillis = nowMillis,
        inBookingWindow = inBookingWindow,
        sessionCount = 0,
        bookableCount = 0,
        resultRows = resultRows,
        resultSessionCount = resultSessionCount,
        missedReason = missedReason,
    )

    private val rows = listOf(
        HomeOrderRow("18:00-19:00", "01号", "阿凯", "o-1"),
        HomeOrderRow("19:00-20:00", "02号", "阿凯", "o-2"),
        HomeOrderRow("20:00-21:00", "03号", "阿凯", "o-3"),
        HomeOrderRow("21:00-22:00", "04号", "阿凯", "o-4"),
    )

    private fun bounds(): Map<String, DpRect> = HomeCardTags.all.associateWith { tag ->
        compose.onNodeWithTag(tag).getUnclippedBoundsInRoot()
    }

    private fun setHome(state: HomeUiState, fontScale: Float = 1f) {
        compose.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(
                    density = LocalDensity.current.density,
                    fontScale = fontScale,
                ),
            ) {
                BadmintonTheme {
                    HomeScreen(
                        state = state,
                        onToggleDuty = {},
                        onOpenAccounts = {},
                        onOpenSessions = {},
                        onOpenResults = {},
                    )
                }
            }
        }
        compose.waitForIdle()
    }

    @Test
    fun sixStatesKeepTheSameTopEdgeAndHeight() {
        val states = listOf(
            "waiting" to state(HomePhase.WAITING),
            "grabbing" to state(HomePhase.GRABBING, inBookingWindow = true, resultSessionCount = 1),
            "done" to state(HomePhase.DONE, resultSessionCount = 3, resultRows = rows.take(3)),
            "missed" to state(HomePhase.MISSED, missedReason = "网络断了，没连上学校"),
            "all-invalid" to state(HomePhase.LOGIN_INVALID, accounts = invalidAccounts),
            "duty-off" to state(HomePhase.DUTY_OFF, dutyOn = false),
        )

        var current by mutableStateOf(states.first().second)
        compose.setContent {
            BadmintonTheme {
                HomeScreen(
                    state = current,
                    onToggleDuty = {},
                    onOpenAccounts = {},
                    onOpenSessions = {},
                    onOpenResults = {},
                )
            }
        }
        compose.waitForIdle()

        val baseline = bounds()
        for ((name, next) in states.drop(1)) {
            compose.runOnUiThread { current = next }
            compose.waitForIdle()
            val actual = bounds()
            for (tag in HomeCardTags.all) {
                val expected = baseline.getValue(tag)
                val got = actual.getValue(tag)
                assertEquals("$tag left in $name", expected.left.value, got.left.value, 0f)
                assertEquals("$tag top in $name", expected.top.value, got.top.value, 0f)
                assertEquals(
                    "$tag width in $name",
                    (expected.right - expected.left).value,
                    (got.right - got.left).value,
                    0f,
                )
                assertEquals(
                    "$tag height in $name",
                    (expected.bottom - expected.top).value,
                    (got.bottom - got.top).value,
                    0f,
                )
            }
        }
    }

    @Test
    fun cardHeightsMatchTheApprovedPrototype() {
        setHome(state(HomePhase.WAITING))

        val measured = bounds()
        assertEquals(210f, measured.getValue(HomeCardTags.HERO).let { it.bottom - it.top }.value, 0.25f)
        assertEquals(123f, measured.getValue(HomeCardTags.DUTY).let { it.bottom - it.top }.value, 0.25f)
        assertEquals(92.5f, measured.getValue(HomeCardTags.ACCOUNTS).let { it.bottom - it.top }.value, 0.25f)
        assertEquals(198f, measured.getValue(HomeCardTags.RESULTS).let { it.bottom - it.top }.value, 0.25f)
    }

    @Test
    fun resultCardHeightDoesNotChangeWithZeroTwoOrFourRows() {
        var current by mutableStateOf(state(HomePhase.WAITING))
        compose.setContent {
            BadmintonTheme {
                HomeScreen(
                    state = current,
                    onToggleDuty = {},
                    onOpenAccounts = {},
                    onOpenSessions = {},
                    onOpenResults = {},
                )
            }
        }
        compose.waitForIdle()

        val empty = compose.onNodeWithTag(HomeCardTags.RESULTS).getUnclippedBoundsInRoot()
        val emptyBody = empty.bottom - empty.top
        compose.onNodeWithText("暂无记录").assertExists()

        for (count in listOf(2, 4)) {
            compose.runOnUiThread {
                current = state(HomePhase.WAITING, resultRows = rows.take(count))
            }
            compose.waitForIdle()
            val card = compose.onNodeWithTag(HomeCardTags.RESULTS).getUnclippedBoundsInRoot()
            assertEquals("results top with $count rows", empty.top.value, card.top.value, 0f)
            assertEquals("results height with $count rows", emptyBody.value, (card.bottom - card.top).value, 0f)
            compose.onNodeWithTag(HomeCardTags.RESULT_BODY, useUnmergedTree = true).assertExists()
        }
    }

    @Test
    fun emptyResultCardShowsTheCenteredPlaceholder() {
        setHome(state(HomePhase.WAITING))
        compose.onNodeWithTag(HomeCardTags.RESULTS).assertExists()
        compose.onNodeWithText("暂无记录").assertExists()
    }

    @Test
    fun fontScaleEnlargesTheCardsEqually() {
        setHome(state(HomePhase.WAITING), fontScale = 1.5f)

        val measured = bounds()
        assertEquals(315f, measured.getValue(HomeCardTags.HERO).let { it.bottom - it.top }.value, 0.5f)
        assertEquals(184.5f, measured.getValue(HomeCardTags.DUTY).let { it.bottom - it.top }.value, 0.5f)
        assertEquals(138.75f, measured.getValue(HomeCardTags.ACCOUNTS).let { it.bottom - it.top }.value, 0.5f)
        assertEquals(297f, measured.getValue(HomeCardTags.RESULTS).let { it.bottom - it.top }.value, 0.5f)
    }

    @Test
    fun fontScaleDoesNotClipTheHeroText() {
        setHome(state(HomePhase.WAITING), fontScale = 1.5f)

        listOf(
            HomeCardTags.HERO_LABEL,
            HomeCardTags.HERO_MAIN,
            HomeCardTags.HERO_STATUS,
            HomeCardTags.HERO_NOTE,
        ).forEach { tag ->
            assertNoOverflow(tag)
        }
    }

    @Test
    fun fontScaleKeepsTheSamePositionsBetweenStates() {
        var current by mutableStateOf(state(HomePhase.WAITING))
        compose.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(
                    density = LocalDensity.current.density,
                    fontScale = 1.5f,
                ),
            ) {
                BadmintonTheme {
                    HomeScreen(
                        state = current,
                        onToggleDuty = {},
                        onOpenAccounts = {},
                        onOpenSessions = {},
                        onOpenResults = {},
                    )
                }
            }
        }
        compose.waitForIdle()

        val baseline = bounds()
        compose.runOnUiThread {
            current = state(HomePhase.MISSED, missedReason = "网络断了，没连上学校")
        }
        compose.waitForIdle()

        val actual = bounds()
        for (tag in HomeCardTags.all) {
            assertEquals("$tag top at 1.5x", baseline.getValue(tag).top.value, actual.getValue(tag).top.value, 0f)
            assertEquals(
                "$tag height at 1.5x",
                (baseline.getValue(tag).bottom - baseline.getValue(tag).top).value,
                (actual.getValue(tag).bottom - actual.getValue(tag).top).value,
                0f,
            )
        }
    }

    @Test
    fun keyCopyAndColorsMatchEachState() {
        data class Case(
            val name: String,
            val state: HomeUiState,
            val status: String,
            val statusColor: Color,
            val mainColor: Color,
        )

        val cases = listOf(
            Case(
                "waiting",
                state(HomePhase.WAITING),
                "正在值守中，等待开场",
                AppColors.Green,
                AppColors.Ink,
            ),
            Case(
                "grabbing",
                state(HomePhase.GRABBING, inBookingWindow = true),
                "正在抢，已抢到 0 场",
                AppColors.Green,
                AppColors.Ink,
            ),
            Case(
                "done",
                state(HomePhase.DONE, resultSessionCount = 2),
                "收工了",
                AppColors.Ink,
                AppColors.Ink,
            ),
            Case(
                "missed",
                state(HomePhase.MISSED, missedReason = "网络断了，没连上学校"),
                "网络断了，没连上学校",
                AppColors.Ink,
                AppColors.Alert,
            ),
            Case(
                "all-invalid",
                state(HomePhase.LOGIN_INVALID, accounts = invalidAccounts),
                "账号登录失效了，去账号页重登",
                AppColors.Alert,
                AppColors.Ink,
            ),
            Case(
                "duty-off",
                state(HomePhase.DUTY_OFF, dutyOn = false),
                "值守关着，今晚不会自动抢",
                AppColors.Ink3,
                AppColors.Ink3,
            ),
        )

        var current by mutableStateOf(cases.first().state)
        compose.setContent {
            BadmintonTheme {
                HomeScreen(
                    state = current,
                    onToggleDuty = {},
                    onOpenAccounts = {},
                    onOpenSessions = {},
                    onOpenResults = {},
                )
            }
        }
        compose.waitForIdle()

        for (case in cases) {
            compose.runOnUiThread { current = case.state }
            compose.waitForIdle()
            compose.onNodeWithText(case.status).assertExists()
            assertEquals(
                "${case.name} status colour",
                case.statusColor,
                textColor(HomeCardTags.HERO_STATUS),
            )
            assertEquals(
                "${case.name} main colour",
                case.mainColor,
                textColor(HomeCardTags.HERO_MAIN),
            )
        }
    }

    private fun textColor(tag: String): Color {
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithTag(tag, useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) {
                it(layouts)
            }
        assertEquals("$tag should have one text layout", 1, layouts.size)
        return layouts.first().layoutInput.style.color
    }

    private fun assertNoOverflow(tag: String) {
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithTag(tag, useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) {
                it(layouts)
            }
        assertTrue("$tag has no text layout", layouts.isNotEmpty())
        assertTrue(
            "$tag text is clipped vertically at 1.5x font scale",
            layouts.none { it.didOverflowHeight },
        )
    }
}
