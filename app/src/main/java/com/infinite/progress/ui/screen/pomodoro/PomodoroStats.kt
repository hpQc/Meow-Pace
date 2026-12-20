package com.infinite.progress.ui.screen.pomodoro

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * 统计口径（纯函数，可单测）。全站只用这一套，避免"今日数字"和"历史记录"对不上：
 *  - 完成番茄数 = FOCUS 且 COMPLETED 的记录条数
 *  - 有效专注时长 = FOCUS 且 COMPLETED 记录的 effectiveMs 之和（与完成次数同口径；
 *    跳过/主动结束的专注不算时长，暂停/打断在结算时已排除）
 *  - 休息、跳过、主动结束都不算完成番茄，也不计入专注分钟
 *  - 记录按**阶段开始日期**归属，跨午夜不会劈成两天
 *  - 日期口径统一为当地 04:00 逻辑日（与 PomodoroTimer.cycleEpochDay 一致）：
 *    「第 n/m 轮」「今日专注」「连续天数 streak」「本周/本月」都在 04:00 切换
 */
object PomodoroStats {

    data class Day(
        val focusCount: Int = 0,
        val focusMs: Long = 0,
        val attempts: Int = 0,
        val interrupted: Int = 0,
    ) {
        val completionRate: Float get() = if (attempts == 0) 0f else focusCount.toFloat() / attempts
    }

    /** 逻辑日：当地 04:00 为一天起点（03:59 仍算前一天），与 [PomodoroTimer.cycleEpochDay] 对齐。 */
    fun dateOf(ms: Long, zone: ZoneId = ZoneId.systemDefault()): LocalDate =
        Instant.ofEpochMilli(ms).atZone(zone).minusHours(4).toLocalDate()

    fun focusRecords(records: List<PomodoroRecord>): List<PomodoroRecord> =
        records.filter { it.phase == PomodoroPhase.FOCUS }

    /** 某一天的汇总。专注分钟只累计已完成的 FOCUS，与完成次数保持同一口径。 */
    fun forDate(records: List<PomodoroRecord>, date: LocalDate, zone: ZoneId = ZoneId.systemDefault()): Day {
        var count = 0
        var ms = 0L
        var attempts = 0
        var interrupted = 0
        for (record in focusRecords(records)) {
            if (dateOf(record.startedAt, zone) != date) continue
            attempts += 1
            if (record.result == PomodoroResult.COMPLETED) {
                count += 1
                ms += record.effectiveMs
            }
            if (record.interruptionCount > 0) interrupted += 1
        }
        return Day(count, ms, attempts, interrupted)
    }

    fun today(records: List<PomodoroRecord>, now: Long, zone: ZoneId = ZoneId.systemDefault()): Day =
        forDate(records, dateOf(now, zone), zone)

    /**
     * 连续完成天数：从今天（今天还没有完成则从昨天）往前，连续有 ≥1 次 FOCUS COMPLETED 的天数。
     * 只有"完成"的专注算数，跳过/主动结束不算；中间断一天就停。
     */
    fun streak(records: List<PomodoroRecord>, now: Long, zone: ZoneId = ZoneId.systemDefault()): Int {
        val completedDays = focusRecords(records)
            .filter { it.result == PomodoroResult.COMPLETED }
            .mapTo(HashSet()) { dateOf(it.startedAt, zone) }
        var day = dateOf(now, zone)
        if (day !in completedDays) day = day.minusDays(1)
        var count = 0
        while (day in completedDays) {
            count += 1
            day = day.minusDays(1)
        }
        return count
    }

