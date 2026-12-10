package com.infinite.progress.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

/** 全局唯一 DataStore（settings + giscus 同库，避免同文件多实例）。 */
private val Context.appDataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

@Serializable
enum class ThemeMode { FOLLOW_SYSTEM, WHITE, DARK_GRAY, DARK_BLACK, MONET }

@Serializable
enum class NightMode { FOLLOW_SYSTEM, LIGHT, DARK }

/** 完成任务时的反馈动效：无 / 破碎 / 溶解。 */
@Serializable
enum class CompleteEffect(val label: String) {
    NONE("无"),
    SHATTER("破碎"),
    DISSOLVE("溶解"),
}

/** 引用 01 §6 的 Settings 键。 */
@Serializable
data class Settings(
    val themeMode: ThemeMode = ThemeMode.WHITE,
    val nightMode: NightMode = NightMode.FOLLOW_SYSTEM,
    val monetEnabled: Boolean = true,
    val motionEnabled: Boolean = true,
    /** 预测式返回（返回手势可预览上一页）；关闭后返回是普通切换。 */
    val predictiveBackEnabled: Boolean = true,
    val homeModuleOverview: Boolean = true,
    val homeModuleToday: Boolean = true,
    val homeModuleHeatmap: Boolean = true,
    /** 首页模块顺序（逗号分隔的 HomeModule 名），默认：今日待办 → 热力图 → 贴片卡片。 */
    val homeModuleOrder: String = "TODAY,HEATMAP,OVERVIEW",
    /** 任务横条卡片 ↔ 两列瀑布流（打卡待办 + 首页今日待办）；关闭恢复横条。 */
    val taskWaterfall: Boolean = false,
    val imageCacheDays: Int = 7,
    val imageCacheMaxMb: Int = 128,
    // 节拍器上次的设定（记住用户调过的 BPM/拍号/细分）
    val metronomeBpm: Int = 100,
    val metronomeBeats: Int = 4,
    val metronomeNoteValue: Int = 4,
    val metronomeSubdivision: Int = 1,
    // 番茄钟（更多 → 番茄闹钟）：时长与提醒开关，随时长改下一阶段生效
    val pomodoroFocusMinutes: Int = 25,
    val pomodoroShortBreakMinutes: Int = 5,
    val pomodoroLongBreakMinutes: Int = 15,
    val pomodoroLongBreakInterval: Int = 4,
    val pomodoroDailyGoal: Int = 8,
    val pomodoroAutoStartNext: Boolean = false,
    val pomodoroSoundEnabled: Boolean = true,
    val pomodoroVibrationEnabled: Boolean = true,
    // 专注背景音（第一版 ambient.js）：现场合成噪声，只在专注进行中播放
    val pomodoroAmbientEnabled: Boolean = false,
    val pomodoroAmbientType: String = "rain",
    val pomodoroAmbientVolume: Int = 40,
    /** 番茄钟页无操作一段时间后进入 OLED 纯黑省电模式（图像会缓慢移动防烧屏）。 */
    val pomodoroIdleBlackEnabled: Boolean = true,
    val pomodoroIdleBlackSeconds: Int = 60,
    // 留言板登录后的 GitHub 身份（用于首页右上角头像/用户名，避免每次重新请求）
    val githubLogin: String? = null,
    val githubAvatar: String? = null,
    /** GitHub 上自定义的显示名（如 QWQ），没有则用 login。 */
    val githubName: String? = null,
    /** 留言板登录态 Cookie（github.com / giscus.app），重装或清缓存后用来恢复登录。 */
    val githubCookie: String? = null,
    val giscusCookie: String? = null,
    /** 灵动岛常驻（澎湃OS 焦点通知，尽力适配）。 */
    val islandEnabled: Boolean = false,
    /** 摇一摇抽签（默认关，需在设置开启）。 */
    val shakeToDraw: Boolean = false,
    // 猫猫提醒（屏幕使用时长管控）：到点用猫猫视频通话全屏拦截
    val catEnabled: Boolean = false,
    val catLimitMinutes: Int = 60,
    /** 要监控的包名（逗号分隔）与其显示名（同序，逗号分隔）。 */
    val catPackages: String = "",
    val catPackageLabels: String = "",
    /** 练习页上次停留的 Tab（0 节拍器 / 1 运动打卡），重开 App 恢复。 */
    val practiceTab: Int = 0,
    /** 完成任务反馈：动效 / 程序化音效 / 烟花 / 烟花音效。 */
    val completeEffect: CompleteEffect = CompleteEffect.SHATTER,
    val completeSound: Boolean = true,
    val fireworks: Boolean = false,
    val fireworksSound: Boolean = true,
    /** 抽签保底计数、保底阈值、音效/震动。 */
    val omikujiPity: Int = 0,
    val omikujiPityThreshold: Int = 10,
    val omikujiSound: Boolean = true,
    val omikujiVibrate: Boolean = true,
    // 更新检测（本机状态，不随导入恢复）：最近一次检测日期 / 当天已请求次数 / 已发现的新版本号 / 是否已得到确定结果
    // updateCheckResolved=false 表示上次是 404（还没发布 Release）或网络失败，允许当天再试一次（一天最多 2 次）
    val updateCheckDate: String = "",
    val updateCheckCount: Int = 0,
    val newVersionAvailable: String? = null,
    val updateCheckResolved: Boolean = false,
)

