package cn.edu.swun.badminton.duty

/**
 * #10 的占位实现：真实的 WebView 自动重登属于 #14。
 *
 * 这里不做任何网络动作，只把账号标成「需要人工重登」，让 17:50 的提醒点名。
 * 接上 #14 时替换这个实现即可，状态机和通知文案都不需要改。
 */
class ManualLoginRequiredRefresher : AccountRefresher {
    override suspend fun refresh(accountId: String): RefreshResult =
        RefreshResult.NeedsManualLogin("需要人工重登")
}
