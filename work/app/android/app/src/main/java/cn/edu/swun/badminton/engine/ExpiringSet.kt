package cn.edu.swun.badminton.engine

/**
 * 带过期时间的标记集合。过了 ttl 就当没标记过，让场次重新回到候选里。
 *
 * 规格要求守到 18:05「等退订或补放」，永久屏蔽做不到这件事。时间从注入的
 * [EngineClock] 取；调用方负责加锁（[ParallelRoundBooker] 在状态锁里用）。
 */
class ExpiringSet<T>(
    private val ttlMillis: Long,
    private val clock: EngineClock,
) {
    private val markedAt = mutableMapOf<T, Long>()

    fun add(key: T, atMillis: Long = clock.nowMillis()) {
        markedAt[key] = atMillis
    }

    fun clearAll() {
        markedAt.clear()
    }

    /** 此刻还有效的标记；过期的顺手不返回，但不要求先清理。 */
    fun live(nowMillis: Long = clock.nowMillis()): Set<T> =
        markedAt.filterValues { nowMillis - it < ttlMillis }.keys.toSet()
}
