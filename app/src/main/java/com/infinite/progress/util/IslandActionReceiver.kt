package com.infinite.progress.util

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.infinite.progress.AppBootstrap
import com.infinite.progress.MainActivity
import com.infinite.progress.di.ServiceLocator
import com.infinite.progress.ui.screen.metronome.MetronomeViewModel
import com.infinite.progress.ui.screen.pomodoro.PomodoroStatus
import com.infinite.progress.ui.screen.workout.WorkoutViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 灵动岛实时活动通知的 Action 按钮接收器（AndroidManifest 注册，exported="false"）。
 *
 * 番茄钟三个按钮直接调用 [ServiceLocator.pomodoroController] 的 pause/resume/skip/finish。
 * 节拍器与运动打卡的 ViewModel 不是全局单例（随页面 ViewModel 生命周期）：
 * 这里走各自 companion 的弱引用桥接（`toggleFromIsland` / `stopFromIsland`）做播放暂停 / 结束，
 * 不持有强引用、不会泄漏；没有活跃实例时退化为打开 App。
 *
 * 所有处理包在 runCatching 里，绝不因通知按钮把 App 弄崩。
 */
class IslandActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val appContext = context.applicationContext
        val pendingResult = goAsync()
        ServiceLocator.appScope.launch {
            try {
                // 进程刚被拉起时 Rust / SQLite 还在 AppBootstrap 里异步初始化：等它就绪，
                // 避免在 initDb 之前创建 PomodoroController 而读到空状态。
                withTimeoutOrNull(3_000L) { AppBootstrap.ready.first { it } }
                withContext(Dispatchers.Main) {
                    runCatching { handle(appContext, action) }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    private fun handle(ctx: Context, action: String) {
        when (action) {
            ACTION_POMODORO_TOGGLE -> {
                val controller = ServiceLocator.pomodoroController
                when (controller.snapshot.value.session.status) {
                    PomodoroStatus.RUNNING -> controller.pause()
                    PomodoroStatus.PAUSED -> controller.resume()
                    else -> Unit
                }
            }
            ACTION_POMODORO_SKIP -> ServiceLocator.pomodoroController.skip()
            ACTION_POMODORO_FINISH -> ServiceLocator.pomodoroController.finish()
            ACTION_METRONOME_TOGGLE -> {
                if (!MetronomeViewModel.toggleFromIsland()) openApp(ctx)
            }
            ACTION_WORKOUT_STOP -> {
                if (!WorkoutViewModel.stopFromIsland()) openApp(ctx)
            }
        }
    }

    private fun openApp(ctx: Context) {
        val intent = Intent(ctx, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        runCatching { ctx.startActivity(intent) }
    }

    companion object {
        const val ACTION_POMODORO_TOGGLE = "com.infinite.progress.island.action.POMODORO_TOGGLE"
        const val ACTION_POMODORO_SKIP = "com.infinite.progress.island.action.POMODORO_SKIP"
        const val ACTION_POMODORO_FINISH = "com.infinite.progress.island.action.POMODORO_FINISH"
        const val ACTION_METRONOME_TOGGLE = "com.infinite.progress.island.action.METRONOME_TOGGLE"
        const val ACTION_WORKOUT_STOP = "com.infinite.progress.island.action.WORKOUT_STOP"
    }
}
