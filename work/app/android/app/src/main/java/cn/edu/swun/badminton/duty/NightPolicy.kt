package cn.edu.swun.badminton.duty

import cn.edu.swun.badminton.data.BookingCap

/**
 * 今晚还能不能订、每一单最多几场。
 *
 * 纯值对象：上限、已订场次数和关掉的账号都由调用方每次现读现传，不要把结果缓存过夜——
 * 用户可以在运行中调低上限或关掉账号，下一拍就要生效。
 *
 * 已订场次数只有一个口径：目标日期、订单状态不是 CANCELLED 的场次数，
 * 包含白天手动抢的（见 `OrderRepository.bookedSessionIds`）。
 */
data class NightPolicy(
    val cap: BookingCap,
    /** 目标日期已经订到的场次数。 */
    val bookedSessions: Int,
    /** 关掉下单资格的账号 id。 */
    val disabledAccountIds: Set<String> = emptySet(),
    /**
     * 当前已知的全部账号 id。判断「一个都没选」需要整个账号名单：
     * 只看当前可用的账号，会把「唯一可用的那个恰好被关掉」误判成全关。
     */
    val knownAccountIds: Set<String> = emptySet(),
) {
    /** 还差几场到上限；「不限」时没有上限。 */
    val remaining: Int = when (cap) {
        is BookingCap.Limited -> (cap.sessions - bookedSessions).coerceAtLeast(0)
        BookingCap.Unlimited -> Int.MAX_VALUE
    }

    /** 到顶即收工。 */
    val isFinished: Boolean get() = remaining <= 0

    /** 所有已知账号都被关掉，等于一个都没选，按全部处理。 */
    private val everyoneDisabled: Boolean
        get() = knownAccountIds.isNotEmpty() && knownAccountIds.all { it in disabledAccountIds }

    /** 这个账号现在能不能发单：没到顶，且没被关掉（全关时等于全部可下单）。 */
    fun canSubmit(accountId: String): Boolean =
        !isFinished && (everyoneDisabled || accountId !in disabledAccountIds)

    /** 这一单最多几场：取剩余额度和学校规则上限的小者；0 表示收工。 */
    fun perOrderLimit(ruleMaxSessions: Int): Int =
        if (isFinished) 0 else minOf(ruleMaxSessions, remaining)
}
