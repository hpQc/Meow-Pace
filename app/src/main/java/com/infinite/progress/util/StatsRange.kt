package com.infinite.progress.util

import java.time.DayOfWeek
import java.time.LocalDate

/** 统计区间：本周 / 本月 / 今年 / 去年 / 全部 / 自定义。 */
enum class StatsRange(val label: String) {
    WEEK("本周"),
    MONTH("本月"),
    YEAR("今年"),
    LAST_YEAR("去年"),
    ALL("全部"),
    CUSTOM("自定义"),
}

data class DateSpan(val from: String, val to: String)

/** 把区间枚举换算成具体日期（周从周一开始）。 */
fun StatsRange.span(custom: DateSpan? = null): DateSpan {
    val today = DateUtils.logicalTodayDate()
    return when (this) {
        StatsRange.WEEK -> {
            val monday = today.with(DayOfWeek.MONDAY)
            DateSpan(monday.toString(), monday.plusDays(6).toString())
        }
        StatsRange.MONTH -> DateSpan(today.withDayOfMonth(1).toString(), today.withDayOfMonth(today.lengthOfMonth()).toString())
        StatsRange.YEAR -> DateSpan(today.withDayOfYear(1).toString(), today.withDayOfYear(today.lengthOfYear()).toString())
        StatsRange.LAST_YEAR -> {
            val y = today.minusYears(1)
            DateSpan(LocalDate.of(y.year, 1, 1).toString(), LocalDate.of(y.year, 12, 31).toString())
        }
        // 全部：从一个足够早的日期算到今天，覆盖已记录的所有数据。
        StatsRange.ALL -> DateSpan("1970-01-01", today.toString())
        StatsRange.CUSTOM -> custom ?: DateSpan(today.withDayOfMonth(1).toString(), today.toString())
    }
}
