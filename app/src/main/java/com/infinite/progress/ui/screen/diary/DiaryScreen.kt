@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
)

package com.infinite.progress.ui.screen.diary

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.infinite.progress.data.model.DiaryEntry
import com.infinite.progress.di.ServiceLocator
import com.infinite.progress.ui.component.ContainerTransformOverlay
import com.infinite.progress.ui.component.EmptyHint
import com.infinite.progress.ui.icons.AppIcons
import com.infinite.progress.util.DateUtils
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.UUID
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val DIARY_TIME_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

private fun diaryDateHeading(date: String): String {
    val d = runCatching { LocalDate.parse(date) }.getOrNull() ?: return date
    val dow = arrayOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")[d.dayOfWeek.value - 1]
    return "${d.monthValue}月${d.dayOfMonth}日 · $dow"
}

private fun diaryShortDate(d: LocalDate): String {
    val dow = arrayOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")[d.dayOfWeek.value - 1]
    return "${d.monthValue}/${d.dayOfMonth} $dow"
}

private val DIARY_DATETIME_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

private fun diaryUpdatedText(updatedAt: Long): String = runCatching {
    val dt = Instant.ofEpochMilli(updatedAt).atZone(java.time.ZoneId.systemDefault()).toLocalDateTime()
    "更新于 ${dt.format(DIARY_DATETIME_FMT)}"
}.getOrDefault("")

/** 写日记 / 编辑日记的全局浮层请求总线（从任意入口用触发控件 boundsInRoot 展开）。 */
object DiaryEditOverlayBus {
    data class Request(val origin: Rect, val entryId: String? = null)

    private val _request = kotlinx.coroutines.flow.MutableStateFlow<Request?>(null)
    val request: kotlinx.coroutines.flow.StateFlow<Request?> = _request

    fun open(origin: Rect, entryId: String? = null) {
        _request.value = Request(origin, entryId)
    }

    fun close() {
        _request.value = null
    }
}

/** 顶部挂载的日记编辑浮层宿主（AppRoot 全局挂载，与 TaskActionOverlayHost 同构）。 */
@Composable
fun DiaryEditOverlayHost() {
    val req by DiaryEditOverlayBus.request.collectAsStateWithLifecycle()
    val r = req ?: return
    ContainerTransformOverlay(
        origin = r.origin,
        onDismiss = { DiaryEditOverlayBus.close() },
    ) { maxHeight, close ->
        DiaryEditOverlayContent(entryId = r.entryId, maxHeight = maxHeight, onClose = close)
    }
}

/** 日记编辑表单状态（对话框与浮层共用）。日期默认 [DateUtils.logicalToday]（04:00 日切）。 */
class DiaryEditFormState(initial: DiaryEntry?) {
    /** 本草稿固定的 ID：新建时生成一次后一直复用，多次防抖自动保存始终 upsert 同一行，绝不生成重复日记。 */
    val draftId: String = initial?.id ?: UUID.randomUUID().toString()
    val initialCreatedAt: Long = initial?.createdAt ?: System.currentTimeMillis()
    val isNewDraft: Boolean = initial == null

    var date by mutableStateOf(initial?.date ?: DateUtils.logicalToday())
    var title by mutableStateOf(initial?.title.orEmpty())
    var content by mutableStateOf(initial?.content.orEmpty())
    var showDatePicker by mutableStateOf(false)

    val canSave: Boolean get() = content.isNotBlank() || title.isNotBlank()

    /** 当前草稿的自动保存比对快照（trim 后，和真正落库的值一致）。 */
    fun snapshot(): DiaryDraftSnapshot = diaryDraftSnapshot(date, title, content)

    fun build(): DiaryEntry = DiaryEntry(
        id = draftId,
        date = date,
        title = title.trim(),
        content = content.trim(),
        createdAt = initialCreatedAt,
        updatedAt = System.currentTimeMillis(),
    )
}

