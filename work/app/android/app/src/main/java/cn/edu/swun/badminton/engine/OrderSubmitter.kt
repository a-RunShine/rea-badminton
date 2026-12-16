package cn.edu.swun.badminton.engine

/**
 * 一单的完整外部动作：搭请求 → 调学校 → 成功立即落库。
 *
 * 这里不保存“这一晚已经订了什么”之类的跨单状态，单账号下单和多账号并行下单
 * 都复用它，避免两套代码对请求字段和失败分类产生分歧。
 */
class OrderSubmitter(
    private val clock: EngineClock,
    private val api: VenueApi,
    private val orders: OrderStore,
) {
    data class Result(
        val outcome: ReserveOutcome,
        val attempt: BookingAttempt,
    )

    suspend fun submit(
        account: EngineAccount,
        date: String,
        block: List<VenueSession>,
        maxSessions: Int,
    ): Result {
        val ordered = block.sortedBy { it.startMinutes }
        val first = ordered.first()
        val request = ReserveRequest(
            // number 始终是规则上限，不是本单实际场次数。
            maxSessions = maxSessions,
            orderUseDate = TargetDate.midnightMillisUtc8(first.openDate.ifBlank { date }),
            sessionIds = ordered.map { it.id },
            fieldId = first.fieldId,
            fieldName = first.fieldName,
            siteName = ordered.last().placeName,
        )

        val outcome = api.reserve(account.accessToken, request)
        return Result(outcome, toAttempt(account, date, ordered, outcome))
    }

    private suspend fun toAttempt(
        account: EngineAccount,
        date: String,
        block: List<VenueSession>,
        outcome: ReserveOutcome,
    ): BookingAttempt = when (outcome) {
        is ReserveOutcome.Booked -> {
            val order = BookedOrder(
                orderId = outcome.orderId,
                accountId = account.id,
                accountName = account.name,
                date = date,
                fieldId = block.first().fieldId,
                fieldName = block.first().fieldName,
                createdAt = clock.nowMillis(),
                sessions = block.map { session ->
                    BookedSession(
                        sessionId = session.id,
                        date = session.openDate.ifBlank { date },
                        startTime = session.startTime,
                        endTime = session.endTime,
                        placeName = session.placeName,
                    )
                },
            )
            // 学校已经订成了；落库失败也不能把这单当成失败再提交一次。
            val persisted = runCatching { orders.save(order) }.isSuccess
            BookingAttempt.Booked(outcome.orderId, block, persisted)
        }

        is ReserveOutcome.Rejected ->
            BookingAttempt.Rejected(block, outcome.sessionStart, outcome.message)

        ReserveOutcome.Throttled -> BookingAttempt.Throttled(block)
        ReserveOutcome.Retired -> BookingAttempt.Retired(block)
        ReserveOutcome.DailyLimitReached -> BookingAttempt.DailyLimitReached(block)
        ReserveOutcome.AuthExpired -> BookingAttempt.AuthExpired(block)
        ReserveOutcome.Transient -> BookingAttempt.Transient(block)
    }
}
