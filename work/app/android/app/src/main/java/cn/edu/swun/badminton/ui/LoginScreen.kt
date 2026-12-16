package cn.edu.swun.badminton.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cn.edu.swun.badminton.domain.AccountRules
import cn.edu.swun.badminton.login.LoginDraft
import cn.edu.swun.badminton.login.LoginSnapshot
import cn.edu.swun.badminton.ui.components.ScreenHeader
import cn.edu.swun.badminton.ui.theme.AppColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val SUCCESS_EXIT_DELAY_MS = 500L
private const val SUCCESS_WITH_NOTICE_DELAY_MS = 2600L

/**
 * 单个账号的校内登录页。WebView 和自动填表在 [SchoolLoginWebView]，
 * 这里只负责保存凭证和登录成功/失败后的去向。
 */
@Composable
fun LoginScreen(
    draft: LoginDraft,
    onCancel: () -> Unit,
    onFinished: (LoginCompletion.Success) -> Unit,
    viewModel: AccountsViewModel,
) {
    val scope = rememberCoroutineScope()
    var statusText by remember(draft) { mutableStateOf("正在打开学校登录页…") }
    var tone by remember(draft) { mutableStateOf(LoginTone.NORMAL) }
    var busy by remember(draft) { mutableStateOf(false) }

    fun handleSnapshot(snapshot: LoginSnapshot) {
        if (busy) return
        busy = true
        statusText = "正在读取登录凭证…"
        scope.launch {
            when (val result = viewModel.completeLogin(draft, snapshot)) {
                is LoginCompletion.Success -> {
                    val suffix = result.notice?.let { "，$it" }.orEmpty()
                    statusText = "登录好了$suffix"
                    tone = LoginTone.SUCCESS
                    delay(if (result.notice == null) SUCCESS_EXIT_DELAY_MS else SUCCESS_WITH_NOTICE_DELAY_MS)
                    onFinished(result)
                }

                is LoginCompletion.Failed -> {
                    statusText = result.message
                    tone = LoginTone.ALERT
                    busy = false
                    viewModel.cancelLogin(draft)
                }
            }
        }
    }

    fun cancel() {
        if (busy) {
            statusText = "正在保存登录凭证，请稍候…"
            return
        }
        viewModel.cancelLogin(draft)
        onCancel()
    }

    BackHandler { cancel() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AppColors.Bg)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .padding(horizontal = 16.dp),
    ) {
        ScreenHeader(
            title = "校内登录",
            subtitle = draft.displayName ?: AccountRules.defaultDisplayName(draft.studentId),
            onBack = { cancel() },
        )

        LoginStatusLine(
            text = statusText,
            tone = tone,
            modifier = Modifier.padding(bottom = 12.dp),
        )

        SchoolLoginWebView(
            draft = draft,
            modifier = Modifier.weight(1f),
            onStatus = { text, nextTone ->
                if (!busy) {
                    statusText = text
                    tone = nextTone
                }
            },
            onSnapshot = ::handleSnapshot,
            onTimeout = {},
        )

        Spacer(Modifier.height(12.dp))
    }
}
