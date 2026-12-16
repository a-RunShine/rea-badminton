package cn.edu.swun.badminton.duty

/**
 * 开机、App 更新、时区/时间变化后要重新排闹钟。
 *
 * Android 15+ 不允许开机时直接拉起 dataSync 前台服务，所以这里只有「重排」，
 * 没有「立刻启动服务」这条路径。
 */
object DutyReschedule {
    const val ACTION_BOOT_COMPLETED = "android.intent.action.BOOT_COMPLETED"
    const val ACTION_MY_PACKAGE_REPLACED = "android.intent.action.MY_PACKAGE_REPLACED"
    const val ACTION_TIMEZONE_CHANGED = "android.intent.action.TIMEZONE_CHANGED"
    const val ACTION_TIME_SET = "android.intent.action.TIME_SET"

    private val actions = setOf(
        ACTION_BOOT_COMPLETED,
        ACTION_MY_PACKAGE_REPLACED,
        ACTION_TIMEZONE_CHANGED,
        ACTION_TIME_SET,
    )

    fun shouldReschedule(action: String?): Boolean = action in actions
}
