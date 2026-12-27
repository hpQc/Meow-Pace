@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.infinite.progress.ui.screen.home

import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.infinite.progress.data.AppJson
import com.infinite.progress.data.DebugConfig
import com.infinite.progress.data.appDataStore
import com.infinite.progress.di.ServiceLocator
import com.infinite.progress.rust.NativeBridge
import com.infinite.progress.ui.component.ContainerTransformOverlay
import com.infinite.progress.ui.component.ScrollToTopEffect
import com.infinite.progress.ui.icons.AppIcons
import com.infinite.progress.ui.nav.rememberTabScrollState
import com.infinite.progress.util.DateUtils
import java.time.LocalDate
import java.time.YearMonth
import java.util.UUID
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.encodeToString

/** 主页可切换的四个视图。 */
enum class HomeView(val label: String, val subtitle: String) {
    WORKBENCH("今日工作台", "原有首页内容"),
    HIDDEN_CHECKIN("私密打卡", "隐藏的习惯记录"),
    SOP("SOP", "标准作业流程"),
    PEST_SWOT("PEST / SWOT", "宏观环境与战略分析"),
    FOUR_P("4P", "营销组合面板"),
}

// ---------------------------------------------------------------------------
// 持久化模型（SOP / PEST·SWOT / 4P 存 Rust SQLite v17，首页视图仍存 DataStore）
// ---------------------------------------------------------------------------

@Serializable
data class SopStep(
    val id: String = "",
    val text: String = "",
    val done: Boolean = false,
)

@Serializable
data class SopProcedure(
    val id: String = "",
    val title: String = "",
    val steps: List<SopStep> = emptyList(),
    /** 每日完成模式：开启后勾选进度按当天逻辑日期（当地 04:00 起算）存 sop_log，跨天重置显示。 */
    val dailyMode: Boolean = false,
)

@Serializable
data class HomeFrameworkData(
    val sop: List<SopProcedure> = emptyList(),
    /** 象限要点文本：key 为 pest_* / swot_* / fourp_*。 */
    val quadrants: Map<String, String> = emptyMap(),
)

/** 与 Rust sop_item 表对应（schema v17）。 */
@Serializable
internal data class SopItemDto(
    val id: String = "",
    val title: String = "",
    val stepsJson: String = "[]",
    val dailyMode: Boolean = false,
    val sort: Int = 0,
    val createdAt: Long = 0L,
)

/** 与 Rust sop_log 表对应（schema v17）。doneStepsJson 为已勾选步骤 id 的 JSON 数组。 */
@Serializable
internal data class SopLogDto(
    val date: String = "",
    val sopId: String = "",
    val doneStepsJson: String = "[]",
    val completed: Boolean = false,
    val at: Long = 0L,
)

private val quadrantMapSerializer = MapSerializer(String.serializer(), String.serializer())

private fun encodeQuadrants(m: Map<String, String>): String =
    AppJson.encodeToString(quadrantMapSerializer, m)

private fun encodeSteps(steps: List<SopStep>): String =
    AppJson.encodeToString(ListSerializer(SopStep.serializer()), steps)

private fun encodeStringList(list: List<String>): String =
    AppJson.encodeToString(ListSerializer(String.serializer()), list)

internal fun decodeDoneSteps(json: String?): List<String> {
    if (json.isNullOrBlank()) return emptyList()
    return runCatching {
        AppJson.decodeFromString(ListSerializer(String.serializer()), json)
    }.getOrDefault(emptyList())
}

/**
 * 轻量 Store：当前主页视图（DataStore）+ SOP / PEST·SWOT / 4P 面板数据（Rust SQLite v17）。
 *
 * 旧版本把整个 [HomeFrameworkData] 存在 DataStore 的 `home_frameworks_json` 键里；
 * 升级后首次加载、且新表为空、且不在测试库模式时自动导入一次并清掉旧键，保证数据不丢且测试库隔离。
 */
class HomeFrameworksStore(private val context: Context) {
    private object K {
        val VIEW = stringPreferencesKey("home_view")
        val FRAMEWORKS = stringPreferencesKey("home_frameworks_json")
    }

    companion object {
        private const val KEY_QUADRANTS = "framework_quadrants"
        private const val ALL_DATES_FROM = "0000-01-01"
        private const val ALL_DATES_TO = "9999-12-31"

        @Volatile
        private var instance: HomeFrameworksStore? = null

        /** 进程内单例：从二级页返回或预测返回 A1 预览时直接复用内存缓存，避免首帧闪白/重载。 */
        fun get(context: Context): HomeFrameworksStore =
            instance ?: synchronized(this) {
                instance ?: HomeFrameworksStore(context.applicationContext).also { instance = it }
            }
    }

    private val _view = MutableStateFlow<HomeView?>(null)
    val cachedView: HomeView?
        get() = _view.value

    private val _data = MutableStateFlow<HomeFrameworkData?>(null)
    val cachedData: HomeFrameworkData?
        get() = _data.value

