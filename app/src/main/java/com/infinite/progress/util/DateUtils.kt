package com.infinite.progress.util

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

object DateUtils {
    private val FMT: DateTimeFormatter = DateTimeFormatter.ISO_LOCAL_DATE

    fun today(): String = LocalDate.now().toString()

    /** 以凌晨 4 点为界的一天：4 点前仍算「昨天」，明日 TOP5 到次日 4 点才转换。 */
    fun logicalToday(): String {
        val now = LocalDateTime.now()
        val d = if (now.hour < 4) now.toLocalDate().minusDays(1) else now.toLocalDate()
        return d.toString()
    }

    fun tomorrow(): String = LocalDate.parse(logicalToday()).plusDays(1).toString()

    /** 日历意义上的昨天（与 today() 对齐）。 */
    fun yesterday(): String = LocalDate.now().minusDays(1).toString()

    fun nowMillis(): Long = System.currentTimeMillis()

    fun isPast(date: String): Boolean = runCatching {
        LocalDate.parse(date, FMT).isBefore(LocalDate.now())
    }.getOrDefault(false)

    fun isToday(date: String): Boolean = date == today()
}
