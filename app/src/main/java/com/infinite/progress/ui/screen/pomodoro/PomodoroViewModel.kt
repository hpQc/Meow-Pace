package com.infinite.progress.ui.screen.pomodoro

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.infinite.progress.data.Settings
import com.infinite.progress.data.model.Task
import com.infinite.progress.data.pomodoro.PomodoroSnapshot
import com.infinite.progress.di.ServiceLocator
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** 设置弹层用的扁平模型（只含番茄钟相关的字段）。 */
data class PomodoroSettingsUi(
    val focusMinutes: Int = 25,
    val shortBreakMinutes: Int = 5,
    val longBreakMinutes: Int = 15,
    val longBreakInterval: Int = 4,
    val dailyGoal: Int = 8,
    val autoStartNext: Boolean = false,
    val soundEnabled: Boolean = true,
    val vibrationEnabled: Boolean = true,
    val ambientEnabled: Boolean = false,
    val ambientType: String = "rain",
    val ambientVolume: Int = 40,
    val idleBlackEnabled: Boolean = true,
    val idleBlackSeconds: Int = 60,
)

fun Settings.toPomodoroSettingsUi() = PomodoroSettingsUi(
    focusMinutes = pomodoroFocusMinutes,
    shortBreakMinutes = pomodoroShortBreakMinutes,
    longBreakMinutes = pomodoroLongBreakMinutes,
    longBreakInterval = pomodoroLongBreakInterval,
    dailyGoal = pomodoroDailyGoal,
    autoStartNext = pomodoroAutoStartNext,
    soundEnabled = pomodoroSoundEnabled,
    vibrationEnabled = pomodoroVibrationEnabled,
    ambientEnabled = pomodoroAmbientEnabled,
    ambientType = pomodoroAmbientType,
    ambientVolume = pomodoroAmbientVolume,
    idleBlackEnabled = pomodoroIdleBlackEnabled,
    idleBlackSeconds = pomodoroIdleBlackSeconds,
)

/**
 * 番茄钟页面 ViewModel：**只做观察和转发**。
 * 真正的计时与结算在 App 级的 PomodoroController 里，所以离开页面计时照跑、回来看到的是正确的剩余时间。
 */
class PomodoroViewModel : ViewModel() {

    private val controller = ServiceLocator.pomodoroController
    private val settingsRepo = ServiceLocator.settingsRepository
    private val taskRepo = ServiceLocator.taskRepository

    val snapshot: StateFlow<PomodoroSnapshot> = controller.snapshot
    val remaining: StateFlow<Long> = controller.remaining
    val records: StateFlow<List<PomodoroRecord>> = controller.records
    val tasks: StateFlow<List<Task>> = taskRepo.allTasks

    /**
     * 连续完成天数：从 today/昨天往前连续有完成 FOCUS 的天数。
     * 同时监听记录与 snapshot：跨过当地 04:00 逻辑日边界时，控制器归零轮次会更新 snapshot，
     * 这里随之用最新墙钟重算 streak，避免页面开着跨天仍卡在旧值。
     */
    val streak: StateFlow<Int> = combine(records, snapshot) { rec, _ ->
        PomodoroStats.streak(rec, System.currentTimeMillis())
    }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    val settings: StateFlow<PomodoroSettingsUi> = settingsRepo.settings
        .map { it.toPomodoroSettingsUi() }
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            settingsRepo.cached.toPomodoroSettingsUi(),
        )

    init {
        // 进页面先校准：上次离开时如果已经到点，这里补结算一次（只会结算一次）
        controller.restore()
        // 设置是异步读出来的：读到后把"未开始阶段"的时长对齐到用户配置
        viewModelScope.launch {
            settingsRepo.settings.first()
            controller.onConfigChanged()
        }
    }

    fun refresh() = controller.restore()
    fun start() = controller.start()
    fun pause() = controller.pause()
    fun resume() = controller.resume()
    fun finish() = controller.finish()
    fun skip() = controller.skip()
    fun convertToBreak() = controller.convertToBreak()
    fun interrupt(reason: String?, note: String?) = controller.interrupt(reason, note)
    fun reset(saveRecord: Boolean) = controller.reset(saveRecord)

    /** 手动重置轮次：回到第 1 轮专注阶段（不打断正在运行的计时）。 */
    fun resetCycle() = controller.resetCycle()
    fun selectTask(taskId: String?, title: String?) = controller.selectTask(taskId, title)

    /** 一键把当前专注任务标记完成：走 TaskRepository，成功后清空当前任务（未开始时）。 */
    fun completeCurrentTask() {
        // 拆分进行中或已拆开时，必须先逐份完成、再走 completeOriginalTask，不能直接标完成原任务。
        if (snapshot.value.split != null) return
        val id = snapshot.value.session.taskId ?: return
        viewModelScope.launch {
            runCatching { taskRepo.complete(id) }
            controller.clearTask()
        }
    }

    /** 拆分：把当前任务拆成 [notes] 份临时子任务（2~5），每项是该份备注。只在番茄钟内部，不建全局任务。 */
    fun splitCurrentTask(notes: List<String>) = controller.splitCurrentTask(notes)

    /** 逐份完成：标记某一份子任务完成。 */
    fun completeSplitPart(index: Int) = controller.completeSplitPart(index)

    /** 全部子任务完成后，才允许把外面那条原任务标完成，并清空本次拆分。 */
    fun completeOriginalTask() {
        val split = snapshot.value.split ?: return
        if (!split.allDone) return
        viewModelScope.launch {
            runCatching { taskRepo.complete(split.taskId) }
            controller.clearSplit()
            controller.clearTask()
        }
    }

    fun saveSettings(next: PomodoroSettingsUi) {
        viewModelScope.launch {
            settingsRepo.savePomodoro(
                focusMinutes = next.focusMinutes,
                shortBreakMinutes = next.shortBreakMinutes,
                longBreakMinutes = next.longBreakMinutes,
                longBreakInterval = next.longBreakInterval,
                dailyGoal = next.dailyGoal,
                autoStartNext = next.autoStartNext,
                soundEnabled = next.soundEnabled,
                vibrationEnabled = next.vibrationEnabled,
                ambientEnabled = next.ambientEnabled,
                ambientType = next.ambientType,
                ambientVolume = next.ambientVolume,
                idleBlackEnabled = next.idleBlackEnabled,
                idleBlackSeconds = next.idleBlackSeconds,
            )
            // 未开始的阶段立刻用新时长；运行中的阶段按旧配置跑完
            controller.onConfigChanged()
        }
    }
}
