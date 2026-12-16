package cn.edu.swun.badminton.duty

import cn.edu.swun.badminton.engine.ClockOffsetSampler
import cn.edu.swun.badminton.engine.EngineClock

/**
 * 值守期间的服务端时间偏移，不改系统时钟。
 *
 * - `offsetMillis` = 服务端 − 本机；正数表示本机慢。
 * - [refresh] 采样成功就更新偏移；失败退回本机时钟并标「未校准」。
 * - 起止时刻和目标日期用 [serverNowMillis] 或偏移换算，日志仍用本机时间。
 */
class ClockSync(
    private val sampler: ClockOffsetSampler,
    private val clock: EngineClock,
) {
    @Volatile
    var offsetMillis: Long = 0L
        private set

    @Volatile
    var isCalibrated: Boolean = false
        private set

    fun serverNowMillis(): Long = clock.nowMillis() + offsetMillis

    /** 采样一次；返回是否拿到可用的服务端时间。 */
    suspend fun refresh(): Boolean {
        val sampled = sampler.sampleOffsetMillis()
        if (sampled == null) {
            offsetMillis = 0L
            isCalibrated = false
            return false
        }
        offsetMillis = sampled
        isCalibrated = true
        return true
    }
}
