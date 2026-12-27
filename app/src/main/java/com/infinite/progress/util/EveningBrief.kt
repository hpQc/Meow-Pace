package com.infinite.progress.util

import com.infinite.progress.data.model.Task
import com.infinite.progress.data.model.TaskStatus

/**
 * 晚间任务提醒的统计结果（纯函数，便于单测）。
 *
 * 口径（与首页「今日待办」/ `stats_overview.planned_today` 对齐，但严格排除每日必做）：
 * - 今日未做：status == ACTIVE、`daily == false`，且今天「适用」的任务 ——
 *   单日任务 planDate == today；跨日（长期目标）planDate <= today <= planEndDate；
 *   每日必做（daily == true）**不算**「今日未做」（它每天循环，不是今晚要补的欠账）。
 * - 明日待办：status == ACTIVE、`daily == false`，且明天「适用」的任务；
 *   已经出现在「今日未做」里的任务不重复计入（避免同一任务被数两次）。
 */
data class EveningBriefStats(
    val todayUndone: List<Task> = emptyList(),
    val tomorrowTodo: List<Task> = emptyList(),
) {
    /** 折叠态数量摘要，例：`未做 3 项 · 明日 2 项`。 */
    val summary: String get() = "未做 ${todayUndone.size} 项 · 明日 ${tomorrowTodo.size} 项"
}

/** 任务在 date 这一天是否「适用」（单日 = 当天；跨日 = 区间覆盖）。 */
private fun appliesOn(t: Task, date: String): Boolean {
    val end = t.planEndDate
    return if (end == null) t.planDate == date else (t.planDate <= date && date <= end)
}

fun eveningBriefStats(tasks: List<Task>, today: String, tomorrow: String): EveningBriefStats {
    val active = tasks.filter { it.status == TaskStatus.ACTIVE && !it.daily }
    val todayUndone = active.filter { appliesOn(it, today) }
    val todayIds = todayUndone.mapTo(HashSet()) { it.id }
    val tomorrowTodo = active.filter { it.id !in todayIds && appliesOn(it, tomorrow) }
    return EveningBriefStats(todayUndone, tomorrowTodo)
}

/** 通知展开态的一段条目文字：最多 [max] 条，超出提示「…等共 N 项」。 */
fun eveningBriefLines(titles: List<String>, max: Int = 4): List<String> {
    if (titles.isEmpty()) return listOf("（无）")
    val head = titles.take(max)
    val out = head.toMutableList()
    if (titles.size > max) out.add("…等共 ${titles.size} 项")
    return out
}
