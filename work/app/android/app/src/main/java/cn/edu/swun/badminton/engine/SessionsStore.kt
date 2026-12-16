package cn.edu.swun.badminton.engine

/** 某个片区最近一次查到的整份场次列表。 */
data class FieldSnapshot(
    val field: VenueField,
    val sessions: List<VenueSession>,
    val queriedAt: Long,
    val sequence: Long,
)

/**
 * 多账号共用的场次快照。
 *
 * 每个响应带一个递增序号；晚到的旧响应不能覆盖同一片区的新快照。
 * 本轮只有一个片区，但按片区分别保存，给 #12 多账号轮换留好位置。
 */
class SessionsStore {
    private val byField = LinkedHashMap<String, FieldSnapshot>()
    private var latestSequence = 0L

    @Synchronized
    fun publish(
        sequence: Long,
        field: VenueField,
        sessions: List<VenueSession>,
        queriedAt: Long,
    ): Boolean {
        val current = byField[field.id]
        if (current != null && sequence <= current.sequence) return false
        if (sequence <= 0) return false
        byField[field.id] = FieldSnapshot(field, sessions.toList(), queriedAt, sequence)
        if (sequence > latestSequence) latestSequence = sequence
        return true
    }

    @Synchronized
    fun snapshots(): List<FieldSnapshot> = byField.values.toList()

    @Synchronized
    fun allSessions(): List<VenueSession> = byField.values.flatMap { it.sessions }

    /** 主页与日志用的可用场次：服务端允许且落在 18–22 点展示窗口里。 */
    @Synchronized
    fun availableSessions(): List<VenueSession> =
        allSessions().filter { it.isBookable && it.isInWindow }

    @Synchronized
    fun latestQueriedAt(): Long? = byField.values.maxOfOrNull { it.queriedAt }

    @Synchronized
    fun latestSequence(): Long = latestSequence

    @Synchronized
    fun clear() {
        byField.clear()
        latestSequence = 0L
    }
}
