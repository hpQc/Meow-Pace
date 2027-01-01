@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.infinite.progress.ui.screen.tasks

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.infinite.progress.data.model.Priority
import com.infinite.progress.data.model.Task
import com.infinite.progress.data.model.TaskStatus
import com.infinite.progress.data.model.Top5Event
import com.infinite.progress.ui.component.ReorderableColumn
import com.infinite.progress.ui.component.CompletionEffectBox
import com.infinite.progress.ui.component.FxSound
import com.infinite.progress.ui.component.LocalCompleteFx
import com.infinite.progress.ui.component.CollapsibleSection
import com.infinite.progress.ui.component.ScrollToTopEffect
import com.infinite.progress.ui.component.DailyBadge
import com.infinite.progress.ui.component.ElasticSegmentedBar
import com.infinite.progress.ui.component.EmptyHint
import com.infinite.progress.ui.component.PriorityDot
import com.infinite.progress.ui.component.priorityColor
import com.infinite.progress.ui.component.zh
import com.infinite.progress.ui.component.TaskActionOverlayBus
import com.infinite.progress.ui.component.TaskWaterfallGrid
import com.infinite.progress.ui.component.buildTaskSemantics
import com.infinite.progress.ui.component.statusLabel
import com.infinite.progress.ui.icons.AppIcons
import com.infinite.progress.ui.nav.LocalWindowWidthClass
import com.infinite.progress.ui.nav.Routes
import com.infinite.progress.ui.nav.WidthClass
import com.infinite.progress.ui.nav.rememberTabLazyState
import com.infinite.progress.ui.screen.diary.DiaryEditOverlayBus
import com.infinite.progress.util.DateUtils
import kotlinx.coroutines.flow.collect
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.UUID

/**
 * 任务页 LazyColumn 中「逾期」分组的固定下标（首页逾期提醒跳转用）：
 * 0 长期目标、1 今天打卡、2 明日 TOP5、3 日期筛选栏、4 每日任务卡、5 逾期分组。
 * 未启用日期/关键字筛选时结构固定；以后若在前面插入 item 需同步调整此常量。
 */
private const val TASKS_OVERDUE_ITEM_INDEX = 5