    private val _logs = MutableStateFlow<List<SopLogDto>>(emptyList())
    internal val logs: StateFlow<List<SopLogDto>> = _logs.asStateFlow()
    private val _today = MutableStateFlow(DateUtils.logicalToday())
    val today: StateFlow<String> = _today.asStateFlow()
    private val createdAtById = mutableMapOf<String, Long>()
    private var loaded = false
    private val loadMutex = Mutex()

    val view: Flow<HomeView> = context.appDataStore.data.map { p ->
        val raw = p[K.VIEW]
        (HomeView.entries.firstOrNull { it.name == raw } ?: HomeView.WORKBENCH).also { _view.value = it }
    }

    val data: Flow<HomeFrameworkData> = flow {
        ensureLoaded()
        if (_today.value != DateUtils.logicalToday()) refresh()
        emitAll(_data.filterNotNull())
    }

    private suspend fun ensureLoaded() {
        loadMutex.withLock {
            if (!loaded) {
                reloadLocked()
                loaded = true
            }
        }
    }

    /** 重新从 SQLite（或降级 DataStore）载入；跨天时由面板定时调用以重置每日 SOP 显示。 */
    suspend fun refresh() {
        loadMutex.withLock { reloadLocked() }
    }

    /** 逻辑日变化时才刷新，避免无意义重载。 */
    suspend fun refreshIfDayChanged() {
        if (_today.value != DateUtils.logicalToday()) refresh()
    }

    private suspend fun reloadLocked() {
        val today = DateUtils.logicalToday()
        _today.value = today
        if (NativeBridge.available) {
            // 一次性迁移旧 DataStore JSON：仅真实库 + 新表为空；测试库模式绝不搬运真实数据。
            val empty = runCatching { NativeBridge.frameworkIsEmpty() }.getOrDefault(false)
            if (empty && !DebugConfig.onTestDb) migrateLegacyStore()

            val quadrants = runCatching {
                val raw = NativeBridge.frameworkGetState(KEY_QUADRANTS)
                if (raw.isBlank()) emptyMap() else AppJson.decodeFromString(quadrantMapSerializer, raw)
            }.getOrDefault(emptyMap())
            val items = runCatching {
                AppJson.decodeFromString(ListSerializer(SopItemDto.serializer()), NativeBridge.sopList())
            }.getOrDefault(emptyList())
            val logs = runCatching {
                AppJson.decodeFromString(
                    ListSerializer(SopLogDto.serializer()),
                    NativeBridge.sopListLogs(ALL_DATES_FROM, ALL_DATES_TO),
                )
            }.getOrDefault(emptyList())
            createdAtById.clear()
            items.forEach { createdAtById[it.id] = it.createdAt }
            _logs.value = logs
            val todayLogs = logs.filter { it.date == today }.associateBy { it.sopId }
            _data.value = HomeFrameworkData(
                sop = items.map { it.toProcedure(todayLogs[it.id]) },
                quadrants = quadrants,
            )
        } else {
            // 原生库不可用（极端降级）：退回旧 DataStore JSON 行为
            val prefs = context.appDataStore.data.first()
            val raw = prefs[K.FRAMEWORKS]
            _data.value = if (raw.isNullOrBlank()) {
                HomeFrameworkData()
            } else {
                runCatching { AppJson.decodeFromString(HomeFrameworkData.serializer(), raw) }
                    .getOrDefault(HomeFrameworkData())
            }
            _logs.value = emptyList()
        }
    }

    private fun SopItemDto.toProcedure(todayLog: SopLogDto?): SopProcedure {
        val stored = runCatching {
            AppJson.decodeFromString(ListSerializer(SopStep.serializer()), stepsJson)
        }.getOrDefault(emptyList())
        val steps = if (dailyMode) {
            val doneIds = decodeDoneSteps(todayLog?.doneStepsJson).toSet()
            stored.map { it.copy(done = it.id in doneIds) }
        } else {
            stored
        }
        return SopProcedure(id = id, title = title, steps = steps, dailyMode = dailyMode)
    }

    /** 旧 DataStore JSON → SQLite 的一次性自动迁移（仅真实库且新表为空时调用）。 */
    private suspend fun migrateLegacyStore() {
        val prefs = context.appDataStore.data.first()
        val raw = prefs[K.FRAMEWORKS] ?: return
        val legacy = runCatching {
            AppJson.decodeFromString(HomeFrameworkData.serializer(), raw)
        }.getOrNull() ?: return
        val now = System.currentTimeMillis()
        legacy.sop.forEachIndexed { index, p ->
            val id = p.id.ifBlank { UUID.randomUUID().toString() }
            val dto = SopItemDto(
                id = id,
                title = p.title,
                stepsJson = encodeSteps(p.steps),
                dailyMode = p.dailyMode,
                sort = index,
                createdAt = now + index,
            )
            runCatching {
                NativeBridge.sopUpsert(AppJson.encodeToString(SopItemDto.serializer(), dto))
            }
        }
        runCatching { NativeBridge.frameworkSetState(KEY_QUADRANTS, encodeQuadrants(legacy.quadrants)) }
        context.appDataStore.edit { it.remove(K.FRAMEWORKS) }
    }

