package cn.edu.swun.badminton.cardkey

/** 服务端卡密校验客户端。生产走 HTTPS + 证书固定，单测用假实现。 */
fun interface CardKeyClient {
    suspend fun activate(cardKey: String, installId: String): CardKeyOutcome
}

/**
 * 卡密激活的纯逻辑入口，界面只和它打交道：
 * 1. 规范化输入；空串按格式错误计一次失败；
 * 2. 测试版识别测试专用卡密（不走网络），正式版没有这条路径；
 * 3. 其余走 [client] 校验；
 * 4. 无效/停用/格式错误计失败，连续 5 次触发 30 秒冷却；网络错误不计失败；
 * 5. 成功写入本机激活记录（只存 serial，不存明文卡密）。
 */
class CardKeyActivation(
    private val store: CardKeyStore,
    private val client: CardKeyClient,
    private val attempts: CardKeyAttemptPolicy = CardKeyAttemptPolicy(),
    private val testCardKeys: TestCardKeyPolicy? = TestCardKeys.policy,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    sealed interface Result {
        data class Activated(val serial: String?) : Result
        data class Failed(val message: String, val coolingDownSeconds: Int = 0) : Result
    }

    fun isActivated(): Boolean = store.load().activated

    fun cooldownRemainingSeconds(nowMillis: Long = clock()): Int =
        attempts.cooldownRemainingSeconds(nowMillis)

    suspend fun activate(rawInput: String): Result {
        val now = clock()
        val remaining = attempts.cooldownRemainingSeconds(now)
        if (remaining > 0) {
            return Result.Failed(COOLDOWN_HINT, remaining)
        }

        val normalized = CardKeyNormalizer.normalize(rawInput)
        if (normalized.isEmpty()) {
            return registerFailure(CARD_FORMAT_ERROR, now)
        }
        if (testCardKeys?.matchesNormalized(normalized) == true) {
            return complete(serial = "TEST")
        }

        return when (val outcome = client.activate(normalized, store.load().installId)) {
            is CardKeyOutcome.Valid -> complete(serial = outcome.serial)
            CardKeyOutcome.Invalid -> registerFailure(CARD_INVALID, now)
            CardKeyOutcome.Disabled -> registerFailure(CARD_DISABLED, now)
            CardKeyOutcome.Unreachable -> Result.Failed(NETWORK_ERROR)
        }
    }

    private fun registerFailure(message: String, now: Long): Result {
        attempts.onFailure(now)
        return Result.Failed(message, attempts.cooldownRemainingSeconds(now))
    }

    private fun complete(serial: String?): Result {
        attempts.onSuccess()
        val state = store.load()
        store.save(state.copy(activated = true, serial = serial))
        return Result.Activated(serial)
    }

    companion object {
        const val CARD_FORMAT_ERROR = "卡密格式不对，请检查后重试"
        const val CARD_INVALID = "卡密无效，请检查后重试"
        const val CARD_DISABLED = "这张卡密已停用"
        const val NETWORK_ERROR = "暂时无法验证，请检查网络后重试"
        const val COOLDOWN_HINT = "连续输错次数过多，请稍后再试"
    }
}
