package cn.edu.swun.badminton.domain

object AccountRules {
    private const val DEFAULT_NAME_PREFIX = "账号"
    private val STUDENT_ID = Regex("^\\d{6,20}$")

    fun defaultDisplayName(studentId: String): String =
        DEFAULT_NAME_PREFIX + studentId.trim().takeLast(4)

    fun effectiveDisplayName(name: String?, studentId: String): String {
        val trimmed = name?.trim().orEmpty()
        return if (trimmed.isEmpty()) defaultDisplayName(studentId) else trimmed
    }

    fun isValidStudentId(raw: String): Boolean = STUDENT_ID.matches(raw.trim())

    fun duplicateOf(accounts: List<Account>, studentId: String): Account? {
        val normalized = studentId.trim()
        return accounts.firstOrNull { it.studentId.trim() == normalized }
    }
}
