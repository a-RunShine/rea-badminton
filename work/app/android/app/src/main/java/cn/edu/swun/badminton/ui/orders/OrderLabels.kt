package cn.edu.swun.badminton.ui.orders

import cn.edu.swun.badminton.engine.BookedOrder
import cn.edu.swun.badminton.engine.BookedSession

/**
 * 主页结果卡和结果页共用的显示规则，保证两处是同一单、同一时间、同一场地。
 */

/** 一单显示成「18:00-20:00」；没有场次时返回 null，调用方跳过这一单。 */
fun BookedOrder.timeLabel(): String? {
    val ordered = sessions.sortedBy { it.startTime }
    if (ordered.isEmpty()) return null
    return "${ordered.first().startTime.take(5)}-${ordered.last().endTime.take(5)}"
}

/** 一片场地直接写名字；两片用顿号；更多时收敛成「01号等 N 片」，避免撑破一行。 */
fun List<BookedSession>.courtLabel(): String {
    val places = map { it.placeName }.distinct()
    return when {
        places.isEmpty() -> ""
        places.size <= 2 -> places.joinToString("、")
        else -> "${places.first()}等${places.size}片"
    }
}

/** 三处计数统一用它：一个场次算一场。 */
fun List<BookedOrder>.sessionTotal(): Int = sumOf { it.sessions.size }
