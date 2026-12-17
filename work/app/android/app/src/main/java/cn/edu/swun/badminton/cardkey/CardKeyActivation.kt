package cn.edu.swun.badminton.cardkey

/** 服务端卡密校验客户端。生产走 HTTPS + 证书固定，单测用假实现。 */
interface CardKeyClient {
    /** 激活；[deviceName] 是系统机型，拿不到时传 null（不上报）。 */
    suspend fun activate(cardKey: String, installId: String, deviceName: String? = null): CardKeyOutcome

    /** 每次打开 App 复查本机绑定是否仍然有效。 */
    suspend fun verify(installId: String): CardKeyOutcome
}

/**
 * 卡密激活的纯逻辑入口，界面只和它打交道：
 * 1. 规范化输入；空串按格式错误计一次失败；
 * 2. 测试版识别测试专用卡密（不走网络），正式版没有这条路径；
 * 3. 其余走 [client] 校验；
 * 4. 无效/停用/已绑定（bound）/格式错误计失败，连续 5 次触发 30 秒冷却；网络错误不计失败；
 * 5. 成功写入本机激活记录（只存 serial，不存明文卡密）；
 * 6. 已激活时每次打开先走 [verifyOnOpen]：有效放行、失效/停用清本地记录、
 *    网络或响应异常不清记录并可重试；trial 测试专用卡密（serial == "TEST"）跳过联网。
 */
class CardKeyActivation(
    private val store: CardKeyStore,
    private val client: CardKeyClient,
    private val attempts: CardKeyAttemptPolicy = CardKeyAttemptPolicy(),
    private val testCardKeys: TestCardKeyPolicy? = TestCardKeys.policy,
    private val clock: () -> Long = System::currentTimeMillis,
    private val deviceName: () -> String? = { null },
) {
    sealed interface Result {
        data class Activated(val serial: String?) : Result
        data class Failed(val message: String, val coolingDownSeconds: Int = 0) : Result
    }

    /** 启动复查的结果，界面按它决定进主界面、回卡密页还是显示重试。 */
    sealed interface VerifyResult {
        /** 仍然有效，可以进主界面。 */
        data class Valid(val serial: String?) : VerifyResult

        /** 本机不需要联网复查（未激活或 trial 测试专用卡密），界面按本地状态处理。 */
        data object Skipped : VerifyResult

        /** 卡密失效（后台解绑）或不再有效：已清本地激活记录，回卡密页。 */
        data class Revoked(val message: String) : VerifyResult

        /** 卡密已停用：已清本地激活记录，回卡密页。 */
        data class Disabled(val message: String) : VerifyResult

        /** 网络不可用/非 200/响应不合法：本地激活记录保留，可重试。 */
        data class Unreachable(val message: String) : VerifyResult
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
            return complete(serial = TEST_SERIAL)
        }

        val state = store.load()
        return when (val outcome = client.activate(normalized, state.installId, deviceName())) {
            is CardKeyOutcome.Valid -> complete(serial = outcome.serial)
            CardKeyOutcome.Invalid -> registerFailure(CARD_INVALID, now)
            CardKeyOutcome.Disabled -> registerFailure(CARD_DISABLED, now)
            CardKeyOutcome.Bound -> registerFailure(CARD_BOUND, now)
            // activate 正常不会返回 revoked；按无效处理，不放行。
            CardKeyOutcome.Revoked -> registerFailure(CARD_INVALID, now)
            CardKeyOutcome.Unreachable -> Result.Failed(NETWORK_ERROR)
        }
    }

    /**
     * 启动复查：本地未激活或 trial 测试专用卡密（serial == "TEST"）直接 [VerifyResult.Skipped]，
     * 其余调 [CardKeyClient.verify]。
     * - 有效：保持激活状态，更新 serial；
     * - revoked/invalid：清本机激活状态，回卡密页；
     * - disabled：清本机激活状态，回卡密页；
     * - 网络/响应异常：不清状态，不算输错，可重试。
     */
    suspend fun verifyOnOpen(): VerifyResult {
        val state = store.load()
        if (!state.activated) return VerifyResult.Skipped
        if (isTestOnlySerial(state.serial)) return VerifyResult.Skipped

        return when (val outcome = client.verify(state.installId)) {
            is CardKeyOutcome.Valid -> {
                store.save(state.copy(activated = true, serial = outcome.serial ?: state.serial))
                VerifyResult.Valid(outcome.serial)
            }
            CardKeyOutcome.Revoked -> clearActivation(VerifyResult.Revoked(CARD_REVOKED))
            CardKeyOutcome.Invalid -> clearActivation(VerifyResult.Revoked(CARD_REVOKED))
            CardKeyOutcome.Disabled -> clearActivation(VerifyResult.Disabled(CARD_DISABLED))
            CardKeyOutcome.Bound -> VerifyResult.Unreachable(NETWORK_ERROR)
            CardKeyOutcome.Unreachable -> VerifyResult.Unreachable(NETWORK_ERROR)
        }
    }

    /** trial 测试专用卡密在本地标记为 serial "TEST"；prod 没有这条路径，不会出现。 */
    fun isTestOnlySerial(serial: String?): Boolean = serial == TEST_SERIAL

    private fun clearActivation(result: VerifyResult): VerifyResult {
        val state = store.load()
        store.save(state.copy(activated = false, serial = null))
        return result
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
        const val CARD_BOUND = "这张卡密已在另一台手机上激活。要换手机请在后台解绑后再输入"
        const val CARD_REVOKED = "这张卡密已失效（可能已在后台解绑），请重新输入卡密"
        const val TEST_SERIAL = "TEST"
    }
}
