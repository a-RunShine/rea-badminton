package cn.edu.swun.badminton.data.db

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation

/**
 * 一单成功预约。场次列表单独放在 `order_sessions`，一条订单对应多条场次。
 * 数据库只存服务端订单号和业务字段，不存 token。
 */
@Entity(tableName = "orders")
data class OrderEntity(
    @PrimaryKey val orderId: String,
    val accountId: String,
    val accountName: String,
    /** 目标日，YYYY-MM-DD。 */
    val date: String,
    val fieldId: String,
    val fieldName: String,
    val status: String,
    val createdAt: Long,
    val lastSyncedAt: Long,
)

@Entity(
    tableName = "order_sessions",
    primaryKeys = ["orderId", "sessionId"],
    foreignKeys = [
        ForeignKey(
            entity = OrderEntity::class,
            parentColumns = ["orderId"],
            childColumns = ["orderId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("date"), Index("orderId")],
)
data class OrderSessionEntity(
    val orderId: String,
    val sessionId: String,
    val date: String,
    val startTime: String,
    val endTime: String,
    val placeName: String,
)

data class OrderWithSessions(
    @Embedded val order: OrderEntity,
    @Relation(parentColumn = "orderId", entityColumn = "orderId")
    val sessions: List<OrderSessionEntity>,
)