/** 首页模块（03 §4、06 §6）：隐藏≠删数据；至少保留一个。 */
enum class HomeModule(val label: String) {
    OVERVIEW("贴片卡片"),
    TODAY("今日待办"),
    HEATMAP("热力图");

    fun on(s: Settings): Boolean = when (this) {
        OVERVIEW -> s.homeModuleOverview
        TODAY -> s.homeModuleToday
        HEATMAP -> s.homeModuleHeatmap
    }

    fun canToggleOff(s: Settings): Boolean = !on(s) || HomeModule.entries.count { it.on(s) } > 1
}

/** 把设置里的顺序字符串解析成模块列表（容错：缺的补到末尾，未知的丢弃）。 */
fun parseModuleOrder(raw: String): List<HomeModule> {
    val parsed = raw.split(',').mapNotNull { n ->
        HomeModule.entries.firstOrNull { it.name == n.trim() }
    }.distinct()
    return parsed + HomeModule.entries.filterNot { it in parsed }
}

private inline fun <reified T : Enum<T>> enumOrDefault(name: String?, def: T): T =
    name?.let { runCatching { enumValueOf<T>(it) }.getOrNull() } ?: def

/** 老默认顺序（贴片卡片在热力图前）迁到新默认，避免用户还停在上一次的默认值上。 */
private fun migrateOrder(raw: String?): String =
    if (raw == null || raw == "TODAY,OVERVIEW,HEATMAP") "TODAY,HEATMAP,OVERVIEW" else raw

class SettingsRepository(private val context: Context) {

    /** 设置是否已经读到过：用来挡住"切深色偶现闪白"的闪屏。 */
    private val _loaded = MutableStateFlow(false)
    val loaded: StateFlow<Boolean> = _loaded.asStateFlow()

    /** 同步快照：番茄钟控制器在后台线程要读时长配置，等不到 Flow 的第一次发射。 */
    @Volatile
    var cached: Settings = Settings()
        private set

