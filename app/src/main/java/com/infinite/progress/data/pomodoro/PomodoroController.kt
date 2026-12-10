package com.infinite.progress.data.pomodoro

import android.os.SystemClock
import com.infinite.progress.ui.screen.pomodoro.PomodoroAdvance
import com.infinite.progress.ui.screen.pomodoro.PomodoroConfig
import com.infinite.progress.ui.screen.pomodoro.PomodoroCycle
import com.infinite.progress.ui.screen.pomodoro.PomodoroPhase
import com.infinite.progress.ui.screen.pomodoro.PomodoroPosition
import com.infinite.progress.ui.screen.pomodoro.PomodoroRecord
import com.infinite.progress.ui.screen.pomodoro.PomodoroResult
import com.infinite.progress.ui.screen.pomodoro.PomodoroSession
import com.infinite.progress.ui.screen.pomodoro.PomodoroSplit
import com.infinite.progress.ui.screen.pomodoro.PomodoroSplitPart
import com.infinite.progress.ui.screen.pomodoro.PomodoroStatus
import com.infinite.progress.ui.screen.pomodoro.PomodoroTimer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.UUID

/** 界面需要的快照（不含高频的剩余时间，那个单独一条流）。 */
data class PomodoroSnapshot(
    val session: PomodoroSession,
    val cycle: PomodoroCycle,
    val position: PomodoroPosition,
    val config: PomodoroConfig,
    val elapsedMs: Long,
    /** 当前任务的临时拆分（番茄钟内部，不进全局任务列表）；无拆分为 null。 */
    val split: PomodoroSplit? = null,
)

/**
 * 番茄钟控制器：**App 级单例**，不随页面销毁。
 *
 * 计时会话、轮次、记录都在这里；页面只是观察者。这样"退出页面计时继续"是天然的，
 * 而不是靠页面自己定时器（第一版 7 节与第二版 4.3 的要求）。
 * 所有写操作 synchronized：ticker 在后台线程、按钮在主线程。
 *
 * 时钟分两个域：
 *  - [nowElapsedMs] 单调钟（SystemClock.elapsedRealtime）：算剩余/已用、写 endsAt/segmentStartedAt。
 *  - [wallClockMs] 墙钟（System.currentTimeMillis）：只写历史记录时间戳（startedAt/endedAt/createdAt）。
 * 单调钟进程存续期间不受用户改时间影响；设备重启后 elapsedRealtime 归零，[restore] 会安全复位。
 */
