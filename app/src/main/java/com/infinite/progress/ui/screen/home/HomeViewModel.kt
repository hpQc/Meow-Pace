package com.infinite.progress.ui.screen.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.infinite.progress.data.model.DayActivity
import com.infinite.progress.data.model.StatsOverview
import com.infinite.progress.data.model.Task
import com.infinite.progress.data.model.TaskStatus
import com.infinite.progress.data.GitHubProfile
import com.infinite.progress.data.HomeModule
import com.infinite.progress.data.parseModuleOrder
import com.infinite.progress.di.ServiceLocator
import com.infinite.progress.util.DateUtils
import com.infinite.progress.util.ParsedTask
import com.infinite.progress.util.span
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import java.time.LocalDate

data class HomeModules(
    val overview: Boolean,
    val today: Boolean,
    val heatmap: Boolean,
    /** 首页模块的显示顺序（设置里可长按调整）。 */
    val order: List<HomeModule> = listOf(HomeModule.TODAY, HomeModule.HEATMAP, HomeModule.OVERVIEW),
)

data class HomeUiState(
    val overview: StatsOverview = StatsOverview(),
    val todayTasks: List<Task> = emptyList(),
    val doneToday: List<Task> = emptyList(),
    val archivedPreview: List<Task> = emptyList(),
    val abandoned: List<Task> = emptyList(),
    val heatmap: List<DayActivity> = emptyList(),
    /** 练习（节拍器）热力图数据，首页叠层切换用。 */
    val practiceDays: List<DayActivity> = emptyList(),
    /** 运动打卡热力图数据，首页叠层切换用。 */
    val workoutDays: List<DayActivity> = emptyList(),
    val heatmapYear: Int = LocalDate.now().year,
    val modules: HomeModules = HomeModules(true, true, true),
    val loading: Boolean = true,
    /** 下拉刷新进行中（首页顶部下拉时显示刷新指示器）。 */
    val refreshing: Boolean = false,
    /** 统计时间范围（贴片卡片用）。 */
    val range: com.infinite.progress.util.StatsRange = com.infinite.progress.util.StatsRange.MONTH,
    val customSpan: com.infinite.progress.util.DateSpan? = null,
    val rangeStats: com.infinite.progress.data.model.RangeStats = com.infinite.progress.data.model.RangeStats(),
)

class HomeViewModel : ViewModel() {
    private val repo = ServiceLocator.taskRepository
    private val settingsRepo = ServiceLocator.settingsRepository
    private val gitHubRepo = ServiceLocator.gitHubProfileRepository
    private val practiceRepo = ServiceLocator.practiceRepository
    private val workoutRepo = ServiceLocator.workoutRepository
    private val statsRepo = ServiceLocator.statsRepository

    /** 留言板登录后的 GitHub 身份；未登录为 null（首页右上角就不占位）。 */
    val profile: StateFlow<GitHubProfile?> = gitHubRepo.profile
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _ui = MutableStateFlow(HomeUiState())
    val ui: StateFlow<HomeUiState> = _ui.asStateFlow()

    init {
        // 只用一条派生流：设置 + 任务快照 → 一次算出所有分组。
        // 之前 5 个 collector 各自 update，一次打卡会触发 5 次重组，是卡顿主因之一。
        viewModelScope.launch {
            combine(settingsRepo.settings, repo.allTasks) { s, all ->
                val today = DateUtils.today()
                val activeToday = all.filter { it.status == TaskStatus.ACTIVE && it.planDate == today }
                val pending = activeToday.filterNot { it.daily && it.lastDoneDate == today }
                // 每日任务的「今天已完成」现在是一条永久已完成快照（status=COMPLETED, planDate=今天），
                // 直接由下面 completedToday 命中，不用再把 lastDoneDate==今天 的每日任务重复加进来。
                val completedToday = all.filter {
                    it.status == TaskStatus.COMPLETED && it.planDate == today
                }
                // 与打卡页一致的手动顺序：sort 升序，退回创建时间倒序
                val manualOrder = compareBy<Task> { it.sort }.thenByDescending { it.createdAt }
                Triple(
                    HomeModules(
                        overview = s.homeModuleOverview,
                        today = s.homeModuleToday,
                        heatmap = s.homeModuleHeatmap,
                        order = parseModuleOrder(s.homeModuleOrder),
                    ),
                    pending.sortedWith(manualOrder) to completedToday.sortedWith(manualOrder),
                    all.filter { it.status == TaskStatus.ARCHIVED }.take(5) to
                        all.filter { it.status == TaskStatus.ABANDONED }.take(50),
                )
            }.collect { (modules, todayPair, otherPair) ->
                val (pending, done) = todayPair
                val (archived, abandoned) = otherPair
                _ui.update {
                    it.copy(
                        modules = modules,
                        todayTasks = pending,
                        doneToday = done,
                        archivedPreview = archived,
                        abandoned = abandoned,
                    )
                }
            }
        }
        // 每日必做跨天滚动：每个 ViewModel 生命周期只做一次
        viewModelScope.launch {
            repo.rollDaily()
            loadStats()
        }
        // 留言板登录过就顺手拿一次头像/用户名（每进程仅一次，失败静默）
        viewModelScope.launch {
            gitHubRepo.ensureProfile()
            gitHubRepo.refreshOnce()
        }
    }