    private object K {
        val THEME = stringPreferencesKey("theme_mode")
        val NIGHT = stringPreferencesKey("night_mode")
        val MONET = booleanPreferencesKey("monet_enabled")
        val MOTION = booleanPreferencesKey("motion_enabled")
        val PREDICTIVE_BACK = booleanPreferencesKey("predictive_back_enabled")
        val MOD_OVERVIEW = booleanPreferencesKey("home_module_overview")
        val MOD_TODAY = booleanPreferencesKey("home_module_today")
        val MOD_HEATMAP = booleanPreferencesKey("home_module_heatmap")
        val MOD_ORDER = stringPreferencesKey("home_module_order")
        val TASK_WATERFALL = booleanPreferencesKey("task_waterfall")
        val UPD_CHECK_DATE = stringPreferencesKey("update_check_date")
        val UPD_CHECK_COUNT = intPreferencesKey("update_check_count")
        val UPD_NEW_VERSION = stringPreferencesKey("new_version_available")
        val UPD_CHECK_RESOLVED = booleanPreferencesKey("update_check_resolved")
        val CACHE_DAYS = intPreferencesKey("image_cache_days")
        val CACHE_MB = intPreferencesKey("image_cache_max_mb")
        val METRO_BPM = intPreferencesKey("metronome_bpm")
        val METRO_BEATS = intPreferencesKey("metronome_beats")
        val METRO_NOTE = intPreferencesKey("metronome_note_value")
        val METRO_SUB = intPreferencesKey("metronome_subdivision")
        val POMO_FOCUS = intPreferencesKey("pomodoro_focus_minutes")
        val POMO_SHORT = intPreferencesKey("pomodoro_short_break_minutes")
        val POMO_LONG = intPreferencesKey("pomodoro_long_break_minutes")
        val POMO_INTERVAL = intPreferencesKey("pomodoro_long_break_interval")
        val POMO_GOAL = intPreferencesKey("pomodoro_daily_goal")
        val POMO_AUTO = booleanPreferencesKey("pomodoro_auto_start_next")
        val POMO_SOUND = booleanPreferencesKey("pomodoro_sound_enabled")
        val POMO_VIB = booleanPreferencesKey("pomodoro_vibration_enabled")
        val POMO_AMB_ENABLED = booleanPreferencesKey("pomodoro_ambient_enabled")
        val POMO_AMB_TYPE = stringPreferencesKey("pomodoro_ambient_type")
        val POMO_AMB_VOL = intPreferencesKey("pomodoro_ambient_volume")
        val POMO_IDLE_BLACK = booleanPreferencesKey("pomodoro_idle_black_enabled")
        val POMO_IDLE_SECONDS = intPreferencesKey("pomodoro_idle_black_seconds")
        val GH_LOGIN = stringPreferencesKey("github_login")
        val GH_AVATAR = stringPreferencesKey("github_avatar")
        val GH_NAME = stringPreferencesKey("github_name")
        val GH_COOKIE = stringPreferencesKey("github_cookie")
        val GISCUS_COOKIE = stringPreferencesKey("giscus_cookie")
        val ISLAND = booleanPreferencesKey("island_enabled")
        val SHAKE_DRAW = booleanPreferencesKey("shake_to_draw")
        val CAT_ENABLED = booleanPreferencesKey("cat_enabled")
        val CAT_LIMIT = intPreferencesKey("cat_limit_minutes")
        val CAT_PACKAGES = stringPreferencesKey("cat_packages")
        val CAT_LABELS = stringPreferencesKey("cat_package_labels")
        val PRACTICE_TAB = intPreferencesKey("practice_tab")
        val FX_EFFECT = stringPreferencesKey("complete_effect")
        val FX_SOUND = booleanPreferencesKey("complete_sound")
        val FIREWORKS = booleanPreferencesKey("fireworks")
        val FIREWORKS_SOUND = booleanPreferencesKey("fireworks_sound")
        val OMI_PITY = intPreferencesKey("omikuji_pity")
        val OMI_THRESH = intPreferencesKey("omikuji_pity_threshold")
        val OMI_SOUND = booleanPreferencesKey("omikuji_sound")
        val OMI_VIB = booleanPreferencesKey("omikuji_vibrate")
    }

    /** 同步缓存：WebView 的 factory 是同步的，读不到 DataStore，就先从这里取。 */
    @Volatile
    var cachedGitHubCookie: String? = null
        private set
    @Volatile
    var cachedGiscusCookie: String? = null
        private set

