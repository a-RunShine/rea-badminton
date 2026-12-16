package cn.edu.swun.badminton.data

import cn.edu.swun.badminton.data.credential.Credential
import cn.edu.swun.badminton.data.credential.CredentialStore
import cn.edu.swun.badminton.data.db.AccountDao
import cn.edu.swun.badminton.data.db.AccountEntity
import cn.edu.swun.badminton.data.db.toDomain
import cn.edu.swun.badminton.domain.Account
import cn.edu.swun.badminton.domain.AccountRules
import cn.edu.swun.badminton.domain.AccountStatus
import cn.edu.swun.badminton.login.AccountIdentity
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

sealed interface AddAccountResult {
    data class Added(val account: Account) : AddAccountResult
    data class Duplicate(val existing: Account) : AddAccountResult
    data object InvalidStudentId : AddAccountResult
}

class AccountRepository(
    private val dao: AccountDao,
    private val credentials: CredentialStore,
    private val clock: () -> Long = System::currentTimeMillis,
    private val idFactory: () -> String = { UUID.randomUUID().toString() },
) {
    fun observeAccounts(): Flow<List<Account>> =
        dao.observeAll().map { rows -> rows.map(AccountEntity::toDomain) }

    suspend fun allAccounts(): List<Account> = dao.getAll().map(AccountEntity::toDomain)

    suspend fun accountById(accountId: String): Account? = dao.getById(accountId)?.toDomain()

    suspend fun count(): Int = dao.count()

    suspend fun credentialFor(accountId: String): Credential? = credentials.load(accountId)

    /**
     * 登录后做同一人检测用的本机身份快照。
     * 某个账号的密文解不开时只跳过它的身份字段，不影响其他账号。
     */
    suspend fun identities(): List<AccountIdentity> = dao.getAll().map { entity ->
        val credential = runCatching { credentials.load(entity.id) }.getOrNull()
        AccountIdentity(
            accountId = entity.id,
            displayName = entity.displayName,
            studentId = entity.studentId,
            memberId = credential?.memberId,
            openId = credential?.openId,
        )
    }

    suspend fun addAccount(
        displayName: String?,
        studentId: String,
        credential: Credential,
    ): AddAccountResult {
        val normalizedId = studentId.trim()
        if (!AccountRules.isValidStudentId(normalizedId)) {
            return AddAccountResult.InvalidStudentId
        }

        val existing = dao.findByStudentId(normalizedId)
        if (existing != null) {
            return AddAccountResult.Duplicate(existing.toDomain())
        }

        val now = clock()
        val entity = AccountEntity(
            id = idFactory(),
            displayName = AccountRules.effectiveDisplayName(displayName, normalizedId),
            studentId = normalizedId,
            status = AccountStatus.AVAILABLE.name,
            createdAt = now,
            lastCheckedAt = now,
        )

        credentials.save(entity.id, credential)
        try {
            dao.insert(entity)
        } catch (t: Throwable) {
            credentials.delete(entity.id)
            throw t
        }
        return AddAccountResult.Added(entity.toDomain())
    }

    /**
     * 重登成功只更新状态和凭证，不动显示名。
     * 默认名和用户改过的名字都不该被学校资料名覆盖。
     */
    suspend fun reloginSucceeded(
        accountId: String,
        credential: Credential,
    ): Account? {
        val existing = dao.getById(accountId) ?: return null
        val updated = existing.copy(
            status = AccountStatus.AVAILABLE.name,
            lastCheckedAt = clock(),
        )
        credentials.save(accountId, credential)
        dao.update(updated)
        return updated.toDomain()
    }

    /** 账号改名；空名字不生效，保留原名。 */
    suspend fun renameAccount(accountId: String, displayName: String): Account? {
        val trimmed = displayName.trim()
        if (trimmed.isEmpty()) return null
        val existing = dao.getById(accountId) ?: return null
        val updated = existing.copy(displayName = trimmed)
        dao.update(updated)
        return updated.toDomain()
    }

    /**
     * 手机丢了/准备转手时的一键清除：先删所有加密凭证，再删账号元数据。
     * WebView 里的学校会话由调用方一起清（[cn.edu.swun.badminton.login.WebViewSessionCleaner]）。
     */
    suspend fun deleteAllAccounts() {
        credentials.deleteAll()
        dao.deleteAll()
    }

    suspend fun markRelogging(accountId: String) {
        dao.updateStatus(accountId, AccountStatus.RELOGGING.name, clock())
    }

    suspend fun restoreStatus(accountId: String, status: AccountStatus) {
        dao.updateStatus(accountId, status.name, clock())
    }

    suspend fun deleteAccount(accountId: String) {
        // 先删凭证：即使随后数据库删除失败，本机也不该还能还原出密码/token。
        credentials.delete(accountId)
        dao.deleteById(accountId)
    }

    suspend fun normalizeInterruptedRelogins() {
        dao.getAll()
            .filter { it.status == AccountStatus.RELOGGING.name }
            .forEach { dao.updateStatus(it.id, AccountStatus.INVALID.name, clock()) }
    }
}
