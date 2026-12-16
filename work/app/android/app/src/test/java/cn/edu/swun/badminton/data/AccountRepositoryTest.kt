package cn.edu.swun.badminton.data

import cn.edu.swun.badminton.data.credential.Credential
import cn.edu.swun.badminton.data.credential.CredentialStore
import cn.edu.swun.badminton.data.db.AccountDao
import cn.edu.swun.badminton.data.db.AccountEntity
import cn.edu.swun.badminton.domain.AccountStatus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AccountRepositoryTest {

    private val dao = FakeAccountDao()
    private val credentials = RecordingCredentialStore()
    private var now = 1_000L
    private val repository = AccountRepository(
        dao = dao,
        credentials = credentials,
        clock = { now },
        idFactory = { "id-1" },
    )

    private fun credential(token: String = "token-1") = Credential(
        password = "password-1",
        accessToken = token,
        openId = null,
        refreshToken = null,
        savedAt = now,
    )

    @Test
    fun `adding a new account stores credential and metadata`() = runTest {
        val result = repository.addAccount("阿凯", "1000000101", credential())

        assertTrue(result is AddAccountResult.Added)
        val added = (result as AddAccountResult.Added).account
        assertEquals("阿凯", added.displayName)
        assertEquals("1000000101", added.studentId)
        assertEquals(AccountStatus.AVAILABLE, added.status)
        assertEquals("id-1", dao.rows.single().id)
        assertEquals("token-1", credentials.saved["id-1"]?.accessToken)
    }

    @Test
    fun `blank name uses the last four digits`() = runTest {
        repository.addAccount(null, "1000000102", credential())
        assertEquals("账号0102", dao.rows.single().displayName)
    }

    @Test
    fun `invalid student id is rejected before saving anything`() = runTest {
        val result = repository.addAccount("x", "abc", credential())

        assertEquals(AddAccountResult.InvalidStudentId, result)
        assertTrue(dao.rows.isEmpty())
        assertTrue(credentials.saved.isEmpty())
    }

    @Test
    fun `duplicate student id is rejected before saving anything`() = runTest {
        dao.rows += AccountEntity(
            id = "existing",
            displayName = "我",
            studentId = "1000000101",
            status = AccountStatus.AVAILABLE.name,
            createdAt = 1L,
            lastCheckedAt = null,
        )

        val result = repository.addAccount("另一个人", " 1000000101 ", credential())

        assertTrue(result is AddAccountResult.Duplicate)
        assertEquals("existing", (result as AddAccountResult.Duplicate).existing.id)
        assertEquals(1, dao.rows.size)
        assertTrue(credentials.saved.isEmpty())
    }

    @Test
    fun `failed insert rolls back the credential`() = runTest {
        dao.failInsert = true
        val result = runCatching {
            repository.addAccount("x", "1000000103", credential())
        }

        assertTrue(result.isFailure)
        assertTrue(credentials.saved.isEmpty())
    }

    @Test
    fun `deleting an account clears credentials`() = runTest {
        repository.addAccount("阿凯", "1000000101", credential())
        val id = dao.rows.single().id

        repository.deleteAccount(id)

        assertTrue(dao.rows.isEmpty())
        assertNull(credentials.saved[id])
    }

    @Test
    fun `relogin success updates status and credential`() = runTest {
        repository.addAccount("阿凯", "1000000101", credential())
        val id = dao.rows.single().id
        dao.rows[0] = dao.rows[0].copy(status = AccountStatus.RELOGGING.name)

        val account = repository.reloginSucceeded(id, credential("token-2"))

        assertEquals(AccountStatus.AVAILABLE, account?.status)
        assertEquals("token-2", credentials.saved[id]?.accessToken)
        assertEquals(AccountStatus.AVAILABLE.name, dao.rows.single().status)
        assertEquals("阿凯", dao.rows.single().displayName)
    }

    @Test
    fun `renaming an account persists without touching other fields`() = runTest {
        repository.addAccount("阿凯", "1000000101", credential())
        val id = dao.rows.single().id
        val before = dao.rows.single()

        val renamed = repository.renameAccount(id, "  小周  ")

        assertEquals("小周", renamed?.displayName)
        assertEquals("小周", dao.rows.single().displayName)
        assertEquals(before.studentId, dao.rows.single().studentId)
        assertEquals(before.status, dao.rows.single().status)
        assertEquals("token-1", credentials.saved[id]?.accessToken)
    }

    @Test
    fun `a blank rename keeps the old name`() = runTest {
        repository.addAccount("阿凯", "1000000101", credential())
        val id = dao.rows.single().id

        assertNull(repository.renameAccount(id, "   "))
        assertEquals("阿凯", dao.rows.single().displayName)
    }

    @Test
    fun `relogin does not overwrite the user's chosen name`() = runTest {
        repository.addAccount("阿凯", "1000000101", credential())
        val id = dao.rows.single().id
        repository.renameAccount(id, "小周")

        repository.reloginSucceeded(id, credential("token-2"))

        assertEquals("小周", dao.rows.single().displayName)
    }

    @Test
    fun `clearing all credentials removes every account and secret`() = runTest {
        dao.rows += listOf(
            AccountEntity("a", "阿凯", "1000000101", AccountStatus.AVAILABLE.name, 1L, null),
            AccountEntity("b", "小周", "1000000102", AccountStatus.INVALID.name, 2L, null),
        )
        credentials.save("a", credential("token-a"))
        credentials.save("b", credential("token-b"))

        repository.deleteAllAccounts()

        assertTrue(dao.rows.isEmpty())
        assertTrue(credentials.saved.isEmpty())
    }

    @Test
    fun `interrupted relogins become invalid on startup`() = runTest {
        dao.rows += listOf(
            AccountEntity("a", "A", "1000000101", AccountStatus.RELOGGING.name, 1L, null),
            AccountEntity("b", "B", "1000000102", AccountStatus.AVAILABLE.name, 2L, null),
        )

        repository.normalizeInterruptedRelogins()

        assertEquals(AccountStatus.INVALID.name, dao.rows.first { it.id == "a" }.status)
        assertEquals(AccountStatus.AVAILABLE.name, dao.rows.first { it.id == "b" }.status)
    }

    @Test
    fun `observing maps entity status to domain`() = runTest {
        dao.rows += AccountEntity("a", "A", "1000000109", AccountStatus.INVALID.name, 1L, null)

        val accounts = repository.observeAccounts().first()

        assertEquals(1, accounts.size)
        assertEquals(AccountStatus.INVALID, accounts.single().status)
        assertEquals("0109", accounts.single().studentSuffix)
        assertFalse(accounts.single().displayName.isBlank())
    }

    @Test
    fun `unknown stored status degrades to invalid`() = runTest {
        dao.rows += AccountEntity("a", "A", "1000000109", "WHATEVER", 1L, null)

        assertEquals(AccountStatus.INVALID, repository.observeAccounts().first().single().status)
    }
}