/** Tab2「打卡与待办」：唯一可编辑/删除入口（04）。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TasksScreen(onOpenTask: (String, Rect) -> Unit = { _, _ -> }, vm: TasksViewModel = viewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val wide = LocalWindowWidthClass.current == WidthClass.Expanded
    var changingTime by remember { mutableStateOf<Task?>(null) }
    var completedExpanded by rememberSaveable { mutableStateOf(false) }
    // 顶栏 / FAB 的 bounds：作为容器变换浮层的展开起点（boundsInRoot）。
    var quickAddBounds by remember { mutableStateOf(Rect.Zero) }
    var newTaskTopBounds by remember { mutableStateOf(Rect.Zero) }
    var newTaskFabBounds by remember { mutableStateOf(Rect.Zero) }
    var diaryQuickBounds by remember { mutableStateOf(Rect.Zero) }
    var diaryFabBounds by remember { mutableStateOf(Rect.Zero) }

    val tasksListState = rememberTabLazyState(Routes.TASKS)
    ScrollToTopEffect(tasksListState)

    // 首页逾期提醒点击后：如有日期/关键字筛选先清掉（否则列表里没有「逾期」分组），
    // 等一帧列表按完整分组重建，再平滑滚到「逾期」分组。
    // 不用 LaunchedEffect(overdueJumpAt) 作 key：消费请求会把 flow 重置为 0，那会取消正在进行的滚动动画。
    LaunchedEffect(Unit) {
        TasksOverdueJumpRequest.requestAt.collect { at ->
            if (at == 0L) return@collect
            if (!TasksOverdueJumpRequest.takeIfFresh()) return@collect
            if (vm.ui.value.rangeResult != null) {
                vm.clearRange()
                withFrameNanos { }
                withFrameNanos { }
            }
            tasksListState.animateScrollToItem(TASKS_OVERDUE_ITEM_INDEX)
        }
    }
    val list: @Composable () -> Unit = {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text("打卡与待办") },
                    actions = {
                        IconButton(
                            onClick = { DiaryEditOverlayBus.open(diaryQuickBounds) },
                            modifier = Modifier.onGloballyPositioned { diaryQuickBounds = it.boundsInRoot() },
                        ) {
                            Icon(AppIcons.BookOpen, contentDescription = "记日记")
                        }
                        IconButton(
                            onClick = { TaskActionOverlayBus.openQuickAdd(quickAddBounds) },
                            modifier = Modifier.onGloballyPositioned { quickAddBounds = it.boundsInRoot() },
                        ) {
                            Icon(AppIcons.Edit, contentDescription = "粘贴清单批量加任务")
                        }
                        IconButton(
                            onClick = { TaskActionOverlayBus.openTaskEdit(newTaskTopBounds, null) },
                            modifier = Modifier.onGloballyPositioned { newTaskTopBounds = it.boundsInRoot() },
                        ) {
                            Icon(AppIcons.Add, contentDescription = "新建任务")
                        }
                    },
                )
            },
            floatingActionButton = {
                if (!wide) {
                    // 右下角双 FAB：上「写日记」（书本，次要色）/ 下「新建任务」（加号，主色）。
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        SmallFloatingActionButton(
                            onClick = { DiaryEditOverlayBus.open(diaryFabBounds) },
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.onGloballyPositioned { diaryFabBounds = it.boundsInRoot() },
                        ) {
                            Icon(AppIcons.BookOpen, contentDescription = "写日记")
                        }
                        FloatingActionButton(
                            onClick = { TaskActionOverlayBus.openTaskEdit(newTaskFabBounds, null) },
                            modifier = Modifier.onGloballyPositioned { newTaskFabBounds = it.boundsInRoot() },
                        ) {
                            Icon(AppIcons.Add, contentDescription = "新建任务")
                        }
                    }
                }
            },
        ) { pad ->
            Box(Modifier.padding(pad).fillMaxSize()) {
            LazyColumn(
                state = tasksListState,
                modifier = Modifier.fillMaxSize(),
                // 底部多留出双 FAB 的竖排占位（56 + 12 + 40 + 16 ≈ 124dp），最后一张卡片不被遮住。
                contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = if (wide) 16.dp else 140.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // 第一眼先看到主要任务：长期目标 → 今天打卡 → 明日 TOP5
                item {
                    LongTermSection(
                        tasks = ui.longTerm,
                        vm = vm,
                        onEdit = { },
                        onChangeTime = { changingTime = it },
                        onOpenTask = onOpenTask,
                        waterfall = ui.taskWaterfall,
                    )
                }
                item {
                    CheckInSection(
                        tasks = ui.today,
                        vm = vm,
                        onEdit = { },
                        onChangeTime = { changingTime = it },
                        onOpenTask = onOpenTask,
                        waterfall = ui.taskWaterfall,
                    )
                }
                item {
                    Top5Section(
                        date = ui.top5Date,
                        items = ui.top5,
                        onCommit = { slot, text -> vm.setTop5(slot, text) },
                    )
                }
                // 按日期与关键字查找放在「明日 TOP5」之下：不遮挡首屏核心任务
                item {
                    DateRangeBar(
                        from = ui.rangeFrom,
                        to = ui.rangeTo,
                        rangeAll = ui.rangeAll,
                        keyword = ui.searchKeyword,
                        onPick = { from, to -> vm.setRange(from, to) },
                        onPickAll = { vm.setRangeAll() },
                        onKeywordChange = { vm.setSearchKeyword(it) },
                        onClear = { vm.clearRange() },
                    )
                }
                val rangeTasks = ui.rangeResult
                if (rangeTasks != null) {
                    item {
                        RangeResultGroup(
                            from = ui.rangeFrom.orEmpty(),
                            to = ui.rangeTo.orEmpty(),
                            rangeAll = ui.rangeAll,
                            keyword = ui.searchKeyword,
                            tasks = rangeTasks,
                            vm = vm,
                            onEdit = { },
                            onChangeTime = { changingTime = it },
                            onOpenTask = onOpenTask,
                        )
                    }
                } else {
                    item { DailyListCard(ui.dailyRows) }
                    item(key = "tasks_overdue") { TaskGroup("逾期", ui.overdue, vm, onEdit = { }, onChangeTime = { changingTime = it }, onOpenTask = onOpenTask, waterfall = ui.taskWaterfall) }
                    item { TaskGroup("未来", ui.future, vm, onEdit = { }, onChangeTime = { changingTime = it }, onOpenTask = onOpenTask, waterfall = ui.taskWaterfall) }
                    taskGroupLazyItems(
                        title = "已完成",
                        tasks = ui.completed,
                        expanded = completedExpanded,
                        onToggle = { completedExpanded = !completedExpanded },
                        vm = vm,
                        onEdit = { },
                        onChangeTime = { changingTime = it },
                        onOpenTask = onOpenTask,
                        waterfall = ui.taskWaterfall,
                    )
                    item { TaskGroup("已归档", ui.archived, vm, onEdit = { }, onChangeTime = { changingTime = it }, onOpenTask = onOpenTask, waterfall = ui.taskWaterfall) }
                    item { TaskGroup("已放弃", ui.abandoned, vm, onEdit = { }, onChangeTime = { changingTime = it }, onOpenTask = onOpenTask, waterfall = ui.taskWaterfall) }
                }
            }
            }
        }
    }

    if (wide) {
        Row(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f)) { list() }
            VerticalDivider()
            Box(Modifier.weight(1.1f)) {
                val sel = ui.byId(ui.selectedId)
                if (sel == null) EmptyHint("从左侧挑个任务看详情吧")
                else TaskDetailPane(sel, vm, onEdit = { }, onChangeTime = { changingTime = sel })
            }
        }
    } else {
        list()
    }

    changingTime?.let { task ->
        ChangeTimeDialog(
            task = task,
            onConfirm = { start, end ->
                vm.setTaskTime(task.id, start, end)
                changingTime = null
            },
            onDismiss = { changingTime = null },
        )
    }

    ui.pendingDelete?.let { task ->
        DeleteConfirmDialog(
            task = task,
            onConfirm = { vm.confirmDelete() },
            onDismiss = { vm.cancelDelete() },
        )
    }

    ui.pendingUndo?.let { task ->
        AlertDialog(
            onDismissRequest = { vm.cancelUndo() },
            title = { Text("确认撤回？") },
            text = { Text("「${task.title}」是 ${task.planDate} 的任务，撤回后需要重新打卡。确认撤回吗？") },
            confirmButton = {
                TextButton(onClick = { vm.confirmUndo() }) {
                    Text("确认撤回", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { vm.cancelUndo() }) { Text("取消") } },
        )
    }
}

@Composable
private fun DateRangeBar(
    from: String?,
    to: String?,
    rangeAll: Boolean,
    keyword: String,
    onPick: (String, String) -> Unit,
    onPickAll: () -> Unit,
    onKeywordChange: (String) -> Unit,
    onClear: () -> Unit,
) {
    var showPicker by remember { mutableStateOf(false) }
    var searchExpanded by remember(keyword.isNotBlank()) { mutableStateOf(keyword.isNotBlank()) }
    val today = DateUtils.logicalToday()
    val quick = remember(today) { dateQuickRanges(today) }
    val hasFilter = from != null || rangeAll || keyword.isNotBlank()
    Column(
        Modifier.fillMaxWidth().padding(bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // 标题行与收起式搜索框放在同一无 spacedBy 容器里，把 8dp 间距放进 AnimatedVisibility 内部，
        // 避免收起动画最后一帧节点移除时 spacedBy 间距突然消失导致下方日期标签跳动。
        Column(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    AppIcons.Calendar,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text("按日期找任务", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                if (hasFilter) {
                    TextButton(onClick = onClear) { Text("清除", maxLines = 1) }
                }
                // 搜索框默认收起，只在标题行右侧留一个紧凑的放大镜入口；keyword 非空时图标高亮提醒正在筛选。
                IconButton(onClick = { searchExpanded = !searchExpanded }) {
                    Icon(
                        AppIcons.Search,
                        contentDescription = if (searchExpanded) "收起关键字搜索" else "展开关键字搜索",
                        tint = if (keyword.isNotBlank()) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            // 关键字搜索：点放大镜才用 AnimatedVisibility 平滑展开；可单独搜历史目标任务，也可和日期标签叠加
            AnimatedVisibility(
                visible = searchExpanded,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut(),
            ) {
                OutlinedTextField(
                    value = keyword,
                    onValueChange = onKeywordChange,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    placeholder = { Text("搜索任务标题、备注或标签…") },
                    trailingIcon = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (keyword.isNotEmpty()) {
                                IconButton(onClick = { onKeywordChange("") }) {
                                    Icon(AppIcons.Close, contentDescription = "清空关键字")
                                }
                            }
                            IconButton(onClick = { searchExpanded = false }) {
                                Icon(AppIcons.ExpandLess, contentDescription = "收起搜索")
                            }
                        }
                    },
                )
            }
        }
        // 日期快捷入口：今天 / 昨天 / 近 7 天 / 本月 / 今年 / 去年 / 全部 / 自定义日期
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            quick.forEach { (label, f, t) ->
                FilterChip(
                    selected = !rangeAll && from == f && to == t,
                    onClick = { onPick(f, t) },
                    label = { Text(label) },
                )
            }
            FilterChip(
                selected = rangeAll,
                onClick = onPickAll,
                label = { Text("全部") },
            )
            FilterChip(
                selected = !rangeAll && from != null && quick.none { it.second == from && it.third == to },
                onClick = { showPicker = true },
                label = {
                    Text(
                        if (from == null) "自定义日期…"
                        else if (from == to) "日期：$from"
                        else "$from ~ ${to.orEmpty()}",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                leadingIcon = { Icon(AppIcons.ExpandMore, contentDescription = null) },
            )
        }
        if (hasFilter) {
            val parts = buildList {
                if (rangeAll) add("全部")
                else if (from != null) add(if (from == to) from else "$from ~ ${to.orEmpty()}")
                if (keyword.isNotBlank()) add("关键字「${keyword.trim()}」")
            }
            Text(
                "正在筛选：${parts.joinToString(" · ")} · 点「清除」回分组视图",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    if (showPicker) {
        RangePickerDialog(
            initialFrom = from,
            initialTo = to,
            onConfirm = { f, t -> showPicker = false; onPick(f, t) },
            onDismiss = { showPicker = false },
        )
    }
}

/** 日期区间选择：支持"单个日期"或"一段时间"（Material3 DateRangePicker）。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RangePickerDialog(
    initialFrom: String?,
    initialTo: String?,
    onConfirm: (String, String) -> Unit,
    onDismiss: () -> Unit,
) {
    val toUtc = { s: String? ->
        s?.let {
            runCatching {
                LocalDate.parse(it).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
            }.getOrNull()
        }
    }
    val state = rememberDateRangePickerState(
        initialSelectedStartDateMillis = toUtc(initialFrom) ?: toUtc(DateUtils.today()),
        initialSelectedEndDateMillis = toUtc(initialTo) ?: toUtc(initialFrom) ?: toUtc(DateUtils.today()),
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                val start = state.selectedStartDateMillis
                val end = state.selectedEndDateMillis ?: start
                if (start != null) {
                    val f = Instant.ofEpochMilli(start).atZone(ZoneOffset.UTC).toLocalDate().toString()
                    val t = Instant.ofEpochMilli(end!!).atZone(ZoneOffset.UTC).toLocalDate().toString()
                    onConfirm(f, t)
                } else {
                    onDismiss()
                }
            }) { Text("确定") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    ) {
        DateRangePicker(state = state, showModeToggle = false)
    }
}

@Composable
private fun RangeResultGroup(
    from: String,
    to: String,
    rangeAll: Boolean,
    keyword: String,
    tasks: List<Task>,
    vm: TasksViewModel,
    onEdit: (Task) -> Unit,
    onChangeTime: (Task) -> Unit,
    onOpenTask: (String, Rect) -> Unit,
) {
    val label = buildList {
        if (rangeAll) add("全部")
        else if (from.isNotEmpty()) add(if (from == to) "当天" else "$from ~ $to")
        if (keyword.isNotBlank()) add("「${keyword.trim()}」")
    }.joinToString(" · ").ifEmpty { "搜索结果" }
    val groups = remember(tasks) { groupTasksByDate(tasks) }
    CollapsibleSection(
        title = "筛选结果（$label，共 ${tasks.size} 条）",
        subtitle = "含每日必做任务，清除筛选可回分组视图",
        initiallyExpanded = true,
    ) {
        if (tasks.isEmpty()) {
            EmptyHint("没有找到符合条件的任务喵")
        } else {
            Column(Modifier.fillMaxWidth().animateContentSize(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    "共 ${groups.size} 天 · 按日期分组，点日期标题可折叠/展开，直接定位到某一天",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                groups.forEachIndexed { index, g ->
                    key(g.date) {
                        CollapsibleSection(
                            title = "${dateHeading(g.date)} · ${g.tasks.size} 条",
                            subtitle = null,
                            initiallyExpanded = index == 0 || groups.size <= 7,
                        ) {
                            Column(
                                Modifier.fillMaxWidth().animateContentSize(),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                g.tasks.forEach { t ->
                                    key(t.id) {
                                        TaskRow(task = t, vm = vm, onEdit = { onEdit(t) }, onChangeTime = { onChangeTime(t) }, onOpenTask = onOpenTask)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private val WEEKDAY_NAMES = arrayOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")

/** 日期分组的标题：「12月3日 · 周三 · 今天」。 */
private fun dateHeading(date: String): String {
    val d = parseDateOrNull(date) ?: return date
    val today = DateUtils.logicalToday()
    val tag = when (date) {
        today -> " · 今天"
        runCatching { LocalDate.parse(today).minusDays(1).toString() }.getOrNull() -> " · 昨天"
        else -> ""
    }
    return "${d.monthValue}月${d.dayOfMonth}日 · ${WEEKDAY_NAMES[d.dayOfWeek.value - 1]}$tag"
}