    /** 近 [days] 天的每日完成数（用于日历热力格），最早的在前。 */
    fun lastDays(
        records: List<PomodoroRecord>,
        days: Int,
        now: Long,
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<Pair<LocalDate, Day>> {
        val end = dateOf(now, zone)
        return (days - 1 downTo 0).map { offset ->
            val date = end.minusDays(offset.toLong())
            date to forDate(records, date, zone)
        }
    }

    /** 统计周期（记录页筛选 / 统计页切换）。 */
    enum class Period(val label: String) { TODAY("今日"), WEEK("本周"), MONTH("本月"), ALL("全部") }

    /** 一段区间内的汇总口径，与 [forDate] 一致：只有完成的 FOCUS 计入番茄数和专注分钟。 */
    data class Summary(
        val focusCount: Int = 0,
        val focusMs: Long = 0L,
        val attempts: Int = 0,
        val interrupted: Int = 0,
        val interruptionCount: Int = 0,
    ) {
        val completionRate: Float get() = if (attempts == 0) 0f else focusCount.toFloat() / attempts
    }

    /** 按任务的专注投入（用于统计页的时间去向）。 */
    data class TaskShare(val label: String, val focusMs: Long, val focusCount: Int)

    /** [period] 对应的半开区间 [起, 止)。ALL 用最小/最大日期占位。 */
    fun rangeOf(
        period: Period,
        now: Long,
        zone: ZoneId = ZoneId.systemDefault(),
    ): Pair<LocalDate, LocalDate> {
        val today = dateOf(now, zone)
        return when (period) {
            Period.TODAY -> today to today.plusDays(1)
            Period.WEEK -> {
                val monday = today.with(java.time.temporal.TemporalAdjusters.previousOrSame(java.time.DayOfWeek.MONDAY))
                monday to monday.plusWeeks(1)
            }
            Period.MONTH -> {
                val first = today.withDayOfMonth(1)
                first to first.plusMonths(1)
            }
            Period.ALL -> LocalDate.MIN to LocalDate.MAX
        }
    }

    private fun inRange(date: LocalDate, range: Pair<LocalDate, LocalDate>): Boolean =
        !date.isBefore(range.first) && date.isBefore(range.second)

    /** 过滤出 [period] 内的记录（记录页列表用；保留全部阶段，含休息）。 */
    fun inPeriod(
        records: List<PomodoroRecord>,
        period: Period,
        now: Long,
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<PomodoroRecord> {
        if (period == Period.ALL) return records
        val range = rangeOf(period, now, zone)
        return records.filter { inRange(dateOf(it.startedAt, zone), range) }
    }

    fun summarize(
        records: List<PomodoroRecord>,
        period: Period,
        now: Long,
        zone: ZoneId = ZoneId.systemDefault(),
    ): Summary {
        val range = rangeOf(period, now, zone)
        var count = 0
        var ms = 0L
        var attempts = 0
        var interrupted = 0
        var interruptionCount = 0
        for (record in focusRecords(records)) {
            if (period != Period.ALL && !inRange(dateOf(record.startedAt, zone), range)) continue
            attempts += 1
            if (record.result == PomodoroResult.COMPLETED) {
                count += 1
                ms += record.effectiveMs
            }
            if (record.interruptionCount > 0) interrupted += 1
            interruptionCount += record.interruptionCount
        }
        return Summary(count, ms, attempts, interrupted, interruptionCount)
    }

    fun byTask(
        records: List<PomodoroRecord>,
        period: Period,
        now: Long,
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<TaskShare> {
        val range = rangeOf(period, now, zone)
        val groups = LinkedHashMap<String, TaskShare>()
        for (record in focusRecords(records)) {
            if (period != Period.ALL && !inRange(dateOf(record.startedAt, zone), range)) continue
            val key = record.taskId ?: "__free__"
            val prev = groups[key]
            val addMs = if (record.result == PomodoroResult.COMPLETED) record.effectiveMs else 0L
            val addCount = if (record.result == PomodoroResult.COMPLETED) 1 else 0
            groups[key] = if (prev == null) {
                TaskShare(record.taskTitle ?: "自由专注", addMs, addCount)
            } else {
                prev.copy(focusMs = prev.focusMs + addMs, focusCount = prev.focusCount + addCount)
            }
        }
        return groups.values.sortedByDescending { it.focusMs }
    }

    fun clockOf(ms: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        java.time.format.DateTimeFormatter.ofPattern("HH:mm")
            .format(Instant.ofEpochMilli(ms).atZone(zone))

    fun dayLabel(ms: Long, zone: ZoneId = ZoneId.systemDefault()): String {
        val d = dateOf(ms, zone)
        return "${d.monthValue}月${d.dayOfMonth}日"
    }
}