/** 日期快捷预设 + 上一天/下一天 + 日期选择器（日期不锁今天，方便补记过去的日记）。 */
@Composable
private fun DiaryDateField(state: DiaryEditFormState) {
    val today = DateUtils.logicalTodayDate()
    val yesterday = today.minusDays(1)
    val cur = runCatching { LocalDate.parse(state.date) }.getOrNull() ?: today
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            "日期：${state.date}（${diaryDateHeading(state.date)}）",
            style = MaterialTheme.typography.labelLarge,
        )
        // 第一行：今天 / 昨天 快捷预设 + 选择日期…（FlowRow 会在大字体下自动换行，不竖排不截断）
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            FilterChip(
                selected = state.date == today.toString(),
                onClick = { state.date = today.toString() },
                label = { Text("今天 ${today.monthValue}/${today.dayOfMonth}", maxLines = 1, softWrap = false) },
            )
            FilterChip(
                selected = state.date == yesterday.toString(),
                onClick = { state.date = yesterday.toString() },
                label = { Text("昨天 ${yesterday.monthValue}/${yesterday.dayOfMonth}", maxLines = 1, softWrap = false) },
            )
            TextButton(onClick = { state.showDatePicker = true }) {
                Text("选择日期…", maxLines = 1, softWrap = false)
            }
        }
        // 第二行：三段式翻天条（左「‹ 上一天」/ 中当前日期简写 / 右「下一天 ›」），左右按钮文字永不竖排。
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(
                    onClick = { state.date = cur.minusDays(1).toString() },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    modifier = Modifier.weight(1.15f),
                ) {
                    Text("‹ 上一天", maxLines = 1, softWrap = false, style = MaterialTheme.typography.labelLarge)
                }
                Text(
                    diaryShortDate(cur),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    onClick = { state.date = cur.plusDays(1).toString() },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    modifier = Modifier.weight(1.15f),
                ) {
                    Text("下一天 ›", maxLines = 1, softWrap = false, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
        val now = java.time.LocalDateTime.now()
        if (now.hour < DateUtils.DAY_START_HOUR) {
            Text(
                "当前按 04:00 日切，逻辑今天为 ${today.monthValue}/${today.dayOfMonth}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.tertiary,
            )
        }
    }
    if (state.showDatePicker) {
        DiaryDatePickerDialog(
            initial = state.date,
            onPick = { state.date = it; state.showDatePicker = false },
            onDismiss = { state.showDatePicker = false },
        )
    }
}

@Composable
private fun DiaryDatePickerDialog(initial: String, onPick: (String) -> Unit, onDismiss: () -> Unit) {
    val initialMillis = runCatching {
        LocalDate.parse(initial).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    }.getOrDefault(DateUtils.logicalTodayDate().atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
    val state = rememberDatePickerState(initialSelectedDateMillis = initialMillis)
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                val millis = state.selectedDateMillis
                if (millis != null) onPick(Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate().toString())
                else onDismiss()
            }) { Text("确定") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    ) { DatePicker(state = state) }
}

