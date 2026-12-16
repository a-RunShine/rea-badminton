package cn.edu.swun.badminton.duty

/**
 * 前台服务通知的正文。标题固定是「正在值守中，等待开场」，
 * 正文带「N 个账号可用 · 网络 · 电量」；有失效账号时单独一行点名。
 * 抢满上限提前收工时换成「已抢满，提前收工」，正文写明已抢满几场。
 */
data class DutyNotificationText(
    val title: String,
    val body: String,
    val detail: String?,
)

object DutyNotificationTexts {
    const val TITLE = "正在值守中，等待开场"
    const val CAP_TITLE = "已抢满，提前收工"
    const val NO_ACCOUNTS = "还没有账号，打开 App 添加"
    const val MANUAL_LOGIN_PREFIX = "需要重登："
    const val UNCONFIRMED_PREFIX = "未确认（被限流或网络出错，凭证多半没问题）："

    fun of(notice: DutyNotice): DutyNotificationText {
        if (notice.stage == DutyNoticeStage.CAP_REACHED) {
            val booked = notice.bookedSessions ?: 0
            return DutyNotificationText(
                title = CAP_TITLE,
                body = "已抢满 $booked 场，今晚不再下单",
                detail = detailOf(notice),
            )
        }

        val network = if (notice.networkUp) "网络正常" else "网络断了"
        val battery = notice.batteryPercent?.let { "电量 $it%" } ?: "电量未知"
        val clock = when (notice.clockCalibrated) {
            true -> " · 时钟已校准"
            false -> " · 时钟未校准"
            null -> ""
        }
        val body = "${notice.availableCount} 个账号可用 · $network · $battery$clock"

        return DutyNotificationText(TITLE, body, detailOf(notice))
    }

    private fun detailOf(notice: DutyNotice): String? {
        val details = buildList {
            if (notice.invalidAccounts.isNotEmpty()) {
                add(MANUAL_LOGIN_PREFIX + notice.invalidAccounts.joinToString("、"))
            }
            if (notice.unconfirmedAccounts.isNotEmpty()) {
                add(UNCONFIRMED_PREFIX + notice.unconfirmedAccounts.joinToString("、"))
            }
        }
        return when {
            notice.totalCount == 0 -> NO_ACCOUNTS
            details.isEmpty() -> null
            else -> details.joinToString("；")
        }
    }
}