    val settings: Flow<Settings> = context.appDataStore.data.map { p ->
        _loaded.value = true
        cachedGitHubCookie = p[K.GH_COOKIE]
        cachedGiscusCookie = p[K.GISCUS_COOKIE]
        Settings(
            themeMode = enumOrDefault(p[K.THEME], ThemeMode.WHITE),
            nightMode = enumOrDefault(p[K.NIGHT], NightMode.FOLLOW_SYSTEM),
            monetEnabled = p[K.MONET] ?: false,
            motionEnabled = p[K.MOTION] ?: true,
            predictiveBackEnabled = p[K.PREDICTIVE_BACK] ?: true,
            homeModuleOverview = p[K.MOD_OVERVIEW] ?: true,
            homeModuleToday = p[K.MOD_TODAY] ?: true,
            homeModuleHeatmap = p[K.MOD_HEATMAP] ?: true,
            homeModuleOrder = migrateOrder(p[K.MOD_ORDER]),
            taskWaterfall = p[K.TASK_WATERFALL] ?: false,
            imageCacheDays = p[K.CACHE_DAYS] ?: 7,
            imageCacheMaxMb = p[K.CACHE_MB] ?: 128,
            metronomeBpm = p[K.METRO_BPM] ?: 100,
            metronomeBeats = p[K.METRO_BEATS] ?: 4,
            metronomeNoteValue = p[K.METRO_NOTE] ?: 4,
            metronomeSubdivision = p[K.METRO_SUB] ?: 1,
            pomodoroFocusMinutes = p[K.POMO_FOCUS] ?: 25,
            pomodoroShortBreakMinutes = p[K.POMO_SHORT] ?: 5,
            pomodoroLongBreakMinutes = p[K.POMO_LONG] ?: 15,
            pomodoroLongBreakInterval = p[K.POMO_INTERVAL] ?: 4,
            pomodoroDailyGoal = p[K.POMO_GOAL] ?: 8,
            pomodoroAutoStartNext = p[K.POMO_AUTO] ?: false,
            pomodoroSoundEnabled = p[K.POMO_SOUND] ?: true,
            pomodoroVibrationEnabled = p[K.POMO_VIB] ?: true,
            pomodoroAmbientEnabled = p[K.POMO_AMB_ENABLED] ?: false,
            pomodoroAmbientType = p[K.POMO_AMB_TYPE] ?: "rain",
            pomodoroAmbientVolume = p[K.POMO_AMB_VOL] ?: 40,
            pomodoroIdleBlackEnabled = p[K.POMO_IDLE_BLACK] ?: true,
            pomodoroIdleBlackSeconds = p[K.POMO_IDLE_SECONDS] ?: 60,
            githubLogin = p[K.GH_LOGIN],
            githubAvatar = p[K.GH_AVATAR],
            githubName = p[K.GH_NAME],
            githubCookie = p[K.GH_COOKIE],
            giscusCookie = p[K.GISCUS_COOKIE],
            islandEnabled = p[K.ISLAND] ?: false,
            shakeToDraw = p[K.SHAKE_DRAW] ?: false,
            catEnabled = p[K.CAT_ENABLED] ?: false,
            catLimitMinutes = p[K.CAT_LIMIT] ?: 60,
            catPackages = p[K.CAT_PACKAGES] ?: "",
            catPackageLabels = p[K.CAT_LABELS] ?: "",
            practiceTab = p[K.PRACTICE_TAB] ?: 0,
            completeEffect = enumOrDefault(p[K.FX_EFFECT], CompleteEffect.SHATTER),
            completeSound = p[K.FX_SOUND] ?: true,
            fireworks = p[K.FIREWORKS] ?: false,
            fireworksSound = p[K.FIREWORKS_SOUND] ?: true,
            omikujiPity = p[K.OMI_PITY] ?: 0,
            omikujiPityThreshold = p[K.OMI_THRESH] ?: 10,
            omikujiSound = p[K.OMI_SOUND] ?: true,
            omikujiVibrate = p[K.OMI_VIB] ?: true,
            updateCheckDate = p[K.UPD_CHECK_DATE] ?: "",
            updateCheckCount = p[K.UPD_CHECK_COUNT] ?: 0,
            newVersionAvailable = p[K.UPD_NEW_VERSION],
            updateCheckResolved = p[K.UPD_CHECK_RESOLVED] ?: false,
        ).also { cached = it }
    }

    suspend fun snapshot(): Settings = settings.first()

    /** 供导出打包 settings.json 使用。 */
    suspend fun toJson(): String = runCatching {
        AppJson.encodeToString(Settings.serializer(), settings.first())
    }.getOrDefault("{}")

