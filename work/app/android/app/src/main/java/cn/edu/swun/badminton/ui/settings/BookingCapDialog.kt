package cn.edu.swun.badminton.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import cn.edu.swun.badminton.data.BookingCap
import cn.edu.swun.badminton.ui.components.PrimaryButton
import cn.edu.swun.badminton.ui.components.SecondaryButton
import cn.edu.swun.badminton.ui.components.ToggleSwitch
import cn.edu.swun.badminton.ui.theme.AppColors

/** 设置页右侧显示的当前值：「6 场」或「不限」。 */
internal fun BookingCap.displayText(): String = when (this) {
    is BookingCap.Limited -> "$sessions 场"
    BookingCap.Unlimited -> "不限"
}

/**
 * 抢场上限输入框的规则：只认 1–60 的十进制整数。
 * 空格、正负号、小数点、全角数字都算不合法，不替用户猜。
 */
internal object BookingCapInput {
    fun parse(text: String): Int? {
        val digitsOnly = text.isNotEmpty() && text.all { it in '0'..'9' }
        if (!digitsOnly) return null
        return text.toIntOrNull()?.takeIf { it in BookingCap.MIN_SESSIONS..BookingCap.MAX_SESSIONS }
    }
}

/**
 * 抢场上限弹窗：填 1–60 的整数，或者打开「不限」。
 * 打开不限时输入框变灰；数字不合法时就地提示，保存按钮不可用。
 */
@Composable
internal fun BookingCapDialog(
    current: BookingCap,
    onDismiss: () -> Unit,
    onConfirm: (BookingCap) -> Unit,
) {
    var unlimited by remember { mutableStateOf(current is BookingCap.Unlimited) }
    var text by remember {
        mutableStateOf(
            (current as? BookingCap.Limited)?.sessions?.toString()
                ?: BookingCap.DEFAULT_SESSIONS.toString(),
        )
    }
    val parsed = BookingCapInput.parse(text)
    val canSave = unlimited || parsed != null

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(dismissOnBackPress = true, dismissOnClickOutside = false),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(AppColors.Surface)
                .padding(20.dp)
                .testTag(SettingsTags.CAP_DIALOG),
        ) {
            Text(
                text = "抢场上限",
                color = AppColors.Ink,
                fontSize = 18.sp,
                lineHeight = 25.sp,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = "值守一晚最多自动订几个场次，白天手动抢的也算进去。",
                color = AppColors.Ink2,
                fontSize = 14.sp,
                lineHeight = 21.sp,
            )
            Spacer(Modifier.height(16.dp))

            CapNumberField(
                text = text,
                enabled = !unlimited,
                onTextChange = { text = it },
            )
            if (!unlimited && parsed == null) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "只能填 1 到 60",
                    modifier = Modifier.testTag(SettingsTags.CAP_ERROR),
                    color = AppColors.Alert,
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                )
            }

            Spacer(Modifier.height(14.dp))
            UnlimitedRow(
                checked = unlimited,
                onToggle = { unlimited = it },
            )

            Spacer(Modifier.height(20.dp))
            Row {
                SecondaryButton(
                    text = "取消",
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(10.dp))
                PrimaryButton(
                    text = "保存",
                    onClick = {
                        onConfirm(
                            if (unlimited) {
                                BookingCap.Unlimited
                            } else {
                                BookingCap.Limited(parsed!!)
                            },
                        )
                    },
                    modifier = Modifier.weight(1f).testTag(SettingsTags.CAP_SAVE),
                    enabled = canSave,
                )
            }
        }
    }
}

@Composable
private fun CapNumberField(
    text: String,
    enabled: Boolean,
    onTextChange: (String) -> Unit,
) {
    BasicTextField(
        value = text,
        onValueChange = onTextChange,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (enabled) AppColors.Bg else AppColors.Line)
            .padding(horizontal = 14.dp, vertical = 13.dp)
            .testTag(SettingsTags.CAP_INPUT),
        enabled = enabled,
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        textStyle = TextStyle(
            color = if (enabled) AppColors.Ink else AppColors.Ink3,
            fontSize = 16.sp,
            lineHeight = 23.sp,
        ),
        cursorBrush = SolidColor(AppColors.Green),
    )
}

@Composable
private fun UnlimitedRow(checked: Boolean, onToggle: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .testTag(SettingsTags.CAP_UNLIMITED)
            .clickable(role = Role.Switch) { onToggle(!checked) }
            .semantics {
                contentDescription = "不限"
                stateDescription = if (checked) "已开启" else "已关闭"
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "不限",
            modifier = Modifier.weight(1f),
            color = AppColors.Ink,
            fontSize = 16.sp,
            lineHeight = 23.sp,
        )
        ToggleSwitch(checked = checked, onToggle = onToggle)
    }
}
