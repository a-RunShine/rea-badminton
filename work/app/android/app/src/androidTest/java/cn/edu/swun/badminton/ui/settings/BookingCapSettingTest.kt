package cn.edu.swun.badminton.ui.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import cn.edu.swun.badminton.data.BookingCap
import cn.edu.swun.badminton.duty.DutyPermissionState
import cn.edu.swun.badminton.ui.theme.BadmintonTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** 设置页的「抢场上限」：看当前值、改数字、设不限。 */
@RunWith(AndroidJUnit4::class)
class BookingCapSettingTest {

    @get:Rule
    val compose = createComposeRule()

    private val permissions = DutyPermissionState(
        notificationsEnabled = true,
        ignoringBatteryOptimizations = true,
    )

    private var saved: BookingCap? = null

    private fun showSettings(initial: BookingCap) {
        compose.setContent {
            var cap by remember { mutableStateOf(initial) }
            BadmintonTheme {
                SettingsScreen(
                    permissions = permissions,
                    onBack = {},
                    onOpenNotificationPreview = {},
                    onOpenBackgroundSetup = {},
                    onFixNotifications = {},
                    onFixBattery = {},
                    bookingCap = cap,
                    onBookingCapChange = {
                        cap = it
                        saved = it
                    },
                )
            }
        }
    }

    @Test
    fun rowShowsTheCurrentNumber() {
        showSettings(BookingCap.Limited(6))

        compose.onNodeWithTag(SettingsTags.CAP_ROW).assertExists()
        compose.onNodeWithText("6 场").assertExists()
    }

    @Test
    fun rowShowsUnlimitedWhenTheCapIsOff() {
        showSettings(BookingCap.Unlimited)

        compose.onNodeWithText("不限").assertExists()
    }

    @Test
    fun tappingTheRowOpensTheDialog() {
        showSettings(BookingCap.Limited(6))

        compose.onNodeWithTag(SettingsTags.CAP_ROW).performClick()

        compose.onNodeWithTag(SettingsTags.CAP_DIALOG).assertExists()
        compose.onNodeWithTag(SettingsTags.CAP_INPUT).assertExists()
    }

    @Test
    fun outOfRangeInputShowsHintAndCannotBeSaved() {
        showSettings(BookingCap.Limited(6))
        compose.onNodeWithTag(SettingsTags.CAP_ROW).performClick()

        listOf("0", "61").forEach { bad ->
            compose.onNodeWithTag(SettingsTags.CAP_INPUT).performTextReplacement(bad)

            compose.onNodeWithTag(SettingsTags.CAP_ERROR).assertExists()
            compose.onNodeWithTag(SettingsTags.CAP_SAVE).assertIsNotEnabled()
        }
        assertEquals(null, saved)
        compose.onNodeWithTag(SettingsTags.CAP_DIALOG).assertExists()
    }

    @Test
    fun switchingToUnlimitedGreysOutTheInputAndSaves() {
        showSettings(BookingCap.Limited(6))
        compose.onNodeWithTag(SettingsTags.CAP_ROW).performClick()

        compose.onNodeWithTag(SettingsTags.CAP_UNLIMITED).performClick()
        compose.onNodeWithTag(SettingsTags.CAP_INPUT).assertIsNotEnabled()
        compose.onNodeWithTag(SettingsTags.CAP_SAVE).performClick()

        assertEquals(BookingCap.Unlimited, saved)
        compose.onNodeWithTag(SettingsTags.CAP_DIALOG).assertDoesNotExist()
        compose.onNodeWithText("不限").assertExists()
    }
}
