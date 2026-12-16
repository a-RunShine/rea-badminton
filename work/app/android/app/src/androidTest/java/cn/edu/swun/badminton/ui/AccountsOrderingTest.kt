package cn.edu.swun.badminton.ui

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import cn.edu.swun.badminton.domain.Account
import cn.edu.swun.badminton.domain.AccountStatus
import cn.edu.swun.badminton.ui.theme.BadmintonTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** 账号页的「可下单」开关：标题计数、关掉标记、全关提示、点开关只切开关。 */
@RunWith(AndroidJUnit4::class)
class AccountsOrderingTest {

    @get:Rule
    val compose = createComposeRule()

    private val accounts = listOf(
        Account("a1", "账号0001", "20240001", AccountStatus.AVAILABLE, 1L),
        Account("a2", "账号0002", "20240002", AccountStatus.AVAILABLE, 2L),
    )

    @Test
    fun showsHowManyAccountsCanOrderAndMarksTheTurnedOffOne() {
        compose.setContent {
            BadmintonTheme {
                AccountsScreen(
                    accounts = accounts,
                    loading = false,
                    onAdd = {},
                    onBatchAdd = {},
                    onOpenAccount = {},
                    onDelete = {},
                    orderingDisabled = setOf("a2"),
                )
            }
        }

        compose.onNodeWithText("可下单 1 / 2").assertExists()
        compose.onNodeWithText("不下单").assertExists()
    }

    @Test
    fun tappingTheSwitchReportsTheNewValue() {
        var toggled: Pair<String, Boolean>? = null
        compose.setContent {
            BadmintonTheme {
                AccountsScreen(
                    accounts = accounts,
                    loading = false,
                    onAdd = {},
                    onBatchAdd = {},
                    onOpenAccount = {},
                    onDelete = {},
                    orderingDisabled = emptySet(),
                    onToggleOrdering = { account, enabled ->
                        toggled = account.id to enabled
                    },
                )
            }
        }

        compose.onNodeWithContentDescription("账号0002 可下单").performClick()

        assertEquals("a2" to false, toggled)
    }

    @Test
    fun allOffExplainsThatEveryAccountWillOrderAnyway() {
        compose.setContent {
            BadmintonTheme {
                AccountsScreen(
                    accounts = accounts,
                    loading = false,
                    onAdd = {},
                    onBatchAdd = {},
                    onOpenAccount = {},
                    onDelete = {},
                    orderingDisabled = setOf("a1", "a2"),
                )
            }
        }

        compose.onNodeWithText("可下单 0 / 2").assertExists()
        compose.onNodeWithText("一个都没选可下单，会按全部账号下单。").assertExists()
    }
}