    suspend fun setView(v: HomeView) {
        _view.value = v
        context.appDataStore.edit { it[K.VIEW] = v.name }
    }

    /**
     * 保存整份框架数据：
     *  - 象限要点写入 framework_state；
     *  - SOP 模板写入 sop_item（每日模式只存模板步骤，done 归零）；
     *  - 每日模式 SOP 的当日勾选写入 sop_log（逻辑日 YYYY-MM-DD，跨天自动新起一行）；
     *  - 已删除的 SOP 调 sopDelete 级联清理其历史日志。
     */
    suspend fun saveData(d: HomeFrameworkData) {
        val prev = _data.value
        if (!NativeBridge.available) {
            _data.value = d
            context.appDataStore.edit {
                it[K.FRAMEWORKS] = AppJson.encodeToString(HomeFrameworkData.serializer(), d)
            }
            return
        }
        val today = DateUtils.logicalToday()
        _today.value = today
        val now = System.currentTimeMillis()

        if (prev == null || prev.quadrants != d.quadrants) {
            runCatching { NativeBridge.frameworkSetState(KEY_QUADRANTS, encodeQuadrants(d.quadrants)) }
        }

        val prevIds = prev?.sop?.map { it.id }?.toSet() ?: emptySet()
        val nextIds = d.sop.map { it.id }.toSet()
        val removedIds = prevIds - nextIds
        removedIds.forEach { id -> runCatching { NativeBridge.sopDelete(id) } }
        var nextLogs = _logs.value.filterNot { it.sopId in removedIds }

        d.sop.forEachIndexed { index, p ->
            val templateSteps = if (p.dailyMode) p.steps.map { it.copy(done = false) } else p.steps
            val dto = SopItemDto(
                id = p.id,
                title = p.title,
                stepsJson = encodeSteps(templateSteps),
                dailyMode = p.dailyMode,
                sort = index,
                createdAt = createdAtById[p.id] ?: now,
            )
            createdAtById[p.id] = dto.createdAt
            runCatching {
                NativeBridge.sopUpsert(AppJson.encodeToString(SopItemDto.serializer(), dto))
            }
            if (p.dailyMode) {
                val prevP = prev?.sop?.firstOrNull { it.id == p.id }
                val wasDaily = prevP?.dailyMode == true
                val doneChanged = prev == null || prevP == null || !wasDaily ||
                    prevP.steps.map { it.id to it.done } != p.steps.map { it.id to it.done }
                if (doneChanged && (p.steps.isNotEmpty() || wasDaily)) {
                    val doneIds = p.steps.filter { it.done }.map { it.id }
                    val log = SopLogDto(
                        date = today,
                        sopId = p.id,
                        doneStepsJson = encodeStringList(doneIds),
                        completed = p.steps.isNotEmpty() && doneIds.size == p.steps.size,
                        at = now,
                    )
                    runCatching {
                        NativeBridge.sopSaveLog(AppJson.encodeToString(SopLogDto.serializer(), log))
                    }
                    nextLogs = nextLogs.filterNot { it.date == today && it.sopId == p.id } + log
                }
            }
        }
        _logs.value = nextLogs
        _data.value = d
    }
}

// ---------------------------------------------------------------------------
// 视图切换浮层
// ---------------------------------------------------------------------------

private fun homeViewIcon(v: HomeView): ImageVector = when (v) {
    HomeView.WORKBENCH -> AppIcons.Home
    HomeView.HIDDEN_CHECKIN -> AppIcons.CheckCircle
    HomeView.SOP -> AppIcons.Checklist
    HomeView.PEST_SWOT -> AppIcons.Star
    HomeView.FOUR_P -> AppIcons.Bolt
}

