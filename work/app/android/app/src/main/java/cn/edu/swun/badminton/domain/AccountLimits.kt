package cn.edu.swun.badminton.domain

/**
 * 账号数的软上限：超过 20 个不阻止添加，只提醒查场会变密。
 * 20 个账号时查场节拍是 5.6 秒 ÷ 20，已经比单人密得多，学校可能按 IP 限流。
 */
object AccountLimits {
    const val SOFT_LIMIT = 20

    fun warning(existing: Int, adding: Int): String? {
        val total = existing + adding
        if (total <= SOFT_LIMIT) return null
        return "已经 $total 个账号，查场会变密，可能被学校限流"
    }
}
