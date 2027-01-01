package com.infinite.progress.di

import android.content.Context
import android.os.Build
import com.infinite.progress.BuildConfig
import com.infinite.progress.data.DebugConfig
import com.infinite.progress.data.DiaryRepository
import com.infinite.progress.data.ExportImportManager
import com.infinite.progress.data.HiddenCheckinRepository
import com.infinite.progress.data.agent.AgentBridgeClient
import com.infinite.progress.data.agent.AgentPluginAudit
import com.infinite.progress.data.agent.AgentPluginBridge
import com.infinite.progress.data.agent.AgentPluginStore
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
import com.infinite.progress.data.pomodoro.PomodoroController
import com.infinite.progress.data.pomodoro.PomodoroStore
import com.infinite.progress.data.pomodoro.toPomodoroConfig
import com.infinite.progress.util.PomodoroNotifications
import java.io.File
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
    lateinit var agentPluginStore: AgentPluginStore
        private set
    lateinit var agentPluginAudit: AgentPluginAudit
        private set
    lateinit var agentPluginBridge: AgentPluginBridge
        private set
    lateinit var agentBridgeClient: AgentBridgeClient
        private set
    lateinit var diaryRepository: DiaryRepository
        private set
    lateinit var hiddenCheckinRepository: HiddenCheckinRepository
        private set

    /** 番茄钟控制器：App 级单例，页面销毁不影响计时（第一版 7 节 / 第二版 4.3）。 */
    @Volatile
    private var pomodoro: PomodoroController? = null

    /**
     * 番茄钟控制器现在存 SQLite，构造时会立刻读一次状态；所以必须在 [NativeBridge.initDb] 之后再创建。
     * 由 AppBootstrap 在打开数据库后调用 [ensurePomodoro]；页面访问时若还没建也兜底创建。
     */
    val pomodoroController: PomodoroController
        get() = pomodoro ?: ensurePomodoro()

    @Synchronized
    fun ensurePomodoro(): PomodoroController {
        pomodoro?.let { return it }
        val app = appContext
        val controller = PomodoroController(
            // 文件只作为旧 pomodoro.json 的一次性迁移来源；新数据都在 app.db 里。
            store = PomodoroStore(File(app.filesDir, "pomodoro.json")),
            scope = appScope,
            configProvider = { settingsRepository.cached.toPomodoroConfig() },
            onPhaseEnded = { record, next ->
                val s = settingsRepository.cached
                PomodoroNotifications.phaseEnded(
                    app,
                    record,
                    next,
                    sound = s.pomodoroSoundEnabled,
                    vibrate = s.pomodoroVibrationEnabled,
                )
            },
            // SQLite 落盘移出主线程（记录/状态均由 persistLock 串行），主线程只做内存合并与界面刷新。
            persistDispatcher = Dispatchers.IO,
        )
        controller.startTicker()
        pomodoro = controller
        return controller
    }

    /** App 私有目录（数据页读 app.db 大小用）。 */
    lateinit var filesDir: String
        private set

    /** 全局 Context（通知/组件刷新用）。 */
    lateinit var appContext: Context
        private set

    fun init(context: Context) {
        val app = context.applicationContext
        // 必须最先初始化：后面选数据库文件 / 番茄钟落盘文件都要读它。
        DebugConfig.init(app)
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
        agentPluginStore = AgentPluginStore(app)
        agentPluginAudit = AgentPluginAudit()
        agentPluginBridge = AgentPluginBridge(taskRepository, agentPluginAudit)
        agentBridgeClient = AgentBridgeClient(
            router = agentPluginBridge,
            audit = agentPluginAudit,
            deviceName = listOfNotNull(Build.MANUFACTURER, Build.MODEL).joinToString(" ").trim().ifEmpty { "Android" },
            appVersion = BuildConfig.VERSION_NAME,
        )
        diaryRepository = DiaryRepository(appScope)
        hiddenCheckinRepository = HiddenCheckinRepository(appScope)
        // 番茄钟控制器延迟到数据库打开后再创建（见 ensurePomodoro / AppBootstrap）。
    }
}
