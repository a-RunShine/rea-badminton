package cn.edu.swun.badminton.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.edu.swun.badminton.domain.AccountLimits
import cn.edu.swun.badminton.domain.AccountRules
import cn.edu.swun.badminton.login.LoginDraft
import cn.edu.swun.badminton.ui.components.GroupCard
import cn.edu.swun.badminton.ui.components.LabeledField
import cn.edu.swun.badminton.ui.components.PrimaryButton
import cn.edu.swun.badminton.ui.components.RowDivider
import cn.edu.swun.badminton.ui.components.ScreenHeader
import cn.edu.swun.badminton.ui.theme.AppColors

@Composable
fun AddAccountScreen(
    accountCount: Int,
    onBack: () -> Unit,
    onStartLogin: (LoginDraft) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var studentId by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    val focusManager = LocalFocusManager.current

    val studentIdValid = AccountRules.isValidStudentId(studentId)
    val canStart = studentIdValid && password.isNotEmpty()

    BackHandler(onBack = onBack)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AppColors.Bg)
            .statusBarsPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
    ) {
        ScreenHeader(title = "添加账号", onBack = onBack)

        GroupCard {
            LabeledField(
                label = "名字（可不填）",
                value = name,
                onValueChange = { name = it },
                placeholder = "比如 阿凯",
            )
            RowDivider()
            LabeledField(
                label = "学号",
                value = studentId,
                onValueChange = { studentId = it.filter(Char::isDigit).take(20) },
                placeholder = "1000000106",
                keyboardType = KeyboardType.Number,
            )
            if (studentId.isNotEmpty() && !studentIdValid) {
                Text(
                    text = "学号是 6 到 20 位数字",
                    color = AppColors.Alert,
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                )
            }
            RowDivider()
            LabeledField(
                label = "密码",
                value = password,
                onValueChange = { password = it },
                placeholder = "学校登录密码",
                password = true,
                keyboardType = KeyboardType.Password,
                imeAction = ImeAction.Done,
            )
        }

        Spacer(Modifier.height(20.dp))
        PrimaryButton(
            text = "开始登录",
            enabled = canStart,
            onClick = {
                focusManager.clearFocus()
                onStartLogin(
                    LoginDraft(
                        displayName = name.trim().ifEmpty { null },
                        studentId = studentId.trim(),
                        password = password,
                    ),
                )
            },
        )
        AccountLimits.warning(accountCount, 1)?.let { warning ->
            Spacer(Modifier.height(12.dp))
            Text(
                text = warning,
                color = AppColors.Alert,
                fontSize = 13.sp,
                lineHeight = 20.sp,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
        Spacer(Modifier.height(12.dp))
        Text(
            text = "密码只存在这台手机上。",
            color = AppColors.Ink2,
            fontSize = 13.sp,
            lineHeight = 20.sp,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
        Spacer(Modifier.height(24.dp))
    }
}
