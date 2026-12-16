package cn.edu.swun.badminton.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
abstract class OrderDao {
    /** 同一个订单号重复落库时保持第一次的结果，重跑不会造出重复订单。 */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    abstract suspend fun insertOrder(order: OrderEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    abstract suspend fun insertSessions(sessions: List<OrderSessionEntity>)

    @Transaction
    open suspend fun save(order: OrderEntity, sessions: List<OrderSessionEntity>) {
        insertOrder(order)
        insertSessions(sessions)
    }

    /** 当天已经订到的场次；用于重跑时跳过。已取消的订单不再占场。 */
    @Query(
        """
        SELECT sessionId FROM order_sessions
        WHERE date = :date
          AND orderId IN (SELECT orderId FROM orders WHERE status != 'CANCELLED')
        """,
    )
    abstract suspend fun bookedSessionIds(date: String): List<String>

    @Transaction
    @Query("SELECT * FROM orders WHERE date = :date AND status != 'CANCELLED' ORDER BY createdAt ASC, orderId ASC")
    abstract fun observeOrders(date: String): Flow<List<OrderWithSessions>>

    @Query("SELECT * FROM orders WHERE orderId = :orderId")
    abstract suspend fun getOrder(orderId: String): OrderEntity?

    @Transaction
    @Query("SELECT * FROM orders WHERE orderId = :orderId")
    abstract suspend fun getWithSessions(orderId: String): OrderWithSessions?

    /** 学校状态写回本地；服务端是取消/已支付等状态的唯一依据。 */
    @Query("UPDATE orders SET status = :status, lastSyncedAt = :syncedAt WHERE orderId = :orderId")
    abstract suspend fun updateStatus(orderId: String, status: String, syncedAt: Long)

    @Transaction
    @Query(
        """
        SELECT * FROM orders
        WHERE date BETWEEN :startDate AND :endDate AND status != 'CANCELLED'
        ORDER BY date ASC, createdAt ASC, orderId ASC
        """,
    )
    abstract suspend fun ordersBetween(
        startDate: String,
        endDate: String,
    ): List<OrderWithSessions>

    @Transaction
    @Query(
        """
        SELECT * FROM orders
        WHERE date BETWEEN :startDate AND :endDate AND status != 'CANCELLED'
        ORDER BY date ASC, createdAt ASC, orderId ASC
        """,
    )
    abstract fun observeOrdersBetween(
        startDate: String,
        endDate: String,
    ): Flow<List<OrderWithSessions>>
}
