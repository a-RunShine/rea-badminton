package cn.edu.swun.badminton.data.credential

interface CredentialStore {
    fun save(accountId: String, credential: Credential)
    fun load(accountId: String): Credential?
    fun delete(accountId: String)
    fun deleteAll()
}