/** 主页视图切换菜单：从右下角 FAB 位置用容器变换展开。 */
@Composable
fun HomeViewSwitchOverlay(
    origin: Rect,
    current: HomeView,
    onSelect: (HomeView) -> Unit,
    onDismiss: () -> Unit,
    hiddenCheckinEnabled: Boolean = false,
) {
    ContainerTransformOverlay(origin = origin, onDismiss = onDismiss) { maxHeight, close ->
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = maxHeight)
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("切换首页视图", style = MaterialTheme.typography.titleLarge)
            Text(
                "选择主页要显示的面板，选择会自动保存",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            HomeView.entries.forEach { v ->
                // 隐藏打卡总开关关闭时，视图切换列表不展示它的入口（数据不受影响）。
                if (v == HomeView.HIDDEN_CHECKIN && !hiddenCheckinEnabled) return@forEach
                val selected = v == current
                Surface(
                    onClick = {
                        onSelect(v)
                        close()
                    },
                    shape = RoundedCornerShape(16.dp),
                    color = if (selected) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    },
                    border = BorderStroke(
                        1.dp,
                        if (selected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.outlineVariant
                        },
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            homeViewIcon(v),
                            contentDescription = null,
                            tint = if (selected) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.primary
                            },
                            modifier = Modifier.size(22.dp),
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                v.label,
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = if (selected) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                            )
                            Text(
                                v.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (selected) {
                                    MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        }
                        if (selected) {
                            Icon(
                                AppIcons.Check,
                                contentDescription = "当前视图",
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = close) { Text("关闭") }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// 面板主体
// ---------------------------------------------------------------------------

@Composable
fun HomeFrameworksPanel(
    view: HomeView,
    store: HomeFrameworksStore,
    modifier: Modifier = Modifier,
) {
    var data by remember(store) { mutableStateOf(store.cachedData) }
    var logs by remember(store) { mutableStateOf(store.logs.value) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(store) {
        store.data.collect { data = it }
    }
    LaunchedEffect(store) {
        store.logs.collect { logs = it }
    }
    // 跨过当地 04:00 逻辑日边界时自动刷新，让每日 SOP 的当天显示归零（历史保留在 sop_log）。
    LaunchedEffect(store, view) {
        if (view == HomeView.SOP) {
            while (true) {
                delay(20_000)
                runCatching { store.refreshIfDayChanged() }
            }
        }
    }

    val current = data
    if (current == null) {
        Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                "正在载入…",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }

    val onDataChange: (HomeFrameworkData) -> Unit = { next ->
        data = next
        scope.launch { store.saveData(next) }
    }
    var quadrantEdit by remember { mutableStateOf<QuadrantEditTarget?>(null) }
    var sopDelete by remember { mutableStateOf<SopDeleteConfirm?>(null) }
    // 私密打卡的新建 / 编辑与删除确认浮层：和 quadrantEdit / sopDelete 一样提到滚动容器外层 Box 渲染。
    var hiddenEditor by remember { mutableStateOf<HiddenItemEditorTarget?>(null) }
    var hiddenDelete by remember { mutableStateOf<HiddenDeleteTarget?>(null) }
    var hiddenLogDelete by remember { mutableStateOf<HiddenLogDeleteTarget?>(null) }
    val hiddenRepo = remember { ServiceLocator.hiddenCheckinRepository }

    val panelScrollState = rememberTabScrollState("home_${view.name}")
    ScrollToTopEffect(panelScrollState)
    Box(modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .verticalScroll(panelScrollState),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                Modifier
                    .widthIn(max = 840.dp)
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                when (view) {
                    HomeView.SOP -> SopPanel(
                        data = current,
                        logs = logs,
                        onDataChange = onDataChange,
                        onDeleteRequest = { sopDelete = it },
                    )
                    HomeView.PEST_SWOT -> PestSwotPanel(
                        data = current,
                        onEditQuadrant = { def, initial, origin ->
                            quadrantEdit = QuadrantEditTarget(def, initial, origin)
                        },
                    )
                    HomeView.FOUR_P -> FourPPanel(
                        data = current,
                        onEditQuadrant = { def, initial, origin ->
                            quadrantEdit = QuadrantEditTarget(def, initial, origin)
                        },
                    )
                    HomeView.HIDDEN_CHECKIN -> HiddenCheckinPanel(
                        onEditorRequest = { hiddenEditor = it },
                        onDeleteRequest = { hiddenDelete = it },
                        onDeleteLogRequest = { hiddenLogDelete = it },
                    )
                    HomeView.WORKBENCH -> Unit
                }
            }
        }

        quadrantEdit?.let { target ->
            QuadrantEditDialog(
                def = target.def,
                initial = target.initial,
                origin = target.origin,
                onDismiss = { quadrantEdit = null },
                onSave = { text ->
                    onDataChange(current.copy(quadrants = current.quadrants + (target.def.key to text)))
                },
            )
        }

        // SOP 删除确认：容器变换浮层从对应的删除图标（boundsInRoot）平滑展开，不再用 AlertDialog。
        sopDelete?.let { target ->
            SopDeleteOverlay(
                target = target,
                onDismiss = { sopDelete = null },
                onConfirm = {
                    val step = target.step
                    val next = if (step == null) {
                        current.copy(sop = current.sop.filterNot { it.id == target.procedure.id })
                    } else {
                        current.copy(
                            sop = current.sop.map { p ->
                                if (p.id != target.procedure.id) p
                                else p.copy(steps = p.steps.filterNot { it.id == step.id })
                            },
                        )
                    }
                    onDataChange(next)
                },
            )
        }

        // 私密打卡：新建 / 编辑项目浮层 + 删除确认浮层（必须在 verticalScroll 外的本层 Box 里渲染）。
        hiddenEditor?.let { target ->
            HiddenItemEditorOverlay(
                target = target,
                onDismiss = { hiddenEditor = null },
                onSave = { item ->
                    scope.launch { runCatching { hiddenRepo.upsertItem(item) } }
                    hiddenEditor = null
                },
                nextSort = target.nextSort,
            )
        }
        hiddenDelete?.let { target ->
            HiddenDeleteConfirmOverlay(
                target = target,
                onDismiss = { hiddenDelete = null },
                onConfirm = {
                    scope.launch { runCatching { hiddenRepo.deleteItem(target.item.id) } }
                    hiddenDelete = null
                },
            )
        }
        hiddenLogDelete?.let { target ->
            HiddenLogDeleteConfirmOverlay(
                target = target,
                onDismiss = { hiddenLogDelete = null },
                onConfirm = {
                    scope.launch { runCatching { hiddenRepo.deleteLog(target.log.id) } }
                    hiddenLogDelete = null
                },
            )
        }
    }
}

/** 与主页 DashboardCard 一致的卡片底座（大圆角 + surfaceContainer + 纯黑主题下靠描边分层）。 */
@Composable
private fun FrameworkCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        shadowElevation = 1.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
    ) {
        Column(
            Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content,
        )
    }
}

@Composable
private fun PanelIntro(title: String, subtitle: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, style = MaterialTheme.typography.titleLarge)
        Text(
            subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

// ---------------------------------------------------------------------------
// SOP
// ---------------------------------------------------------------------------

/** SOP 删除确认目标：step == null 表示删除整条流程；origin 是对应删除图标的 boundsInRoot()。 */
private data class SopDeleteConfirm(
    val procedure: SopProcedure,
    val step: SopStep? = null,
    val origin: Rect = Rect.Zero,
)

@Composable
private fun SopPanel(
    data: HomeFrameworkData,
    logs: List<SopLogDto>,
    onDataChange: (HomeFrameworkData) -> Unit,
    onDeleteRequest: (SopDeleteConfirm) -> Unit,
) {
    var adding by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<SopProcedure?>(null) }
    // 「日历统计」折叠栏默认收起：进入 SOP 页先看到流程，点击才展开日历图。
    var calendarExpanded by remember { mutableStateOf(false) }

    FrameworkCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                PanelIntro(
                    title = "SOP · 标准作业流程",
                    subtitle = "把常用流程写成卡片，逐步勾选",
                )
            }
            Spacer(Modifier.width(8.dp))
            Button(
                onClick = { adding = true },
                shape = RoundedCornerShape(50),
            ) {
                Icon(AppIcons.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("新增流程")
            }
        }
    }

    // 「日历统计」折叠按钮/展开栏：默认收起，点击展开 / 收起 SopCalendarCard。
    Surface(
        onClick = { calendarExpanded = !calendarExpanded },
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {
                contentDescription = if (calendarExpanded) "日历统计，点击收起" else "日历统计，点击展开"
            },
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                AppIcons.Calendar,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                "日历统计",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                modifier = Modifier.weight(1f),
            )
            Text(
                if (calendarExpanded) "收起" else "展开",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Icon(
                if (calendarExpanded) AppIcons.ExpandLess else AppIcons.ExpandMore,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    if (calendarExpanded) {
        SopCalendarCard(logs = logs)
    }

    if (data.sop.isEmpty()) {
        FrameworkCard {
            Text(
                "还没有流程，点「新增流程」创建",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    data.sop.forEach { procedure ->
        SopProcedureCard(
            procedure = procedure,
            onEditTitle = { editing = procedure },
            onDelete = { origin -> onDeleteRequest(SopDeleteConfirm(procedure, null, origin)) },
            onToggleDailyMode = { enabled ->
                onDataChange(
                    data.copy(
                        sop = data.sop.map { p ->
                            if (p.id != procedure.id) p else p.copy(dailyMode = enabled)
                        },
                    ),
                )
            },
            onToggleStep = { stepId, done ->
                onDataChange(
                    data.copy(
                        sop = data.sop.map { p ->
                            if (p.id != procedure.id) p
                            else p.copy(
                                steps = p.steps.map { s ->
                                    if (s.id == stepId) s.copy(done = done) else s
                                },
                            )
                        },
                    ),
                )
            },
            onAddStep = { text ->
                val step = SopStep(id = UUID.randomUUID().toString(), text = text)
                onDataChange(
                    data.copy(
                        sop = data.sop.map { p ->
                            if (p.id != procedure.id) p else p.copy(steps = p.steps + step)
                        },
                    ),
                )
            },
            onDeleteStep = { step, origin -> onDeleteRequest(SopDeleteConfirm(procedure, step, origin)) },
        )
    }

    if (adding) {
        SopTitleDialog(
            initialTitle = "",
            isEdit = false,
            onDismiss = { adding = false },
            onConfirm = { title ->
                val item = SopProcedure(id = UUID.randomUUID().toString(), title = title)
                onDataChange(data.copy(sop = data.sop + item))
                adding = false
            },
        )
    }

    editing?.let { target ->
        SopTitleDialog(
            initialTitle = target.title,
            isEdit = true,
            onDismiss = { editing = null },
            onConfirm = { title ->
                onDataChange(
                    data.copy(
                        sop = data.sop.map { p ->
                            if (p.id == target.id) p.copy(title = title) else p
                        },
                    ),
                )
                editing = null
            },
        )
    }

}

@Composable
private fun SopProcedureCard(
    procedure: SopProcedure,
    onEditTitle: () -> Unit,
    onDelete: (Rect) -> Unit,
    onToggleDailyMode: (Boolean) -> Unit,
    onToggleStep: (String, Boolean) -> Unit,
    onAddStep: (String) -> Unit,
    onDeleteStep: (SopStep, Rect) -> Unit,
) {
    var newStep by remember(procedure.id) { mutableStateOf("") }
    var deleteBounds by remember(procedure.id) { mutableStateOf(Rect.Zero) }
    val doneCount = procedure.steps.count { it.done }

    FrameworkCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    procedure.title.ifBlank { "未命名流程" },
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (procedure.steps.isNotEmpty()) {
                    Text(
                        if (procedure.dailyMode) {
                            "今日已完成 $doneCount / ${procedure.steps.size} 步"
                        } else {
                            "已完成 $doneCount / ${procedure.steps.size} 步"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            IconButton(onClick = onEditTitle) {
                Icon(AppIcons.Edit, contentDescription = "编辑流程标题", modifier = Modifier.size(20.dp))
            }
            IconButton(
                onClick = { onDelete(deleteBounds) },
                modifier = Modifier.onGloballyPositioned { deleteBounds = it.boundsInRoot() },
            ) {
                Icon(
                    AppIcons.Delete,
                    contentDescription = "删除流程",
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(20.dp),
                )
            }
        }

        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    "每日完成模式",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    if (procedure.dailyMode) {
                        "每天重新勾选，跨天自动重置"
                    } else {
                        "开启后每天重新勾选，关闭则长期保留"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(8.dp))
            Switch(
                checked = procedure.dailyMode,
                onCheckedChange = onToggleDailyMode,
                modifier = Modifier.semantics { contentDescription = "每日完成模式开关" },
            )
        }

        if (procedure.steps.isEmpty()) {
            Text(
                "还没有步骤，在下方添加",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        procedure.steps.forEach { step ->
            var stepDeleteBounds by remember(step.id) { mutableStateOf(Rect.Zero) }
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(
                    checked = step.done,
                    onCheckedChange = { onToggleStep(step.id, it) },
                )
                Text(
                    step.text,
                    style = MaterialTheme.typography.bodyMedium,
                    textDecoration = if (step.done) TextDecoration.LineThrough else TextDecoration.None,
                    color = if (step.done) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = { onDeleteStep(step, stepDeleteBounds) },
                    modifier = Modifier
                        .size(36.dp)
                        .onGloballyPositioned { stepDeleteBounds = it.boundsInRoot() },
                ) {
                    Icon(
                        AppIcons.Close,
                        contentDescription = "删除步骤",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = newStep,
                onValueChange = { newStep = it },
                placeholder = { Text("添加步骤…", style = MaterialTheme.typography.bodySmall) },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            IconButton(
                enabled = newStep.isNotBlank(),
                onClick = {
                    val t = newStep.trim()
                    if (t.isNotEmpty()) {
                        onAddStep(t)
                        newStep = ""
                    }
                },
                modifier = Modifier.size(44.dp),
            ) {
                Icon(
                    AppIcons.Add,
                    contentDescription = "添加步骤",
                    tint = if (newStep.isNotBlank()) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
        }
    }

}

/** SOP 删除确认浮层：用 ContainerTransformOverlay 从删除图标的 boundsInRoot() 位置平滑展开。 */
@Composable
private fun SopDeleteOverlay(
    target: SopDeleteConfirm,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val step = target.step
    ContainerTransformOverlay(origin = target.origin, onDismiss = onDismiss) { maxHeight, close ->
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = maxHeight)
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    AppIcons.Delete,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(24.dp),
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    if (step == null) "删除流程？" else "删除步骤？",
                    style = MaterialTheme.typography.titleLarge,
                )
            }
            Text(
                if (step == null) {
                    "「${target.procedure.title}」及 ${target.procedure.steps.size} 个步骤将被删除，无法恢复"
                } else {
                    "「${step.text}」将从流程中删除，无法恢复"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = close) { Text("取消") }
                Spacer(Modifier.width(8.dp))
                TextButton(onClick = {
                    onConfirm()
                    close()
                }) { Text("删除", color = MaterialTheme.colorScheme.error) }
            }
        }
    }
}

private data class SopDayStat(
    val completedSops: Int = 0,
    val doneSteps: Int = 0,
)

/** SOP 日历图统计：按月网格展示每天完成的步骤数与打满状态，支持上下月切换。 */
@Composable
private fun SopCalendarCard(logs: List<SopLogDto>) {
    val logicalToday = remember { runCatching { LocalDate.parse(DateUtils.logicalToday()) }.getOrDefault(DateUtils.logicalTodayDate()) }
    var month by remember { mutableStateOf(YearMonth.from(logicalToday)) }
    val stats = remember(logs) {
        val map = mutableMapOf<LocalDate, SopDayStat>()
        logs.forEach { log ->
            val date = runCatching { LocalDate.parse(log.date) }.getOrNull() ?: return@forEach
            val done = decodeDoneSteps(log.doneStepsJson).size
            val prev = map[date] ?: SopDayStat()
            map[date] = SopDayStat(
                completedSops = prev.completedSops + if (log.completed) 1 else 0,
                doneSteps = prev.doneSteps + done,
            )
        }
        map
    }

    FrameworkCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    "SOP 日历图",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                )
                Text(
                    "按天统计完成步骤，打满标深色",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = { month = month.minusMonths(1) }) {
                Icon(AppIcons.ArrowBack, contentDescription = "上个月", modifier = Modifier.size(20.dp))
            }
            Text(
                "${month.year}年${month.monthValue}月",
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
            )
            IconButton(onClick = { month = month.plusMonths(1) }) {
                Icon(AppIcons.ChevronRight, contentDescription = "下个月", modifier = Modifier.size(20.dp))
            }
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            listOf("一", "二", "三", "四", "五", "六", "日").forEach { label ->
                Text(
                    label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        val first = month.atDay(1)
        val leading = first.dayOfWeek.value - 1 // 周一为第一列
        val daysInMonth = month.lengthOfMonth()
        val rows = ((leading + daysInMonth + 6) / 7)
        repeat(rows) { r ->
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                repeat(7) { c ->
                    val dayNum = r * 7 + c - leading + 1
                    if (dayNum in 1..daysInMonth) {
                        val date = month.atDay(dayNum)
                        SopCalendarDay(
                            date = date,
                            stat = stats[date] ?: SopDayStat(),
                            isToday = date == logicalToday,
                            modifier = Modifier.weight(1f),
                        )
                    } else {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        }

        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SopLegendDot(color = MaterialTheme.colorScheme.primaryContainer, label = "全满")
            SopLegendDot(color = MaterialTheme.colorScheme.secondaryContainer, label = "有完成")
            SopLegendDot(color = MaterialTheme.colorScheme.surfaceContainerHigh, label = "无记录")
        }
    }
}

@Composable
private fun SopLegendDot(color: androidx.compose.ui.graphics.Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Surface(
            shape = RoundedCornerShape(4.dp),
            color = color,
            modifier = Modifier.size(10.dp),
        ) {}
        Spacer(Modifier.width(4.dp))
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun SopCalendarDay(
    date: LocalDate,
    stat: SopDayStat,
    isToday: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val bg = when {
        stat.completedSops > 0 -> colors.primaryContainer
        stat.doneSteps > 0 -> colors.secondaryContainer
        else -> colors.surfaceContainerHigh
    }
    val fg = when {
        stat.completedSops > 0 -> colors.onPrimaryContainer
        stat.doneSteps > 0 -> colors.onSecondaryContainer
        else -> colors.onSurfaceVariant
    }
    Surface(
        modifier = modifier.height(46.dp),
        shape = RoundedCornerShape(10.dp),
        color = bg,
        border = BorderStroke(
            if (isToday) 1.5.dp else 1.dp,
            if (isToday) colors.primary else colors.outlineVariant.copy(alpha = 0.35f),
        ),
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.fillMaxSize(),
        ) {
            Text(
                date.dayOfMonth.toString(),
                style = MaterialTheme.typography.labelSmall,
                color = fg,
            )
            when {
                stat.completedSops > 0 -> Text("✓", style = MaterialTheme.typography.labelSmall, color = fg)
                stat.doneSteps > 0 -> Text("${stat.doneSteps}步", style = MaterialTheme.typography.labelSmall, color = fg)
                else -> Text("·", style = MaterialTheme.typography.labelSmall, color = fg.copy(alpha = 0.5f))
            }
        }
    }
}

@Composable
private fun SopTitleDialog(
    initialTitle: String,
    isEdit: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var title by remember(initialTitle) { mutableStateOf(initialTitle) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isEdit) "编辑流程标题" else "新增流程") },
        text = {
            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("流程标题") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(
                enabled = title.isNotBlank(),
                onClick = { onConfirm(title.trim()) },
            ) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

// ---------------------------------------------------------------------------
// PEST / SWOT / 4P 象限
// ---------------------------------------------------------------------------

private data class QuadrantDef(
    val key: String,
    val code: String,
    val title: String,
    val hint: String,
)

private data class QuadrantEditTarget(
    val def: QuadrantDef,
    val initial: String,
    val origin: Rect,
)

private val PEST_QUADRANTS = listOf(
    QuadrantDef("pest_p", "P", "政治 Political", "政策法规、行业监管、政府导向…"),
    QuadrantDef("pest_e", "E", "经济 Economic", "经济形势、消费能力、成本变化…"),
    QuadrantDef("pest_s", "S", "社会 Social", "人口趋势、生活方式、文化观念…"),
    QuadrantDef("pest_t", "T", "技术 Technological", "技术迭代、自动化、研发与工具…"),
)

private val SWOT_QUADRANTS = listOf(
    QuadrantDef("swot_s", "S", "优势 Strengths", "我们擅长什么、有哪些独特资源…"),
    QuadrantDef("swot_w", "W", "劣势 Weaknesses", "短板、资源缺口、需要改进的地方…"),
    QuadrantDef("swot_o", "O", "机会 Opportunities", "外部趋势、可切入的新空间…"),
    QuadrantDef("swot_t", "T", "威胁 Threats", "竞争、替代方案、潜在风险…"),
)

private val FOUR_P_QUADRANTS = listOf(
    QuadrantDef("fourp_product", "P", "产品 Product", "核心产品、功能、品质与差异化…"),
    QuadrantDef("fourp_price", "P", "价格 Price", "定价策略、折扣、付费方式…"),
    QuadrantDef("fourp_place", "P", "渠道 Place", "销售渠道、触达路径、合作方…"),
    QuadrantDef("fourp_promotion", "P", "促销 Promotion", "推广方式、内容传播、活动…"),
)

@Composable
private fun PestSwotPanel(
    data: HomeFrameworkData,
    onEditQuadrant: (QuadrantDef, String, Rect) -> Unit,
) {
    FrameworkCard {
        PanelIntro(
            title = "PEST / SWOT 分析",
            subtitle = "点击任意象限编辑要点，内容会自动保存",
        )
    }

    QuadrantSectionCard(
        title = "PEST 分析",
        subtitle = "宏观环境四象限：政治（P）/ 经济（E）/ 社会（S）/ 技术（T）",
        quadrants = PEST_QUADRANTS,
        values = data.quadrants,
        onEdit = { def, origin ->
            onEditQuadrant(def, data.quadrants[def.key].orEmpty(), origin)
        },
    )

    QuadrantSectionCard(
        title = "SWOT 分析",
        subtitle = "战略四象限：优势（S）/ 劣势（W）/ 机会（O）/ 威胁（T）",
        quadrants = SWOT_QUADRANTS,
        values = data.quadrants,
        onEdit = { def, origin ->
            onEditQuadrant(def, data.quadrants[def.key].orEmpty(), origin)
        },
    )
}

@Composable
private fun FourPPanel(
    data: HomeFrameworkData,
    onEditQuadrant: (QuadrantDef, String, Rect) -> Unit,
) {
    FrameworkCard {
        PanelIntro(
            title = "4P 营销组合",
            subtitle = "产品 Product / 价格 Price / 渠道 Place / 促销 Promotion，点击任意象限编辑要点",
        )
    }

    QuadrantSectionCard(
        title = "4P 四象限",
        subtitle = "点击任意象限展开编辑卡片，内容会自动保存",
        quadrants = FOUR_P_QUADRANTS,
        values = data.quadrants,
        onEdit = { def, origin ->
            onEditQuadrant(def, data.quadrants[def.key].orEmpty(), origin)
        },
    )
}

@Composable
private fun QuadrantSectionCard(
    title: String,
    subtitle: String,
    quadrants: List<QuadrantDef>,
    values: Map<String, String>,
    onEdit: (QuadrantDef, Rect) -> Unit,
) {
    FrameworkCard {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
            )
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        quadrants.chunked(2).forEach { rowItems ->
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                rowItems.forEach { def ->
                    QuadrantCard(
                        def = def,
                        value = values[def.key].orEmpty(),
                        onClick = { rect -> onEdit(def, rect) },
                        modifier = Modifier.weight(1f),
                    )
                }
                if (rowItems.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun QuadrantCard(
    def: QuadrantDef,
    value: String,
    onClick: (Rect) -> Unit,
    modifier: Modifier = Modifier,
) {
    var bounds by remember { mutableStateOf(Rect.Zero) }
    Surface(
        onClick = { onClick(bounds) },
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier
            .heightIn(min = 118.dp)
            .onGloballyPositioned { bounds = it.boundsInRoot() }
            .semantics { contentDescription = "${def.title}象限，点击编辑要点" },
    ) {
        Column(
            Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                ) {
                    Text(
                        def.code,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                    )
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    def.title,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (value.isBlank()) {
                Text(
                    def.hint,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            } else {
                Text(
                    value,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 5,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun QuadrantEditDialog(
    def: QuadrantDef,
    initial: String,
    origin: Rect,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    var text by remember(initial) { mutableStateOf(initial) }
    ContainerTransformOverlay(origin = origin, onDismiss = onDismiss) { maxHeight, close ->
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = maxHeight)
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                ) {
                    Text(
                        def.code,
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    "编辑 · ${def.title}",
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                placeholder = { Text(def.hint, style = MaterialTheme.typography.bodySmall) },
                minLines = 5,
                maxLines = 12,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = close) { Text("取消") }
                Spacer(Modifier.width(8.dp))
                TextButton(onClick = {
                    onSave(text.trim())
                    close()
                }) { Text("保存") }
            }
        }
    }
}
