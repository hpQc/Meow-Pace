package com.infinite.progress.data.pomodoro

import com.infinite.progress.ui.screen.pomodoro.PomodoroCycle
import com.infinite.progress.ui.screen.pomodoro.PomodoroInterruption
import com.infinite.progress.ui.screen.pomodoro.PomodoroPhase
import com.infinite.progress.ui.screen.pomodoro.PomodoroRecord
import com.infinite.progress.ui.screen.pomodoro.PomodoroResult
import com.infinite.progress.ui.screen.pomodoro.PomodoroSession
import com.infinite.progress.ui.screen.pomodoro.PomodoroSplit
import com.infinite.progress.ui.screen.pomodoro.PomodoroSplitPart
import com.infinite.progress.ui.screen.pomodoro.PomodoroStatus
import kotlinx.serialization.Serializable

/**
 * 持久化模型（DTO）。
 * 与 [com.infinite.progress.ui.screen.pomodoro.PomodoroTimer] 的逻辑模型分开：
 * 逻辑层不带序列化注解，坏数据在这里被容忍（未知枚举值回退到默认），不会让页面崩。
 */

@Serializable
data class StoredInterruption(
    val startedAt: Long,
    val endedAt: Long? = null,
    val reason: String? = null,
    val note: String? = null,
    val resolution: String? = null,
)

@Serializable
data class StoredSession(
    val id: String,
    val phase: String,
    val status: String,
    val durationMs: Long,
    /** 墙钟毫秒：仅历史记录时间戳，不参与倒计时。 */
    val createdAt: Long,
    val taskId: String? = null,
    val taskTitle: String? = null,
    /** 墙钟毫秒：本次阶段首次开始时刻（记录 startedAt 用）。 */
    val startedAt: Long? = null,
    /** 单调钟毫秒（elapsedRealtime）：当前运行段结束点。重启后可能失真，读取时校验。 */
    val endsAtElapsed: Long? = null,
    /** 单调钟毫秒：暂停时刻（展示用）。 */
    val pausedAt: Long? = null,
    /** 单调钟毫秒：当前运行段起点，用于识别设备重启导致的时钟回退。 */
    val segmentStartedElapsed: Long? = null,
    val accumulatedMs: Long = 0L,
    val interruptions: List<StoredInterruption> = emptyList(),
)

@Serializable
data class StoredRecord(
    val id: String,
    val phase: String,
    val result: String,
    val startedAt: Long,
    val endedAt: Long,
    val plannedMs: Long,
    val effectiveMs: Long,
    val createdAt: Long,
    val taskId: String? = null,
    val taskTitle: String? = null,
    val interruptions: List<StoredInterruption> = emptyList(),
)

@Serializable
data class StoredCycle(val completedInCycle: Int = 0, val totalCompleted: Int = 0)

/** 一份临时子任务的落盘形态。 */
@Serializable
data class StoredSplitPart(
    val index: Int,
    val note: String = "",
    val done: Boolean = false,
)

/** 一次拆分的落盘形态：原任务 id/标题 + 各份子任务。 */
@Serializable
data class StoredSplit(
    val taskId: String,
    val taskTitle: String,
    val parts: List<StoredSplitPart> = emptyList(),
)

/** 整个番茄钟的落盘状态：当前会话 + 轮次 + 历史记录 + 本次拆分的临时子任务。 */
@Serializable
data class PomodoroState(
    val version: Int = 1,
    val session: StoredSession? = null,
    val cycle: StoredCycle = StoredCycle(),
    val records: List<StoredRecord> = emptyList(),
    /** 拆分只存在于番茄钟内部，不进全局任务列表；重启从这里恢复。 */
    val split: StoredSplit? = null,
    /**
     * 当前轮次所属的「逻辑日」编号（以当地 04:00 为日界，见 PomodoroTimer.cycleEpochDay）。
     * 0 表示旧版本/首次运行尚未记录，加载时以当时时刻作为基准、不做回溯清零。
     */
    val cycleResetDay: Long = 0L,
)

private fun phaseOf(raw: String?): PomodoroPhase =
    PomodoroPhase.entries.firstOrNull { it.name == raw } ?: PomodoroPhase.FOCUS

private fun statusOf(raw: String?): PomodoroStatus =
    PomodoroStatus.entries.firstOrNull { it.name == raw } ?: PomodoroStatus.IDLE

private fun resultOf(raw: String?): PomodoroResult =
    PomodoroResult.entries.firstOrNull { it.name == raw } ?: PomodoroResult.STOPPED

fun PomodoroInterruption.toStored() = StoredInterruption(
    startedAt = startedAt,
    endedAt = endedAt,
    reason = reason,
    note = note,
    resolution = resolution,
)

fun StoredInterruption.toModel() = PomodoroInterruption(
    startedAt = startedAt,
    endedAt = endedAt,
    reason = reason,
    note = note,
    resolution = resolution,
)

fun PomodoroSession.toStored() = StoredSession(
    id = id,
    phase = phase.name,
    status = status.name,
    durationMs = durationMs,
    createdAt = createdAt,
    taskId = taskId,
    taskTitle = taskTitle,
    startedAt = startedAt,
    endsAtElapsed = endsAt,
    pausedAt = pausedAt,
    segmentStartedElapsed = segmentStartedAt,
    accumulatedMs = accumulatedMs,
    interruptions = interruptions.map { it.toStored() },
)

fun StoredSession.toModel() = PomodoroSession(
    id = id,
    phase = phaseOf(phase),
    durationMs = durationMs,
    createdAt = createdAt,
    status = statusOf(status),
    taskId = taskId,
    taskTitle = taskTitle,
    startedAt = startedAt,
    endsAt = endsAtElapsed,
    pausedAt = pausedAt,
    segmentStartedAt = segmentStartedElapsed,
    accumulatedMs = accumulatedMs,
    interruptions = interruptions.map { it.toModel() },
)

fun PomodoroRecord.toStored() = StoredRecord(
    id = id,
    phase = phase.name,
    result = result.name,
    startedAt = startedAt,
    endedAt = endedAt,
    plannedMs = plannedMs,
    effectiveMs = effectiveMs,
    createdAt = createdAt,
    taskId = taskId,
    taskTitle = taskTitle,
    interruptions = interruptions.map { it.toStored() },
)

fun StoredRecord.toModel() = PomodoroRecord(
    id = id,
    phase = phaseOf(phase),
    result = resultOf(result),
    startedAt = startedAt,
    endedAt = endedAt,
    plannedMs = plannedMs,
    effectiveMs = effectiveMs,
    createdAt = createdAt,
    taskId = taskId,
    taskTitle = taskTitle,
    interruptions = interruptions.map { it.toModel() },
)

fun PomodoroCycle.toStored() = StoredCycle(completedInCycle = completedInCycle, totalCompleted = totalCompleted)

fun StoredCycle.toModel() = PomodoroCycle(completedInCycle = completedInCycle, totalCompleted = totalCompleted)

fun PomodoroSplit.toStored() = StoredSplit(
    taskId = taskId,
    taskTitle = taskTitle,
    parts = parts.map { StoredSplitPart(it.index, it.note, it.done) },
)

fun StoredSplit.toModel() = PomodoroSplit(
    taskId = taskId,
    taskTitle = taskTitle,
    parts = parts.map { PomodoroSplitPart(it.index, it.note, it.done) },
)
