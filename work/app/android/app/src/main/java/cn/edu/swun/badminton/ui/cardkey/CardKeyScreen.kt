package cn.edu.swun.badminton.ui.cardkey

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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.edu.swun.badminton.BuildConfig
import cn.edu.swun.badminton.cardkey.CardKeyActivation
import cn.edu.swun.badminton.cardkey.TestCardKeys
import cn.edu.swun.badminton.ui.components.GroupCard
import cn.edu.swun.badminton.ui.components.LabeledField
import cn.edu.swun.badminton.ui.components.PrimaryButton
import cn.edu.swun.badminton.ui.theme.AppColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 首次打开的卡密激活页：全屏，只有一个输入框和一个「激活」按钮，
 * 没有跳过/返回；激活通过前进不了主界面。
 */
@Composable
fun CardKeyScreen(
    activation: CardKeyActivation,
    onActivated: () -> Unit,
    initialMessage: String? = null,
) {
    var input by remember { mutableStateOf("") }
    var submitting by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf(initialMessage) }
    var cooldownSeconds by remember { mutableIntStateOf(activation.cooldownRemainingSeconds()) }
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val isTrial = BuildConfig.FLAVOR == "trial"
    val testKeyHint = if (isTrial) TestCardKeys.policy?.display else null

    // 冷却期间每秒刷新倒计时，结束后自动恢复按钮。
    LaunchedEffect(cooldownSeconds) {
        if (cooldownSeconds > 0) {
            val remaining = activation.cooldownRemainingSeconds()
            if (remaining <= 0) {
                cooldownSeconds = 0
                message = null
            } else {
                delay(1_000)
                cooldownSeconds = activation.cooldownRemainingSeconds()
            }
        }
    }

    val canSubmit = !submitting && cooldownSeconds <= 0 && input.isNotBlank()

    // 激活页没有返回/跳过：拦住系统返回键，避免误触退出。
    BackHandler {}

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AppColors.Bg)
            .statusBarsPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
    ) {
        Spacer(Modifier.height(72.dp))
        Text(
            text = "激活抢场值守",
            color = AppColors.Ink,
            fontSize = 24.sp,
            lineHeight = 32.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "输入卡密后开始使用。每次打开会联网复查一次，确认卡密仍然有效。",
            color = AppColors.Ink2,
            fontSize = 14.sp,
            lineHeight = 21.sp,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
        Spacer(Modifier.height(20.dp))

        GroupCard {
            LabeledField(
                label = "卡密",
                value = input,
                onValueChange = { value ->
                    input = value
                    message = null
                },
                placeholder = "REA-0000-XXXX-XXXX",
                keyboardType = androidx.compose.ui.text.input.KeyboardType.Ascii,
                imeAction = ImeAction.Done,
            )
        }

        Spacer(Modifier.height(20.dp))
        PrimaryButton(
            text = if (submitting) "正在验证…" else "激活",
            enabled = canSubmit,
            modifier = Modifier.semantics { contentDescription = if (submitting) "正在验证" else "激活" },
            onClick = {
                if (submitting || cooldownSeconds > 0) return@PrimaryButton
                focusManager.clearFocus()
                submitting = true
                message = null
                scope.launch {
                    when (val result = activation.activate(input)) {
                        is CardKeyActivation.Result.Activated -> {
                            submitting = false
                            onActivated()
                        }
                        is CardKeyActivation.Result.Failed -> {
                            submitting = false
                            message = result.message
                            cooldownSeconds = result.coolingDownSeconds
                        }
                    }
                }
            },
        )

        val error = message
        if (error != null) {
            Spacer(Modifier.height(12.dp))
            Text(
                text = error,
                color = AppColors.Alert,
                fontSize = 13.sp,
                lineHeight = 20.sp,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
        if (cooldownSeconds > 0) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = "请 $cooldownSeconds 秒后再试",
                color = AppColors.Ink2,
                fontSize = 13.sp,
                lineHeight = 20.sp,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
        if (testKeyHint != null) {
            Spacer(Modifier.height(12.dp))
            Text(
                text = "测试版可输入测试专用卡密：$testKeyHint",
                color = AppColors.Ink2,
                fontSize = 13.sp,
                lineHeight = 20.sp,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
        Spacer(Modifier.height(24.dp))
    }
}

/** 启动复查期间的全屏加载页：不显示主界面和底部页签。 */
@Composable
fun CardKeyVerifyingScreen() {
    BackHandler {}
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AppColors.Bg)
            .statusBarsPadding()
            .padding(horizontal = 16.dp),
    ) {
        Spacer(Modifier.height(72.dp))
        Text(
            text = "正在验证卡密…",
            color = AppColors.Ink,
            fontSize = 20.sp,
            lineHeight = 28.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
    }
}

/** 启动复查网络不可用/响应异常：保留本机激活状态，只给提示和重试按钮。 */
@Composable
fun CardKeyRetryScreen(
    message: String,
    onRetry: () -> Unit,
) {
    BackHandler {}
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AppColors.Bg)
            .statusBarsPadding()
            .padding(horizontal = 16.dp),
    ) {
        Spacer(Modifier.height(72.dp))
        Text(
            text = "暂时无法验证",
            color = AppColors.Ink,
            fontSize = 24.sp,
            lineHeight = 32.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
        Spacer(Modifier.height(12.dp))
        Text(
            text = message,
            color = AppColors.Alert,
            fontSize = 14.sp,
            lineHeight = 21.sp,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
        Spacer(Modifier.height(20.dp))
        PrimaryButton(
            text = "重试",
            enabled = true,
            modifier = Modifier.semantics { contentDescription = "重试" },
            onClick = onRetry,
        )
    }
}