    suspend fun setThemeMode(v: ThemeMode) = context.appDataStore.edit { it[K.THEME] = v.name }
    suspend fun setNightMode(v: NightMode) = context.appDataStore.edit { it[K.NIGHT] = v.name }
    suspend fun setMonet(v: Boolean) = context.appDataStore.edit { it[K.MONET] = v }
    suspend fun setMotion(v: Boolean) = context.appDataStore.edit { it[K.MOTION] = v }
    suspend fun setPredictiveBack(v: Boolean) = context.appDataStore.edit { it[K.PREDICTIVE_BACK] = v }
    suspend fun setIslandEnabled(v: Boolean) = context.appDataStore.edit { it[K.ISLAND] = v }
    suspend fun setShakeToDraw(v: Boolean) = context.appDataStore.edit { it[K.SHAKE_DRAW] = v }

    /** 保存猫猫提醒设置（开关/每日时长/监控应用列表）。 */
    suspend fun saveCat(enabled: Boolean, limitMinutes: Int, packages: List<String>, labels: List<String>) =
        context.appDataStore.edit { p ->
            p[K.CAT_ENABLED] = enabled
            p[K.CAT_LIMIT] = limitMinutes.coerceIn(1, 24 * 60)
            p[K.CAT_PACKAGES] = packages.joinToString(",")
            p[K.CAT_LABELS] = labels.joinToString(",")
        }
    suspend fun savePracticeTab(v: Int) = context.appDataStore.edit { it[K.PRACTICE_TAB] = v }
    suspend fun setCompleteEffect(v: CompleteEffect) = context.appDataStore.edit { it[K.FX_EFFECT] = v.name }
    suspend fun setCompleteSound(v: Boolean) = context.appDataStore.edit { it[K.FX_SOUND] = v }
    suspend fun setFireworks(v: Boolean) = context.appDataStore.edit { it[K.FIREWORKS] = v }
    suspend fun setFireworksSound(v: Boolean) = context.appDataStore.edit { it[K.FIREWORKS_SOUND] = v }
    suspend fun setOmikujiPity(v: Int) = context.appDataStore.edit { it[K.OMI_PITY] = v }
    suspend fun setOmikujiThreshold(v: Int) = context.appDataStore.edit { it[K.OMI_THRESH] = v }
    suspend fun setOmikujiSound(v: Boolean) = context.appDataStore.edit { it[K.OMI_SOUND] = v }
    suspend fun setOmikujiVibrate(v: Boolean) = context.appDataStore.edit { it[K.OMI_VIB] = v }
    suspend fun setCacheMb(v: Int) = context.appDataStore.edit { it[K.CACHE_MB] = v }
    suspend fun setCacheDays(v: Int) = context.appDataStore.edit { it[K.CACHE_DAYS] = v }
    suspend fun setTaskWaterfall(v: Boolean) = context.appDataStore.edit { it[K.TASK_WATERFALL] = v }

    /** 保存更新检测状态：当天请求次数、已发现的新版本、是否已得到确定结果（404=false，可当天再试）。 */
    suspend fun saveUpdateCheck(date: String, count: Int, newVersion: String?, resolved: Boolean) =
        context.appDataStore.edit { p ->
            p[K.UPD_CHECK_DATE] = date
            p[K.UPD_CHECK_COUNT] = count
            if (newVersion.isNullOrBlank()) p.remove(K.UPD_NEW_VERSION) else p[K.UPD_NEW_VERSION] = newVersion
            p[K.UPD_CHECK_RESOLVED] = resolved
        }

    /** 记住节拍器设置（BPM / 拍号 / 细分），下次打开沿用。 */
    suspend fun saveMetronome(bpm: Int, beats: Int, noteValue: Int, subdivision: Int) =
        context.appDataStore.edit { p ->
            p[K.METRO_BPM] = bpm
            p[K.METRO_BEATS] = beats
            p[K.METRO_NOTE] = noteValue
            p[K.METRO_SUB] = subdivision
        }

