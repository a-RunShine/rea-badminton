package cn.edu.swun.badminton

import cn.edu.swun.badminton.ui.log.DutyLogUi
import cn.edu.swun.badminton.ui.log.TrialDutyLogHost

/**
 * 测试版专用 Application：启动时把只在 trial 源集里的日志页入口和
 * 测试专用卡密策略挂到主代码的入口上。正式版仍然是 [BadmintonApplication]，
 * 这些文件不会被编进去。
 */
class TrialBadmintonApplication : BadmintonApplication() {
    override fun onCreate() {
        super.onCreate()
        DutyLogUi.host = TrialDutyLogHost
        installTrialTestCardKeys()
    }
}
