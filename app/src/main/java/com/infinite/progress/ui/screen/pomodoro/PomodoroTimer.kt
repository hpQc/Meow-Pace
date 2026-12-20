package com.infinite.progress.ui.screen.pomodoro

import java.time.Instant
import java.time.ZoneId

/**
 * 番茄钟计时状态机（纯 Kotlin，无 Android 依赖，可直接 JVM 单测）。
 *
 * 计时可信的来源是时间戳而不是"每秒减一"的变量：
 *   RUNNING → remaining = endsAt - now
 *   PAUSED  → remaining = durationMs - accumulatedMs
 * 每次进入阶段都新建会话，历史记录主键 = 会话 id，所以"同一阶段只结算一次"由主键唯一性保证。
 */

/** 阶段类型（第一版需求 5.1）。 */
enum class PomodoroPhase { FOCUS, SHORT_BREAK, LONG_BREAK }

/** 会话状态。COMPLETED/STOPPED/SKIPPED 是结算结果，不作为会话状态。 */
enum class PomodoroStatus { IDLE, RUNNING, PAUSED }

/** 结算结果。 */
enum class PomodoroResult { COMPLETED, STOPPED, SKIPPED }

private const val MINUTE_MS = 60_000L

/** 番茄轮次的每日重置时刻：当地 04:00。以「04:00 作为一天起点」划分逻辑日。 */
private const val CYCLE_RESET_HOUR = 4L

/** 计时配置；越界值在 [normalized] 里夹到合法范围（对齐第一版 4.3 的设置表）。 */
data class PomodoroConfig(
    val focusMinutes: Int = 25,
    val shortBreakMinutes: Int = 5,
    val longBreakMinutes: Int = 15,
    val longBreakInterval: Int = 4,
    /** 阶段自然结束后是否自动开始下一阶段（设置项 pomodoroAutoStartNext）。 */
    val autoStartNext: Boolean = false,
) {
    fun normalized(): PomodoroConfig = PomodoroConfig(
        focusMinutes = focusMinutes.coerceIn(1, 180),
        shortBreakMinutes = shortBreakMinutes.coerceIn(1, 60),
        longBreakMinutes = longBreakMinutes.coerceIn(1, 120),
        longBreakInterval = longBreakInterval.coerceIn(2, 12),
        autoStartNext = autoStartNext,
    )

    fun durationMs(phase: PomodoroPhase): Long = MINUTE_MS * when (phase) {
        PomodoroPhase.FOCUS -> focusMinutes.coerceIn(1, 180)
        PomodoroPhase.SHORT_BREAK -> shortBreakMinutes.coerceIn(1, 60)
        PomodoroPhase.LONG_BREAK -> longBreakMinutes.coerceIn(1, 120)
    }
}

/** 一次打断。reason/note 由用户填，resolution 记录它最后怎么处理的。 */
data class PomodoroInterruption(
    val startedAt: Long,
    val endedAt: Long? = null,
    val reason: String? = null,
    val note: String? = null,
    val resolution: String? = null,
)

/**
 * 当前会话。taskTitle 是快照：任务被删掉后历史记录仍然可读。
 *
 * 时间字段分两个时钟域，不要混用：
 *  - createdAt / startedAt 是**墙钟**毫秒，只用于历史记录时间戳与展示（记录按开始日期归属）。
 *  - endsAt / pausedAt / segmentStartedAt 是**单调钟**（SystemClock.elapsedRealtime）毫秒，
 *    只用于倒计时数学（remaining/elapsed）。改系统时间不会影响它们。
 */
data class PomodoroSession(
    val id: String,
    val phase: PomodoroPhase,
    val durationMs: Long,
    val createdAt: Long,
    val status: PomodoroStatus = PomodoroStatus.IDLE,
    val taskId: String? = null,
    val taskTitle: String? = null,
    val startedAt: Long? = null,
    val endsAt: Long? = null,
    val pausedAt: Long? = null,
    val segmentStartedAt: Long? = null,
    val accumulatedMs: Long = 0L,
    val interruptions: List<PomodoroInterruption> = emptyList(),
)

/** 轮次：完成数与历史累计分开保存，长休息只清前者。 */
data class PomodoroCycle(val completedInCycle: Int = 0, val totalCompleted: Int = 0)

/**
 * 番茄钟内部的临时子任务（拆分）一份。**不落全局任务列表**，只随番茄钟状态存盘。
 * index 从 1 起，note 是"这份要做什么"的一句话备注，done 表示已做完。
 */
data class PomodoroSplitPart(
    val index: Int,
    val note: String = "",
    val done: Boolean = false,
)

/**
 * 对当前专注任务的一次拆分：原任务拆成 [parts] 份临时子任务。
 * 关联的是 [taskId] 那条原任务；只有全部完成才允许把原任务标完成。
 */
