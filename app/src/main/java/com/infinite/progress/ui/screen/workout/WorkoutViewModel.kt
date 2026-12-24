package com.infinite.progress.ui.screen.workout

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.infinite.progress.data.model.DayActivity
import com.infinite.progress.data.model.Exercise
import com.infinite.progress.data.model.ExercisePlan
import com.infinite.progress.data.model.WorkoutEntry
import com.infinite.progress.data.model.WorkoutSummary
import com.infinite.progress.di.ServiceLocator
import com.infinite.progress.util.Chime
import com.infinite.progress.util.DateUtils
import com.infinite.progress.util.IslandNotification
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

data class WorkoutUiState(
    val exercises: List<Exercise> = emptyList(),
    /** 每个动作的按周计划。 */
    val plans: Map<String, List<ExercisePlan>> = emptyMap(),
    /** 每个动作今天已完成的组数。 */
    val todayCounts: Map<String, Int> = emptyMap(),
    /** 「隔天」动作：昨天已完成，今天算休息/完成的动作 id 集合。 */
    val recovery: Set<String> = emptySet(),
    val todayEntries: List<WorkoutEntry> = emptyList(),
    val summary: WorkoutSummary = WorkoutSummary(),
    val days: List<DayActivity> = emptyList(),
    val year: Int = DateUtils.logicalTodayDate().year,
    /** 非空表示有可撤销操作（按钮文案）。 */
    val undoLabel: String? = null,
    val loading: Boolean = true,
)

/** 组间休息倒计时。单独一条流：只有计时条订阅它，避免每秒让整页重组。 */
data class RestState(val exerciseName: String, val total: Int, val remaining: Int)

enum class AutoPhase { WORK, REST, DONE }

/**
 * 自动训练计时：选一个动作，按「每组时长」倒计时，到点自动记一组，
 * 然后自动进入组间休息，循环到组数做完。同样只让计时卡订阅它。
 */
data class AutoState(
    val exerciseId: String,
    val exerciseName: String,
    val phase: AutoPhase,
    /** WORK：已计秒数（向上累计）；REST：剩余秒数（向下倒数）；DONE：0。 */
    val seconds: Int,
    /** 当前第几组（1..totalRounds）。 */
    val round: Int,
    /** 今天仍需要做的组数（开始计时时按「剩余」算出的轮数）。 */
    val totalRounds: Int,
    val running: Boolean,
    /** 刚完成那一组的实际用时（秒）；只在休息阶段用来固定在旁边展示，可空。 */
    val lastSetSeconds: Int? = null,
    /** 刚完成那一组是否超时（实际 ≥ 每组时长 → 红，否则绿）。 */
    val lastSetOver: Boolean = false,
)

class WorkoutViewModel : ViewModel() {
    private val repo = ServiceLocator.workoutRepository

    private val _ui = MutableStateFlow(WorkoutUiState())
    val ui: StateFlow<WorkoutUiState> = _ui.asStateFlow()

    private val _rest = MutableStateFlow<RestState?>(null)
    val rest: StateFlow<RestState?> = _rest.asStateFlow()

    private val _auto = MutableStateFlow<AutoState?>(null)
    val auto: StateFlow<AutoState?> = _auto.asStateFlow()

    /** 当前正在计时的动作 id：只在动作切换时变化，避免每秒 tick 让整页重组。 */
    private val _activeId = MutableStateFlow<String?>(null)
    val activeId: StateFlow<String?> = _activeId.asStateFlow()

    private var restJob: Job? = null
    private var autoJob: Job? = null
    /** 上次同步到灵动岛的「训练会话」签名：签名不变就不重复 notify（每秒 tick 不会刷）。 */
    private var islandSignature: String? = null

    @Volatile
    private var autoPaused = false

    private sealed interface Undo {
        val label: String

        data class SetLogged(val entry: WorkoutEntry, val exerciseName: String) : Undo {
            override val label get() = "已记录 1 组「$exerciseName」"
        }

        data class ExerciseSaved(val before: Exercise) : Undo {
            override val label get() = "已修改「${before.name}」"
        }

        data class ExerciseDeleted(val exercise: Exercise) : Undo {
            override val label get() = "已删除「${exercise.name}」"
        }