    /** 记住番茄钟设置（时长 / 间隔 / 目标 / 自动开始 / 提醒）。 */
    suspend fun savePomodoro(
        focusMinutes: Int,
        shortBreakMinutes: Int,
        longBreakMinutes: Int,
        longBreakInterval: Int,
        dailyGoal: Int,
        autoStartNext: Boolean,
        soundEnabled: Boolean,
        vibrationEnabled: Boolean,
        ambientEnabled: Boolean,
        ambientType: String,
        ambientVolume: Int,
        idleBlackEnabled: Boolean,
        idleBlackSeconds: Int,
    ) = context.appDataStore.edit { p ->
        p[K.POMO_FOCUS] = focusMinutes.coerceIn(1, 180)
        p[K.POMO_SHORT] = shortBreakMinutes.coerceIn(1, 60)
        p[K.POMO_LONG] = longBreakMinutes.coerceIn(1, 120)
        p[K.POMO_INTERVAL] = longBreakInterval.coerceIn(2, 12)
        p[K.POMO_GOAL] = dailyGoal.coerceIn(1, 40)
        p[K.POMO_AUTO] = autoStartNext
        p[K.POMO_SOUND] = soundEnabled
        p[K.POMO_VIB] = vibrationEnabled
        p[K.POMO_AMB_ENABLED] = ambientEnabled
        p[K.POMO_AMB_TYPE] = if (ambientType in listOf("rain", "waves", "fan")) ambientType else "rain"
        p[K.POMO_AMB_VOL] = ambientVolume.coerceIn(0, 100)
        p[K.POMO_IDLE_BLACK] = idleBlackEnabled
        p[K.POMO_IDLE_SECONDS] = idleBlackSeconds.coerceIn(30, 120)
    }

    /** 留言板登录后缓存 GitHub 身份（首页右上角展示）。 */
    suspend fun saveGitHubProfile(login: String, name: String?, avatar: String) =
        context.appDataStore.edit { p ->
            p[K.GH_LOGIN] = login
            p[K.GH_AVATAR] = avatar
            if (name.isNullOrBlank()) p.remove(K.GH_NAME) else p[K.GH_NAME] = name
        }

    /** 记住留言板登录态 Cookie：覆盖安装/清缓存后能自动恢复，不用重新登录。 */
    suspend fun saveGitHubCookies(github: String?, giscus: String?) {
        cachedGitHubCookie = github
        cachedGiscusCookie = giscus
        context.appDataStore.edit { p ->
            if (github.isNullOrBlank()) p.remove(K.GH_COOKIE) else p[K.GH_COOKIE] = github
            if (giscus.isNullOrBlank()) p.remove(K.GISCUS_COOKIE) else p[K.GISCUS_COOKIE] = giscus
        }
    }

    /** 取消关联：清掉缓存的 GitHub 身份与登录 Cookie。 */
    suspend fun clearGitHubProfile() = context.appDataStore.edit { p ->
        p.remove(K.GH_LOGIN)
        p.remove(K.GH_AVATAR)
        p.remove(K.GH_NAME)
        p.remove(K.GH_COOKIE)
        p.remove(K.GISCUS_COOKIE)
    }

    suspend fun setModuleOrder(order: List<HomeModule>) = context.appDataStore.edit { p ->
        p[K.MOD_ORDER] = order.joinToString(",") { it.name }
    }

    suspend fun setModule(m: HomeModule, on: Boolean) = context.appDataStore.edit { p ->        when (m) {
            HomeModule.OVERVIEW -> p[K.MOD_OVERVIEW] = on
            HomeModule.TODAY -> p[K.MOD_TODAY] = on
            HomeModule.HEATMAP -> p[K.MOD_HEATMAP] = on
        }
    }

