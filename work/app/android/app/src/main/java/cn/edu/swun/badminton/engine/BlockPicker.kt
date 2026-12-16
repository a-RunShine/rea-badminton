package cn.edu.swun.badminton.engine

/**
 * 已有场次的轻锚点（已抢到或本轮已分给其他账号的场次），
 * 用于单场模式下优先避开同时间重叠、并尽量拼出时间连续的场次。
 */
data class SessionAnchor(
    val startMinutes: Int,
    val placeName: String,
    val endMinutes: Int = startMinutes + 60,
) {
    /** 首尾紧挨着（不硬编码 60 分钟，兼容不同场次时长；缺结束时间时按 60 分钟兜底）。 */
    fun isAdjacentTo(session: VenueSession): Boolean {
        val sStart = session.startMinutes
        val sEnd = session.endMinutes.takeIf { it > sStart } ?: (sStart + 60)
        return sStart == endMinutes || sEnd == startMinutes
    }

    companion object {
        fun fromSession(session: VenueSession): SessionAnchor {
            val start = session.startMinutes
            val end = session.endMinutes.takeIf { it > start } ?: (start + 60)
            return SessionAnchor(startMinutes = start, placeName = session.placeName, endMinutes = end)
        }

        fun fromOrders(orders: List<BookedOrder>): List<SessionAnchor> =
            orders.flatMap { order ->
                order.sessions.mapNotNull { session ->
                    val start = TimeText.minutesOfDay(session.startTime)
                    if (start < 0) return@mapNotNull null
                    val end = TimeText.minutesOfDay(session.endTime).takeIf { it > start } ?: (start + 60)
                    SessionAnchor(startMinutes = start, placeName = session.placeName, endMinutes = end)
                }
            }
    }
}

/**
 * 从最新场次快照里挑一组可以写进同一张订单的场次。
 *
 * 按目标日期是否为周六/周日选择周末（08:00–21:00）或工作日（18:00–21:00）时段偏好；
 * 时段或场地被标为 [SlotPreference.EXCLUDED] 的场次直接剔除。
 *
 * - 当 [BookingPreference.singleSlotMode] 为 true（默认）：每次只挑 1 个场次，
 *   按「已抢到同时段越少 → 本轮在抢同时段越少 → 与已有场次同场地相邻 →
 *   与已有场次跨场地相邻 → ⭐最优先命中数/偏好分更高 → 开始更早」排序。
 * - 当 [BookingPreference.singleSlotMode] 为 false（连场打包）：
 *   排序固定为单一规则：场数最多 → ⭐最优先命中数/偏好分更高 →
 *   断档更少 → 开始更早 → 同场地更多。
 *   [BookingPreference.allowCrossCourt] 为 false 时同单不混装不同场地
 *   （按 placeName 严格同场），为 true 时放开（同片区跨场地组单，同场地仍排在前面）。
 *
 * 一单仍只属于一个片区（fieldId），不同片区不混单。
 */
object BlockPicker {
    const val DEFAULT_LIMIT = 12

    /** 挑当前最该提交的一组；`triedBlockKeys` 里的组合不再重试。 */
    fun pick(
        sessions: List<VenueSession>,
        date: String,
        maxSessions: Int,
        preference: BookingPreference = BookingPreference.Default,
        excludedSessionIds: Set<String> = emptySet(),
        triedBlockKeys: Set<List<String>> = emptySet(),
        limit: Int = DEFAULT_LIMIT,
        bookedAnchors: List<SessionAnchor> = emptyList(),
        pendingAnchors: List<SessionAnchor> = emptyList(),
    ): List<VenueSession>? {
        val list = if (preference.singleSlotMode) {
            singleSlotCandidates(
                sessions = sessions,
                date = date,
                maxSessions = maxSessions,
                preference = preference,
                excludedSessionIds = excludedSessionIds,
                bookedAnchors = bookedAnchors,
                pendingAnchors = pendingAnchors,
            )
        } else {
            candidates(
                sessions = sessions,
                date = date,
                maxSessions = maxSessions,
                preference = preference,
                excludedSessionIds = excludedSessionIds,
                limit = limit,
                bookedAnchors = bookedAnchors,
                pendingAnchors = pendingAnchors,
            )
        }
        return list.firstOrNull { blockKey(it) !in triedBlockKeys }
    }