private val RangeDateFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("M月d日")

private fun parseDateOrNull(s: String): LocalDate? = runCatching { LocalDate.parse(s) }.getOrNull()

/** 「改时间」用：开始 ~ 结束（无结束日则只显示开始日）。 */
private fun taskTimeLabel(task: Task): String =
    if (task.planEndDate != null) "${task.planDate} ~ ${task.planEndDate}" else task.planDate

private fun rangeShort(task: Task): String {
    val end = task.planEndDate ?: return task.planDate
    fun fmt(s: String) = parseDateOrNull(s)?.format(RangeDateFmt) ?: s
    return "${fmt(task.planDate)} – ${fmt(end)}"
}

private fun rangeStatusText(task: Task): String {
    val today = DateUtils.logicalTodayDate()
    val start = parseDateOrNull(task.planDate) ?: return ""
    val end = parseDateOrNull(task.planEndDate ?: task.planDate) ?: return ""
    return when {
        today.isBefore(start) -> "未开始"
        today.isAfter(end) -> "已到期"
        else -> {
            val left = ChronoUnit.DAYS.between(today, end)
            if (left <= 0) "今天截止" else "剩 $left 天"
        }
    }
}

/** 上块：长期目标（有起止区间的进行中任务）。 */
@Composable
private fun LongTermSection(
    tasks: List<Task>,
    vm: TasksViewModel,
    onEdit: (Task) -> Unit,
    onChangeTime: (Task) -> Unit,
    onOpenTask: (String, Rect) -> Unit,
    waterfall: Boolean = false,
) {
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Icon(
                AppIcons.Calendar,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text("长期目标", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            Text(
                if (waterfall) "${tasks.size} 个 · 长按拖动" else "${tasks.size} 个 · 长按拖动排序",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(8.dp))
        if (tasks.isEmpty()) {
            Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
                Text(
                    "还没有长期目标喵，给任务设个起止时间就会冒出来",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                )
            }
        } else if (waterfall) {
            TaskWaterfallGrid(
                tasks = tasks,
                onPrimaryAction = { vm.complete(it.id) },
                onOpenTask = onOpenTask,
                isLongTerm = true,
                onReorder = { ids -> vm.reorder(ids) },
                menuContent = { t, b, exp, dismiss ->
                    TaskActionsMenu(
                        expanded = exp,
                        onDismiss = dismiss,
                        task = t,
                        vm = vm,
                        onEdit = { TaskActionOverlayBus.openTaskEdit(b, t.id) },
                        onChangeTime = { onChangeTime(t) },
                        allowPostpone = false,
                    )
                },
            )
        } else {
            ReorderableColumn(
                items = tasks,
                keyOf = { it.id },
                onOrderChange = { ids -> vm.reorder(ids) },
            ) { t ->
                LongTermCard(t, vm, onEdit = { onEdit(t) }, onChangeTime = { onChangeTime(t) }, onOpenTask = onOpenTask)
            }
        }
    }
}