private class FakeAccountDao : AccountDao {
    val rows = mutableListOf<AccountEntity>()
    var failInsert = false

    override fun observeAll(): Flow<List<AccountEntity>> = flowOf(rows.toList())

    override suspend fun getAll(): List<AccountEntity> = rows.toList()

    override suspend fun getById(id: String): AccountEntity? = rows.firstOrNull { it.id == id }

    override suspend fun findByStudentId(studentId: String): AccountEntity? =
        rows.firstOrNull { it.studentId == studentId }

    override suspend fun insert(entity: AccountEntity) {
        if (failInsert) error("insert failed")
        rows.removeAll { it.id == entity.id }
        rows += entity
    }

    override suspend fun update(entity: AccountEntity) {
        rows.removeAll { it.id == entity.id }
        rows += entity
    }

    override suspend fun updateStatus(id: String, status: String, lastCheckedAt: Long) {
        val index = rows.indexOfFirst { it.id == id }
        if (index >= 0) rows[index] = rows[index].copy(status = status, lastCheckedAt = lastCheckedAt)
    }

    override suspend fun deleteById(id: String) {
        rows.removeAll { it.id == id }
    }

    override suspend fun deleteAll() {
        rows.clear()
    }

    override suspend fun count(): Int = rows.size
}

private class RecordingCredentialStore : CredentialStore {
    val saved = mutableMapOf<String, Credential>()

    override fun save(accountId: String, credential: Credential) {
        saved[accountId] = credential
    }

    override fun load(accountId: String): Credential? = saved[accountId]

    override fun delete(accountId: String) {
        saved.remove(accountId)
    }

    override fun deleteAll() {
        saved.clear()
    }
}
