package cn.edu.swun.badminton.login

enum class BatchRowState(val label: String) {
    QUEUED("排队中"),
    LOGGING_IN("正在登录"),
    SUCCEEDED("登录好了"),
    FAILED("失败"),
    SKIPPED("跳过"),
}

data class BatchRow(
    /** 在整批里的位置，从 0 开始。 */
    val index: Int,
    val entry: BatchEntry,
    val state: BatchRowState,
    /** 成功时的补充提醒或失败原因。 */
    val note: String = "",
)

/**
 * 批量登录的逐行进度。一次只登录一行：当前行是 [BatchRowState.LOGGING_IN]，
 * 其余还没轮到的行是「排队中」。某一行成功、失败或跳过后自动开始下一行，
 * 所以一行失败不会挡住后面的行。
 */
data class BatchProgress(
    val rows: List<BatchRow>,
) {
    val activeIndex: Int?
        get() = rows.firstOrNull { it.state == BatchRowState.LOGGING_IN }?.index

    val active: BatchRow?
        get() = rows.firstOrNull { it.state == BatchRowState.LOGGING_IN }

    val finished: Boolean
        get() = activeIndex == null && pendingCount == 0

    val succeededCount: Int get() = rows.count { it.state == BatchRowState.SUCCEEDED }
    val failedCount: Int get() = rows.count { it.state == BatchRowState.FAILED }
    val skippedCount: Int get() = rows.count { it.state == BatchRowState.SKIPPED }
    val pendingCount: Int get() = rows.count { it.state == BatchRowState.QUEUED }

    fun succeed(index: Int, note: String = ""): BatchProgress =
        finish(index, BatchRowState.SUCCEEDED, note)

    fun fail(index: Int, reason: String): BatchProgress =
        finish(index, BatchRowState.FAILED, reason)

    fun skipCurrent(): BatchProgress {
        val index = activeIndex ?: return this
        return finish(index, BatchRowState.SKIPPED, "跳过了")
    }

    private fun finish(index: Int, state: BatchRowState, note: String): BatchProgress {
        if (rows.getOrNull(index)?.state != BatchRowState.LOGGING_IN) return this
        val updated = rows.toMutableList()
        updated[index] = updated[index].copy(state = state, note = note)

        val next = updated.indexOfFirst { it.state == BatchRowState.QUEUED }
        if (next >= 0) {
            updated[next] = updated[next].copy(state = BatchRowState.LOGGING_IN)
        }
        return copy(rows = updated)
    }

    companion object {
        fun of(entries: List<BatchEntry>): BatchProgress = BatchProgress(
            entries.mapIndexed { index, entry ->
                BatchRow(
                    index = index,
                    entry = entry,
                    state = if (index == 0) BatchRowState.LOGGING_IN else BatchRowState.QUEUED,
                )
            },
        )
    }
}