    /** 导入时整体恢复设置（读 zip 内 settings.json 后一次性写回）。 */
    suspend fun apply(s: Settings) = context.appDataStore.edit { p ->
        p[K.THEME] = s.themeMode.name
        p[K.NIGHT] = s.nightMode.name
        p[K.MONET] = s.monetEnabled
        p[K.MOTION] = s.motionEnabled
        p[K.PREDICTIVE_BACK] = s.predictiveBackEnabled
        p[K.MOD_OVERVIEW] = s.homeModuleOverview
        p[K.MOD_TODAY] = s.homeModuleToday
        p[K.MOD_HEATMAP] = s.homeModuleHeatmap
        p[K.MOD_ORDER] = s.homeModuleOrder
        p[K.TASK_WATERFALL] = s.taskWaterfall
        p[K.CACHE_DAYS] = s.imageCacheDays
        p[K.CACHE_MB] = s.imageCacheMaxMb
        p[K.METRO_BPM] = s.metronomeBpm
        p[K.METRO_BEATS] = s.metronomeBeats
        p[K.METRO_NOTE] = s.metronomeNoteValue
        p[K.METRO_SUB] = s.metronomeSubdivision
        p[K.POMO_FOCUS] = s.pomodoroFocusMinutes
        p[K.POMO_SHORT] = s.pomodoroShortBreakMinutes
        p[K.POMO_LONG] = s.pomodoroLongBreakMinutes
        p[K.POMO_INTERVAL] = s.pomodoroLongBreakInterval
        p[K.POMO_GOAL] = s.pomodoroDailyGoal
        p[K.POMO_AUTO] = s.pomodoroAutoStartNext
        p[K.POMO_SOUND] = s.pomodoroSoundEnabled
        p[K.POMO_VIB] = s.pomodoroVibrationEnabled
        p[K.POMO_AMB_ENABLED] = s.pomodoroAmbientEnabled
        p[K.POMO_AMB_TYPE] = s.pomodoroAmbientType
        p[K.POMO_AMB_VOL] = s.pomodoroAmbientVolume
        p[K.POMO_IDLE_BLACK] = s.pomodoroIdleBlackEnabled
        p[K.POMO_IDLE_SECONDS] = s.pomodoroIdleBlackSeconds
        s.githubLogin?.let { p[K.GH_LOGIN] = it }
        s.githubAvatar?.let { p[K.GH_AVATAR] = it }
        s.githubName?.let { p[K.GH_NAME] = it }
        s.githubCookie?.let { p[K.GH_COOKIE] = it }
        s.giscusCookie?.let { p[K.GISCUS_COOKIE] = it }
        p[K.ISLAND] = s.islandEnabled
        p[K.SHAKE_DRAW] = s.shakeToDraw
        p[K.CAT_ENABLED] = s.catEnabled
        p[K.CAT_LIMIT] = s.catLimitMinutes
        p[K.CAT_PACKAGES] = s.catPackages
        p[K.CAT_LABELS] = s.catPackageLabels
        p[K.PRACTICE_TAB] = s.practiceTab
        p[K.FX_EFFECT] = s.completeEffect.name
        p[K.FX_SOUND] = s.completeSound
        p[K.FIREWORKS] = s.fireworks
        p[K.FIREWORKS_SOUND] = s.fireworksSound
        p[K.OMI_PITY] = s.omikujiPity
        p[K.OMI_THRESH] = s.omikujiPityThreshold
        p[K.OMI_SOUND] = s.omikujiSound
        p[K.OMI_VIB] = s.omikujiVibrate
    }
}

