package com.infinite.progress.ui.screen.pomodoro

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.infinite.progress.data.Settings
import com.infinite.progress.data.model.Priority
import com.infinite.progress.data.model.Task
import com.infinite.progress.data.pomodoro.PomodoroSnapshot
import com.infinite.progress.di.ServiceLocator
import com.infinite.progress.util.DateUtils
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.UUID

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

    /** 连续完成天数：从 today/昨天往前连续有完成 FOCUS 的天数，随记录变化重算。 */
    val streak: StateFlow<Int> = records
        .map { PomodoroStats.streak(it, System.currentTimeMillis()) }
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
    fun selectTask(taskId: String?, title: String?) = controller.selectTask(taskId, title)

    /** 一键把当前专注任务标记完成：走 TaskRepository，成功后清空当前任务（未开始时）。 */
    fun completeCurrentTask() {
        val id = snapshot.value.session.taskId ?: return
        viewModelScope.launch {
            runCatching { taskRepo.complete(id) }
            controller.clearTask()
        }
    }

    /** 把当前任务拆成 [parts]（2~5）个独立小任务，沿用原任务优先级、落到今天。 */
    fun splitCurrentTask(parts: Int) {
        val session = snapshot.value.session
        val title = session.taskTitle ?: return
        val count = parts.coerceIn(2, 5)
        val priority = taskRepo.allTasks.value.firstOrNull { it.id == session.taskId }?.priority
            ?: Priority.MEDIUM
        val today = DateUtils.today()
        val now = System.currentTimeMillis()
        viewModelScope.launch {
            runCatching {
                (1..count).forEach { i ->
                    taskRepo.create(
                        Task(
                            id = UUID.randomUUID().toString(),
                            title = "$title $i/$count",
                            priority = priority,
                            planDate = today,
                            createdAt = now,
                        ),
                    )
                }
            }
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
            )
            // 未开始的阶段立刻用新时长；运行中的阶段按旧配置跑完
            controller.onConfigChanged()
        }
    }
}
