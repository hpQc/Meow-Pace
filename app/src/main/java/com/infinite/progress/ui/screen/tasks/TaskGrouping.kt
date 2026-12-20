package com.infinite.progress.ui.screen.tasks

import com.infinite.progress.data.model.Task
import com.infinite.progress.data.model.TaskStatus

/**
 * 「打卡与待办」的分组规则（纯函数，便于单测）：
 * - 长期目标：进行中、且设了结束日（planEndDate≠null）的跨天任务；
 * - 每日必做：今天待做的进「今天打卡」主区（和单日任务一起打卡）；
 *   底部「每日任务」分类是**全部每日必做**的固定总览（做没做都列出）；
 *   今天已完成的每日必做并入「已完成」，从「今天打卡」移除，修掉完成动效后的空白行；
 * - 打卡区：进行中、非每日的单日任务，按今天拆成 今天 / 逾期 / 未来。
 */
data class ActiveGroups(
    val longTerm: List<Task>,
    /** 每日必做总览：全部每日必做（含今天已完成的），给底部「每日任务」分类。 */
    val daily: List<Task>,
    val today: List<Task>,
    val overdue: List<Task>,
    val future: List<Task>,
    /** 每日必做：今天已完成（并入「已完成」展示）。 */
    val dailyDone: List<Task>,
)

fun groupActiveTasks(all: List<Task>, today: String): ActiveGroups {
    val active = all.filter { it.status == TaskStatus.ACTIVE }
    // 手动顺序：sort 升序（未排序时 sort=0，退回按创建时间倒序，保持原来的直觉）
    val manualOrder = compareBy<Task> { it.sort }.thenByDescending { it.createdAt }
    // 每日必做：只有「开始日 <= 今天」的才进入今日视图。开始日设成明天的每日任务不该提前跑到今天打卡里。
    val dailyStarted = active.filter { it.daily && it.planDate <= today }
    val dailyAll = dailyStarted.sortedWith(manualOrder)
    val dailyPending = dailyStarted.filter { it.lastDoneDate != today }
    val dailyDone = active.filter { it.daily && it.lastDoneDate == today }.sortedWith(manualOrder)
    val longTerm = active
        .filter { it.planEndDate != null && !it.daily }
        .sortedWith(manualOrder)
    // 单日区只看非每日任务；每日必做（未完成）并入「今天打卡」主区一起打卡。
    val single = active.filter { it.planEndDate == null && !it.daily }
    // 还没开始的每日任务（开始日在未来）放进「未来」，不塞进今天。
    val futureDaily = active.filter { it.daily && it.planDate > today }
    return ActiveGroups(
        longTerm = longTerm,
        daily = dailyAll,
        today = (single.filter { it.planDate == today } + dailyPending).sortedWith(manualOrder),
        overdue = single.filter { it.planDate < today }.sortedBy { it.planDate },
        future = (single.filter { it.planDate > today } + futureDaily).sortedBy { it.planDate },
        dailyDone = dailyDone,
    )
}

/** 改时间的落库口径：起=止视为单日（结束日 null），否则为区间（结束日=end）。 */
fun resolveTimeRange(start: String, end: String): Pair<String, String?> =
    start to if (start == end) null else end

/** 「按日期查找」的一个日期分组：同一天的任务放一组，日期倒序（最新的日期在最上面）。 */
data class DateTaskGroup(val date: String, val tasks: List<Task>)

/**
 * 按计划日期分组（纯函数，便于单测）：日期倒序；组内沿用页面手动顺序
 * （sort 升序，未排序时按创建时间倒序）。任务多时靠日期分组快速定位，不依赖关键字搜索。
 */
fun groupTasksByDate(tasks: List<Task>): List<DateTaskGroup> {
    val order = compareBy<Task> { it.sort }.thenByDescending { it.createdAt }
    return tasks.groupBy { it.planDate }
        .entries
        .sortedByDescending { it.key }
        .map { (date, list) -> DateTaskGroup(date, list.sortedWith(order)) }
}

/**
 * 日期速查候选：今天 / 昨天 / 近 7 天 / 本月 / 今年 / 去年（都用逻辑日 04:00 日切算出的 today）。
 * 返回（显示的短标签, from, to）；「全部」单独走 rangeAll 开关，避免魔术字符串。
 */
fun dateQuickRanges(today: String): List<Triple<String, String, String>> {
    val d = runCatching { java.time.LocalDate.parse(today) }.getOrNull() ?: return emptyList()
    val yesterday = d.minusDays(1).toString()
    val weekFrom = d.minusDays(6).toString()
    val monthFrom = d.withDayOfMonth(1).toString()
    val monthTo = d.withDayOfMonth(d.lengthOfMonth()).toString()
    val yearFrom = d.withDayOfYear(1).toString()
    val yearTo = d.withMonth(12).withDayOfMonth(31).toString()
    val lastYear = d.minusYears(1)
    val lastYearFrom = lastYear.withDayOfYear(1).toString()
    val lastYearTo = lastYear.withMonth(12).withDayOfMonth(31).toString()
    return listOf(
        Triple("今天", today, today),
        Triple("昨天", yesterday, yesterday),
        Triple("近 7 天", weekFrom, today),
        Triple("本月", monthFrom, monthTo),
        Triple("今年", yearFrom, yearTo),
        Triple("去年", lastYearFrom, lastYearTo),
    )
}
