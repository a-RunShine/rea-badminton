package cn.edu.swun.badminton.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.edu.swun.badminton.login.BatchEntry
import cn.edu.swun.badminton.login.BatchProgress
import cn.edu.swun.badminton.login.BatchRow
import cn.edu.swun.badminton.login.BatchRowState
import cn.edu.swun.badminton.login.LoginDraft
import cn.edu.swun.badminton.login.LoginSnapshot
import cn.edu.swun.badminton.ui.components.GroupCard
import cn.edu.swun.badminton.ui.components.PrimaryButton
import cn.edu.swun.badminton.ui.components.ScreenHeader
import cn.edu.swun.badminton.ui.theme.AppColors
import kotlinx.coroutines.launch

/**
 * 批量登录：一次只登录一行，当前行的学校页面就在下方。
 *
 * 页面结构识别不了时不会跳过，用户可以在 WebView 里手动完成这一行；
 * 拿到 token 后自动进入下一行。某一行失败只影响它自己。
 */
@Composable
fun BatchLoginScreen(
    entries: List<BatchEntry>,
    viewModel: AccountsViewModel,
    onExit: (BatchProgress) -> Unit,
) {
    var progress by remember(entries) { mutableStateOf(BatchProgress.of(entries)) }
    val active = progress.active

    BackHandler { onExit(progress) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AppColors.Bg)
            .statusBarsPadding()
            .imePadding()
            .padding(horizontal = 16.dp),
    ) {
        ScreenHeader(
            title = "批量登录",
            onBack = { onExit(progress) },
            trailing = {
                Text(
                    text = "${progress.rows.count { it.state == BatchRowState.SUCCEEDED }} / ${progress.rows.size}",
                    color = AppColors.Ink2,
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                )
            },
        )

        if (active != null) {
            key(active.index) {
                ActiveLoginPane(
                    row = active,
                    viewModel = viewModel,
                    onSucceeded = { notice ->
                        progress = progress.succeed(active.index, notice)
                    },
                    onFailed = { reason ->
                        progress = progress.fail(active.index, reason)
                    },
                    onSkip = { progress = progress.skipCurrent() },
                    modifier = Modifier.weight(1.2f),
                )
            }
            Spacer(Modifier.height(12.dp))
        } else {
            SummaryCard(progress = progress)
            Spacer(Modifier.height(12.dp))
        }

        ProgressList(
            progress = progress,
            modifier = Modifier.weight(0.9f),
        )

        if (progress.finished) {
            Spacer(Modifier.height(12.dp))
            PrimaryButton("完成", onClick = { onExit(progress) })
        }
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun ActiveLoginPane(
    row: BatchRow,
    viewModel: AccountsViewModel,
    onSucceeded: (String) -> Unit,
    onFailed: (String) -> Unit,
    onSkip: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val draft = remember(row.index) {
        LoginDraft(
            studentId = row.entry.studentId,
            password = row.entry.password,
        )
    }
    var statusText by remember(row.index) { mutableStateOf("正在打开学校登录页…") }
    var tone by remember(row.index) { mutableStateOf(LoginTone.NORMAL) }
    var saving by remember(row.index) { mutableStateOf(false) }

    fun handleSnapshot(snapshot: LoginSnapshot) {
        if (saving) return
        saving = true
        statusText = "正在读取登录凭证…"
        scope.launch {
            when (val result = viewModel.completeLogin(draft, snapshot)) {
                is LoginCompletion.Success -> onSucceeded(result.notice.orEmpty())
                is LoginCompletion.Failed -> {
                    saving = false
                    onFailed(result.message)
                }
            }
        }
    }

    Column(modifier.fillMaxWidth()) {
        LoginStatusLine(text = statusText, tone = tone)
        Spacer(Modifier.height(10.dp))
        SchoolLoginWebView(
            draft = draft,
            modifier = Modifier.weight(1f),
            onStatus = { text, nextTone ->
                if (!saving) {
                    statusText = text
                    tone = nextTone
                }
            },
            onSnapshot = ::handleSnapshot,
            onTimeout = { onFailed("登录超时") },
        )
        Spacer(Modifier.height(8.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp)
                .clickable(enabled = !saving, onClick = onSkip),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "跳过这一行，继续下一个",
                color = if (saving) AppColors.Ink3 else AppColors.Ink2,
                fontSize = 14.sp,
            )
        }
    }
}

@Composable
private fun ProgressList(
    progress: BatchProgress,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(0.dp),
    ) {
        items(progress.rows, key = { it.index }) { row ->
            GroupCard {
                ProgressRow(row)
            }
            Spacer(Modifier.height(6.dp))
        }
    }
}

@Composable
private fun ProgressRow(row: BatchRow) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "第 ${row.entry.lineNumber} 行",
            color = AppColors.Ink3,
            fontSize = 12.sp,
            lineHeight = 17.sp,
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(start = 10.dp),
        ) {
            Text(
                text = "学号 ${row.entry.studentId.takeLast(4)}",
                color = AppColors.Ink,
                fontSize = 15.sp,
                lineHeight = 21.sp,
            )
            if (row.note.isNotBlank()) {
                Text(
                    text = row.note,
                    color = if (row.state == BatchRowState.FAILED) AppColors.Alert else AppColors.Ink2,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Text(
            text = row.state.label,
            color = when (row.state) {
                BatchRowState.SUCCEEDED -> AppColors.Green
                BatchRowState.FAILED -> AppColors.Alert
                BatchRowState.SKIPPED -> AppColors.Ink3
                else -> AppColors.Ink2
            },
            fontSize = 13.sp,
            lineHeight = 19.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
private fun SummaryCard(progress: BatchProgress) {
    GroupCard {
        Column(Modifier.padding(16.dp)) {
            Text(
                text = "${progress.rows.size} 个里 ${progress.succeededCount} 个登录好了",
                color = AppColors.Ink,
                fontSize = 16.sp,
                lineHeight = 23.sp,
                fontWeight = FontWeight.Medium,
            )
            val tail = buildList {
                if (progress.failedCount > 0) add("${progress.failedCount} 个失败")
                if (progress.skippedCount > 0) add("${progress.skippedCount} 个跳过")
            }
            if (tail.isNotEmpty()) {
                Spacer(Modifier.height(3.dp))
                Text(
                    text = tail.joinToString("，"),
                    color = AppColors.Ink2,
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                )
            }
        }
    }
}
