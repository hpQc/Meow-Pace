package com.infinite.progress.data

import android.util.Log
import com.infinite.progress.data.model.DayActivity
import com.infinite.progress.data.model.DailyTaskTally
import com.infinite.progress.data.model.Page
import com.infinite.progress.data.model.StatsOverview
import com.infinite.progress.data.model.Task
import com.infinite.progress.data.model.TaskQuery
import com.infinite.progress.data.model.TaskStatus
import com.infinite.progress.rust.NativeBridge
import com.infinite.progress.util.DateUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private const val TAG = "RustTaskRepository"

/**
 * 统一写入口（01 §7）：首页快捷打卡与打卡页 CRUD 全部走此接口，禁止各页各写一套。
 */
interface TaskRepository {
    /**
     * 全量任务快照。页面应只订阅这一条流并在内存里派生需要的分组，
     * 避免"按分组监听"导致一次写操作触发多次重组。
     */
    val allTasks: StateFlow<List<Task>>

    fun observeTasks(query: TaskQuery): Flow<List<Task>>
    suspend fun create(task: Task)
    suspend fun complete(id: String)
    suspend fun uncomplete(id: String)
    suspend fun postpone(id: String)
    suspend fun abandon(id: String)
    suspend fun restore(id: String)
    suspend fun archive(id: String)
    suspend fun unarchive(id: String)
    suspend fun delete(id: String)
    /** 按给定顺序重写一批任务的 sort（0..n-1），用于长按拖动排序。 */
    suspend fun reorder(orderedIds: List<String>)
    suspend fun getById(id: String): Task?
    suspend fun statsOverview(): StatsOverview
    /** 每日任务逐任务统计：每个原始每日任务一行（应做/逾期/已完成=反推）。 */
    suspend fun dailyTally(): List<DailyTaskTally>
    suspend fun heatmap(year: Int): List<DayActivity>
    /** 每日必做任务滚到今天（每次读取前调用，跨天自动出现）。 */
    suspend fun rollDaily()
    /** 直接确保并返回最新全量任务列表（供冷启动后尚未订阅 allTasks 的调用方使用）。 */
    suspend fun allTasksNow(): List<Task> = allTasks.value
    fun refresh()
}

/**
 * 性能要点：不再"分组独立查询"。
 * 之前首页 5 个 + 打卡页 6 个 collector，每次写操作会触发 11 次 JNI 全表查询 + JSON 反序列化，
 * 冷启动和连续操作都会明显卡。现在改成：写操作后只查 **一次** 全量快照，各页面在内存里过滤。
 * 任务量级是个人待办（几十~几百条），内存过滤的成本远低于跨 JNI 往返。
 */
