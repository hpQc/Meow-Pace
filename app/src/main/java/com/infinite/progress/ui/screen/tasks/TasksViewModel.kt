package com.infinite.progress.ui.screen.tasks

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.infinite.progress.data.model.DailyTaskTally
import com.infinite.progress.data.model.Task
import com.infinite.progress.data.model.TaskQuery
import com.infinite.progress.data.model.TaskStatus
import com.infinite.progress.data.model.Top5Event
import com.infinite.progress.di.ServiceLocator
import com.infinite.progress.util.DateUtils
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate

/** 「每日任务」卡片的一行：任务标题 + 已完成 / 逾期。 */
data class DailyRow(val title: String, val completed: Int, val overdue: Int)

data class TasksUiState(
    /** 长期目标：有起止区间的进行中任务（页面上块）。 */
    val longTerm: List<Task> = emptyList(),
    /** 每日必做：今天还没完成的（页面上块后、底部「每日任务」分类）。 */
    val daily: List<Task> = emptyList(),
    /** 今天打卡：单日、计划日=今天的进行中任务（页面下块主区）。 */
    val today: List<Task> = emptyList(),
    val overdue: List<Task> = emptyList(),
    val future: List<Task> = emptyList(),
    val completed: List<Task> = emptyList(),
    val archived: List<Task> = emptyList(),
    val abandoned: List<Task> = emptyList(),
    /** 日期区间筛选结果（null = 未启用筛选）。 */
    val rangeResult: List<Task>? = null,
    val rangeFrom: String? = null,
    val rangeTo: String? = null,
    val selectedId: String? = null,
    val pendingDelete: Task? = null,
    /** 撤回「非今天」的任务前，先弹二次确认。 */
    val pendingUndo: Task? = null,
    /** 明日 TOP5（固定 5 个槽位，空标题表示未填）。 */
    val top5: List<Top5Event> = List(5) { Top5Event(it) },
    /** 以凌晨 4 点为界：4 点前仍算「今天」，TOP5 到次日 4 点才转换。 */
    val top5Date: String = DateUtils.tomorrow(),
    /** 每个每日任务的逐任务统计（taskId → expected/overdue/completed）。 */
    val dailyTally: List<DailyTaskTally> = emptyList(),
    /** 结合任务标题后的「每日任务」展示行（逐任务：标题 + 已完成/逾期）。 */
    val dailyRows: List<DailyRow> = emptyList(),
    /** 任务是否用两列瀑布流卡片（设置里可切）。 */
    val taskWaterfall: Boolean = false,
) {
    fun all(): List<Task> = longTerm + daily + today + overdue + future + completed + archived + abandoned
    fun byId(id: String?): Task? = rangeResult?.firstOrNull { it.id == id }
        ?: all().firstOrNull { it.id == id }
}

class TasksViewModel : ViewModel() {
    private val repo = ServiceLocator.taskRepository
    private val top5Repo = ServiceLocator.top5Repository
    private val settingsRepo = ServiceLocator.settingsRepository
    private val _ui = MutableStateFlow(TasksUiState())
    val ui: StateFlow<TasksUiState> = _ui.asStateFlow()

    init {
        // 到期的 TOP5 先转成普通任务（凌晨 4 点为界），再读快照
        viewModelScope.launch {
            top5Repo.convertDue(DateUtils.logicalToday())
            repo.refresh()
            loadTop5()
            loadTally()
        }
        // 跟随设置：任务横条 ↔ 两列瀑布流
        viewModelScope.launch {
            settingsRepo.settings.collect { s -> _ui.update { it.copy(taskWaterfall = s.taskWaterfall) } }
        }
        // 单一派生：一次遍历算出全部分组，避免 6 个 collector 各自重组
        viewModelScope.launch {
            repo.allTasks.collect { all ->
                val today = DateUtils.today()
                _ui.update { state ->
                    val groups = groupActiveTasks(all, today)
                    val manualOrder = compareBy<Task> { it.sort }.thenByDescending { it.createdAt }
                    val titles = all
                        .filter { it.daily && it.linkedPrevId == null }
                        .associate { it.id to it.title }
                    state.copy(
                        longTerm = groups.longTerm,
                        daily = groups.daily,
                        today = groups.today,
                        overdue = groups.overdue,
                        future = groups.future,
                        // 每日任务每次打卡都会生成一条永久已完成快照，已完成直接取 COMPLETED 列表。
                        completed = all.filter { it.status == TaskStatus.COMPLETED }.sortedWith(manualOrder),
                        archived = all.filter { it.status == TaskStatus.ARCHIVED },
                        abandoned = all.filter { it.status == TaskStatus.ABANDONED },
                        dailyRows = state.dailyTally.mapNotNull { r ->
                            titles[r.taskId]?.let { t -> DailyRow(t, r.completed, r.overdue) }
                        },
                    )
                }
            }
        }
    }

    fun save(task: Task) = viewModelScope.launch { repo.create(task); loadTally() }