data class PomodoroSplit(
    val taskId: String,
    val taskTitle: String,
    val parts: List<PomodoroSplitPart> = emptyList(),
) {
    /** 当前应专注的那一份 = 第一个未完成的；全部完成则为 null。 */
    val currentPart: PomodoroSplitPart? get() = parts.firstOrNull { !it.done }

    val allDone: Boolean get() = parts.isNotEmpty() && parts.all { it.done }
}

/** 历史记录一条 = 一个结算过的阶段。 */
data class PomodoroRecord(
    val id: String,
    val phase: PomodoroPhase,
    val result: PomodoroResult,
    val startedAt: Long,
    val endedAt: Long,
    val plannedMs: Long,
    val effectiveMs: Long,
    val createdAt: Long,
    val taskId: String? = null,
    val taskTitle: String? = null,
    val interruptions: List<PomodoroInterruption> = emptyList(),
) {
    val interruptionCount: Int get() = interruptions.size

    val interruptionMs: Long
        // 打断起止点与 endedAt 分属单调钟/墙钟两个时钟域：未结束的打断不能回退用墙钟 endedAt，
        // 否则会算出巨大甚至负的时长。未闭合按 0 时长计，并逐项 clamp 到非负。
        get() = interruptions.sumOf { it ->
            val end = it.endedAt ?: it.startedAt
            (end - it.startedAt).coerceAtLeast(0L)
        }
}

/** 结算产出：新会话 + 记录（记录是否落库由调用方决定，重复 id 会被仓库挡住）。 */
data class PomodoroSettle(
    val session: PomodoroSession,
    val record: PomodoroRecord,
)

/** 阶段推进产出。 */
data class PomodoroAdvance(
    val cycle: PomodoroCycle,
    val nextPhase: PomodoroPhase,
)

/** 界面上"第 n / m 轮"。 */
data class PomodoroPosition(val position: Int, val interval: Int, val completed: Int)

object PomodoroTimer {

    /**
     * 计算墙钟时刻 [wallMs] 所属的「逻辑日」编号：以当地 [CYCLE_RESET_HOUR]（04:00）作为一天的分界。
     * 例如 03:59 仍属于前一天，04:00 起进入新的一天。用它比较两次采样即可安全识别跨日边界，
     * 纯函数、可单测；默认使用设备时区（[zone] 仅测试时显式传入以避免环境差异）。
     */
    fun cycleEpochDay(wallMs: Long, zone: ZoneId = ZoneId.systemDefault()): Long =
        Instant.ofEpochMilli(wallMs)
            .atZone(zone)
            .minusHours(CYCLE_RESET_HOUR)
            .toLocalDate()
            .toEpochDay()

    fun newSession(
        id: String,
        phase: PomodoroPhase,
        config: PomodoroConfig,
        now: Long,
        taskId: String? = null,
        taskTitle: String? = null,
        wallNow: Long = now,
    ): PomodoroSession = PomodoroSession(
        id = id,
        phase = phase,
        durationMs = config.normalized().durationMs(phase),
        createdAt = wallNow,
        taskId = taskId,
        taskTitle = taskTitle,
    )

    /** 剩余时间；时钟回拨或前跳都不会给出负数或超过目标时长。 */
    fun remainingMs(session: PomodoroSession, now: Long): Long = when (session.status) {
        PomodoroStatus.RUNNING ->
            session.endsAt?.let { (it - now).coerceIn(0L, session.durationMs) } ?: session.durationMs
        PomodoroStatus.PAUSED -> (session.durationMs - session.accumulatedMs).coerceIn(0L, session.durationMs)
        PomodoroStatus.IDLE -> session.durationMs
    }

    /** 已投入时间（含暂停前累计）。 */
    fun elapsedMs(session: PomodoroSession, now: Long): Long = when (session.status) {
        PomodoroStatus.RUNNING ->
            (session.accumulatedMs + (now - (session.segmentStartedAt ?: now)).coerceAtLeast(0L))
                .coerceIn(0L, session.durationMs)
        else -> session.accumulatedMs.coerceIn(0L, session.durationMs)
    }

    fun isFinished(session: PomodoroSession, now: Long): Boolean =
        session.status == PomodoroStatus.RUNNING && remainingMs(session, now) == 0L

    /** IDLE → RUNNING。非 IDLE 原样返回，重复点"开始"不会重建计时。 */
    fun start(session: PomodoroSession, now: Long, wallNow: Long = now): PomodoroSession {
        if (session.status != PomodoroStatus.IDLE) return session
        return session.copy(
            status = PomodoroStatus.RUNNING,
            startedAt = session.startedAt ?: wallNow,
            segmentStartedAt = now,
            endsAt = now + session.durationMs,
            pausedAt = null,
        )
    }