class RustTaskRepository(
    private val scope: CoroutineScope,
    private val json: Json = AppJson,
) : TaskRepository {

    private val _all = MutableStateFlow<List<Task>>(emptyList())
    override val allTasks: StateFlow<List<Task>> = _all.asStateFlow()

    init {
        scope.launch { reload() }
    }

    override fun observeTasks(query: TaskQuery): Flow<List<Task>> = _all.map { filter(it, query) }

    private suspend fun reload() = withContext(Dispatchers.IO) {
        if (!NativeBridge.available) return@withContext
        val page = runCatching {
            json.decodeFromString<Page<Task>>(
                NativeBridge.queryTasks(
                    json.encodeToString(TaskQuery.serializer(), TaskQuery(limit = 1000)),
                ),
            )
        }.onFailure { Log.w(TAG, "reload queryTasks failed", it) }.getOrNull()
        _all.value = page?.items ?: emptyList()
    }

    private suspend fun mutate(block: () -> Unit) {
        withContext(Dispatchers.IO) {
            runCatching { block() }.onFailure { Log.w(TAG, "mutate failed", it) }
        }
        reload()
    }

    override suspend fun create(task: Task) = mutate { NativeBridge.upsertTask(json.encodeToString(Task.serializer(), task)) }
    override suspend fun complete(id: String) = mutate { NativeBridge.completeTask(id, DateUtils.nowMillis()) }
    override suspend fun uncomplete(id: String) = mutate { NativeBridge.uncompleteTask(id, DateUtils.nowMillis()) }
    override suspend fun postpone(id: String) = mutate { NativeBridge.postponeTask(id, DateUtils.today()) }
    override suspend fun abandon(id: String) = mutate { NativeBridge.abandonTask(id, DateUtils.nowMillis()) }
    override suspend fun restore(id: String) = mutate { NativeBridge.restoreTask(id) }
    override suspend fun archive(id: String) = mutate { NativeBridge.archiveTask(id, DateUtils.nowMillis()) }
    override suspend fun unarchive(id: String) = mutate { NativeBridge.unarchiveTask(id) }
    override suspend fun delete(id: String) = mutate { NativeBridge.deleteTask(id) }

    override suspend fun reorder(orderedIds: List<String>) = withContext(Dispatchers.IO) {
        // 一次事务里批量改 sort，只重查一次，避免拖动一下触发 N 次全量刷新
        val byId = _all.value.associateBy { it.id }
        orderedIds.forEachIndexed { index, id ->
            val t = byId[id] ?: return@forEachIndexed
            runCatching {
                NativeBridge.upsertTask(json.encodeToString(Task.serializer(), t.copy(sort = index.toLong())))
            }.onFailure { Log.w(TAG, "reorder upsertTask($id) failed", it) }
        }
        reload()
    }

    override suspend fun getById(id: String): Task? = _all.value.firstOrNull { it.id == id }

    override suspend fun statsOverview(): StatsOverview = withContext(Dispatchers.IO) {
        if (!NativeBridge.available) return@withContext StatsOverview()
        runCatching { json.decodeFromString<StatsOverview>(NativeBridge.statsOverview(DateUtils.nowMillis())) }
            .onFailure { Log.w(TAG, "statsOverview failed", it) }
            .getOrDefault(StatsOverview())
    }

    override suspend fun dailyTally(): List<DailyTaskTally> =
        withContext(Dispatchers.IO) {
            if (!NativeBridge.available) return@withContext emptyList()
            runCatching {
                json.decodeFromString<List<DailyTaskTally>>(
                    NativeBridge.dailyTally(DateUtils.nowMillis()),
                )
            }.onFailure { Log.w(TAG, "dailyTally failed", it) }.getOrDefault(emptyList())
        }

    override suspend fun heatmap(year: Int): List<DayActivity> = withContext(Dispatchers.IO) {
        if (!NativeBridge.available) return@withContext emptyList()
        runCatching { json.decodeFromString<List<DayActivity>>(NativeBridge.heatmapBuckets(year)) }
            .onFailure { Log.w(TAG, "heatmap($year) failed", it) }
            .getOrDefault(emptyList())
    }

    override suspend fun allTasksNow(): List<Task> {
        if (_all.value.isEmpty() && NativeBridge.available) {
            reload()
        }
        return _all.value
    }

    override fun refresh() {
        scope.launch { reload() }
    }

    override suspend fun rollDaily() {
        // 同一天只滚一次：切回主页会重建 ViewModel，重复执行等于白跑一次写库 + 全量重查
        val today = DateUtils.today()
        if (lastRollDate == today) return
        withContext(Dispatchers.IO) {
            if (!NativeBridge.available) return@withContext
            runCatching { NativeBridge.rollDailyForward(today) }
                .onFailure { Log.w(TAG, "rollDailyForward($today) failed", it) }
        }
        lastRollDate = today
        reload()
    }

    @Volatile
    private var lastRollDate: String? = null

    /** 与 Rust `query_tasks` 同口径的内存过滤。 */
    private fun filter(all: List<Task>, q: TaskQuery): List<Task> {
        var seq = all.asSequence()
        q.statuses?.takeIf { it.isNotEmpty() }?.let { sts ->
            val set = sts.toSet()
            seq = seq.filter { it.status in set }
        }
        q.planDateEq?.let { eq -> seq = seq.filter { it.planDate == eq } }
        q.planDateFrom?.let { from -> seq = seq.filter { it.planDate >= from } }
        q.planDateTo?.let { to -> seq = seq.filter { it.planDate <= to } }
        q.rangeFrom?.let { from -> seq = seq.filter { it.planDate >= from } }
        q.rangeTo?.let { to -> seq = seq.filter { it.planDate <= to } }
        q.dailyOnly?.let { only -> seq = seq.filter { it.daily == only } }
        q.keyword?.takeIf { it.isNotBlank() }?.let { kw ->
            seq = seq.filter { it.title.contains(kw, true) || it.note.contains(kw, true) }
        }
        val sorted = seq.sortedWith(
            compareByDescending<Task> { it.planDate }.thenByDescending { it.createdAt },
        )
        val offset = (q.offset ?: 0).coerceAtLeast(0)
        val limit = (q.limit ?: 200).coerceIn(1, 1000)
        return sorted.drop(offset).take(limit).toList()
    }
}
