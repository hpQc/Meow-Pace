package com.infinite.progress.data.model

import kotlinx.serialization.Serializable

/** 权威数据模型，对齐 docs/…/01-数据模型契约.md 与 Rust serde（camelCase）。 */

@Serializable
enum class TaskStatus { ACTIVE, COMPLETED, ARCHIVED, ABANDONED }

@Serializable
enum class Priority { LOW, MEDIUM, HIGH, URGENT }

@Serializable
enum class LogAction { CREATE, COMPLETE, POSTPONE, ABANDON, RESTORE, ARCHIVE, UNARCHIVE, DELETE }

@Serializable
data class Task(
    val id: String,
    val title: String,
    val note: String = "",
    val priority: Priority = Priority.MEDIUM,
    val planDate: String,
    val dueAt: Long? = null,
    val createdAt: Long,
    val status: TaskStatus = TaskStatus.ACTIVE,
    val completedAt: Long? = null,
    val archivedAt: Long? = null,
    val abandonedAt: Long? = null,
    val tags: List<String> = emptyList(),
    val linkedPrevId: String? = null,
    /** 「每日必做」：true 则每天自动出现，无需每日新建。 */
    val daily: Boolean = false,
    /** 最近一次每日任务的打卡日；每日任务用它判定今天是否已完成。 */
    val lastDoneDate: String? = null,
    /** 长期目标结束日：有值=跨天区间任务(planDate~planEndDate)，无值=单日打卡任务。 */
    val planEndDate: String? = null,
    /** 手动排序序号（长期目标 / 今天打卡各自从 0 递增，也决定首页显示顺序）。 */
    val sort: Long = 0,
)

@Serializable
data class TaskLog(
    val id: String,
    val taskId: String,
    val action: LogAction,
    val at: Long,
    val fromDate: String? = null,
    val toDate: String? = null,
)

@Serializable
data class CheckIn(
    val id: String,
    val taskId: String,
    val date: String,
    val at: Long,
)

@Serializable
data class DayActivity(val date: String, val count: Int, val level: Int)

/** 运动打卡动作（仰卧起坐 / 平板支撑 / 深蹲…），可增删改。 */
@Serializable
data class Exercise(
    val id: String,
    val name: String,
    /** 每组个数（平板支撑这类按时长的动作填 1）。 */
    val reps: Int = 10,
    /** 每天计划组数。 */
    val sets: Int = 3,
    /** 组间休息秒数。 */
    val restSec: Int = 60,
    /** 每组时长（秒）：自动训练计时器按它倒计时。 */
    val workSec: Int = 45,
    /** 隔天做：昨天已完成则今天算"完成/休息"，只算完成今日项目，不计入累计组数/次数。 */
    val everyOtherDay: Boolean = false,
    val sort: Int = 0,
    val createdAt: Long = 0L,
)

/** 一次「完成一组」的记录。 */
@Serializable
data class WorkoutEntry(
    val id: String,
    val exerciseId: String,
    val reps: Int,
    val at: Long,
)

@Serializable
data class WorkoutSummary(
    val totalSets: Int = 0,
    val totalReps: Int = 0,
    val totalDays: Int = 0,
    val firstDate: String? = null,
    val todaySets: Int = 0,
)

/** 明日 TOP5 事件：今天定下，到期自动转成普通任务。 */
@Serializable
data class Top5Event(
    val slot: Int,
    val title: String = "",
    val taskId: String? = null,
)

/** 按周递进的训练计划：第 N 周做 sets 组、每组 reps 个。 */
@Serializable
data class ExercisePlan(
    val exerciseId: String,
    val week: Int,
    val sets: Int = 1,
    val reps: Int = 10,
)

/** 一次抽签记录（单抽或十连里的一张）。 */
@Serializable
data class OmikujiDraw(
    val id: String,
    val at: Long,
    /** 大吉 / 中吉 / 小吉 / 吉 / 凶 / 大凶 */
    val level: String,
    val message: String,
    /** 事业 / 学业 / 健康 / 人际 / 财运 / 爱情 */
    val kind: String,
    /** 0 = 单抽，1 = 十连 */
    val batch: Int = 0,
    /** 签筒里的第几番（1..=64） */
    val stickNo: Int = 0,
    /** 8 类运势，JSON 数组字符串：[{"name":"事业","text":"顺遂"}, ...] */
    val aspects: String = "",
)

/** 一个统计块（打卡/练习/运动通用）。 */
@Serializable
data class RangeBlock(
    val days: Int = 0,
    val count: Int = 0,
    val total: Long = 0,
    val avgPerDay: Double = 0.0,
    val longestStreak: Int = 0,
    val bestDay: Long = 0,
)