    /** 所有候选场次组合，已按当前模式排序。 */
    fun candidates(
        sessions: List<VenueSession>,
        date: String,
        maxSessions: Int,
        preference: BookingPreference = BookingPreference.Default,
        excludedSessionIds: Set<String> = emptySet(),
        limit: Int = DEFAULT_LIMIT,
        bookedAnchors: List<SessionAnchor> = emptyList(),
        pendingAnchors: List<SessionAnchor> = emptyList(),
    ): List<List<VenueSession>> {
        if (preference.singleSlotMode) {
            return singleSlotCandidates(
                sessions = sessions,
                date = date,
                maxSessions = maxSessions,
                preference = preference,
                excludedSessionIds = excludedSessionIds,
                bookedAnchors = bookedAnchors,
                pendingAnchors = pendingAnchors,
            ).take(limit)
        }
        val weekend = BookingPreference.isWeekend(date)
        val bookable = filterBookable(sessions, date, preference, weekend, excludedSessionIds)
        val comparator = comparatorFor(preference, weekend)
        return bookable.groupBy { it.fieldId }
            .values
            .flatMap { buildBlocks(it, maxSessions, limit, preference, weekend) }
            .sortedWith(comparator)
    }

    private fun singleSlotCandidates(
        sessions: List<VenueSession>,
        date: String,
        maxSessions: Int,
        preference: BookingPreference,
        excludedSessionIds: Set<String>,
        bookedAnchors: List<SessionAnchor>,
        pendingAnchors: List<SessionAnchor>,
    ): List<List<VenueSession>> {
        if (maxSessions <= 0) return emptyList()
        val weekend = BookingPreference.isWeekend(date)
        val bookable = filterBookable(sessions, date, preference, weekend, excludedSessionIds)
        if (bookable.isEmpty()) return emptyList()

        val bookedByStart = bookedAnchors.groupingBy { it.startMinutes }.eachCount()
        val pendingByStart = pendingAnchors.groupingBy { it.startMinutes }.eachCount()
        val allAnchors = bookedAnchors + pendingAnchors

        val comparator = Comparator<VenueSession> { a, b ->
            // 1. 已抢到同时段越少越好（先铺开不同时段，铺满后再补同一时段第二块）。
            var result = (bookedByStart[a.startMinutes] ?: 0).compareTo(bookedByStart[b.startMinutes] ?: 0)
            if (result != 0) return@Comparator result
            // 2. 本轮已分给其他账号同时段越少越好（同轮优先分散；只剩单一时段时仍允许兜底）。
            result = (pendingByStart[a.startMinutes] ?: 0).compareTo(pendingByStart[b.startMinutes] ?: 0)
            if (result != 0) return@Comparator result
            // 3. 与已有场次同场地紧挨着（相差 1 小时）优先。
            val aSameAdj = if (hasSameCourtAdjacent(a, allAnchors)) 1 else 0
            val bSameAdj = if (hasSameCourtAdjacent(b, allAnchors)) 1 else 0
            result = bSameAdj.compareTo(aSameAdj)
            if (result != 0) return@Comparator result
            // 4. 与已有场次跨场地紧挨着（相差 1 小时）其次。
            val aAnyAdj = if (hasAnyCourtAdjacent(a, allAnchors)) 1 else 0
            val bAnyAdj = if (hasAnyCourtAdjacent(b, allAnchors)) 1 else 0
            result = bAnyAdj.compareTo(aAnyAdj)
            if (result != 0) return@Comparator result
            // 5. 用户偏好（⭐最优先命中数 → 偏好分）。
            result = singlePreferred(b, preference, weekend).compareTo(singlePreferred(a, preference, weekend))
            if (result != 0) return@Comparator result
            result = singleScore(b, preference, weekend).compareTo(singleScore(a, preference, weekend))
            if (result != 0) return@Comparator result
            // 6. 开始更早 → 场地名稳定排序。
            result = a.startMinutes.compareTo(b.startMinutes)
            if (result != 0) return@Comparator result
            a.placeName.compareTo(b.placeName)
        }
        return bookable.sortedWith(comparator).map { listOf(it) }
    }

    private fun filterBookable(
        sessions: List<VenueSession>,
        date: String,
        preference: BookingPreference,
        weekend: Boolean,
        excludedSessionIds: Set<String>,
    ): List<VenueSession> = sessions.filter { session ->
        if (!session.isBookable) return@filter false
        if (session.openDate.isNotBlank() && session.openDate != date) return@filter false
        if (session.id in excludedSessionIds) return@filter false
        if (!isAllowedByPreference(session, preference, weekend)) return@filter false
        true
    }

