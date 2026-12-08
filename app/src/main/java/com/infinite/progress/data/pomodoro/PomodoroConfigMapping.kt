package com.infinite.progress.data.pomodoro

import com.infinite.progress.data.Settings
import com.infinite.progress.ui.screen.pomodoro.PomodoroConfig

/** 设置里的番茄钟字段 → 计时配置（时长越界由 PomodoroConfig.normalized 兜底）。 */
fun Settings.toPomodoroConfig(): PomodoroConfig = PomodoroConfig(
    focusMinutes = pomodoroFocusMinutes,
    shortBreakMinutes = pomodoroShortBreakMinutes,
    longBreakMinutes = pomodoroLongBreakMinutes,
    longBreakInterval = pomodoroLongBreakInterval,
    autoStartNext = pomodoroAutoStartNext,
)
