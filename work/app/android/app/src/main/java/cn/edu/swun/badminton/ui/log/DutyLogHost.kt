package cn.edu.swun.badminton.ui.log

import androidx.compose.runtime.Composable
import cn.edu.swun.badminton.duty.DutyLogRepository

/**
 * 测试版才有的日志页面入口。页面本身在 trial 源集，正式包里不存在。
 * 测试版的 Application 在启动时把实现挂进来；正式版这里一直是 null。
 */
interface DutyLogHost {
    @Composable
    fun Screen(
        repository: DutyLogRepository,
        onBack: () -> Unit,
        onMessage: (String) -> Unit,
    )
}

object DutyLogUi {
    var host: DutyLogHost? = null
}
