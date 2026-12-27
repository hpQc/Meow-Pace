package com.infinite.progress.util

import com.infinite.progress.data.model.HiddenCheckinLog
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

private val HIDDEN_CHECKIN_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd HH:mm")

/**
 * 「上次打卡」相对文案（纯函数，便于单测）：
 * 今天 / 昨天 / N 天前 / 尚未打卡；日期无法解析时原样返回。
 */
fun hiddenCheckinRelativeDay(date: String, today: String): String {
    val d = runCatching { LocalDate.parse(date) }.getOrNull() ?: return date
    val t = runCatching { LocalDate.parse(today) }.getOrNull() ?: return date
    val days = ChronoUnit.DAYS.between(d, t)
    return when {
        days <= 0 -> "今天"
        days == 1L -> "昨天"
        else -> "$days 天前"
    }
}

/** 时间戳 -> `MM-dd HH:mm`（本地时区）。 */
fun hiddenCheckinTimestampText(timestamp: Long): String =
    Instant.ofEpochMilli(timestamp).atZone(ZoneId.systemDefault()).toLocalDateTime().format(HIDDEN_CHECKIN_FMT)

/** 上次打卡完整文案，例：`今天 · 12-10 09:12` / `3 天前 · 12-07 08:30` / `尚未打卡`。 */
fun hiddenCheckinLastCheckinText(last: HiddenCheckinLog?, today: String): String {
    if (last == null) return "尚未打卡"
    return "${hiddenCheckinRelativeDay(last.date, today)} · ${hiddenCheckinTimestampText(last.timestamp)}"
}
