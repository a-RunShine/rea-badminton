package cn.edu.swun.badminton.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey
import cn.edu.swun.badminton.domain.Account
import cn.edu.swun.badminton.domain.AccountStatus

/** 数据库只放账号元数据；密码和 token 不在任何一列里。 */
@Entity(tableName = "accounts")
data class AccountEntity(
    @PrimaryKey val id: String,
    val displayName: String,
    val studentId: String,
    val status: String,
    val createdAt: Long,
    val lastCheckedAt: Long?,
)

fun AccountEntity.toDomain(): Account = Account(
    id = id,
    displayName = displayName,
    studentId = studentId,
    status = runCatching { AccountStatus.valueOf(status) }.getOrDefault(AccountStatus.INVALID),
    createdAt = createdAt,
    lastCheckedAt = lastCheckedAt,
)