@Composable
private fun LongTermCard(task: Task, vm: TasksViewModel, onEdit: () -> Unit, onChangeTime: () -> Unit, onOpenTask: (String, Rect) -> Unit) {
    var menu by remember { mutableStateOf(false) }
    var bounds by remember { mutableStateOf(Rect.Zero) }
    val fx = LocalCompleteFx.current
    CompletionEffectBox(
        effect = fx.effect,
        soundEnabled = fx.soundEnabled,
        onFinished = { vm.complete(task.id) },
    ) { trigger ->
    Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.primaryContainer) {
        Column(
            Modifier
                .fillMaxWidth()
                .onGloballyPositioned { bounds = it.boundsInRoot() }
                .clickable { onOpenTask(task.id, bounds) }
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                PriorityDot(task.priority)
                Spacer(Modifier.width(10.dp))
                Text(
                    task.title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.weight(1f),
                )
                Box {
                    IconButton(onClick = { menu = true }, modifier = Modifier.size(40.dp)) {
                        Icon(
                            AppIcons.MoreVert,
                            contentDescription = "更多操作：${task.title}",
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(
                            text = { Text("改时间") },
                            leadingIcon = { Icon(AppIcons.Calendar, null) },
                            onClick = { menu = false; onChangeTime() },
                        )
                        DropdownMenuItem(
                            text = { Text("编辑") },
                            leadingIcon = { Icon(AppIcons.Edit, null) },
                            onClick = { menu = false; TaskActionOverlayBus.openTaskEdit(bounds, task.id) },
                        )
                        DropdownMenuItem(
                            text = { Text("归档") },
                            leadingIcon = { Icon(AppIcons.Archive, null) },
                            onClick = { menu = false; vm.archive(task.id) },
                        )
                        DropdownMenuItem(
                            text = { Text("不做了", color = MaterialTheme.colorScheme.error) },
                            leadingIcon = { Icon(AppIcons.Cancel, null, tint = MaterialTheme.colorScheme.error) },
                            onClick = { menu = false; vm.abandon(task.id) },
                        )
                        DropdownMenuItem(
                            text = { Text("删除", color = MaterialTheme.colorScheme.error) },
                            leadingIcon = { Icon(AppIcons.Delete, null, tint = MaterialTheme.colorScheme.error) },
                            onClick = { menu = false; vm.requestDelete(task.id) },
                        )
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    AppIcons.Calendar,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    "${rangeShort(task)} · ${rangeStatusText(task)}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
                Spacer(Modifier.weight(1f))
                FilledTonalIconButton(onClick = trigger, modifier = Modifier.size(40.dp)) {
                    Icon(
                        AppIcons.CheckCircle,
                        contentDescription = "完成长期目标：${task.title}",
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
    }
    }
}

/** 下块：今天打卡（单日、计划日为今天的任务）。 */
@Composable
private fun CheckInSection(
    tasks: List<Task>,
    vm: TasksViewModel,
    onEdit: (Task) -> Unit,
    onChangeTime: (Task) -> Unit,
    onOpenTask: (String, Rect) -> Unit,
    waterfall: Boolean = false,
) {
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Icon(
                AppIcons.CheckCircle,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text("今天打卡", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            Text(
                if (waterfall) "${tasks.size} 项 · 长按拖动" else "${tasks.size} 项 · 长按拖动排序",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(8.dp))
        // 完成动效先淡出成透明但保留尺寸，真正落库移除时用 animateContentSize 平滑收拢，
        // 避免列表“抽一下”或底层行被复用到已淡出的状态而留下空白行。
        Column(Modifier.fillMaxWidth().animateContentSize()) {
            if (tasks.isEmpty()) {
                EmptyHint("今天没有打卡任务喵，加一个或设个长期目标吧")
            } else if (waterfall) {
                TaskWaterfallGrid(
                    tasks = tasks,
                    onPrimaryAction = { vm.complete(it.id) },
                    onOpenTask = onOpenTask,
                    onReorder = { ids -> vm.reorder(ids) },
                    menuContent = { t, b, exp, dismiss ->
                        TaskActionsMenu(
                            expanded = exp,
                            onDismiss = dismiss,
                            task = t,
                            vm = vm,
                            onEdit = { TaskActionOverlayBus.openTaskEdit(b, t.id) },
                            onChangeTime = { onChangeTime(t) },
                        )
                    },
                )
            } else {
                ReorderableColumn(
                    items = tasks,
                    keyOf = { it.id },
                    onOrderChange = { ids -> vm.reorder(ids) },
                ) { t ->
                    TaskRow(task = t, vm = vm, onEdit = { onEdit(t) }, onChangeTime = { onChangeTime(t) }, onOpenTask = onOpenTask)
                }
            }
        }
    }
}

/** 改时间：选单日或一段区间（start == end 视为单日，planEndDate=null）。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChangeTimeDialog(task: Task, onConfirm: (String, String?) -> Unit, onDismiss: () -> Unit) {
    RangePickerDialog(
        initialFrom = task.planDate,
        initialTo = task.planEndDate ?: task.planDate,
        onConfirm = { f, t ->
            val (start, end) = resolveTimeRange(f, t)
            onConfirm(start, end)
        },
        onDismiss = onDismiss,
    )
}

/** 明日 TOP5：紧凑单行内联编辑；凌晨 4 点前可改，到点自动变成任务。 */
@Composable
private fun Top5Section(
    date: String,
    items: List<Top5Event>,
    onCommit: (Int, String) -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Icon(
                AppIcons.Star,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text("明日 TOP5", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            Text(
                date,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            "直接填就好，凌晨 4 点前都能改，到点自动变任务喵",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
            Column(Modifier.padding(vertical = 4.dp)) {
                items.forEachIndexed { index, ev ->
                    if (index > 0) {
                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                            modifier = Modifier.padding(start = 44.dp, end = 12.dp),
                        )
                    }
                    Top5Row(slot = ev.slot, initial = ev.title, onCommit = onCommit)
                }
            }
        }
    }
}

/** 单行内联输入：失焦时提交，避免每次按键都写库。 */
@Composable
private fun Top5Row(slot: Int, initial: String, onCommit: (Int, String) -> Unit) {
    // 只按 slot 记忆，避免"提交后 initial 变化把用户正在输入的后半段又重置掉"
    var text by remember(slot) { mutableStateOf(initial) }
    // 记录已经提交过的内容：防抖 / 失焦 / dispose 三路都走同一个 commit()，
    // 只有相对 lastCommitted 真的变了才写库，避免同一内容重复落库。
    var lastCommitted by remember(slot) { mutableStateOf(initial) }
    fun commit() {
        if (text != lastCommitted) {
            lastCommitted = text
            onCommit(slot, text)
        }
    }
    // 打字停顿 500ms 自动保存：不再依赖"按回车/点下一个框"的失焦事件，避免整段丢失。
    androidx.compose.runtime.LaunchedEffect(text) {
        if (text != lastCommitted) {
            kotlinx.coroutines.delay(500)
            commit()
        }
    }
    // 离开页面（切 Tab / 返回）时补存一次，保证已经敲进去的内容不丢。
    androidx.compose.runtime.DisposableEffect(slot) {
        onDispose { commit() }
    }
    Row(
        Modifier.fillMaxWidth().height(44.dp).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "${slot + 1}",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.width(20.dp),
        )
        Spacer(Modifier.width(12.dp))
        BasicTextField(
            value = text,
            onValueChange = { text = it },
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            modifier = Modifier
                .weight(1f)
                .onFocusChanged { if (!it.isFocused) commit() }
                .semantics { contentDescription = "第 ${slot + 1} 件事" },
            decorationBox = { inner ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (text.isEmpty()) {
                        Text(
                            "点击填写",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    inner()
                }
            },
        )
    }
}
/** 每日任务：逐个列出每个每日任务，各自显示「已完成 X · 逾期 Y」。 */
@Composable
private fun DailyListCard(rows: List<DailyRow>) {
    CollapsibleSection(
        title = "每日任务",
        subtitle = if (rows.isEmpty()) null else "共 ${rows.size} 个",
        initiallyExpanded = true,
    ) {
        if (rows.isEmpty()) {
            EmptyHint("还没有每日任务")
        } else {
            Column(
                Modifier.fillMaxWidth().padding(vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                rows.forEach { row ->
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                row.title,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                "已完成 ${row.completed} · 逾期 ${row.overdue}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TaskGroup(
    title: String,
    tasks: List<Task>,
    vm: TasksViewModel,
    onEdit: (Task) -> Unit,
    onChangeTime: (Task) -> Unit,
    onOpenTask: (String, Rect) -> Unit,
    waterfall: Boolean = false,
) {
    CollapsibleSection(
        title = "$title（${tasks.size}）",
        subtitle = null,
        initiallyExpanded = (title == "逾期" || title == "每日任务") && tasks.isNotEmpty(),
    ) {
        // 关键：分组内每行必须用稳定 key(t.id)。否则完成一条后列表变短，Compose 会按位置
        // 复用上一行（已淡出、alpha=0 的 CompletionEffectBox）状态，导致下一行变空白（“留白”）。
        // animateContentSize 让移除时列表平滑让位。
        Column(Modifier.fillMaxWidth().animateContentSize()) {
            if (tasks.isEmpty()) {
                EmptyHint("还没有任务喵")
            } else if (waterfall) {
                TaskWaterfallGrid(
                    tasks = tasks,
                    onPrimaryAction = { t ->
                        when (t.status) {
                            com.infinite.progress.data.model.TaskStatus.ARCHIVED,
                            com.infinite.progress.data.model.TaskStatus.ABANDONED,
                            -> vm.restore(t.id)
                            com.infinite.progress.data.model.TaskStatus.COMPLETED -> vm.requestUndo(t.id)
                            else -> vm.complete(t.id)
                        }
                    },
                    onOpenTask = onOpenTask,
                    menuContent = { t, b, exp, dismiss ->
                        TaskActionsMenu(
                            expanded = exp,
                            onDismiss = dismiss,
                            task = t,
                            vm = vm,
                            onEdit = { TaskActionOverlayBus.openTaskEdit(b, t.id) },
                            onChangeTime = { onChangeTime(t) },
                        )
                    },
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    tasks.forEach { t ->
                        key(t.id) {
                            TaskRow(task = t, vm = vm, onEdit = { onEdit(t) }, onChangeTime = { onChangeTime(t) }, onOpenTask = onOpenTask)
                        }
                    }
                }
            }
        }
    }
}

/**
 * 将分组任务直接拆成 LazyColumn 的 items 按需渲染，展开长列表（如「已完成」）时
 * 支持无限流畅滚动且不一次性组合全部任务行。
 */
private fun LazyListScope.taskGroupLazyItems(
    title: String,
    tasks: List<Task>,
    expanded: Boolean,
    onToggle: () -> Unit,
    vm: TasksViewModel,
    onEdit: (Task) -> Unit,
    onChangeTime: (Task) -> Unit,
    onOpenTask: (String, Rect) -> Unit,
    waterfall: Boolean = false,
) {
    val headerTitle = "$title（${tasks.size}）"
    item(key = "group_header_$title") {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button) { onToggle() }
                .semantics(mergeDescendants = true) {
                    contentDescription = headerTitle
                    stateDescription = if (expanded) "已展开" else "已收起"
                }
                .padding(vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(headerTitle, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            Icon(
                imageVector = if (expanded) AppIcons.ExpandLess else AppIcons.ExpandMore,
                contentDescription = null,
            )
        }
    }
    if (expanded) {
        if (tasks.isEmpty()) {
            item(key = "group_empty_$title") { EmptyHint("还没有任务喵") }
        } else if (waterfall) {
            item(key = "group_wf_$title") {
                TaskWaterfallGrid(
                    tasks = tasks,
                    onPrimaryAction = { vm.requestUndo(it.id) },
                    onOpenTask = onOpenTask,
                    isCompletedStyle = title == "已完成",
                    menuContent = { t, b, exp, dismiss ->
                        TaskActionsMenu(
                            expanded = exp,
                            onDismiss = dismiss,
                            task = t,
                            vm = vm,
                            onEdit = { TaskActionOverlayBus.openTaskEdit(b, t.id) },
                            onChangeTime = { onChangeTime(t) },
                        )
                    },
                )
            }
        } else {
            items(items = tasks, key = { "${title}_${it.id}" }) { t ->
                TaskRow(task = t, vm = vm, onEdit = { onEdit(t) }, onChangeTime = { onChangeTime(t) }, onOpenTask = onOpenTask)
            }
        }
    }
}

@Composable
private fun TaskRow(task: Task, vm: TasksViewModel, onEdit: () -> Unit, onChangeTime: () -> Unit, onOpenTask: (String, Rect) -> Unit) {
    var menu by remember { mutableStateOf(false) }
    var rowBounds by remember { mutableStateOf(Rect.Zero) }
    val fx = LocalCompleteFx.current
    CompletionEffectBox(
        effect = fx.effect,
        soundEnabled = fx.soundEnabled,
        onFinished = { vm.complete(task.id) },
    ) { trigger ->
    SurfaceRow(
        task,
        onOpen = { rect -> onOpenTask(task.id, rect) },
        onMeasured = { rowBounds = it },
    ) {
        PriorityDot(task.priority)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (task.daily) {
                    DailyBadge()
                    Spacer(Modifier.width(6.dp))
                }
                Text(task.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(
                "${task.planDate} · ${taskRowLabel(task)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        // 已完成项（含今天已打卡的每日任务）给"撤销"；非今天的任务会弹二次确认
        val doneDaily = task.daily && task.lastDoneDate == DateUtils.today() && task.status == TaskStatus.ACTIVE
        if (task.status == TaskStatus.COMPLETED || doneDaily) {
            TextButton(onClick = { vm.requestUndo(task.id) }) { Text("撤销") }
        }
        if ((task.status == TaskStatus.ACTIVE && !doneDaily) || task.status == TaskStatus.ARCHIVED) {
            FilledTonalIconButton(onClick = trigger, modifier = Modifier.size(40.dp)) {
                Icon(AppIcons.CheckCircle, contentDescription = "打卡完成：${task.title}", tint = MaterialTheme.colorScheme.primary)
            }
        }

        Box {
            IconButton(onClick = { menu = true }, modifier = Modifier.size(40.dp)) {
                Icon(AppIcons.MoreVert, contentDescription = "更多操作：${task.title}")
            }
            TaskActionsMenu(
                menu,
                { menu = false },
                task,
                vm,
                onEdit = { TaskActionOverlayBus.openTaskEdit(rowBounds, task.id) },
                onChangeTime = onChangeTime,
            )
        }
    }
    }
}

/** 任务操作菜单（横条与瀑布流卡片共用，避免两处逻辑漂移）。 */
@Composable
private fun TaskActionsMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    task: Task,
    vm: TasksViewModel,
    onEdit: () -> Unit,
    onChangeTime: () -> Unit,
    allowPostpone: Boolean = true,
) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        // 逾期任务原来行内有个「今日继续做」按钮，任务多时太占位置，收进菜单；
        // 长期目标默认菜单不含该项，通过 allowPostpone = false 保持一致。
        if (allowPostpone && task.status == TaskStatus.ACTIVE && DateUtils.isPast(task.planDate)) {
            DropdownMenuItem(
                text = { Text("今日继续做") },
                leadingIcon = { Icon(AppIcons.Restore, null) },
                onClick = { onDismiss(); vm.postpone(task.id) },
            )
        }
        DropdownMenuItem(
            text = { Text("编辑") },
            leadingIcon = { Icon(AppIcons.Edit, null) },
            onClick = { onDismiss(); onEdit() },
        )
        DropdownMenuItem(
            text = { Text("改时间") },
            leadingIcon = { Icon(AppIcons.Calendar, null) },
            onClick = { onDismiss(); onChangeTime() },
        )
        when (task.status) {
            TaskStatus.ACTIVE -> {
                DropdownMenuItem(
                    text = { Text("归档") },
                    leadingIcon = { Icon(AppIcons.Archive, null) },
                    onClick = { onDismiss(); vm.archive(task.id) },
                )
                DropdownMenuItem(
                    text = { Text("不做了", color = MaterialTheme.colorScheme.error) },
                    leadingIcon = { Icon(AppIcons.Cancel, null, tint = MaterialTheme.colorScheme.error) },
                    onClick = { onDismiss(); vm.abandon(task.id) },
                )
            }
            TaskStatus.COMPLETED -> DropdownMenuItem(
                text = { Text("撤销完成") },
                leadingIcon = { Icon(AppIcons.Restore, null) },
                onClick = { onDismiss(); vm.requestUndo(task.id) },
            )
            TaskStatus.ARCHIVED -> DropdownMenuItem(
                text = { Text("取消归档") },
                leadingIcon = { Icon(AppIcons.Unarchive, null) },
                onClick = { onDismiss(); vm.unarchive(task.id) },
            )
            TaskStatus.ABANDONED -> DropdownMenuItem(
                text = { Text("恢复") },
                leadingIcon = { Icon(AppIcons.Restore, null) },
                onClick = { onDismiss(); vm.restore(task.id) },
            )
        }
        DropdownMenuItem(
            text = { Text("删除", color = MaterialTheme.colorScheme.error) },
            leadingIcon = { Icon(AppIcons.Delete, null, tint = MaterialTheme.colorScheme.error) },
            onClick = { onDismiss(); vm.requestDelete(task.id) },
        )
    }
}

@Composable
private fun SurfaceRow(
    task: Task,
    onOpen: (Rect) -> Unit,
    onMeasured: (Rect) -> Unit = {},
    content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit,
) {
    var bounds by remember { mutableStateOf(Rect.Zero) }
    androidx.compose.material3.Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .onGloballyPositioned { bounds = it.boundsInRoot(); onMeasured(bounds) }
                .clickable { onOpen(bounds) }
                .padding(start = 14.dp, top = 4.dp, bottom = 4.dp, end = 2.dp)
                .semantics(mergeDescendants = false) { contentDescription = buildTaskSemantics(task) },
            verticalAlignment = Alignment.CenterVertically,
            content = content,
        )
    }
}

@Composable
private fun TaskDetailPane(task: Task, vm: TasksViewModel, onEdit: () -> Unit, onChangeTime: () -> Unit) {
    val fx = LocalCompleteFx.current
    var editBounds by remember { mutableStateOf(Rect.Zero) }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(task.title, style = MaterialTheme.typography.headlineSmall)
        Text("状态：${statusLabel(task.status)}")
        Text("计划：${taskTimeLabel(task)}")
        Text("优先级：${task.priority.name}")
        if (task.note.isNotBlank()) Text("备注：${task.note}")
        if (task.tags.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                task.tags.forEach { AssistChip(onClick = {}, label = { Text(it) }) }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (task.status == TaskStatus.ACTIVE || task.status == TaskStatus.ARCHIVED) {
                AssistChip(onClick = { if (fx.soundEnabled) FxSound.complete(); vm.complete(task.id) }, label = { Text("打卡完成") })
            }
            if (task.status == TaskStatus.ACTIVE && DateUtils.isPast(task.planDate)) {
                AssistChip(onClick = { vm.postpone(task.id) }, label = { Text("今日继续做") })
            }
            AssistChip(
                onClick = { TaskActionOverlayBus.openTaskEdit(editBounds, task.id) },
                modifier = Modifier.onGloballyPositioned { editBounds = it.boundsInRoot() },
                label = { Text("编辑") },
            )
            AssistChip(onClick = onChangeTime, label = { Text("改时间") })
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            when (task.status) {
                TaskStatus.ACTIVE -> {
                    AssistChip(onClick = { vm.archive(task.id) }, label = { Text("归档") })
                    AssistChip(onClick = { vm.abandon(task.id) }, label = { Text("不做了") })
                }
                TaskStatus.ARCHIVED -> AssistChip(onClick = { vm.unarchive(task.id) }, label = { Text("取消归档") })
                TaskStatus.ABANDONED -> AssistChip(onClick = { vm.restore(task.id) }, label = { Text("恢复") })
                TaskStatus.COMPLETED -> Unit
            }
            AssistChip(onClick = { vm.requestDelete(task.id) }, label = { Text("删除") })
        }
    }
}

fun newTaskDraft(createdAt: Long, planDate: String): Task = Task(
    id = UUID.randomUUID().toString(),
    title = "",
    planDate = planDate,
    createdAt = createdAt,
)

/** 行内只读状态文案：每日任务今天打过卡也算"已完成"，语义上要能看出来。 */
private fun taskRowLabel(task: Task): String {
    val today = DateUtils.today()
    if (task.daily && task.lastDoneDate == today) return "已完成（每日）"
    return if (task.daily) "每日必做" else statusLabel(task.status)
}

/** 「新建 / 编辑任务」表单状态：对话框与容器变换浮层共用同一份字段与日期选择逻辑。 */
internal class TaskEditFormState(initial: Task?) {
    var title by mutableStateOf(initial?.title.orEmpty())
    var note by mutableStateOf(initial?.note.orEmpty())
    var priority by mutableStateOf(initial?.priority ?: Priority.MEDIUM)
    var planDate by mutableStateOf(initial?.planDate ?: DateUtils.logicalToday())
    var daily by mutableStateOf(initial?.daily ?: false)
    var tagsText by mutableStateOf(initial?.tags?.joinToString("，").orEmpty())
    var showDatePicker by mutableStateOf(false)
    var planEnd by mutableStateOf(initial?.planEndDate)
    var showEndPicker by mutableStateOf(false)

    val canSave: Boolean get() = title.isNotBlank()

    fun build(initial: Task?): Task {
        val tags = tagsText.split('，', ',').map { it.trim() }.filter { it.isNotEmpty() }
        val now = System.currentTimeMillis()
        val base = initial ?: newTaskDraft(createdAt = now, planDate = planDate)
        return base.copy(
            title = title.trim(),
            note = note,
            priority = priority,
            // 每日必做保留用户选的开始日期，不再强行改成今天（否则明天的每日任务会跑到今天打卡里）
            planDate = planDate,
            tags = tags,
            daily = daily,
            planEndDate = if (daily) null else planEnd,
        )
    }
}

/**
 * 「新建 / 编辑任务」表单字段区（重构版，紧凑分组）：
 * 标题+备注 → 等级（中文短标签、单行四等分）→ 每日必做 →
 * 开始日期（今天/明天/后天快捷预设 + 选择日期）→ 结束日期（长期目标）→ 标签。
 *
 * 供 [TaskEditDialog] 与 TaskActionOverlay 的「新建 / 编辑任务」容器变换浮层共用同一份表单。
 * 日期基准严格用 [DateUtils.logicalTodayDate]（凌晨 04:00 日切），00:00–03:59 会给出小提示。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TaskEditFormFields(state: TaskEditFormState, modifier: Modifier = Modifier) {
    val today = DateUtils.logicalTodayDate()
    val presets = remember(today) { taskDatePresets(today) }
    val lateHint = remember { taskDateLogicalHint(java.time.LocalDateTime.now()) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedTextField(
            value = state.title,
            onValueChange = { state.title = it },
            label = { Text("标题（必填）") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = "任务标题，必填" },
        )
        OutlinedTextField(
            value = state.note,
            onValueChange = { state.note = it },
            label = { Text("备注") },
            minLines = 1,
            maxLines = 3,
            modifier = Modifier.fillMaxWidth(),
        )
        // 等级：中文短标签（低/中/高/紧急）+ 橡皮筋滑动胶囊（选中背景 / 边框弹性跟随 priorityColor）
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("等级", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            ElasticSegmentedBar(
                labels = Priority.entries.map { it.zh() },
                selectedIndex = Priority.entries.indexOf(state.priority),
                onSelect = { state.priority = Priority.entries[it] },
                selectedBorderColor = priorityColor(state.priority),
                itemDescription = { "优先级${Priority.entries[it].zh()}" },
            )
        }
        // 每日必做：移到「等级」下方（先定任务性质），不再夹在开始日期与结束日期之间。
        Row(
            Modifier.fillMaxWidth().clickable(role = androidx.compose.ui.semantics.Role.Switch) { state.daily = !state.daily },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("每日必做", style = MaterialTheme.typography.bodyLarge)
                Text(
                    "每天自动出现在今日待办，不用反复加喵",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(checked = state.daily, onCheckedChange = { state.daily = it })
        }
        // 开始日期：快捷预设橡皮筋滑动胶囊（今天/明天/后天）+ 选择日期…（基准 = 逻辑今日，04:00 日切）
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                if (state.daily) "开始日期（从这天起每天出现）：${state.planDate}"
                else "开始日期：${state.planDate}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val presetIndex = presets.indexOfFirst { it.date == state.planDate }
            ElasticSegmentedBar(
                labels = presets.map { it.label },
                // 手选了今天/明天/后天以外的日期 → 传 null 让滑块淡出，避免误标在错误预设上。
                selectedIndex = if (presetIndex >= 0) presetIndex else null,
                onSelect = { state.planDate = presets[it].date },
                selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                selectedBorderColor = MaterialTheme.colorScheme.secondary,
                selectedContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                itemDescription = { "开始日期${presets[it].label}" },
            )
            TaskFormLinkRow(
                text = "选择日期…（${state.planDate}）",
                onClick = { state.showDatePicker = true },
                trailingText = if (state.planDate != today.toString()) "回到今天" else null,
                onTrailingClick = { state.planDate = today.toString() },
            )
            if (lateHint != null) {
                Text(lateHint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
            }
        }
        if (!state.daily) {
            TaskFormLinkRow(
                text = "结束日期（长期目标）：${state.planEnd ?: "未设置"}",
                onClick = { state.showEndPicker = true },
                trailingText = if (state.planEnd != null) "清除" else null,
                onTrailingClick = { state.planEnd = null },
            )
        }
        OutlinedTextField(
            value = state.tagsText,
            onValueChange = { state.tagsText = it },
            label = { Text("标签（逗号分隔）") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
    }

    if (state.showDatePicker) {
        PlanDatePicker(
            initial = state.planDate,
            onPick = { state.planDate = it; state.showDatePicker = false },
            onDismiss = { state.showDatePicker = false },
        )
    }

    if (state.showEndPicker) {
        EndDatePicker(
            initial = state.planEnd ?: state.planDate,
            minDate = state.planDate,
            onPick = { state.planEnd = it; state.showEndPicker = false },
            onDismiss = { state.showEndPicker = false },
        )
    }
}

/**
 * 表单内统一的左对齐文字行：「选择日期…」与「结束日期（长期目标）」共用同一结构/同一边距，
 * 主文字左对齐占满剩余宽度，右侧最多一个辅助按钮（回到今天 / 清除），两行左右边缘严丝合缝。
 */
@Composable
private fun TaskFormLinkRow(
    text: String,
    onClick: () -> Unit,
    trailingText: String? = null,
    onTrailingClick: (() -> Unit)? = null,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        TextButton(
            onClick = onClick,
            contentPadding = PaddingValues(horizontal = 0.dp, vertical = 4.dp),
            modifier = Modifier.weight(1f),
        ) {
            Text(
                text,
                textAlign = TextAlign.Start,
                modifier = Modifier.fillMaxWidth(),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (trailingText != null && onTrailingClick != null) {
            TextButton(onClick = onTrailingClick) { Text(trailingText) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TaskEditDialog(
    initial: Task?,
    origin: Rect = Rect.Zero,
    onDismiss: () -> Unit,
    onSave: (Task) -> Unit,
) {
    val state = remember(initial) { TaskEditFormState(initial) }
    com.infinite.progress.ui.component.ContainerTransformOverlay(
        origin = origin,
        onDismiss = onDismiss,
    ) { maxHeight, close ->
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = maxHeight)
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                if (initial == null) "新建任务" else "编辑任务",
                style = MaterialTheme.typography.titleLarge,
            )
            TaskEditFormFields(state)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = close) { Text("取消") }
                Spacer(Modifier.width(8.dp))
                TextButton(
                    enabled = state.canSave,
                    onClick = { onSave(state.build(initial)) },
                ) { Text("保存") }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlanDatePicker(initial: String, onPick: (String) -> Unit, onDismiss: () -> Unit) {
    val todayUtc = DateUtils.logicalTodayDate().atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    val initialMillis = runCatching {
        LocalDate.parse(initial).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    }.getOrDefault(todayUtc)
    val state = rememberDatePickerState(
        initialSelectedDateMillis = initialMillis,
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long): Boolean = utcTimeMillis >= todayUtc
        },
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                val millis = state.selectedDateMillis
                if (millis != null) {
                    onPick(Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate().toString())
                } else {
                    onDismiss()
                }
            }) { Text("确定") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    ) {
        DatePicker(state = state)
    }
}

/** 结束日期选择：只允许 >= 开始日期（长期目标区间）。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EndDatePicker(initial: String, minDate: String, onPick: (String) -> Unit, onDismiss: () -> Unit) {
    val minUtc = runCatching {
        LocalDate.parse(minDate).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    }.getOrDefault(0L)
    val initialMillis = runCatching {
        LocalDate.parse(initial).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    }.getOrDefault(minUtc)
    val state = rememberDatePickerState(
        initialSelectedDateMillis = initialMillis,
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long): Boolean = utcTimeMillis >= minUtc
        },
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                val millis = state.selectedDateMillis
                if (millis != null) {
                    onPick(Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate().toString())
                } else {
                    onDismiss()
                }
            }) { Text("确定") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    ) {
        DatePicker(state = state)
    }
}

@Composable
internal fun DeleteConfirmDialog(task: Task, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("删除任务？") },
        text = { Text("「${task.title}」会被永久删除，打卡记录和历史日志一起清掉，没法恢复哦") },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text("永久删除", color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}
