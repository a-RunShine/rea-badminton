package cn.edu.swun.badminton.ui.log

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import cn.edu.swun.badminton.duty.DutyLogExporter
import cn.edu.swun.badminton.duty.DutyLogRepository

/** 测试版的日志页入口；正式包里没有这个文件。 */
object TrialDutyLogHost : DutyLogHost {

    @Composable
    override fun Screen(
        repository: DutyLogRepository,
        onBack: () -> Unit,
        onMessage: (String) -> Unit,
    ) {
        val viewModel: DutyLogViewModel = viewModel(
            factory = DutyLogViewModel.factory(repository),
        )
        val state by viewModel.state.collectAsState()
        val context = LocalContext.current

        LaunchedEffect(viewModel) { viewModel.onOpen() }

        DutyLogScreen(
            state = state,
            onBack = onBack,
            onSelectDate = viewModel::selectDate,
            onSelectFilter = viewModel::selectFilter,
            onRefresh = viewModel::refresh,
            onShare = { date ->
                DutyLogExporter.shareDay(context, repository, date)?.let(onMessage)
            },
            onCopy = { date ->
                DutyLogExporter.copyDay(context, repository, date)?.let(onMessage)
            },
        )
    }
}