/** 日记编辑表单字段区：日期（可调）→ 标题 → 正文。 */
@Composable
fun DiaryEditFormFields(state: DiaryEditFormState, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        DiaryDateField(state)
        OutlinedTextField(
            value = state.title,
            onValueChange = { state.title = it },
            label = { Text("标题（可选）") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = state.content,
            onValueChange = { state.content = it },
            label = { Text("今天的故事…") },
            minLines = 6,
            maxLines = 14,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun DiaryEditOverlayContent(entryId: String?, maxHeight: Dp, onClose: () -> Unit) {
    val repo = remember { ServiceLocator.diaryRepository }
    val all by repo.all.collectAsStateWithLifecycle()
    val entry = entryId?.let { id -> all.firstOrNull { it.id == id } }
    if (entryId != null && entry == null) {
        LaunchedEffect(entryId) { DiaryEditOverlayBus.close() }
        return
    }
    val state = remember(entryId) { DiaryEditFormState(entry) }
    // 自动保存（对齐 TasksScreen.Top5Row）：500ms 防抖 + 离开补存 + lastCommitted 快照去重。
    // remember 的 key 稳定绑定 entryId（同一次草稿会话）：repo.all 的后台刷新不会重建 state，
    // 也就不会把用户正在输入的后半段重置掉。
    var lastCommitted by remember(entryId) { mutableStateOf(state.snapshot()) }
    var hasPersisted by remember(entryId) { mutableStateOf(entryId != null) }
    var saveStatus by remember(entryId) { mutableStateOf(DiaryAutoSaveStatus.IDLE) }

    // 防抖 / 完成按钮 / onDispose 三路共用同一个 commit()：只有相对 lastCommitted 真的变了才写库。
    fun commit() {
        val cur = state.snapshot()
        when (diaryCommitAction(cur, lastCommitted, state.isNewDraft, hasPersisted)) {
            // 新建草稿曾自动落库、后被彻底清空 → 删掉这条空行（已有日记绝不因误清空被删）。
            DiaryCommitAction.DELETE -> {
                lastCommitted = cur
                hasPersisted = false
                repo.deleteAsync(state.draftId)
                saveStatus = DiaryAutoSaveStatus.IDLE
            }
            DiaryCommitAction.UPSERT -> {
                lastCommitted = cur
                hasPersisted = true
                repo.upsertAsync(state.build())
                saveStatus = DiaryAutoSaveStatus.SAVED
            }
            DiaryCommitAction.NONE -> Unit
        }
    }

    // 打字停顿 500ms 自动保存：不用再点「保存」。
    LaunchedEffect(state.date, state.title, state.content) {
        val cur = state.snapshot()
        if (diaryCommitAction(cur, lastCommitted, state.isNewDraft, hasPersisted) == DiaryCommitAction.NONE) {
            return@LaunchedEffect
        }
        saveStatus = DiaryAutoSaveStatus.SAVING
        delay(500)
        commit()
    }
    // 离开页面 / 关闭浮层 / 按返回键时补存一次：commit() 走 repo 的 upsertAsync/deleteAsync，
    // 用仓库常驻的 app 级 scope（ServiceLocator.appScope），绝不用会随浮层销毁立即 cancel 的 rememberCoroutineScope()。
    DisposableEffect(entryId) {
        onDispose { commit() }
    }

    Column(
        Modifier
            .fillMaxWidth()
            .heightIn(max = maxHeight)
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (entryId == null) "写日记" else "编辑日记",
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                modifier = Modifier.weight(1f),
            )
            if (saveStatus != DiaryAutoSaveStatus.IDLE) {
                Text(
                    saveStatus.label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        DiaryEditFormFields(state)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(onClick = { commit(); onClose() }, modifier = Modifier.weight(1f)) { Text("关闭") }
            Button(
                onClick = { commit(); onClose() },
                modifier = Modifier.weight(1f),
            ) { Text("完成") }
        }
    }
}

private data class DiaryViewerTarget(val entry: DiaryEntry, val origin: Rect)

/** 日记页（「更多 → 日记」二级页）：支持搜索 / 时间排序 / 限流渲染，可查看/编辑/删除。 */
@Composable
fun DiaryScreen(onBack: () -> Unit) {
    val repo = remember { ServiceLocator.diaryRepository }
    val all by repo.all.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var writeBounds by remember { mutableStateOf(Rect.Zero) }
    var deleteTarget by remember { mutableStateOf<DiaryEntry?>(null) }
    var deleteOrigin by remember { mutableStateOf(Rect.Zero) }
    var viewTarget by remember { mutableStateOf<DiaryViewerTarget?>(null) }
    // 搜索 / 排序 / 限流渲染：只把前 visibleLimit 篇交给分组与 LazyColumn（不一次全量渲染）。
    var keyword by remember { mutableStateOf("") }
    var newestFirst by remember { mutableStateOf(true) }
    var visibleLimit by remember { mutableStateOf(DIARY_PAGE_SIZE) }
    LaunchedEffect(Unit) { runCatching { repo.refresh() } }

    val order = if (newestFirst) DiarySortOrder.NEWEST_FIRST else DiarySortOrder.OLDEST_FIRST
    val filtered = remember(all, keyword) { filterDiaryEntries(all, keyword) }
    val sorted = remember(filtered, order) { sortDiaryEntries(filtered, order) }
    val visible = remember(sorted, visibleLimit) { limitDiaryEntries(sorted, visibleLimit) }
    val grouped = remember(visible) { visible.groupBy { it.date }.toList() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("日记") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(AppIcons.ArrowBack, contentDescription = "返回") }
                },
            )
        },
    ) { pad ->
        LazyColumn(
            Modifier.padding(pad).fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("日记", style = MaterialTheme.typography.headlineSmall)
                        Text(
                            "${if (newestFirst) "最新优先" else "最早优先"} · 共 ${all.size} 篇 · 可补记过去的日子",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Button(
                        onClick = { DiaryEditOverlayBus.open(writeBounds) },
                        modifier = Modifier.onGloballyPositioned { writeBounds = it.boundsInRoot() },
                        shape = RoundedCornerShape(50),
                    ) {
                        Icon(AppIcons.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("写日记", maxLines = 1, softWrap = false)
                    }
                }
            }
            item(key = "diary-search-sort") {
                DiarySearchSortBar(
                    keyword = keyword,
                    onKeywordChange = { keyword = it; visibleLimit = DIARY_PAGE_SIZE },
                    newestFirst = newestFirst,
                    onSortChange = { newestFirst = it; visibleLimit = DIARY_PAGE_SIZE },
                    matched = filtered.size,
                )
            }
            if (all.isEmpty()) {
                item { EmptyHint("还没有日记，点右上角「写日记」记下今天吧") }
            } else if (filtered.isEmpty()) {
                item(key = "diary-empty-search") {
                    Column(
                        Modifier.fillMaxWidth().padding(vertical = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            "没有匹配的日记",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        TextButton(onClick = { keyword = ""; visibleLimit = DIARY_PAGE_SIZE }) {
                            Text("清除搜索")
                        }
                    }
                }
            }
            grouped.forEach { (date, entries) ->
                item(key = "date-$date") {
                    Text(
                        diaryDateHeading(date),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                items(entries, key = { it.id }) { e ->
                    DiaryCard(
                        entry = e,
                        onView = { origin -> viewTarget = DiaryViewerTarget(e, origin) },
                        onEdit = { origin -> DiaryEditOverlayBus.open(origin, e.id) },
                        onDelete = { origin -> deleteOrigin = origin; deleteTarget = e },
                    )
                }
            }
            if (sorted.isNotEmpty()) {
                item(key = "diary-limit-bar") {
                    DiaryLimitBar(
                        shown = visible.size,
                        total = sorted.size,
                        canCollapse = visibleLimit > DIARY_PAGE_SIZE,
                        onLoadMore = { visibleLimit += DIARY_PAGE_SIZE },
                        onCollapse = { visibleLimit = DIARY_PAGE_SIZE },
                    )
                }
            }
        }
    }

    val target = deleteTarget
    if (target != null) {
        ContainerTransformOverlay(
            origin = deleteOrigin,
            onDismiss = { deleteTarget = null },
        ) { maxHeight, close ->
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = maxHeight)
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("删除这篇日记？", style = MaterialTheme.typography.titleLarge)
                Text(
                    "「${target.title.ifBlank { diaryDateHeading(target.date) }}」删除后不可恢复。",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = close) { Text("取消") }
                    Spacer(Modifier.width(8.dp))
                    TextButton(onClick = {
                        scope.launch { runCatching { repo.delete(target.id) }; deleteTarget = null }
                    }) { Text("删除", color = MaterialTheme.colorScheme.error) }
                }
            }
        }
    }

    viewTarget?.let { target ->
        DiaryViewerOverlay(
            entry = target.entry,
            origin = target.origin,
            onDismiss = { viewTarget = null },
            onEdit = { editOrigin ->
                viewTarget = null
                DiaryEditOverlayBus.open(editOrigin, target.entry.id)
            },
        )
    }
}

