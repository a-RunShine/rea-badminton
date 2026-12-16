package cn.edu.swun.badminton.duty

import cn.edu.swun.badminton.engine.EngineAccount

/** 一轮派单要用的名单和额度；null 表示这一轮不该发单。 */
data class NightRoundPlan(
    val accounts: List<EngineAccount>,
    val perOrderLimit: Int,
    val budget: Int,
)

/**
 * 前台服务和界面两条派单路径共用的「这一轮怎么发」：
 * 先按上限判断收工，再剔掉关掉的账号，最后算这一单和这一轮还能装几场。
 */
fun planNightRound(
    policy: NightPolicy,
    available: List<EngineAccount>,
    ruleMaxSessions: Int,
): NightRoundPlan? {
    if (policy.isFinished) return null

    val accounts = available.filter { policy.canSubmit(it.id) }
    if (accounts.isEmpty()) return null

    val perOrderLimit = policy.perOrderLimit(ruleMaxSessions)
    if (perOrderLimit <= 0) return null

    return NightRoundPlan(
        accounts = accounts,
        perOrderLimit = perOrderLimit,
        budget = policy.remaining,
    )
}
