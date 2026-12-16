package cn.edu.swun.badminton.engine

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

/** 历史页的一周统计，三处数字都由同一份场次清单汇总。 */
data class WeeklyStats(
    val weekStart: LocalDate,
    val weekEnd: LocalDate,
    val total: Int,
    val byAccount: List<AccountWeekCount>,
    val byDay: List<DayWeekCount>,
)

data class AccountWeekCount(
    val accountId: String,
    val accountName: String,
    val sessions: Int,
)

data class DayWeekCount(
    val date: LocalDate,
    val sessions: Int,
)

/**
 * 统计口径：最近一个完整自然周，周一至周日，按学校时区（UTC+8）计算。
 * 单位是“场”（一个场次算一场），不是订单数。
 */
object WeekStats {
    fun lastCompleteWeek(nowMillis: Long): Pair<LocalDate, LocalDate> {
        val today = TargetDate.dateFrom(nowMillis)
        // 本周周一；上周一是它再往前 7 天，上周日是本周一的前一天。
        val thisMonday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val lastMonday = thisMonday.minusWeeks(1)
        return lastMonday to lastMonday.plusDays(6)
    }

    fun of(orders: List<BookedOrder>, nowMillis: Long): WeeklyStats {
        val (start, end) = lastCompleteWeek(nowMillis)

        val won = orders
            .asSequence()
            .filter { it.status != OrderStatus.CANCELLED }
            .flatMap { order ->
                order.sessions.asSequence().map { session ->
                    WonSession(
                        accountId = order.accountId,
                        accountName = order.accountName.ifBlank { "账号" },
                        date = parseDate(session.date) ?: parseDate(order.date),
                    )
                }
            }
            .filter { it.date != null && !it.date.isBefore(start) && !it.date.isAfter(end) }
            .toList()

        val byAccount = won
            .groupBy { it.accountId }
            .map { (accountId, sessions) ->
                AccountWeekCount(
                    accountId = accountId,
                    accountName = sessions.first().accountName,
                    sessions = sessions.size,
                )
            }
            .sortedWith(compareBy({ it.accountName }, { it.accountId }))

        val byDay = (0..6).map { offset ->
            val day = start.plusDays(offset.toLong())
            DayWeekCount(date = day, sessions = won.count { it.date == day })
        }

        return WeeklyStats(
            weekStart = start,
            weekEnd = end,
            total = won.size,
            byAccount = byAccount,
            byDay = byDay,
        )
    }

    private fun parseDate(text: String): LocalDate? =
        runCatching { LocalDate.parse(text.trim()) }.getOrNull()

    private data class WonSession(
        val accountId: String,
        val accountName: String,
        val date: LocalDate?,
    )
}

/** 13 位毫秒时间戳按学校时区转成日期；历史页和结果页共用。 */
fun Long.toSchoolDate(): LocalDate =
    Instant.ofEpochMilli(this).atZone(TargetDate.schoolZone).toLocalDate()