    private fun hasSameCourtAdjacent(session: VenueSession, anchors: List<SessionAnchor>): Boolean =
        anchors.any { anchor ->
            anchor.isAdjacentTo(session) && anchor.placeName == session.placeName
        }

    private fun hasAnyCourtAdjacent(session: VenueSession, anchors: List<SessionAnchor>): Boolean =
        anchors.any { anchor -> anchor.isAdjacentTo(session) }

    private fun singlePreferred(
        session: VenueSession,
        preference: BookingPreference,
        isWeekend: Boolean,
    ): Int {
        val h = if (hourPrefOf(session, preference, isWeekend) == SlotPreference.PREFERRED) 1 else 0
        val c = if (courtPrefOf(session, preference) == SlotPreference.PREFERRED) 1 else 0
        return h + c
    }

    private fun singleScore(
        session: VenueSession,
        preference: BookingPreference,
        isWeekend: Boolean,
    ): Int = rank(hourPrefOf(session, preference, isWeekend)) + rank(courtPrefOf(session, preference))

    /**
     * 单个片区内的候选连场。先按尺寸各留一个（3 场、2 场、1 场的退路），
     * 再按优先级补满 [limit] 个。只给同模块的选场链路用：
     * 调用方先走 [candidates] 做偏好过滤，不要直接拿原始快照调。
     */
    internal fun buildBlocks(
        bookable: List<VenueSession>,
        maxSessions: Int,
        limit: Int = DEFAULT_LIMIT,
        preference: BookingPreference = BookingPreference.Default,
        isWeekend: Boolean,
    ): List<List<VenueSession>> {
        if (bookable.isEmpty() || maxSessions <= 0) return emptyList()
        val effectiveMax = minOf(maxSessions, bookable.map { it.startMinutes }.toSet().size)
        if (effectiveMax <= 0) return emptyList()

        val comparator = comparatorFor(preference, isWeekend)
        val blocks = mutableListOf<List<VenueSession>>()
        for (size in effectiveMax downTo 1) {
            combinations(bookable, size).forEach { candidate ->
                if (candidate.map { it.startMinutes }.toSet().size != size) return@forEach
                if (!isAllowedBlock(candidate, preference)) return@forEach
                blocks += candidate
            }
        }
        blocks.sortWith(comparator)

        val ordered = mutableListOf<List<VenueSession>>()
        val chosen = mutableSetOf<List<String>>()
        fun take(block: List<VenueSession>) {
            if (chosen.add(blockKey(block))) ordered += block
        }

        for (size in effectiveMax downTo 1) {
            blocks.firstOrNull { it.size == size }?.let(::take)
        }
        for (block in blocks) {
            if (ordered.size >= limit) break
            take(block)
        }
        return ordered.take(limit)
    }

    /** 组合的身份：按场次 id 排序，不受排列顺序影响。 */
    fun blockKey(block: List<VenueSession>): List<String> = block.map { it.id }.sorted()

    /** 时段与场地偏好硬过滤：标为不抢的直接剔除。 */
    private fun isAllowedByPreference(
        session: VenueSession,
        preference: BookingPreference,
        isWeekend: Boolean,
    ): Boolean {
        val hour = session.startMinutes / 60
        if (hour < 0) return false
        val expected = if (isWeekend) BookingPreference.WEEKEND_HOURS else BookingPreference.WEEKDAY_HOURS
        if (hour !in expected) return false
        if (preference.hourPreference(hour, isWeekend) == SlotPreference.EXCLUDED) return false
        // 场地只认 1–6 号：7 号及以上或名字认不出的，不按“已选”放行，直接剔除。
        val court = courtNumber(session.placeName) ?: return false
        if (preference.courtPreference(court) == SlotPreference.EXCLUDED) return false
        return true
    }

    /**
     * 同单跨场约束：不允许跨场时，同单内 placeName 必须唯一（单场天然满足）。
     * 允许跨场时只要求同片区（调用方已按 fieldId 分组）。
     */
    private fun isAllowedBlock(block: List<VenueSession>, preference: BookingPreference): Boolean {
        if (!preference.allowCrossCourt) {
            if (block.map { it.placeName }.toSet().size > 1) return false
        }
        return true
    }

