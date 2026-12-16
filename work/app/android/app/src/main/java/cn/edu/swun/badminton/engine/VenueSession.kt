package cn.edu.swun.badminton.engine

/** 一个可约时段。字段名沿用学校接口，避免两套叫法。 */
data class VenueSession(
    val id: String,
    val openDate: String,
    val startTime: String,
    val endTime: String,
    val placeName: String,
    val status: String,
    val bookOrder: Int,
    val maxOrders: Int,
    val fieldId: String,
    val fieldName: String,
) {
    val startMinutes: Int
        get() = TimeText.minutesOfDay(startTime)

    val endMinutes: Int
        get() = TimeText.minutesOfDay(endTime)

    val isBookable: Boolean
        get() = status !in BLOCKED_STATUSES && bookOrder < maxOrders

    /**
     * 展示窗口：18:00（含）到 21:00（不含）。
     *
     * 主页可订计数/绿字、日志 bookable、会话存储的可用场次都按
     * [isBookable] + [isInWindow] 统计；周末白天场即使服务端允许，
     * 也不进这个口径。真正的下单范围按目标日偏好由选场器决定，
     * 不经过这里。
     */
    val isInWindow: Boolean
        get() {
            val start = startMinutes
            return start >= WINDOW_START_MINUTES && start < WINDOW_END_MINUTES
        }

    /**
     * 服务端口径的可约：只看 [isBookable]，不按时段过滤。
     * 展示与日志不要直接用它计数；要 18–21 口径的地方请显式用
     * [isBookable] + [isInWindow]。
     */
    val isAvailable: Boolean
        get() = isBookable

    companion object {
        val BLOCKED_STATUSES = setOf("EXPIRED", "FULLY_BOOKED", "CLOSED", "NOT_OPENED")

        /** 展示与日志口径的时段窗口：只统计 18:00（含）到 21:00（不含）。 */
        const val WINDOW_START_MINUTES = 18 * 60
        const val WINDOW_END_MINUTES = 21 * 60
    }
}

object TimeText {
    /** "18:00" / "18:00:00" / "18:00:00.000" 都换算成分钟；认不出返回 -1。 */
    fun minutesOfDay(raw: String): Int {
        val parts = raw.trim().substringBefore('.').split(':')
        if (parts.size < 2) return -1
        val hour = parts[0].toIntOrNull() ?: return -1
        val minute = parts[1].toIntOrNull() ?: return -1
        if (hour !in 0..23 || minute !in 0..59) return -1
        return hour * 60 + minute
    }

    /** 统一补成 HH:MM:SS，方便直接按字符串比较窗口。 */
    fun normalize(raw: String): String {
        val minutes = minutesOfDay(raw)
        if (minutes < 0) return raw.trim()
        val hour = minutes / 60
        val minute = minutes % 60
        return "%02d:%02d:00".format(hour, minute)
    }
}

/** 只查 1~6 号片区；7~10 号区暂时不放场，留在这里方便以后放开。 */
data class VenueField(val id: String, val name: String)

object VenueFields {
    val field1to6 = VenueField(
        id = "1958839442372182016",
        name = "1~6号羽毛球区",
    )

    val field7to10 = VenueField(
        id = "1958840490239344640",
        name = "7~10号羽毛球区",
    )

    val all: List<VenueField> = listOf(field1to6, field7to10)

    /** 本轮参与查场的片区。 */
    val live: List<VenueField> = listOf(field1to6)

    private val liveIds = live.mapTo(HashSet(), VenueField::id)

    /** 即使调用方把全部片区传进来，也只留下 1~6 号区。 */
    fun liveOnly(fields: List<VenueField>): List<VenueField> =
        fields.filter { it.id in liveIds }
}
