package com.infinite.progress.di

import android.content.Context
import com.infinite.progress.data.ExportImportManager
import com.infinite.progress.data.GiscusRepository
import com.infinite.progress.data.GitHubProfileRepository
import com.infinite.progress.data.PracticeRepository
import com.infinite.progress.data.RustPracticeRepository
import com.infinite.progress.data.RustTaskRepository
import com.infinite.progress.data.RustOmikujiRepository
import com.infinite.progress.data.StatsRepository
import com.infinite.progress.data.SettingsRepository
import com.infinite.progress.data.TaskRepository
import com.infinite.progress.data.Top5Repository
import com.infinite.progress.data.RustTop5Repository
import com.infinite.progress.data.WorkoutRepository
import com.infinite.progress.data.RustWorkoutRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** 轻量手写 DI：全 App 单例仓库，避免引入 DI 框架。 */
object ServiceLocator {
    lateinit var appScope: CoroutineScope
        private set
    lateinit var taskRepository: TaskRepository
        private set
    lateinit var settingsRepository: SettingsRepository
        private set
    lateinit var giscusRepository: GiscusRepository
        private set
    lateinit var exportImportManager: ExportImportManager
        private set
    lateinit var practiceRepository: PracticeRepository
        private set
    lateinit var workoutRepository: WorkoutRepository
        private set
    lateinit var gitHubProfileRepository: GitHubProfileRepository
        private set
    lateinit var top5Repository: Top5Repository
        private set
    lateinit var omikujiRepository: RustOmikujiRepository
        private set
    lateinit var statsRepository: StatsRepository
        private set

    /** App 私有目录（数据页读 app.db 大小用）。 */
    lateinit var filesDir: String
        private set

    /** 全局 Context（通知/组件刷新用）。 */
    lateinit var appContext: Context
        private set

    fun init(context: Context) {
        val app = context.applicationContext
        appContext = app
        filesDir = app.filesDir.absolutePath
        appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        taskRepository = RustTaskRepository(appScope)
        settingsRepository = SettingsRepository(app)
        giscusRepository = GiscusRepository(app)
        exportImportManager = ExportImportManager(app, settingsRepository)
        practiceRepository = RustPracticeRepository()
        workoutRepository = RustWorkoutRepository()
        gitHubProfileRepository = GitHubProfileRepository(settingsRepository)
        top5Repository = RustTop5Repository()
        omikujiRepository = RustOmikujiRepository()
        statsRepository = StatsRepository()
    }
}