class PomodoroController(
    private val store: PomodoroStore,
    private val scope: CoroutineScope,
    private val configProvider: () -> PomodoroConfig,
    private val nowElapsedMs: () -> Long = { SystemClock.elapsedRealtime() },
    private val wallClockMs: () -> Long = { System.currentTimeMillis() },
    private val onPhaseEnded: (PomodoroRecord, PomodoroPhase) -> Unit = { _, _ -> },
) {

    /** 落盘失败时回调（不静默丢数据，由上层打日志或提示）。 */
    var onPersistError: ((String) -> Unit)? = null

    private var state: PomodoroState = store.load()
    private var session: PomodoroSession =
        state.session?.toModel()?.let { sanitize(it) }
            ?: PomodoroTimer.newSession(
                newId(),
                PomodoroPhase.FOCUS,
                configProvider(),
                nowElapsedMs(),
                wallNow = wallClockMs(),
            )
    private var cycle: PomodoroCycle = state.cycle.toModel()

    /** 本次拆分的临时子任务；只跟当前 session.taskId 匹配时恢复，避免脏数据。 */
    private var split: PomodoroSplit? = state.split?.toModel()?.takeIf { it.taskId == session.taskId }

    private val _snapshot = MutableStateFlow(buildSnapshot())
    val snapshot: StateFlow<PomodoroSnapshot> = _snapshot.asStateFlow()

    /** 剩余时间单独一条流：4Hz 只重绘环形与数字，不让整页重组（节拍器踩过这个坑）。 */
    private val _remaining = MutableStateFlow(PomodoroTimer.remainingMs(session, nowElapsedMs()))
    val remaining: StateFlow<Long> = _remaining.asStateFlow()

    private val _records = MutableStateFlow(sortedRecords())
    val records: StateFlow<List<PomodoroRecord>> = _records.asStateFlow()

    private fun newId(): String = "pm_" + UUID.randomUUID().toString()

    private fun config(): PomodoroConfig = configProvider().normalized()

    /**
     * 加载到的运行态会话若缺结束点（旧数据/损坏），无法算剩余 → 复位为未开始，避免负值或反复补结算。
     */
    private fun sanitize(loaded: PomodoroSession): PomodoroSession =
        if (loaded.status == PomodoroStatus.RUNNING && loaded.endsAt == null) {
            PomodoroTimer.newSession(
                newId(),
                loaded.phase,
                config(),
                nowElapsedMs(),
                loaded.taskId,
                loaded.taskTitle,
                wallNow = wallClockMs(),
            )
        } else {
            loaded
        }

    private fun sortedRecords(): List<PomodoroRecord> =
        state.records.map { it.toModel() }.sortedByDescending { it.startedAt }

    private fun buildSnapshot(now: Long = nowElapsedMs()): PomodoroSnapshot {
        val cfg = config()
        return PomodoroSnapshot(
            session = session,
            cycle = cycle,
            position = PomodoroTimer.position(cycle, session.phase, cfg),
            config = cfg,
            elapsedMs = PomodoroTimer.elapsedMs(session, now),
            split = split,
        )
    }

    private fun push(now: Long = nowElapsedMs()) {
        _remaining.value = PomodoroTimer.remainingMs(session, now)
        _snapshot.value = buildSnapshot(now)
    }

    /**
     * 一次写入同时落 session + cycle + records。
     * 记录与"新会话"在同一个原子文件里，进程在结算中途被杀也不会出现"记录写了但轮次没推进"。
     */
    private fun persist(now: Long = nowElapsedMs()) {
        state = state.copy(
            session = session.toStored(),
            cycle = cycle.toStored(),
            records = state.records,
            split = split?.toStored(),
        )
        if (!store.save(state)) onPersistError?.invoke("番茄钟状态写入失败，本次改动只在内存里")
        push(now)
    }

    /**
     * 心跳：运行中 4Hz（环形要平滑），空闲时降到 1s 一次，别为不动的计时器耗电。
     * 到点补结算靠这里或 [restore]。
     */
    fun startTicker() {
        scope.launch {
            while (isActive) {
                val running = synchronized(this@PomodoroController) {
                    session.status == PomodoroStatus.RUNNING
                }
                if (running) {
                    delay(TICK_MS)
                    tick()
                } else {
                    delay(IDLE_TICK_MS)
                }
            }
        }
    }

    fun tick() {
        val now = nowElapsedMs()
        synchronized(this) {
            if (session.status != PomodoroStatus.RUNNING) return
            _remaining.value = PomodoroTimer.remainingMs(session, now)
            if (PomodoroTimer.isFinished(session, now)) {
                settle(PomodoroResult.COMPLETED, now)
                // 自然到点结算是在 ticker 后台线程直接触发的（不经过 mutate 的 persist），
                // 这里必须显式落盘；否则进程被杀 / 次日重启会丢掉这条完成记录。
                persist(now)
            }
        }
    }

    /** 回前台 / 进页面时校准：运行中且已过点时补结算一次。 */
    fun restore() {
        val now = nowElapsedMs()
        synchronized(this) {
            val running = session.status == PomodoroStatus.RUNNING
            val segmentStart = session.segmentStartedAt
            when {
                // 单调钟回退到运行段起点之前：疑似设备重启（elapsedRealtime 归零）→ 安全复位为未开始。
                running && segmentStart != null && now < segmentStart -> {
                    session = PomodoroTimer.newSession(
                        newId(),
                        session.phase,
                        config(),
                        now,
                        session.taskId,
                        session.taskTitle,
                        wallNow = wallClockMs(),
                    )
                    push(now)
                }
                running && PomodoroTimer.isFinished(session, now) -> {
                    settle(PomodoroResult.COMPLETED, now)
                    persist(now)
                }
                else -> push(now)
            }
        }
    }

    fun start() = mutate { now ->
        if (session.status != PomodoroStatus.IDLE) return@mutate
        session = PomodoroTimer.start(session, now, wallNow = wallClockMs())
    }

    fun pause() = mutate { now ->
        if (session.status != PomodoroStatus.RUNNING) return@mutate
        session = PomodoroTimer.pause(session, now)
    }

    fun resume() = mutate { now ->
        if (session.status != PomodoroStatus.PAUSED) return@mutate
        session = PomodoroTimer.resume(session, now)
    }

    fun interrupt(reason: String?, note: String?) = mutate { now ->
        if (session.status != PomodoroStatus.RUNNING) return@mutate
        session = PomodoroTimer.interrupt(session, now, reason, note)
    }

    /** 主动结束当前阶段（保存实际有效时长）。 */
    fun finish() = mutate { now ->
        if (session.startedAt == null) return@mutate
        settle(PomodoroResult.STOPPED, now)
    }

    /** 跳过：放弃当前阶段，不进完成数。 */
    fun skip() = mutate { now ->
        if (session.startedAt == null && session.status == PomodoroStatus.IDLE) {
            // 未开始就跳过：只切阶段，不留空记录
            advancePhase(PomodoroResult.SKIPPED, now, record = null)
            return@mutate
        }
        settle(PomodoroResult.SKIPPED, now)
    }

    /** 打断后「转为休息」：按实际投入记为主动结束，打断条目标注 converted_to_break，直接开休息。 */
    fun convertToBreak() = mutate { now ->
        if (session.phase != PomodoroPhase.FOCUS) return@mutate
        if (session.status != PomodoroStatus.RUNNING && session.status != PomodoroStatus.PAUSED) return@mutate
        settle(PomodoroResult.STOPPED, now, resolution = "converted_to_break", autoStart = true)
    }

    /** 重置：清空当前未完成进度，可选先留一条未完成记录。 */
    fun reset(saveRecord: Boolean) = mutate { now ->
        if (saveRecord && session.startedAt != null && PomodoroTimer.elapsedMs(session, now) > 0) {
            val settled = PomodoroTimer.settle(session, now, PomodoroResult.STOPPED, wallNow = wallClockMs())
            appendRecord(settled.record)
        }
        session = PomodoroTimer.newSession(
            newId(),
            session.phase,
            config(),
            now,
            session.taskId,
            session.taskTitle,
            wallNow = wallClockMs(),
        )
    }

    /** 任务关联只允许在未开始时改（第一版 4.2）。 */
    fun selectTask(taskId: String?, taskTitle: String?) = mutate {
        if (session.status != PomodoroStatus.IDLE) return@mutate
        // 拆分期间原任务已"拆开"，不能再被选回专注目标；换成别的任务则放弃旧拆分。
        if (split != null && taskId == split?.taskId) return@mutate
        if (taskId != split?.taskId) split = null
        session = session.copy(taskId = taskId, taskTitle = taskTitle)
    }

    /**
     * 把当前专注任务拆成 [notes] 份临时子任务（2~5）。**只存番茄钟内部**，不建全局任务。
     * notes 的大小即份数；每项是该份的备注。原任务已在拆分中，重复调用会覆盖旧拆分。
     */
    fun splitCurrentTask(notes: List<String>) = mutate {
        val id = session.taskId ?: return@mutate
        val title = session.taskTitle ?: return@mutate
        val count = notes.size.coerceIn(2, 5)
        split = PomodoroSplit(
            taskId = id,
            taskTitle = title,
            parts = (1..count).map { i ->
                PomodoroSplitPart(index = i, note = notes.getOrElse(i - 1) { "" }.trim())
            },
        )
    }

    /** 标记某一份子任务完成（done=true）；当前专注目标自动落到下一个未完成的。 */
    fun completeSplitPart(index: Int) = mutate {
        val s = split ?: return@mutate
        if (s.parts.none { it.index == index && !it.done }) return@mutate
        split = s.copy(parts = s.parts.map { if (it.index == index) it.copy(done = true) else it })
    }

    /** 清空本次拆分（完成原任务后调用）。 */
    fun clearSplit() = mutate { split = null }

    /**
     * 当前任务被标记完成/拆分后回到"自由专注"：清空关联，卡片不再指向已结束的任务。
     * 只在未开始时清；运行中保留关联，避免把正在进行的那次专注的记录归到 null。
     */
    fun clearTask() = mutate {
        split = null
        if (session.status != PomodoroStatus.IDLE) return@mutate
        session = session.copy(taskId = null, taskTitle = null)
    }

    /** 设置改动：未开始的阶段立刻用新时长，运行中的阶段保持原目标（第一版 4.3）。 */
    fun onConfigChanged() = mutate {
        if (session.status == PomodoroStatus.IDLE) {
            session = session.copy(durationMs = config().durationMs(session.phase))
        }
    }

    // ---- 内部 ----

    private inline fun mutate(crossinline block: (now: Long) -> Unit) {
        val now = nowElapsedMs()
        synchronized(this) {
            block(now)
            persist(now)
        }
    }

    /**
     * @param autoStart 显式要求自动开始下一阶段（如"转为休息"）；否则阶段**自然完成**时按配置
     *   pomodoroAutoStartNext 决定是否自动开始（主动结束/跳过不会自动开始）。
     */
    private fun settle(
        result: PomodoroResult,
        now: Long,
        resolution: String = if (result == PomodoroResult.COMPLETED) "completed" else "stopped",
        autoStart: Boolean = false,
    ) {
        val settled = PomodoroTimer.settle(session, now, result, resolution, wallNow = wallClockMs())
        appendRecord(settled.record)
        session = settled.session
        val startNext = autoStart || (result == PomodoroResult.COMPLETED && config().autoStartNext)
        advancePhase(result, now, settled.record, startNext, phaseOfSettled = settled.record.phase)
    }

    private fun advancePhase(
        result: PomodoroResult,
        now: Long,
        record: PomodoroRecord?,
        autoStart: Boolean = false,
        phaseOfSettled: PomodoroPhase = session.phase,
    ) {
        val step: PomodoroAdvance = PomodoroTimer.advance(cycle, phaseOfSettled, result, config())
        cycle = step.cycle
        session = PomodoroTimer.newSession(
            newId(),
            step.nextPhase,
            config(),
            now,
            session.taskId,
            session.taskTitle,
            wallNow = wallClockMs(),
        )
        if (autoStart) session = PomodoroTimer.start(session, now, wallNow = wallClockMs())
        if (record != null) onPhaseEnded(record, session.phase)
        push(now)
    }

    private fun appendRecord(record: PomodoroRecord) {
        if (session.startedAt == null) return
        val before = state.records.size
        state = store.appendRecord(state, record)
        if (state.records.size != before) {
            _records.value = sortedRecords()
        }
    }


    companion object {
        private const val TICK_MS = 200L
        private const val IDLE_TICK_MS = 1_000L
    }
}