/** 日记列表顶部的紧凑搜索框（可清除）+ 「最新优先 / 最早优先」切换芯片。 */
@Composable
private fun DiarySearchSortBar(
    keyword: String,
    onKeywordChange: (String) -> Unit,
    newestFirst: Boolean,
    onSortChange: (Boolean) -> Unit,
    matched: Int,
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = keyword,
            onValueChange = onKeywordChange,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            placeholder = { Text("搜索日记标题、正文或日期…") },
            leadingIcon = { Icon(AppIcons.Search, contentDescription = null) },
            trailingIcon = {
                if (keyword.isNotEmpty()) {
                    IconButton(onClick = { onKeywordChange("") }) {
                        Icon(AppIcons.Close, contentDescription = "清除搜索")
                    }
                }
            },
        )
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            FilterChip(
                selected = newestFirst,
                onClick = { onSortChange(true) },
                label = { Text("最新优先", maxLines = 1, softWrap = false) },
            )
            Spacer(Modifier.width(8.dp))
            FilterChip(
                selected = !newestFirst,
                onClick = { onSortChange(false) },
                label = { Text("最早优先", maxLines = 1, softWrap = false) },
            )
            Spacer(Modifier.weight(1f))
            Text(
                "共 $matched 篇",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** 列表底部计数与操作条：`已显示 20 / 85 篇` + 「加载更多（+20）」/「收起」。 */
@Composable
private fun DiaryLimitBar(
    shown: Int,
    total: Int,
    canCollapse: Boolean,
    onLoadMore: () -> Unit,
    onCollapse: () -> Unit,
) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            "已显示 $shown / $total 篇",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (shown < total) {
                OutlinedButton(onClick = onLoadMore) { Text("加载更多（+$DIARY_PAGE_SIZE）") }
            }
            if (canCollapse) {
                TextButton(onClick = onCollapse) { Text("收起") }
            }
        }
    }
}