/** Giscus 配置（老文档 6.5；06 §1 入口）。 */
@Serializable
data class GiscusConfig(
    val repo: String = "hpQc/discuss",
    val repoId: String = "R_kgDOPK8D9Q",
    // 该 category_id 对应的分类名是 Announcements（经 GitHub API 核对），必须与 id 一致否则 giscus 报错
    val category: String = "Announcements",
    val categoryId: String = "DIC_kwDOPK8D9c4Cs0-Y",
    val mapping: String = "pathname",
    val term: String = "",
    val theme: String = "preferred_color_scheme",
    val lang: String = "zh-CN",
    val reactionsEnabled: Boolean = true,
    val emitMetadata: Boolean = false,
    val inputPosition: String = "top",
) {
    fun isConfigured(): Boolean = repo.isNotBlank() && repoId.isNotBlank() && categoryId.isNotBlank()

    /**
     * 注意：giscus 没有 client.html 这个页面（实测 404）。
     * 官方 embed 入口是 https://giscus.app/client.js —— 必须自己包一个 HTML 再注入，
     * 所以这里返回 client.js 的带参地址，由 WebView 侧用 data: 页面加载。
     */
    fun toClientJsUrl(): String {
        fun enc(s: String): String = java.net.URLEncoder.encode(s, "UTF-8")
        return buildString {
            append("https://giscus.app/client.js?")
            append("repo=").append(enc(repo)).append('&')
            append("repoId=").append(enc(repoId)).append('&')
            append("category=").append(enc(category)).append('&')
            append("categoryId=").append(enc(categoryId)).append('&')
            append("mapping=").append(enc(mapping)).append('&')
            if (term.isNotBlank()) append("term=").append(enc(term)).append('&')
            append("theme=").append(enc(theme)).append('&')
            append("lang=").append(enc(lang)).append('&')
            append("reactionsEnabled=").append(if (reactionsEnabled) "1" else "0").append('&')
            append("emitMetadata=").append(if (emitMetadata) "1" else "0").append('&')
            append("inputPosition=").append(enc(inputPosition))
        }
    }

    /** 包一层 HTML 去加载 client.js（背景透明，铺满整个 WebView）。 */
    fun toEmbedHtml(): String = """
        <!DOCTYPE html>
        <html><head>
        <meta charset="utf-8">
        <meta name="viewport" content="width=device-width, initial-scale=1">
        <style>
          html,body{margin:0;padding:0;background:transparent;}
          .giscus{max-width:100%;}
        </style>
        </head><body>
        <script src="${toClientJsUrl()}"
          data-repo="$repo"
          data-repo-id="$repoId"
          data-category="$category"
          data-category-id="$categoryId"
          data-mapping="$mapping"
          data-term="$term"
          data-strict="0"
          data-reactions-enabled="${if (reactionsEnabled) 1 else 0}"
          data-emit-metadata="${if (emitMetadata) 1 else 0}"
          data-input-position="$inputPosition"
          data-theme="$theme"
          data-lang="$lang"
          crossorigin="anonymous"
          async>
        </script>
        </body></html>
    """.trimIndent()
}

class GiscusRepository(private val context: Context) {

    private object K {
        val REPO = stringPreferencesKey("giscus_repo")
        val REPO_ID = stringPreferencesKey("giscus_repo_id")
        val CATEGORY = stringPreferencesKey("giscus_category")
        val CATEGORY_ID = stringPreferencesKey("giscus_category_id")
        val MAPPING = stringPreferencesKey("giscus_mapping")
        val TERM = stringPreferencesKey("giscus_term")
        val THEME = stringPreferencesKey("giscus_theme")
        val LANG = stringPreferencesKey("giscus_lang")
        val REACTIONS = booleanPreferencesKey("giscus_reactions")
        val EMIT = booleanPreferencesKey("giscus_emit_metadata")
        val INPUT = stringPreferencesKey("giscus_input_position")
    }

    val config: Flow<GiscusConfig> = context.appDataStore.data.map { p ->
        // 未配置过时用内置默认（hpQc/discuss），这样开箱即可看到留言板
        val d = GiscusConfig()
        GiscusConfig(
            repo = p[K.REPO] ?: d.repo,
            repoId = p[K.REPO_ID] ?: d.repoId,
            category = p[K.CATEGORY] ?: d.category,
            categoryId = p[K.CATEGORY_ID] ?: d.categoryId,
            mapping = p[K.MAPPING] ?: d.mapping,
            term = p[K.TERM] ?: d.term,
            theme = p[K.THEME] ?: d.theme,
            lang = p[K.LANG] ?: d.lang,
            reactionsEnabled = p[K.REACTIONS] ?: d.reactionsEnabled,
            emitMetadata = p[K.EMIT] ?: d.emitMetadata,
            inputPosition = p[K.INPUT] ?: d.inputPosition,
        )
    }

    suspend fun save(c: GiscusConfig) = context.appDataStore.edit { p ->
        p[K.REPO] = c.repo
        p[K.REPO_ID] = c.repoId
        p[K.CATEGORY] = c.category
        p[K.CATEGORY_ID] = c.categoryId
        p[K.MAPPING] = c.mapping
        p[K.TERM] = c.term
        p[K.THEME] = c.theme
        p[K.LANG] = c.lang
        p[K.REACTIONS] = c.reactionsEnabled
        p[K.EMIT] = c.emitMetadata
        p[K.INPUT] = c.inputPosition
    }
}