        data class ExerciseAdded(val id: String, val name: String) : Undo {
            override val label get() = "已新增「$name」"
        }
    }

    private val undoStack = ArrayDeque<Undo>()

    init {
        refresh()
        islandRef = java.lang.ref.WeakReference(this)
        viewModelScope.launch {
            _auto.collect { a -> syncWorkoutIsland(a) }
        }
    }

    fun refresh() = viewModelScope.launch {
        val exercises = repo.exercises()
        val entries = repo.todayEntries()
        val yesterdayEntries = repo.entriesOn(DateUtils.yesterday())
        val plans = exercises.associate { ex -> ex.id to repo.plans(ex.id) }
        val yCounts = yesterdayEntries.groupingBy { it.exerciseId }.eachCount()
        val todayCounts = entries.groupingBy { e -> e.exerciseId }.eachCount()
        // 「隔天」：昨天已做满目标、且今天还没做 → 今天算完成/休息（不累加统计，因为今天没有记录）
        val recovery = exercises.filter { ex ->
            ex.everyOtherDay &&
                (yCounts[ex.id] ?: 0) >= effectiveTarget(ex, plans[ex.id].orEmpty()).first &&
                (todayCounts[ex.id] ?: 0) == 0
        }.map { it.id }.toSet()
        // 休息也算训练：给休息日补一条标记，训练天数与热力图才会把它算进去
        recovery.forEach { id -> repo.markRest(id, DateUtils.today()) }

        val summary = repo.summary()
        val days = repo.days(_ui.value.year)
        _ui.update {
            it.copy(
                exercises = exercises,
                plans = plans,
                todayEntries = entries,
                todayCounts = todayCounts,
                recovery = recovery,
                summary = summary,
                days = days,
                undoLabel = undoStack.lastOrNull()?.label,
                loading = false,
            )
        }
    }

    fun savePlan(plan: ExercisePlan) = viewModelScope.launch {
        repo.savePlan(plan)
        refresh()
    }

    fun deletePlan(exerciseId: String, week: Int) = viewModelScope.launch {
        repo.deletePlan(exerciseId, week)
        refresh()
    }

    private fun pushUndo(action: Undo) {
        undoStack.addLast(action)
        while (undoStack.size > 10) undoStack.removeFirst()
        _ui.update { it.copy(undoLabel = action.label) }
    }

    /** 完成一组：落库 + 开始组间休息倒计时。 */
    fun completeSet(exercise: Exercise) = viewModelScope.launch {
        stopAuto()
        logSetInternal(exercise)
        startRest(exercise)
        refresh()
    }

    private suspend fun logSetInternal(exercise: Exercise) {
        val entry = WorkoutEntry(
            id = UUID.randomUUID().toString(),
            exerciseId = exercise.id,
            reps = exercise.reps,
            at = System.currentTimeMillis(),
        )
        repo.logSet(entry)
        pushUndo(Undo.SetLogged(entry, exercise.name))
    }

    /**
     * 开始自动训练：先算「今天还剩多少组没做」，只跑这么多轮。
     * 计时器只负责计时（WORK 向上累计）；每组做完由用户点「完成本组」→ 进入休息 →
     * 休息结束自动开始下一组，循环到剩余组数做完。每秒 tick 只写 _auto。
     */
    fun startAuto(exercise: Exercise) {
        stopAuto()
        stopRest()
        autoPaused = false
        val (targetSets, _) = effectiveTarget(exercise, _ui.value.plans[exercise.id].orEmpty())
        val done = _ui.value.todayCounts[exercise.id] ?: 0
        val remain = if (_ui.value.recovery.contains(exercise.id)) 0 else (targetSets - done).coerceAtLeast(0)
        if (remain <= 0) {
            // 今天已经做够了，短暂提示一下就好
            _auto.value = AutoState(exercise.id, exercise.name, AutoPhase.DONE, 0, targetSets, 0, false)
            viewModelScope.launch {
                delay(1_600)
                if (_auto.value?.phase == AutoPhase.DONE) { _auto.value = null; _activeId.value = null }
            }
            return
        }
        startWorkRound(exercise, round = 1, totalRounds = remain)
    }

