package com.infinite.progress.ui.screen.tasks

import com.infinite.progress.util.DateUtils
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** 一个日期快捷预设：显示标签（含 MM/dd）+ 对应 ISO 日期。 */
data class TaskDatePreset(val label: String, val date: String)

private val MMDD: DateTimeFormatter = DateTimeFormatter.ofPattern("MM/dd")

/**
 * 开始日期快捷预设行（纯函数，基准日必须是逻辑今天 `DateUtils.logicalTodayDate()`）：
 * 今天 / 明天 / 后天，标签里带 MM/dd 方便深夜确认。
 */
fun taskDatePresets(today: LocalDate): List<TaskDatePreset> = listOf(
    TaskDatePreset("今天（${today.format(MMDD)}）", today.toString()),
    TaskDatePreset("明天（${today.plusDays(1).format(MMDD)}）", today.plusDays(1).toString()),
    TaskDatePreset("后天（${today.plusDays(2).format(MMDD)}）", today.plusDays(2).toString()),
)

/**
 * 深夜提示：00:00–03:59 仍属昨天（04:00 日切），提醒用户「逻辑今天」是哪天，防止误填。
 * 其他时段返回 null。
 */
fun taskDateLogicalHint(now: LocalDateTime): String? {
    if (now.hour >= DateUtils.DAY_START_HOUR) return null
    val logical = now.toLocalDate().minusDays(1)
    return "当前按 04:00 日切，逻辑今天为 ${logical.format(MMDD)}"
}