/** 任意区间汇总（贴片卡片 / 数据页 / 练习汇总共用）。 */
@Serializable
data class RangeStats(
    val from: String = "",
    val to: String = "",
    val checkin: RangeBlock = RangeBlock(),
    val practice: RangeBlock = RangeBlock(),
    val workout: RangeBlock = RangeBlock(),
    val tasksCompleted: Int = 0,
)

/** 「数据」页只读统计。 */
@Serializable
data class DataStats(
    val tasks: Int = 0,
    val activeTasks: Int = 0,
    val completedTasks: Int = 0,
    val archivedTasks: Int = 0,
    val checkins: Int = 0,
    val taskLogs: Int = 0,
    val practiceDays: Int = 0,
    val exercises: Int = 0,
    val workoutLogs: Int = 0,
    val top5: Int = 0,
    val plans: Int = 0,
    val omikuji: Int = 0,
)

@Serializable
data class DailyTally(
    val expected: Int = 0,
    val overdue: Int = 0,
    val completed: Int = 0,
)

/** 单个原始每日任务的逐任务统计（Rust v14 起用；completed = expected - overdue 反推）。 */
@Serializable
data class DailyTaskTally(
    val taskId: String = "",
    val expected: Int = 0,
    val overdue: Int = 0,
    val completed: Int = 0,
)

/** 数据页「每日任务 · 补签/编辑」：某一天是否已打卡。 */
@Serializable
data class DailyTaskDay(
    val date: String = "",
    val done: Boolean = false,
)

/** 数据页「每日任务 · 补签/编辑」：单个每日任务的可调整日期与统计。 */
@Serializable
data class DailyTaskEditInfo(
    val taskId: String = "",
    val title: String = "",
    val startDate: String = "",
    val settledThrough: String = "",
    val expected: Int = 0,
    val overdue: Int = 0,
    val completed: Int = 0,
    val days: List<DailyTaskDay> = emptyList(),
)

/** 日记条目（schema v19，Rust diary_entry）：date 为逻辑日 YYYY-MM-DD。 */
@Serializable
data class DiaryEntry(
    val id: String = "",
    val date: String = "",
    val title: String = "",
    val content: String = "",
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
)

/** 隐藏打卡项目（schema v19，Rust hidden_checkin_item）。 */
@Serializable
data class HiddenCheckinItem(
    val id: String = "",
    val title: String = "",
    val note: String = "",
    val sort: Int = 0,
    val createdAt: Long = 0L,
    val archived: Boolean = false,
)

/** 隐藏打卡记录（schema v19，Rust hidden_checkin_log）：date 为逻辑日，timestamp 为实际/补签时间戳。 */
@Serializable
data class HiddenCheckinLog(
    val id: String = "",
    val itemId: String = "",
    val date: String = "",
    val timestamp: Long = 0L,
    val note: String = "",
)

/** 番茄钟区间聚合（Rust v16 按天表，记录被裁剪后长期统计仍保留）。 */
@Serializable
data class PomodoroTaskShare(
    val label: String = "",
    val focusMs: Long = 0L,
    val focusCount: Int = 0,
)

@Serializable
data class PomodoroAgg(
    val focusCount: Int = 0,
    val focusMs: Long = 0L,
    val attempts: Int = 0,
    val interrupted: Int = 0,
    val interruptionCount: Int = 0,
    val days: Int = 0,
    val tasks: List<PomodoroTaskShare> = emptyList(),
) {
    val completionRate: Float get() = if (attempts == 0) 0f else focusCount.toFloat() / attempts
}

@Serializable
data class StatsOverview(    val todayCompleted: Int = 0,
    val monthActiveDays: Int = 0,
    val streak: Int = 0,
    val totalTasks: Int = 0,
    val completedTasks: Int = 0,
    val activeTasks: Int = 0,
    val plannedToday: Int = 0,
    val completionRate: Double = 0.0,
)

@Serializable
data class Page<T>(
    val items: List<T> = emptyList(),
    val total: Int = 0,
    val hasMore: Boolean = false,
)

@Serializable
data class TaskQuery(
    val statuses: List<TaskStatus>? = null,
    val planDateEq: String? = null,
    val planDateFrom: String? = null,
    val planDateTo: String? = null,
    val keyword: String? = null,
    val limit: Int? = null,
    val offset: Int? = null,
    /** 同时匹配 planDate 落在该区间的任务（用于"按日期区间"查看）。 */
    val rangeFrom: String? = null,
    val rangeTo: String? = null,
    /** 仅每日必做任务。 */
    val dailyOnly: Boolean? = null,
)