    private fun startWorkRound(exercise: Exercise, round: Int, totalRounds: Int) {
        autoJob?.cancel()
        autoPaused = false
        _activeId.value = exercise.id
        _auto.value = AutoState(exercise.id, exercise.name, AutoPhase.WORK, 0, round, totalRounds, true)
        autoJob = viewModelScope.launch {
            while (true) {
                delay(1_000)
                val cur = _auto.value ?: return@launch
                if (cur.phase != AutoPhase.WORK) return@launch
                if (!autoPaused) _auto.value = cur.copy(seconds = cur.seconds + 1)
            }
        }
    }

    /** 用户点「完成本组」：记一组，然后按剩余轮数进入休息或直接下一组 / 结束。 */
    fun completeAutoSet(exercise: Exercise) = viewModelScope.launch {
        val cur = _auto.value ?: return@launch
        if (cur.phase != AutoPhase.WORK) return@launch
        autoJob?.cancel(); autoJob = null
        logSetInternal(exercise)
        refresh()
        Chime.beep()
        // 用本次实际用时与配置的每组时长比较，决定休息期固定显示的数字是绿还是红。
        val over = cur.seconds >= exercise.workSec
        when {
            cur.round >= cur.totalRounds -> finishAuto(exercise, cur.totalRounds)
            exercise.restSec > 0 -> startAutoRest(
                exercise, nextRound = cur.round + 1, totalRounds = cur.totalRounds,
                lastSetSeconds = cur.seconds, lastSetOver = over,
            )
            else -> startWorkRound(exercise, round = cur.round + 1, totalRounds = cur.totalRounds)
        }
    }

    private fun startAutoRest(
        exercise: Exercise,
        nextRound: Int,
        totalRounds: Int,
        lastSetSeconds: Int?,
        lastSetOver: Boolean,
    ) {
        autoJob?.cancel()
        autoPaused = false
        _activeId.value = exercise.id
        _auto.value = AutoState(
            exercise.id, exercise.name, AutoPhase.REST, exercise.restSec, nextRound, totalRounds, true,
            lastSetSeconds = lastSetSeconds, lastSetOver = lastSetOver,
        )
        autoJob = viewModelScope.launch {
            var left = exercise.restSec
            while (left > 0) {
                delay(1_000)
                if (!autoPaused) {
                    left -= 1
                    _auto.value = _auto.value?.copy(seconds = left, running = true)
                }
            }
            Chime.beep()
            if (_auto.value?.phase == AutoPhase.REST) startWorkRound(exercise, nextRound, totalRounds)
        }
    }

    /** 跳过当前休息，直接开始下一组。 */
    fun skipRest() {
        val cur = _auto.value ?: return
        if (cur.phase != AutoPhase.REST) return
        autoJob?.cancel(); autoJob = null
        val ex = _ui.value.exercises.firstOrNull { it.id == cur.exerciseId } ?: return
        startWorkRound(ex, round = cur.round, totalRounds = cur.totalRounds)
    }

    private fun finishAuto(exercise: Exercise, totalRounds: Int) {
        autoJob?.cancel(); autoJob = null
        Chime.beep()
        _activeId.value = null
        _auto.value = AutoState(exercise.id, exercise.name, AutoPhase.DONE, 0, totalRounds, totalRounds, false)
        viewModelScope.launch {
            delay(2_000)
            if (_auto.value?.phase == AutoPhase.DONE) _auto.value = null
        }
    }

    fun toggleAutoPause() {
        val cur = _auto.value ?: return
        autoPaused = !autoPaused
        _auto.value = cur.copy(running = !autoPaused)
    }

    fun stopAuto() {
        autoJob?.cancel()
        autoJob = null
        autoPaused = false
        _auto.value = null
        _activeId.value = null
    }

    fun saveExercise(updated: Exercise) = viewModelScope.launch {
        val before = _ui.value.exercises.firstOrNull { it.id == updated.id }
        repo.saveExercise(updated)
        if (before == null) pushUndo(Undo.ExerciseAdded(updated.id, updated.name))
        else pushUndo(Undo.ExerciseSaved(before))
        refresh()
    }

