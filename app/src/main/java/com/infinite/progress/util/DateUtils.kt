package com.infinite.progress.util

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 全局时间口径：**凌晨 04:00 为一天的分界**。
 * 00:00–03:59 仍属于「昨天」，04:00 起进入新的一天。
 * 全项目所有「今天 / 昨天 / 是否逾期 / 任务结算 / 统计日切」都必须走这里，
 * 不要再直接 `LocalDate.now()`（否则 0 点后刚完成的任务会被误判成未完成）。
 */
object DateUtils {
    private val FMT: DateTimeFormatter = DateTimeFormatter.ISO_LOCAL_DATE

    /** 日界：凌晨 4 点。 */
    const val DAY_START_HOUR: Int = 4

    /** 给定时刻所属的逻辑日（4 点前算前一天），纯函数，便于单测。 */
    fun logicalDateOf(now: LocalDateTime): LocalDate =
        if (now.hour < DAY_START_HOUR) now.toLocalDate().minusDays(1) else now.toLocalDate()

    /** 今天（逻辑日）。`today()` 是旧调用名的兼容别名，同样按 4:00 日切。 */
    fun today(): String = logicalToday()

    /** 以凌晨 4 点为界的一天：4 点前仍算「昨天」，明日 TOP5 到次日 4 点才转换。 */
    fun logicalToday(): String = logicalDateOf(LocalDateTime.now()).toString()

    /** 今天（逻辑日）的 LocalDate，给需要做日期算数的地方用。 */
    fun logicalTodayDate(): LocalDate = logicalDateOf(LocalDateTime.now())

    fun tomorrow(): String = logicDatePlusDays(1)
    fun yesterday(): String = logicDatePlusDays(-1)

    private fun logicDatePlusDays(days: Long): String =
        LocalDate.parse(logicalToday()).plusDays(days).toString()

    fun nowMillis(): Long = System.currentTimeMillis()

    /** 逻辑日当天的 04:00（本地时区）时间戳，例如「猫猫提醒今日已用」的统计起点。 */
    fun startOfLogicalDayMillis(): Long {
        val now = LocalDateTime.now()
        return logicalDateOf(now)
            .atTime(DAY_START_HOUR, 0)
            .atZone(ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli()
    }

    /** 把毫秒时间戳换算成其所属逻辑日的 YYYY-MM-DD（与 Rust logic_date_from_millis 同口径）。 */
    fun logicalDateOfMillis(ms: Long): String =
        java.time.Instant.ofEpochMilli(ms)
            .atZone(ZoneId.systemDefault())
            .toLocalDateTime()
            .let { logicalDateOf(it).toString() }

    fun isPast(date: String): Boolean = runCatching {
        LocalDate.parse(date, FMT).isBefore(logicalTodayDate())
    }.getOrDefault(false)

    fun isToday(date: String): Boolean = date == logicalToday()
}
