package cn.edu.swun.badminton.cardkey

/**
 * 连续输错计数与冷却。纯内存状态：重启 App 自动清零。
 *
 * - 无效 / 停用 / 格式错误调用 [onFailure]，连续第 [maxFailures] 次触发
 *   [cooldownMillis] 冷却，冷却结束后计数从头开始；
 * - 激活成功调用 [onSuccess] 清零。
 * - 网络错误不计入失败（调用方不调用 [onFailure]）。
 */
class CardKeyAttemptPolicy(
    private val maxFailures: Int = MAX_FAILURES,
    private val cooldownMillis: Long = COOLDOWN_MILLIS,
) {
    var failures: Int = 0
        private set

    private var cooldownUntil: Long? = null

    fun onFailure(nowMillis: Long) {
        failures += 1
        if (failures >= maxFailures) {
            failures = 0
            cooldownUntil = nowMillis + cooldownMillis
        }
    }

    fun onSuccess() {
        failures = 0
        cooldownUntil = null
    }

    fun isCoolingDown(nowMillis: Long): Boolean {
        val until = cooldownUntil ?: return false
        if (nowMillis >= until) {
            cooldownUntil = null
            return false
        }
        return true
    }

    /** 冷却剩余秒数，向上取整；不在冷却中返回 0。 */
    fun cooldownRemainingSeconds(nowMillis: Long): Int {
        if (!isCoolingDown(nowMillis)) return 0
        val remaining = (cooldownUntil ?: nowMillis) - nowMillis
        return ((remaining + 999) / 1000).toInt()
    }

    companion object {
        const val MAX_FAILURES = 5
        const val COOLDOWN_MILLIS = 30_000L
    }
}
