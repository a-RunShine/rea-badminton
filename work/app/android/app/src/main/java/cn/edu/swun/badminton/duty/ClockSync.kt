package cn.edu.swun.badminton.duty

import cn.edu.swun.badminton.engine.ClockOffsetSampler
import cn.edu.swun.badminton.engine.EngineClock
import cn.edu.swun.badminton.engine.ServerClockOffset

/**
 * 值守期间的服务端时间偏移，不改系统时钟。
 *
 * - `offsetMillis` = 服务端 − 本机；正数表示本机慢。
 * - 主要样本来自接口响应头的 `Date`（见 [recordSample]），线程安全，多个协程
 *   并发回报也不会丢样本；按 [ServerClockOffset.medianOffset] 合并，优先取往返
 *   不超过 0.5 秒的样本中位数，全部偏慢时退回往返最短的样本。
 * - [refresh] 保留注入的 [ClockOffsetSampler] 入口：采样成功就更新偏移；
 *   取不到时如果已经有响应头样本就沿用已有校准，一个样本都没有才退回本机时钟
 *   并标「未校准」。生产环境不再注入独立的 HEAD 采样器，不会阻塞等待。
 * - 起止时刻和目标日期用 [serverNowMillis] 或偏移换算，日志仍用本机时间。
 */
class ClockSync(
    private val sampler: ClockOffsetSampler = ClockOffsetSampler { null },
    private val clock: EngineClock,
) {
    private val lock = Any()
    private val samples = ArrayDeque<ServerClockOffset.Sample>()

    @Volatile
    var offsetMillis: Long = 0L
        private set

    @Volatile
    var isCalibrated: Boolean = false
        private set

    fun serverNowMillis(): Long = clock.nowMillis() + offsetMillis

    /**
     * 记录一次接口响应头 `Date` 算出的样本，并按中位数更新当前偏移。
     * 只保留最近 [MAX_SAMPLES] 个样本，避免整晚抢场期间无限增长。
     */
    fun recordSample(offsetMillis: Long, roundTripMillis: Long) {
        synchronized(lock) {
            samples.addLast(
                ServerClockOffset.Sample(
                    offsetMillis = offsetMillis,
                    roundTripMillis = roundTripMillis.coerceAtLeast(0L),
                ),
            )
            while (samples.size > MAX_SAMPLES) samples.removeFirst()
            val median = ServerClockOffset.medianOffset(samples.toList()) ?: return
            this.offsetMillis = median
            isCalibrated = true
        }
    }

    /** 采样一次；返回是否拿到可用的服务端时间。 */
    suspend fun refresh(): Boolean {
        val sampled = sampler.sampleOffsetMillis()
        if (sampled != null) {
            offsetMillis = sampled
            isCalibrated = true
            return true
        }
        synchronized(lock) {
            val median = ServerClockOffset.medianOffset(samples.toList())
            if (median != null) {
                offsetMillis = median
                isCalibrated = true
                return true
            }
            offsetMillis = 0L
            isCalibrated = false
        }
        return false
    }

    companion object {
        const val MAX_SAMPLES = 64
    }
}
