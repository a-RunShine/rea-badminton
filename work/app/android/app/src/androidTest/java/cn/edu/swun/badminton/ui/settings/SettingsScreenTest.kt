package cn.edu.swun.badminton.ui.settings

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import cn.edu.swun.badminton.duty.DutyPermissionState
import cn.edu.swun.badminton.ui.theme.BadmintonTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** 设置页的两个入口：测试版日志行，以及两个风味都有的连点版本号导出。 */
@RunWith(AndroidJUnit4::class)
class SettingsScreenTest {

    @get:Rule
    val compose = createComposeRule()

    private val permissions = DutyPermissionState(
        notificationsEnabled = true,
        ignoringBatteryOptimizations = true,
    )

    @Test
    fun runLogRowOnlyAppearsWhenTheHostProvidesIt() {
        var opened = false
        compose.setContent {
            BadmintonTheme {
                SettingsScreen(
                    permissions = permissions,
                    onBack = {},
                    onOpenNotificationPreview = {},
                    onOpenBackgroundSetup = {},
                    onFixNotifications = {},
                    onFixBattery = {},
                    onOpenRunLog = { opened = true },
                    isTrial = true,
                    versionName = "9.9.9",
                )
            }
        }

        compose.onNodeWithTag(SettingsTags.RUN_LOG_ROW).performClick()
        assertEquals(true, opened)
        compose.onNodeWithText("测试版").assertExists()
    }

    @Test
    fun prodHasNoRunLogRowAndNoTrialBadge() {
        compose.setContent {
            BadmintonTheme {
                SettingsScreen(
                    permissions = permissions,
                    onBack = {},
                    onOpenNotificationPreview = {},
                    onOpenBackgroundSetup = {},
                    onFixNotifications = {},
                    onFixBattery = {},
                    onOpenRunLog = null,
                    isTrial = false,
                    versionName = "9.9.9",
                )
            }
        }

        compose.onNodeWithTag(SettingsTags.RUN_LOG_ROW).assertDoesNotExist()
        compose.onNodeWithText("测试版").assertDoesNotExist()
    }

    @Test
    fun sevenTapsOnTheVersionRowOpenTheExportDialog() {
        var exports = 0
        compose.setContent {
            BadmintonTheme {
                SettingsScreen(
                    permissions = permissions,
                    onBack = {},
                    onOpenNotificationPreview = {},
                    onOpenBackgroundSetup = {},
                    onFixNotifications = {},
                    onFixBattery = {},
                    versionName = "9.9.9",
                    onSecretExport = { exports++ },
                )
            }
        }

        repeat(6) { compose.onNodeWithTag(SettingsTags.VERSION_ROW).performScrollTo().performClick() }
        assertEquals(0, exports)

        compose.onNodeWithTag(SettingsTags.VERSION_ROW).performClick()
        assertEquals(1, exports)
    }
}
