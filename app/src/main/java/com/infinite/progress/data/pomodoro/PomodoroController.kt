package com.infinite.progress.data.pomodoro

import android.os.SystemClock
import com.infinite.progress.di.ServiceLocator
import com.infinite.progress.util.IslandNotification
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
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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
    /**
     * 落盘调度器：生产传 `Dispatchers.IO`，把 SQLite 写移出主线程；
     * 单测不传（null）→ 走 scope 的 `Dispatchers.Unconfined`，`launch` 同步执行、零竞态，契约不变。
     */
    private val persistDispatcher: CoroutineDispatcher? = null,
) {

    /** 落盘失败时回调（不静默丢数据，由上层打日志或提示）。 */
    var onPersistError: ((String) -> Unit)? = null

    /**
     * 串行化落盘：整体状态保存、单条记录追加、以及导入/清空后的重载共用同一把锁。
     * 保证「旧写不会覆盖新写」「重载不会被在途写入冲掉」，且不再占用主线程的 `synchronized(this)`。
     */
    private val persistLock = Mutex()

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

    /** 当前轮次所属的「逻辑日」（当地 04:00 为界），用于跨日自动归零轮次。 */
    private var cycleResetDay: Long = state.cycleResetDay

    /** 本次拆分的临时子任务；只跟当前 session.taskId 匹配时恢复，避免脏数据。 */
    private var split: PomodoroSplit? = state.split?.toModel()?.takeIf { it.taskId == session.taskId }

    private val _snapshot = MutableStateFlow(buildSnapshot())
    val snapshot: StateFlow<PomodoroSnapshot> = _snapshot.asStateFlow()

    /** 剩余时间单独一条流：4Hz 只重绘环形与数字，不让整页重组（节拍器踩过这个坑）。 */
    private val _remaining = MutableStateFlow(PomodoroTimer.remainingMs(session, nowElapsedMs()))
    val remaining: StateFlow<Long> = _remaining.asStateFlow()

    private val _records = MutableStateFlow(sortedRecords())
    val records: StateFlow<List<PomodoroRecord>> = _records.asStateFlow()

    /** 上次同步到灵动岛的状态签名：只在运行/暂停状态切换时 notify，绝不跟着 4Hz tick 刷新。 */
    private var islandSignature: String? = null

    /**
     * 启动时的跨日校准：
     *  - 旧版本/首次运行（cycleResetDay<=0）：只记录当前逻辑日作为基准，**不回溯清零**，避免升级当天误伤正在进行的轮次；
     *  - 进程不在时已跨过 04:00 边界：补一次轮次归零（只清 completedInCycle，不动会话/计时/历史）。
     * 基准值会立即异步落盘，保证下次冷启动能记住，从而跨日补结算可靠。
     */
    init {
        val today = PomodoroTimer.cycleEpochDay(wallClockMs())
        synchronized(this) {
            when {
                cycleResetDay <= 0L -> {
                    cycleResetDay = today
                    state = state.copy(cycleResetDay = today)
                    scheduleSave()
                }
                cycleResetDay != today -> {
                    cycleResetDay = today
                    cycle = cycle.copy(completedInCycle = 0)
                    state = state.copy(cycleResetDay = today, cycle = cycle.toStored())
                    push()
                    scheduleSave()
                }
            }
        }
        syncIsland()
    }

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
        syncIsland()
    }

    /**
     * 灵动岛实时活动（v2，id 1002）：运行 / 暂停态显示倒计时胶囊，空闲 / 结束 / 复位时取消。
     * 只在「岛签名」变化时发通知（状态切换），tick 的 200ms 刷新绝不触发 notify。
     */
    private fun syncIsland() {
        val ctx = runCatching { ServiceLocator.appContext }.getOrNull() ?: return
        val enabled = runCatching { ServiceLocator.settingsRepository.cached.islandEnabled }.getOrDefault(false)
        val status = session.status
        val signature = when {
            !enabled -> "off"
            status == PomodoroStatus.RUNNING -> "run:${session.id}:${session.phase}:${session.endsAt}"
            status == PomodoroStatus.PAUSED -> "pause:${session.id}:${session.phase}:${_remaining.value / 1000}"
            else -> "idle"
        }
        if (signature == islandSignature) return
        islandSignature = signature
        runCatching {
            if (!enabled || status == PomodoroStatus.IDLE) {
                IslandNotification.cancelLive(ctx, IslandNotification.ID_POMODORO)
            } else {
                val remainMs = _remaining.value.coerceAtLeast(0L)
                IslandNotification.showPomodoro(
                    ctx = ctx,
                    phaseLabel = phaseLabelOf(session.phase),
                    endTimeMs = wallClockMs() + remainMs,
                    remainingSeconds = ((remainMs + 999L) / 1000L).toInt(),
                    running = status == PomodoroStatus.RUNNING,
                )
            }
        }
    }

    /** 设置里打开灵动岛开关后立即按当前状态刷新一次岛通知（不改任何计时状态）。 */
    fun syncIslandNow() {
        synchronized(this) { syncIsland() }
    }

    private fun phaseLabelOf(phase: PomodoroPhase): String = when (phase) {
        PomodoroPhase.FOCUS -> "专注"
        PomodoroPhase.SHORT_BREAK -> "短休息"
        PomodoroPhase.LONG_BREAK -> "长休息"
    }

    /**
     * 更新内存态（session + cycle + records + split）并推送快照；**落盘改为异步**。
     * 记录与"新会话"仍一次性写入同一份状态，进程在结算中途被杀最多丢最近一次写，
     * 不会出现"记录写了但轮次没推进"的结构性错误。
     */
    private fun persist(now: Long = nowElapsedMs()) {
        state = state.copy(
            session = session.toStored(),
            cycle = cycle.toStored(),
            records = state.records,
            split = split?.toStored(),
            cycleResetDay = cycleResetDay,
        )
        push(now)
        scheduleSave()
    }

    private fun persistContext() = persistDispatcher ?: EmptyCoroutineContext

    /**
     * 异步（生产 IO）/ 同步（单测 Unconfined）保存整体状态。
     * 读最新的 [state] 写盘，避免把过期快照落库；与记录追加、重载串行于 [persistLock]。
     */
    private fun scheduleSave() {
        scope.launch(persistContext()) {
            persistLock.withLock {
                val snapshot = synchronized(this@PomodoroController) { state }
                if (!store.save(snapshot)) {
                    onPersistError?.invoke("番茄钟状态写入失败，本次改动只在内存里")
                }
            }
        }
    }

    /** 单条记录异步落盘（同样串行于 [persistLock]）。 */
    private fun schedulePersistRecord(record: PomodoroRecord) {
        scope.launch(persistContext()) {
            persistLock.withLock {
                if (!store.persistRecord(record)) {
                    onPersistError?.invoke("番茄钟记录写入失败，本次记录只在内存里")
                }
            }
        }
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
                // 每次心跳都顺手检查一次 04:00 逻辑日边界：即使整页空闲 / 后台，也能在跨日后自动归零轮次。
                checkCycleBoundary()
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

    /** 回前台 / 进页面时校准：先补跨日归零轮次，再按单调钟补结算。 */
    fun restore() {
        val now = nowElapsedMs()
        synchronized(this) {
            val dayReset = applyCycleDayReset()
            val running = session.status == PomodoroStatus.RUNNING
            val segmentStart = session.segmentStartedAt
            val pausedAt = session.pausedAt
            // PAUSED 状态下设备重启（单调钟归零回退）：pausedAt 或打断条目的单调钟起点跑到当前 now 之后。
            val pausedClockRollback = session.status == PomodoroStatus.PAUSED && (
                (pausedAt != null && now < pausedAt) ||
                    session.interruptions.any { it.startedAt > now || (it.endedAt != null && it.endedAt > now) }
                )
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
                    if (dayReset) persist(now) else push(now)
                }
                pausedClockRollback -> {
                    // 保留暂停前的 accumulatedMs（剩余时间不变），只清理失效的单调钟时间戳，
                    // 防止恢复/结算时把跨重启的打断起点算出负数或超大打断时长。
                    session = sanitizePausedClock(session, now)
                    persist(now)
                }
                running && PomodoroTimer.isFinished(session, now) -> {
                    settle(PomodoroResult.COMPLETED, now)
                    persist(now)
                }
                else -> if (dayReset) persist(now) else push(now)
            }
        }
    }

    /** 清理 PAUSED 会话里因设备重启而失效的单调钟字段；不改变已累计进度。 */
    private fun sanitizePausedClock(loaded: PomodoroSession, now: Long): PomodoroSession {
        val fixedInterruptions = loaded.interruptions.map { intr ->
            when {
                // 起点都已超过当前单调钟：无法还原真实打断时长，截断为 0 时长并闭合，防止负数。
                intr.startedAt > now -> intr.copy(
                    startedAt = now,
                    endedAt = now,
                    resolution = intr.resolution ?: "clock_reset",
                )
                intr.endedAt != null && intr.endedAt > now -> intr.copy(endedAt = now)
                else -> intr
            }
        }
        return loaded.copy(
            pausedAt = loaded.pausedAt?.takeIf { it <= now },
            interruptions = fixedInterruptions,
            accumulatedMs = loaded.accumulatedMs.coerceIn(0L, loaded.durationMs),
        )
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

    /**
     * 手动「重置轮次」：把当前轮次计数归零，回到第 1 轮专注阶段。
     *  - 未开始（IDLE）时：直接切到一个全新的专注会话，视觉上就是「第 1 轮专注」；
     *  - 正在计时 / 暂停时：**只清轮次计数，保留当前计时**，避免打断正在进行的那次专注；
     *  - 已记录的今日专注统计（records）不受影响。
     */
    fun resetCycle() = mutate { now ->
        cycle = cycle.copy(completedInCycle = 0)
        if (session.status == PomodoroStatus.IDLE) {
            session = PomodoroTimer.newSession(
                newId(),
                PomodoroPhase.FOCUS,
                config(),
                now,
                session.taskId,
                session.taskTitle,
                wallNow = wallClockMs(),
            )
        }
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
     * 检查是否已跨过当地 04:00 的逻辑日边界，若跨过则把轮次归零（只动 completedInCycle）。
     * 返回是否发生了归零，供调用方决定要不要落盘。
     */
    private fun applyCycleDayReset(): Boolean {
        val today = PomodoroTimer.cycleEpochDay(wallClockMs())
        if (cycleResetDay <= 0L) {
            // 没有基准（旧数据）：以此刻为基准，不清零。
            cycleResetDay = today
            return false
        }
        if (today == cycleResetDay) return false
        cycleResetDay = today
        cycle = cycle.copy(completedInCycle = 0)
        return true
    }

    /** 心跳里的跨日检查：真正归零时把状态落盘，进度/位置同步刷新。 */
    private fun checkCycleBoundary() {
        synchronized(this) {
            if (applyCycleDayReset()) persist(nowElapsedMs())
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
        // 不再在这里额外 push：调用方（tick/restore/mutate）随后都会 persist(now) 统一推送并落盘。
    }

    private fun appendRecord(record: PomodoroRecord) {
        if (session.startedAt == null) return
        // 纯内存合并：幂等（同 id 返回同一引用），只有真正新增才更新流并异步落盘。
        val merged = store.mergeRecord(state, record)
        if (merged === state) return
        state = merged
        _records.value = sortedRecords()
        schedulePersistRecord(record)
    }

    /**
     * 导入 / 清空数据后复位内存态：在 `synchronized(this)` 内重新 `store.load()` 并重置
     * session / cycle / split / records。
     *
     * 与异步落盘串行于同一把 [persistLock]：先等在途旧写完成再重载，避免旧写覆盖新重载；
     * 生产环境跑在 [persistDispatcher]（IO）上，不阻塞主线程。
     */
    fun reloadFromStore() {
        scope.launch(persistContext()) {
            persistLock.withLock {
                synchronized(this@PomodoroController) {
                    val loaded = store.load()
                    state = loaded
                    cycleResetDay = loaded.cycleResetDay.takeIf { it > 0L }
                        ?: PomodoroTimer.cycleEpochDay(wallClockMs())
                    session = loaded.session?.toModel()?.let { sanitize(it) }
                        ?: PomodoroTimer.newSession(
                            newId(),
                            PomodoroPhase.FOCUS,
                            configProvider(),
                            nowElapsedMs(),
                            wallNow = wallClockMs(),
                        )
                    cycle = loaded.cycle.toModel()
                    split = loaded.split?.toModel()?.takeIf { it.taskId == session.taskId }
                    _records.value = sortedRecords()
                    push()
                }
            }
        }
    }


    companion object {
        private const val TICK_MS = 200L
        private const val IDLE_TICK_MS = 1_000L
    }
}