    /** RUNNING → PAUSED：把本次运行区间累加进 accumulatedMs，不再推进剩余时间。 */
    fun pause(session: PomodoroSession, now: Long): PomodoroSession {
        if (session.status != PomodoroStatus.RUNNING) return session
        return session.copy(
            status = PomodoroStatus.PAUSED,
            accumulatedMs = elapsedMs(session, now),
            pausedAt = now,
            segmentStartedAt = null,
            endsAt = null,
        )
    }

    /** PAUSED → RUNNING：按剩余时长重算 endsAt，暂停区间天然被排除。 */
    fun resume(session: PomodoroSession, now: Long): PomodoroSession {
        if (session.status != PomodoroStatus.PAUSED) return session
        return session.copy(
            status = PomodoroStatus.RUNNING,
            endsAt = now + remainingMs(session, now),
            segmentStartedAt = now,
            pausedAt = null,
            interruptions = closeOpen(session.interruptions, now, "resumed"),
        )
    }

    /** 记录打断 = 暂停 + 打断条目；打断时长默认不计入有效专注。 */
    fun interrupt(session: PomodoroSession, now: Long, reason: String?, note: String?): PomodoroSession {
        if (session.status != PomodoroStatus.RUNNING) return session
        return pause(session, now).copy(
            interruptions = session.interruptions +
                PomodoroInterruption(startedAt = now, reason = reason, note = note),
        )
    }

    /**
     * 结算当前阶段。
     * COMPLETED 记满目标时长；STOPPED / SKIPPED 记实际投入。
     * 会话回到 IDLE 并保留有效时长，供界面显示"刚刚完成"。
     */
    fun settle(
        session: PomodoroSession,
        now: Long,
        result: PomodoroResult,
        resolution: String = if (result == PomodoroResult.COMPLETED) "completed" else "stopped",
        wallNow: Long = now,
    ): PomodoroSettle {
        val effective = if (result == PomodoroResult.COMPLETED) session.durationMs else elapsedMs(session, now)
        val interruptions = closeOpen(session.interruptions, now, resolution)
        val settledSession = session.copy(
            status = PomodoroStatus.IDLE,
            accumulatedMs = effective,
            pausedAt = null,
            segmentStartedAt = null,
            endsAt = null,
            interruptions = interruptions,
        )
        val record = PomodoroRecord(
            id = session.id,
            phase = session.phase,
            result = result,
            startedAt = session.startedAt ?: session.createdAt,
            endedAt = wallNow,
            plannedMs = session.durationMs,
            effectiveMs = effective,
            createdAt = wallNow,
            taskId = session.taskId,
            taskTitle = session.taskTitle,
            interruptions = interruptions,
        )
        return PomodoroSettle(settledSession, record)
    }

    /**
     * 阶段推进：专注完成 +1，满间隔进长休息；长休息完成轮次归零。
     * 跳过与主动结束不加完成数，只是放弃当前阶段进入下一阶段。
     */
    fun advance(
        cycle: PomodoroCycle,
        phase: PomodoroPhase,
        result: PomodoroResult,
        config: PomodoroConfig,
    ): PomodoroAdvance {
        val interval = config.normalized().longBreakInterval
        var completed = cycle.completedInCycle.coerceAtLeast(0)
        var total = cycle.totalCompleted.coerceAtLeast(0)

        if (phase == PomodoroPhase.FOCUS && result == PomodoroResult.COMPLETED) {
            completed += 1
            total += 1
        }
        if (phase == PomodoroPhase.LONG_BREAK && result == PomodoroResult.COMPLETED) {
            completed = 0
        }

        val next = if (phase == PomodoroPhase.FOCUS) {
            if (completed >= interval) PomodoroPhase.LONG_BREAK else PomodoroPhase.SHORT_BREAK
        } else {
            PomodoroPhase.FOCUS
        }
        return PomodoroAdvance(PomodoroCycle(completed, total), next)
    }

    /** "第 n / m 轮"：专注阶段显示正在进行的那个位置。 */
    fun position(cycle: PomodoroCycle, phase: PomodoroPhase, config: PomodoroConfig): PomodoroPosition {
        val interval = config.normalized().longBreakInterval
        val done = cycle.completedInCycle.coerceAtLeast(0)
        val position = if (phase == PomodoroPhase.FOCUS) {
            (done + 1).coerceAtMost(interval)
        } else {
            done.coerceAtLeast(1).coerceAtMost(interval)
        }
        return PomodoroPosition(position, interval, done)
    }

    private fun closeOpen(
        interruptions: List<PomodoroInterruption>,
        now: Long,
        resolution: String,
    ): List<PomodoroInterruption> = interruptions.map {
        if (it.endedAt == null) it.copy(endedAt = now, resolution = resolution) else it
    }
}
