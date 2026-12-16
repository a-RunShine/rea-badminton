package cn.edu.swun.badminton.engine

import kotlin.math.max

/**
 * 整晚共用的一条节拍线。
 *
 * 下一拍的时间按“当前可用账号数”累加：拍间隔 = 5.6 秒 ÷ 可用账号数。
 * 账号不会各自 `delay(5600)`，所以账号中途失效、恢复时，节拍立即重算，
 * 也不会因为每拍的实际耗时越跑越偏（下一拍是从上一拍的基准时间累加，不是从现在重算）。
 */
class NightMetronome(
    startAtMillis: Long,
    private val gapMillis: Long = SessionsQueryScheduler.DEFAULT_GAP_MILLIS,
) {
    private var nextTickAt: Double = startAtMillis.toDouble()

    /** 当前可用账号数对应的拍间隔；0 个可用账号时按 1 个算，避免除零。 */
    fun intervalMillis(availableAccountCount: Int): Long =
        (gapMillis.toDouble() / max(1, availableAccountCount)).toLong()

    fun isDue(nowMillis: Long): Boolean = nowMillis >= nextTickAt.toLong()

    fun millisUntilNext(nowMillis: Long): Long = nextTickAt.toLong() - nowMillis

    /**
     * 一拍已经走完，按当前可用账号数排下一拍。
     *
     * 如果这一拍因为查场/下单耗时太久已经落后超过一个间隔，就从现在重新排，
     * 不把欠下的拍一次性补发出去。
     */
    fun advance(nowMillis: Long, availableAccountCount: Int) {
        val interval = gapMillis.toDouble() / max(1, availableAccountCount)
        nextTickAt += interval
        if (nextTickAt < nowMillis - interval) {
            nextTickAt = nowMillis + interval
        }
    }
}