    /** 每日任务逐任务统计刷新（Rust 结算后返回每个每日任务的 expected/overdue/completed）。 */
    private fun loadTally() = viewModelScope.launch {
        val list = runCatching { repo.dailyTally() }.getOrDefault(emptyList())
        _ui.update { state ->
            val titles = repo.allTasks.value
                .filter { it.daily && it.linkedPrevId == null }
                .associate { it.id to it.title }
            state.copy(
                dailyTally = list,
                // 只保留仍在任务快照里的每日任务，避免删除后统计里残留一条 taskId 长串
                dailyRows = list.mapNotNull { r -> titles[r.taskId]?.let { t -> DailyRow(t, r.completed, r.overdue) } },
            )
        }
    }

    /** 语音/文本解析出来的批量建任务。 */
    fun createTasks(items: List<com.infinite.progress.util.ParsedTask>) = viewModelScope.launch {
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
    }
    fun complete(id: String) = viewModelScope.launch {
        repo.complete(id)
        loadTally()
        maybeCelebrate()
    }

    /** 今日任务全部完成且开了烟花时，触发一场烟花 + 音效。 */
    private suspend fun maybeCelebrate() {
        val s = runCatching { settingsRepo.snapshot() }.getOrNull() ?: return
        if (!s.fireworks) return
        val o = runCatching { repo.statsOverview() }.getOrNull() ?: return
        if (o.todayCompleted > 0 && o.plannedToday == 0) {
            if (s.fireworksSound) com.infinite.progress.ui.component.FxSound.firework()
            com.infinite.progress.ui.component.CompletionFxBus.triggerFireworks()
        }
    }
    fun uncomplete(id: String) = viewModelScope.launch { repo.uncomplete(id); loadTally() }

    /** 撤回完成：今天的时间任务直接撤回；非今天的任务先弹二次确认。 */
    fun requestUndo(id: String) {
        val t = _ui.value.byId(id) ?: return
        if (t.planDate == DateUtils.today()) {
            viewModelScope.launch { repo.uncomplete(id) }
        } else {
            _ui.update { it.copy(pendingUndo = t) }
        }
    }

    fun confirmUndo() {
        val t = _ui.value.pendingUndo ?: return
        viewModelScope.launch { repo.uncomplete(t.id); loadTally() }
        _ui.update { it.copy(pendingUndo = null) }
    }

    fun cancelUndo() = _ui.update { it.copy(pendingUndo = null) }
    fun postpone(id: String) = viewModelScope.launch { repo.postpone(id) }
    fun abandon(id: String) = viewModelScope.launch { repo.abandon(id) }
    fun restore(id: String) = viewModelScope.launch { repo.restore(id) }
    fun archive(id: String) = viewModelScope.launch { repo.archive(id) }
    fun unarchive(id: String) = viewModelScope.launch { repo.unarchive(id) }

    fun select(id: String?) = _ui.update { it.copy(selectedId = id) }

    /** 拖动排序：按传入的任务 id 顺序重写 sort。 */
    fun reorder(orderedIds: List<String>) = viewModelScope.launch { repo.reorder(orderedIds) }

    private suspend fun loadTop5() {
        val date = _ui.value.top5Date
        val saved = top5Repo.list(date)
        val slots = (0 until 5).map { slot ->
            saved.firstOrNull { it.slot == slot } ?: Top5Event(slot)
        }
        _ui.update { it.copy(top5 = slots) }
    }

    /** 写某个槽位；空标题即清空该槽。 */
    fun setTop5(slot: Int, title: String) = viewModelScope.launch {
        val updated = _ui.value.top5.map { if (it.slot == slot) it.copy(title = title) else it }
        _ui.update { it.copy(top5 = updated) }
        top5Repo.save(_ui.value.top5Date, updated.filter { it.title.isNotBlank() })
    }

    /** 改时间：start~end；end 为 null 表示单日任务（回到打卡区）。 */
    fun setTaskTime(id: String, start: String, end: String?) = viewModelScope.launch {
        val t = _ui.value.byId(id) ?: repo.getById(id) ?: return@launch
        repo.create(t.copy(planDate = start, planEndDate = end))
    }

    fun requestDelete(id: String) {
        _ui.update { state -> state.copy(pendingDelete = state.byId(id)) }
    }

    fun confirmDelete() = viewModelScope.launch {
        _ui.value.pendingDelete?.let { repo.delete(it.id) }
        _ui.update { it.copy(pendingDelete = null) }
        loadTally()
    }

    fun cancelDelete() = _ui.update { it.copy(pendingDelete = null) }

    /** 日期区间筛选：单日传 from == to；两个都传 null 表示清除筛选。 */
    fun setRange(from: String?, to: String?) = viewModelScope.launch {
        if (from == null || to == null) {
            _ui.update {
                it.copy(rangeResult = null, rangeFrom = null, rangeTo = null, selectedId = null)
            }
            return@launch
        }
        _ui.update { it.copy(rangeFrom = from, rangeTo = to) }
        val query = TaskQuery(
            statuses = listOf(TaskStatus.ACTIVE, TaskStatus.COMPLETED, TaskStatus.ARCHIVED),
            rangeFrom = from,
            rangeTo = to,
            limit = 500,
        )
        val tasks = repo.observeTasks(query).first()
        _ui.update { it.copy(rangeResult = tasks) }
    }

    fun clearRange() = _ui.update {
        it.copy(rangeResult = null, rangeFrom = null, rangeTo = null)
    }
}
