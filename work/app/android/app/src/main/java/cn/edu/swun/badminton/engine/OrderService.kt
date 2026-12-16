package cn.edu.swun.badminton.engine

import kotlinx.coroutines.CancellationException

/**
 * 一次同步的结果。单个账号失败只记在 [failedAccounts]，不影响其他账号。
 * [cancelledOrders] 是学校那边已经取消、这次同步写回本地的订单数。
 */
data class SyncReport(
    val syncedAccounts: Int,
    val failedAccounts: List<String>,
    val cancelledOrders: Int = 0,
) {
    val hasFailures: Boolean get() = failedAccounts.isNotEmpty()
}

/** 取消/退订的结果；失败时 [Failed.message] 是学校给的原因。 */
sealed interface CancelOutcome {
    /** 未支付订单取消成功。 */
    data object Cancelled : CancelOutcome

    /** 已支付订单退订申请成功。 */
    data object RefundRequested : CancelOutcome

    data class Failed(val message: String) : CancelOutcome
}

/**
 * 结果页和历史页共用的订单同步与取消。
 *
 * - 同步按账号进行，一个账号失败（接口失败或抛异常）不影响其他账号。
 * - 学校返回的状态优先：学校那边取消的订单，本地也标成已取消。
 * - 取消只有接口成功才改本地状态；失败保留订单并带出学校的原因。
 */
class OrderService(
    private val accounts: OrderAccountSource,
    private val store: OrderHistoryStore,
    private val api: OrderApi,
    private val clock: EngineClock = SystemEngineClock,
) {

    suspend fun sync(): SyncReport {
        var synced = 0
        var cancelled = 0
        val failed = mutableListOf<String>()

        for (account in accounts.accounts()) {
            val token = runCatching { accounts.accessToken(account.id) }
                .getOrNull()
                ?.trim()
                .orEmpty()
            if (token.isEmpty()) {
                failed += account.displayName
                continue
            }

            try {
                when (val result = api.findAll(token)) {
                    is ApiResult.Success -> {
                        result.value.forEach { remote ->
                            if (merge(account, remote)) cancelled++
                        }
                        synced++
                    }
                    is ApiResult.Failure -> failed += account.displayName
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                // 单个账号的异常只算它自己同步失败，其余账号继续。
                failed += account.displayName
            }
        }

        return SyncReport(
            syncedAccounts = synced,
            failedAccounts = failed,
            cancelledOrders = cancelled,
        )
    }

    suspend fun cancel(orderId: String): CancelOutcome {
        val order = store.get(orderId)
            ?: return CancelOutcome.Failed("订单不存在")
        if (order.status == OrderStatus.CANCELLED) return CancelOutcome.Cancelled

        val token = runCatching { accounts.accessToken(order.accountId) }
            .getOrNull()
            ?.trim()
            .orEmpty()
        if (token.isEmpty()) {
            return CancelOutcome.Failed("账号凭证不可用，请重新登录")
        }

        if (order.status == OrderStatus.PAID) {
            when (val check = api.checkPlaceBack(token, orderId)) {
                is OrderActionResult.Failure ->
                    return CancelOutcome.Failed(check.message ?: NO_REASON)
                OrderActionResult.Success -> Unit
            }
            when (val refund = api.applyRefund(token, orderId)) {
                is OrderActionResult.Failure ->
                    return CancelOutcome.Failed(refund.message ?: NO_REASON)
                OrderActionResult.Success -> {
                    store.markStatus(orderId, OrderStatus.CANCELLED, clock.nowMillis())
                    return CancelOutcome.RefundRequested
                }
            }
        }

        return when (val cancel = api.cancelUnpaid(token, orderId)) {
            is OrderActionResult.Failure ->
                CancelOutcome.Failed(cancel.message ?: NO_REASON)
            OrderActionResult.Success -> {
                store.markStatus(orderId, OrderStatus.CANCELLED, clock.nowMillis())
                CancelOutcome.Cancelled
            }
        }
    }

    /** @return 这次同步是否把本地订单改成了学校那边的「已取消」。 */
    private suspend fun merge(account: OrderAccount, remote: RemoteOrder): Boolean {
        val now = clock.nowMillis()
        val local = store.get(remote.orderId)

        if (local == null) {
            val sessions = remote.sessions
            if (sessions.isEmpty()) return false
            val date = remote.date.ifBlank { sessions.first().date }
            if (date.isBlank()) return false
            store.saveSynced(
                BookedOrder(
                    orderId = remote.orderId,
                    accountId = account.id,
                    accountName = account.displayName,
                    date = date,
                    fieldId = remote.fieldId,
                    fieldName = remote.fieldName,
                    createdAt = remote.createdAt.takeIf { it > 0 } ?: now,
                    status = remote.status ?: OrderStatus.BOOKED,
                    sessions = sessions.map {
                        BookedSession(
                            sessionId = it.sessionId,
                            date = it.date.ifBlank { date },
                            startTime = it.startTime,
                            endTime = it.endTime,
                            placeName = it.placeName,
                        )
                    },
                ),
            )
            return false
        }

        // 没见过的状态不覆盖本地；已认识的状态以学校为准（学校取消优先）。
        val nextStatus = remote.status ?: local.status
        store.markStatus(remote.orderId, nextStatus, now)
        return nextStatus == OrderStatus.CANCELLED && local.status != OrderStatus.CANCELLED
    }

    private companion object {
        const val NO_REASON = "学校没有说明原因"
    }
}
