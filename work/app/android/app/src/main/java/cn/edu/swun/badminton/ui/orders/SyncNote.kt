package cn.edu.swun.badminton.ui.orders

import cn.edu.swun.badminton.engine.SyncReport

/**
 * 结果页/历史页顶部那句同步提示；全部成功且没有学校取消时为空。
 * 学校那边取消的订单会以服务端为准从列表消失，这里明说一句，避免以为丢单。
 */
fun SyncReport.noteOrEmpty(): String {
    val parts = mutableListOf<String>()
    if (cancelledOrders > 0) parts += "学校那边取消了 ${cancelledOrders} 单，已更新"
    if (failedAccounts.isNotEmpty()) {
        val names = failedAccounts.take(3).joinToString("、")
        val more = if (failedAccounts.size > 3) "等 ${failedAccounts.size} 个" else ""
        parts += "$names${more}同步失败，列表可能不是最新"
    }
    return parts.joinToString("；")
}
