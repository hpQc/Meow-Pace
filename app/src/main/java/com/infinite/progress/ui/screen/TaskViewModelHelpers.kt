package com.infinite.progress.ui.screen

import com.infinite.progress.data.SettingsRepository
import com.infinite.progress.data.TaskRepository
import com.infinite.progress.data.model.Task
import com.infinite.progress.di.ServiceLocator
import com.infinite.progress.ui.component.CompletionFxBus
import com.infinite.progress.ui.component.FxSound
import com.infinite.progress.util.IslandNotification
import com.infinite.progress.util.ParsedTask
import java.util.UUID

/**
 * 「任务」相关 ViewModel 之间共享的内部逻辑。
 *
 * HomeViewModel 与 TasksViewModel 原来各自抄了一份完全相同的 `maybeCelebrate(...)`
 * 与批量建任务循环，容易一处改一处漏。这里抽成单份，两边只保留对外的公开方法签名。
 */

/**
 * 今日任务全部完成且开了烟花时，触发一场烟花 + 音效。
 * 与改造前两份实现逐字一致：读取设置失败或未开烟花直接返回；统计失败也直接返回。
 */
internal suspend fun celebrateIfTodayAllDone(
    taskRepo: TaskRepository,
    settingsRepo: SettingsRepository,
) {
    val s = runCatching { settingsRepo.snapshot() }.getOrNull() ?: return
    if (!s.fireworks) return
    val o = runCatching { taskRepo.statsOverview() }.getOrNull() ?: return
    if (o.todayCompleted > 0 && o.plannedToday == 0) {
        if (s.fireworksSound) FxSound.firework()
        CompletionFxBus.triggerFireworks()
    }
}

/**
 * 语音/文本解析出来的批量建任务：统一 id / 时间戳生成。
 * 只负责建任务，建完后的刷新（loadStats / loadTally）由各 ViewModel 自己决定，行为不变。
 */
internal suspend fun createParsedTasks(taskRepo: TaskRepository, items: List<ParsedTask>) {
    val now = System.currentTimeMillis()
    items.forEach { p ->
        taskRepo.create(
            Task(
                id = UUID.randomUUID().toString(),
                title = p.title,
                planDate = p.planDate,
                priority = p.priority,
                createdAt = now,
            ),
        )
    }
}

/**
 * 任务完成状态变化后轻量刷新常驻进度通知 1001：仅当 persistentProgressEnabled 开启时才发。
 * 不是常驻服务 —— 只读一次 statsOverview 并 notify，没有轮询。
 */
internal suspend fun refreshPersistentProgressAfterTaskChange() {
    runCatching { IslandNotification.refreshPersistentProgressIfEnabled(ServiceLocator.appContext) }
}