    fun deleteExercise(exercise: Exercise) = viewModelScope.launch {
        repo.deleteExercise(exercise.id)
        pushUndo(Undo.ExerciseDeleted(exercise))
        refresh()
    }

    /** 撤销上一步：打卡 / 改动作 / 删动作 / 加动作都能还原。 */
    fun undo() = viewModelScope.launch {
        val action = undoStack.removeLastOrNull() ?: return@launch
        when (action) {
            is Undo.SetLogged -> {
                stopRest()
                repo.deleteSet(action.entry.id)
            }
            is Undo.ExerciseSaved -> repo.saveExercise(action.before)
            is Undo.ExerciseDeleted -> repo.saveExercise(action.exercise)
            is Undo.ExerciseAdded -> repo.deleteExercise(action.id)
        }
        _ui.update { it.copy(undoLabel = undoStack.lastOrNull()?.label) }
        refresh()
    }

    private fun startRest(exercise: Exercise) {
        stopRest()
        if (exercise.restSec <= 0) return
        restJob = viewModelScope.launch {
            var left = exercise.restSec
            _rest.value = RestState(exercise.name, exercise.restSec, left)
            while (left > 0) {
                delay(1_000)
                left -= 1
                _rest.value = RestState(exercise.name, exercise.restSec, left)
            }
            _rest.value = null
        }
    }

    fun stopRest() {
        restJob?.cancel()
        restJob = null
        _rest.value = null
    }

    /**
     * 灵动岛实时活动（id 1004）：存在进行中的训练会话时更新 showWorkout(...)，
     * 结束（DONE）/ 无会话（null）时取消 1004。
     * 只按「训练阶段签名」变化时才真正 notify —— AutoState.seconds 每秒变也不刷。
     */
    private fun syncWorkoutIsland(a: AutoState?) {
        val ctx = runCatching { ServiceLocator.appContext }.getOrNull() ?: return
        if (a == null || a.phase == AutoPhase.DONE) {
            if (islandSignature != null) {
                islandSignature = null
                runCatching { IslandNotification.cancelLive(ctx, IslandNotification.ID_WORKOUT) }
            }
            return
        }
        val enabled = runCatching { ServiceLocator.settingsRepository.cached.islandEnabled }.getOrDefault(false)
        val working = enabled && a.phase == AutoPhase.WORK && a.running
        val sig = buildString {
            append(if (enabled) "on" else "off").append('|').append(a.exerciseId)
            append('|').append(a.phase).append('|').append(a.round).append('/').append(a.totalRounds)
            append('|').append(working)
            if (!working) append('|').append(a.seconds)
        }
        if (sig == islandSignature) return
        islandSignature = sig
        runCatching {
            if (!enabled) {
                IslandNotification.cancelLive(ctx, IslandNotification.ID_WORKOUT)
            } else {
                val detail = when (a.phase) {
                    AutoPhase.WORK -> "第 ${a.round}/${a.totalRounds} 组 · 进行中"
                    AutoPhase.REST -> "组间休息 · 剩 ${a.seconds} 秒"
                    AutoPhase.DONE -> ""
                }
                IslandNotification.showWorkout(
                    ctx = ctx,
                    title = "运动打卡 · ${a.exerciseName}",
                    startedAtMs = System.currentTimeMillis() - a.seconds * 1000L,
                    elapsedSeconds = a.seconds,
                    running = working,
                    detail = detail,
                )
            }
        }
    }

    override fun onCleared() {
        stopRest()
        stopAuto()
        runCatching { IslandNotification.cancelLive(ServiceLocator.appContext, IslandNotification.ID_WORKOUT) }
        if (islandRef?.get() === this) islandRef = null
        super.onCleared()
    }

    companion object {
        /** 灵动岛「结束」Action 的进程内入口：弱引用当前活跃 ViewModel，不阻止回收。 */
        private var islandRef: java.lang.ref.WeakReference<WorkoutViewModel>? = null

        fun stopFromIsland(): Boolean {
            val vm = islandRef?.get() ?: return false
            vm.stopAuto()
            vm.stopRest()
            return true
        }
    }
}