    private fun loadStats() {
        viewModelScope.launch { loadStatsNow() }
    }

    private suspend fun loadStatsNow() {
        val overview = repo.statsOverview()
        val year = _ui.value.heatmapYear
        val heat = repo.heatmap(year)
        val practice = practiceRepo.days(year)
        val workout = workoutRepo.days(year)
        _ui.update {
            it.copy(
                overview = overview,
                heatmap = heat,
                practiceDays = practice,
                workoutDays = workout,
                loading = false,
            )
        }
        loadRangeStats()
    }

    /** 切换统计范围：重算贴片卡片的数字。 */
    fun setRange(range: com.infinite.progress.util.StatsRange, custom: com.infinite.progress.util.DateSpan? = null) {
        _ui.update { it.copy(range = range, customSpan = custom ?: it.customSpan) }
        viewModelScope.launch { loadRangeStats() }
    }

    private suspend fun loadRangeStats() {
        val cur = _ui.value
        val span = cur.range.span(cur.customSpan)
        val stats = statsRepo.range(span.from, span.to)
        _ui.update { it.copy(rangeStats = stats) }
    }

    fun complete(id: String) = viewModelScope.launch {
        repo.complete(id)
        loadStats()
        maybeCelebrate()
    }

    private suspend fun maybeCelebrate() {
        val s = runCatching { settingsRepo.snapshot() }.getOrNull() ?: return
        if (!s.fireworks) return
        val o = runCatching { repo.statsOverview() }.getOrNull() ?: return
        if (o.todayCompleted > 0 && o.plannedToday == 0) {
            if (s.fireworksSound) com.infinite.progress.ui.component.FxSound.firework()
            com.infinite.progress.ui.component.CompletionFxBus.triggerFireworks()
        }
    }

    fun uncomplete(id: String) = viewModelScope.launch {
        repo.uncomplete(id)
        loadStats()
    }

    fun restore(id: String) = viewModelScope.launch {
        repo.restore(id)
        loadStats()
    }

    /** 首页顶部下拉刷新：重新拉任务快照 + 今日工作台统计。
     *  转圈状态必须 100% 会结束：try/finally + 超时 + 兜底定时器三重保险，避免偶发卡在"刷新中"。 */
    fun refresh() {
        if (_ui.value.refreshing) return
        _ui.update { it.copy(refreshing = true) }
        viewModelScope.launch {
            try {
                withTimeout(10_000) {
                    runCatching { repo.refresh() }
                    loadStatsNow()
                }
            } catch (_: Throwable) {
                // 超时/异常都吞掉，关键是 finally 一定把 refreshing 关掉
            } finally {
                _ui.update { it.copy(refreshing = false) }
            }
        }
        // 兜底：即使上面的统计某次真的卡住，也保证最迟 11s 一定收掉转圈
        viewModelScope.launch {
            delay(11_000)
            if (_ui.value.refreshing) _ui.update { it.copy(refreshing = false) }
        }
    }

    fun linkGitHub(login: String) = viewModelScope.launch { gitHubRepo.setLogin(login) }

    fun unlinkGitHub() = viewModelScope.launch { gitHubRepo.clear() }

    /** 语音/文本解析出来的批量建任务。 */
    fun createTasks(items: List<ParsedTask>) = viewModelScope.launch {
        val now = System.currentTimeMillis()
        items.forEach { p ->
            repo.create(
                Task(
                    id = java.util.UUID.randomUUID().toString(),
                    title = p.title,
                    planDate = p.planDate,
                    priority = p.priority,
                    createdAt = now,
                ),
            )
        }
        loadStats()
    }
}