    private fun combinations(items: List<VenueSession>, n: Int): List<List<VenueSession>> {
        if (n <= 0 || n > items.size) return emptyList()
        val result = mutableListOf<List<VenueSession>>()
        val current = ArrayList<VenueSession>(n)

        fun walk(start: Int) {
            if (current.size == n) {
                result += current.toList()
                return
            }
            val need = n - current.size
            for (index in start..items.size - need) {
                current += items[index]
                walk(index + 1)
                current.removeAt(current.lastIndex)
            }
        }

        walk(0)
        return result
    }

    /**
     * 单一固定排序：场数最多 → ⭐最优先命中数/偏好分更高 →
     * 断档更少 → 开始更早 → 同场地更多。
     */
    private fun comparatorFor(
        preference: BookingPreference,
        isWeekend: Boolean,
    ): Comparator<List<VenueSession>> = Comparator { a, b ->
        var result = b.size.compareTo(a.size)
        if (result != 0) return@Comparator result
        result = totalPreferred(b, preference, isWeekend).compareTo(totalPreferred(a, preference, isWeekend))
        if (result != 0) return@Comparator result
        result = totalScore(b, preference, isWeekend).compareTo(totalScore(a, preference, isWeekend))
        if (result != 0) return@Comparator result
        result = gaps(a).compareTo(gaps(b))
        if (result != 0) return@Comparator result
        result = a.minOf { it.startMinutes }.compareTo(b.minOf { it.startMinutes })
        if (result != 0) return@Comparator result
        b.samePlaceCount().compareTo(a.samePlaceCount())
    }

    private fun rank(pref: SlotPreference): Int = when (pref) {
        SlotPreference.PREFERRED -> 2
        SlotPreference.NORMAL -> 1
        SlotPreference.EXCLUDED -> 0
    }

    private fun hourPrefOf(session: VenueSession, preference: BookingPreference, isWeekend: Boolean): SlotPreference {
        val hour = session.startMinutes / 60
        if (hour < 0) return SlotPreference.EXCLUDED
        return preference.hourPreference(hour, isWeekend)
    }

    private fun courtPrefOf(session: VenueSession, preference: BookingPreference): SlotPreference {
        val court = courtNumber(session.placeName) ?: return SlotPreference.NORMAL
        return preference.courtPreference(court)
    }

    private fun hourPreferred(block: List<VenueSession>, preference: BookingPreference, isWeekend: Boolean): Int =
        block.count { hourPrefOf(it, preference, isWeekend) == SlotPreference.PREFERRED }

    private fun hourScore(block: List<VenueSession>, preference: BookingPreference, isWeekend: Boolean): Int =
        block.sumOf { rank(hourPrefOf(it, preference, isWeekend)) }

    private fun courtPreferred(block: List<VenueSession>, preference: BookingPreference): Int =
        block.count { courtPrefOf(it, preference) == SlotPreference.PREFERRED }

    private fun courtScore(block: List<VenueSession>, preference: BookingPreference): Int =
        block.sumOf { rank(courtPrefOf(it, preference)) }

    private fun totalPreferred(block: List<VenueSession>, preference: BookingPreference, isWeekend: Boolean): Int =
        hourPreferred(block, preference, isWeekend) + courtPreferred(block, preference)

    private fun totalScore(block: List<VenueSession>, preference: BookingPreference, isWeekend: Boolean): Int =
        hourScore(block, preference, isWeekend) + courtScore(block, preference)

    /** 断档数：首尾跨度的小时数减去已有的场次数。 */
    private fun gaps(block: List<VenueSession>): Int {
        val starts = block.map { it.startMinutes }
        val span = (starts.maxOrNull() ?: 0) - (starts.minOrNull() ?: 0)
        return span / 60 - (block.size - 1)
    }

    private fun List<VenueSession>.samePlaceCount(): Int =
        groupingBy { it.placeName }.eachCount().values.maxOrNull() ?: 0

    /** 从 "01号羽毛球场地" 取出 1；只认 1–6 号，7 号及以上或认不出返回 null。 */
    internal fun courtNumber(placeName: String): Int? =
        Regex("""(\d+)""").find(placeName)?.groupValues?.getOrNull(1)?.toIntOrNull()
            ?.takeIf { it in BookingPreference.COURTS }
}