/** 只读悬浮查看卡片：点击日记卡整卡展开，完整展示日期 / 标题 / 可滚动全文 / 更新时间，右上角可切到编辑。 */
@Composable
private fun DiaryViewerOverlay(
    entry: DiaryEntry,
    origin: Rect,
    onDismiss: () -> Unit,
    onEdit: (Rect) -> Unit,
) {
    var editBounds by remember { mutableStateOf(Rect.Zero) }
    ContainerTransformOverlay(origin = origin, onDismiss = onDismiss) { maxHeight, close ->
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = maxHeight)
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    diaryDateHeading(entry.date),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    onClick = { onEdit(editBounds) },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    modifier = Modifier.onGloballyPositioned { editBounds = it.boundsInRoot() },
                ) {
                    Icon(AppIcons.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("编辑", maxLines = 1, softWrap = false)
                }
                IconButton(onClick = close, modifier = Modifier.size(36.dp)) {
                    Icon(AppIcons.Close, contentDescription = "关闭")
                }
            }
            if (entry.title.isNotBlank()) {
                Text(
                    entry.title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Text(
                entry.content.ifBlank { "（正文为空）" },
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
            )
            Text(
                diaryUpdatedText(entry.updatedAt),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun DiaryCard(
    entry: DiaryEntry,
    onView: (Rect) -> Unit,
    onEdit: (Rect) -> Unit,
    onDelete: (Rect) -> Unit,
) {
    var cardBounds by remember { mutableStateOf(Rect.Zero) }
    var editBounds by remember { mutableStateOf(Rect.Zero) }
    var deleteBounds by remember { mutableStateOf(Rect.Zero) }
    Surface(
        onClick = { onView(cardBounds) },
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth().onGloballyPositioned { cardBounds = it.boundsInRoot() },
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (entry.title.isNotBlank()) {
                Text(
                    entry.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            if (entry.content.isNotBlank()) {
                Text(
                    entry.content,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 8,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (entry.content.isNotBlank()) {
                Text(
                    "点击卡片查看全文",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val t = runCatching {
                    java.time.Instant.ofEpochMilli(entry.updatedAt).atZone(java.time.ZoneId.systemDefault())
                        .toLocalTime().format(DIARY_TIME_FMT)
                }.getOrDefault("")
                Text(
                    if (t.isBlank()) "" else "更新于 $t",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                TextButton(
                    onClick = { onEdit(editBounds) },
                    contentPadding = PaddingValues(horizontal = 8.dp),
                    modifier = Modifier.onGloballyPositioned { editBounds = it.boundsInRoot() },
                ) { Text("编辑", maxLines = 1, softWrap = false) }
                TextButton(
                    onClick = { onDelete(deleteBounds) },
                    contentPadding = PaddingValues(horizontal = 8.dp),
                    modifier = Modifier.onGloballyPositioned { deleteBounds = it.boundsInRoot() },
                ) { Text("删除", color = MaterialTheme.colorScheme.error, maxLines = 1, softWrap = false) }
            }
        }
    }
}
