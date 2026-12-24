@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
)

package com.infinite.progress.ui.screen.workout

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.infinite.progress.data.model.Exercise
import com.infinite.progress.data.model.ExercisePlan
import com.infinite.progress.ui.component.ScrollToTopEffect
import com.infinite.progress.ui.component.HeatmapSection
import com.infinite.progress.ui.icons.AppIcons
import com.infinite.progress.ui.screen.practice.PracticeStatsOverlayBus
import com.infinite.progress.util.mmss
import java.util.UUID

/** 「完成本组」比设计时长更快=绿；达到/超过每组时长=红。 */
private val SetUnderGreen = androidx.compose.ui.graphics.Color(0xFF2E7D32)

/** 运动打卡顶栏弹层状态：运动统计与热力图弹层由顶栏入口打开。 */
@Stable
class WorkoutOverlayState {
    /** 顶栏 Calendar 图标按钮的 boundsInRoot：统计浮层从这里容器变换展开。 */
    var statsOrigin by mutableStateOf(Rect.Zero)
}

/** 练习页顶栏右侧的运动打卡入口：点开「运动统计与热力图」弹层（由 AppRoot 顶层宿主渲染）。 */
@Composable
fun WorkoutTopBarActions(overlay: WorkoutOverlayState, vm: WorkoutViewModel) {
    IconButton(
        onClick = {
            PracticeStatsOverlayBus.open(origin = overlay.statsOrigin) { maxHeight, close ->
                WorkoutStatsContent(vm = vm, maxHeight = maxHeight, close = close)
            }
        },
        modifier = Modifier.onGloballyPositioned { coords -> overlay.statsOrigin = coords.boundsInRoot() },
    ) {
        Icon(AppIcons.Calendar, contentDescription = "运动统计与热力图")
    }
}

/** 运动打卡：动作清单 + 每组打卡 + 组间休息计时 + 热力图，全部可撤销。 */
@Composable
fun WorkoutScreen(
    vm: WorkoutViewModel = viewModel(),
    overlay: WorkoutOverlayState = remember { WorkoutOverlayState() },
) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    // 离开页面（切到节拍器 / 退出练习页）时若统计浮层还开着：立刻清掉，
    // 避免顶层总线继续持有并渲染已过期页面的状态。
    DisposableEffect(Unit) {
        onDispose { PracticeStatsOverlayBus.dismiss() }
    }
    // 正在计时的动作 id（只在切换动作时变），用来把计时器内联进对应动作卡
    val activeId by vm.activeId.collectAsStateWithLifecycle()
    val listState = com.infinite.progress.ui.nav.rememberTabLazyState("feature3:workout")
    ScrollToTopEffect(listState)
    // 开始计时后自动滚到该动作卡：不用再手动往下拉一步
    androidx.compose.runtime.LaunchedEffect(activeId) {
        val id = activeId ?: return@LaunchedEffect
        val idx = ui.exercises.indexOfFirst { it.id == id }
        if (idx >= 0) {
            val headerCount = 3 + if (ui.undoLabel != null) 1 else 0
            listState.animateScrollToItem(headerCount + idx)
        }
    }
    var creating by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Exercise?>(null) }
    var deleting by remember { mutableStateOf<Exercise?>(null) }
    var planning by remember { mutableStateOf<Exercise?>(null) }
    var editOrigin by remember { mutableStateOf(Rect.Zero) }
    var planOrigin by remember { mutableStateOf(Rect.Zero) }
    var addOrigin by remember { mutableStateOf(Rect.Zero) }

    Box(Modifier.fillMaxSize()) {
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 88.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "rest") { RestTimerBar(vm) }
        item(key = "auto") { AutoTimerCard(vm, ui.exercises) }
        item(key = "today") { TodayCard(ui, vm::completeSet) }
        ui.undoLabel?.let { label ->
            item(key = "undo") { UndoBar(label, vm::undo) }
        }
        items(ui.exercises, key = { it.id }) { ex ->
            ExerciseCard(
                exercise = ex,
                plans = ui.plans[ex.id].orEmpty(),
                doneToday = ui.todayCounts[ex.id] ?: 0,
                recovery = ui.recovery.contains(ex.id),
                vm = vm,
                autoActive = activeId == ex.id,
                onComplete = { vm.completeSet(ex) },
                onEdit = { bounds -> editOrigin = bounds; editing = ex },
                onPlan = { bounds -> planOrigin = bounds; planning = ex },
                onDelete = { deleting = ex },
            )
        }
        item(key = "add") {
            OutlinedButton(
                onClick = { creating = true },
                modifier = Modifier
                    .fillMaxWidth()
                    .onGloballyPositioned { addOrigin = it.boundsInRoot() },
            ) {
                Icon(AppIcons.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("新增动作")
            }
        }
    }

    if (creating || editing != null) {
        ExerciseEditDialog(
            initial = editing,
            origin = if (editing != null) editOrigin else addOrigin,
            onDismiss = { creating = false; editing = null },
            onSave = { e -> vm.saveExercise(e); creating = false; editing = null },
        )
    }

    deleting?.let { ex ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("删除动作？") },
            text = { Text("「${ex.name}」会移出清单，历史打卡留着，点「撤销」可恢复喵") },
            confirmButton = {
                TextButton(onClick = { vm.deleteExercise(ex); deleting = null }) {
                    Text("删除", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("取消") } },
        )
    }

    planning?.let { ex ->
        PlanDialog(
            exercise = ex,
            plans = ui.plans[ex.id].orEmpty(),
            origin = planOrigin,
            onSave = { plan -> vm.savePlan(plan) },
            onDelete = { week -> vm.deletePlan(ex.id, week) },
            onDismiss = { planning = null },
        )
    }
    }
}

/** 运动统计与热力图浮层内容：由 AppRoot 顶层的 PracticeStatsOverlayHost 渲染，竖向可滚动。 */
@Composable
private fun WorkoutStatsContent(vm: WorkoutViewModel, maxHeight: Dp, close: () -> Unit) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    Column(
        Modifier
            .fillMaxWidth()
            .heightIn(max = maxHeight)
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "运动统计与热力图",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = close) {
                Icon(AppIcons.Close, contentDescription = "关闭")
            }
        }
        WorkoutStats(ui)
        Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
            Column(Modifier.fillMaxWidth().padding(16.dp)) {
                Text("运动热力图", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                HeatmapSection(ui.year, ui.days, todayPrefix = "已练", todayUnit = "组")
            }
        }
        Text(
            "每完成一组点一下，休息自动倒计时（可跳过）喵",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = close) { Text("关闭") }
        }
    }
}

/**
 * 组间休息倒计时。只在这里订阅 rest 流：
 * 每秒一次的状态变化只重组这条计时条，动作列表 / 热力图 / 统计都不会跟着重算。
 */
/**
 * 训练计时器：选动作 → 按每组时长倒计时 → 到点自动记一组 → 自动休息 → 下一组。
 * 只有这里订阅 auto 流，每秒 tick 不会让动作列表/热力图重组。
 */
@Composable
private fun AutoTimerCard(vm: WorkoutViewModel, exercises: List<Exercise>) {
    val auto by vm.auto.collectAsStateWithLifecycle()
    var picked by remember(exercises) { mutableStateOf(exercises.firstOrNull()?.id) }
    val a = auto

    Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    AppIcons.Restore,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text("训练计时器", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                if (a != null) {
                    TextButton(onClick = vm::stopAuto) { Text("结束") }
                }
            }

            if (a == null) {
                Text(
                    "选个动作开始：会先算今天还剩几组，做一组点一下「完成本组」，休息结束自动下一组，到点有提示音喵",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    exercises.forEach { ex ->
                        FilterChip(
                            selected = picked == ex.id,
                            onClick = { picked = ex.id },
                            label = { Text(ex.name) },
                        )
                    }
                }
                Button(
                    onClick = { exercises.firstOrNull { it.id == picked }?.let(vm::startAuto) },
                    enabled = picked != null,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("开始自动训练") }
            } else {
                // 大的计时器在对应动作卡里（离「完成本组」按钮更近，往下看也看得见时间）
                Text(
                    if (a.phase == AutoPhase.DONE) "已完成今天全部组数"
                    else "正在为「${a.exerciseName}」计时 · 看下方动作卡片",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** 内联计时器：放在对应动作卡里，紧挨「完成本组」，往下看也能看到时间。 */
@Composable
private fun InlineTimer(vm: WorkoutViewModel, exercise: Exercise) {
    val auto by vm.auto.collectAsStateWithLifecycle()
    val a = auto ?: return
    if (a.exerciseId != exercise.id) return
    when (a.phase) {
        AutoPhase.WORK -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    mmss(a.seconds),
                    style = MaterialTheme.typography.displaySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    "每组 ${exercise.workSec} 秒",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            }
            Text(
                "第 ${a.round} / ${a.totalRounds} 组 · 计时中",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = { vm.completeAutoSet(exercise) }, modifier = Modifier.weight(1f)) {
                    Icon(AppIcons.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("完成本组")
                }
                OutlinedButton(onClick = vm::toggleAutoPause) { Text(if (a.running) "暂停" else "继续") }
            }
        }
        AutoPhase.REST -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    mmss(a.seconds),
                    style = MaterialTheme.typography.displaySmall,
                    color = MaterialTheme.colorScheme.tertiary,
                )
                // 上一组实际用时：按"比设计快=绿 / 达到或超过=红"固定显示在休息倒计时旁边。
                a.lastSetSeconds?.let { sec ->
                    Spacer(Modifier.width(12.dp))
                    Text(
                        "上一组 ${mmss(sec)}",
                        style = MaterialTheme.typography.titleMedium,
                        color = if (a.lastSetOver) MaterialTheme.colorScheme.error else SetUnderGreen,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                }
            }
            Text(
                "组间休息 · 下一组 ${a.round} / ${a.totalRounds}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = vm::skipRest) { Text("跳过休息") }
                OutlinedButton(onClick = vm::toggleAutoPause) { Text(if (a.running) "暂停" else "继续") }
            }
        }
        AutoPhase.DONE -> Text(
            "已完成今天全部组数",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

@Composable
private fun RestTimerBar(vm: WorkoutViewModel) {
    val rest by vm.rest.collectAsStateWithLifecycle()
    val r = rest ?: return
    Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.tertiaryContainer) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                AppIcons.Restore,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onTertiaryContainer,
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    "组间休息",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                )
                Text(
                    r.exerciseName,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                )
            }
            Text(
                mmss(r.remaining),
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onTertiaryContainer,
                modifier = Modifier.semantics { contentDescription = "剩余 ${r.remaining} 秒" },
            )
            TextButton(onClick = vm::stopRest) { Text("跳过") }
        }
    }
}

@Composable
private fun TodayCard(ui: WorkoutUiState, onComplete: (Exercise) -> Unit) {
    // 目标按「本周计划」算（不是动作自身组数）；否则把每周组数调小后永远打不满
    val target = ui.exercises.sumOf { effectiveTarget(it, ui.plans[it.id].orEmpty()).first }
    val done = ui.exercises.sumOf { ex ->
        val t = effectiveTarget(ex, ui.plans[ex.id].orEmpty()).first
        if (ui.recovery.contains(ex.id)) t else (ui.todayCounts[ex.id] ?: 0).coerceAtMost(t)
    }
    val fraction = if (target > 0) (done.toFloat() / target).coerceIn(0f, 1f) else 0f
    Surface(shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("今日训练", style = MaterialTheme.typography.titleLarge)
                    Text(
                        if (target > 0) "目标 $target 组 · 已完成 $done 组" else "先加个动作，再开始训练吧",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    "${(fraction * 100).toInt()}%",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            LinearProgressIndicator(
                progress = { fraction },
                modifier = Modifier.fillMaxWidth().height(8.dp),
            )
        }
    }
}

@Composable
private fun UndoBar(label: String, onUndo: () -> Unit) {
    Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                label,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            TextButton(onClick = onUndo) { Text("撤销") }
        }
    }
}

@Composable
private fun ExerciseCard(
    exercise: Exercise,
    plans: List<ExercisePlan>,
    doneToday: Int,
    recovery: Boolean,
    vm: WorkoutViewModel,
    autoActive: Boolean,
    onComplete: () -> Unit,
    onEdit: (Rect) -> Unit,
    onPlan: (Rect) -> Unit,
    onDelete: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    var cardBounds by remember { mutableStateOf(Rect.Zero) }
    // 本周目标：有计划按计划，没有就用动作自身设定
    val (targetSets, targetReps) = effectiveTarget(exercise, plans)
    val week = currentWeek(exercise.createdAt)
    // 「隔天」休息日：直接按做满显示，但今天没有记录、不累加统计
    val effectiveDone = if (recovery) targetSets else doneToday
    val fraction = if (targetSets > 0) {
        (effectiveDone.toFloat() / targetSets).coerceIn(0f, 1f)
    } else 0f
    val finished = effectiveDone >= targetSets

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.onGloballyPositioned { cardBounds = it.boundsInRoot() },
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    exercise.name,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Box {
                    IconButton(onClick = { menu = true }, modifier = Modifier.size(40.dp)) {
                        Icon(AppIcons.MoreVert, contentDescription = "更多操作：${exercise.name}")
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(
                            text = { Text("训练计划") },
                            leadingIcon = { Icon(AppIcons.Calendar, null) },
                            onClick = { menu = false; onPlan(cardBounds) },
                        )
                        DropdownMenuItem(
                            text = { Text("编辑") },
                            leadingIcon = { Icon(AppIcons.Edit, null) },
                            onClick = { menu = false; onEdit(cardBounds) },
                        )
                        DropdownMenuItem(
                            text = { Text("删除", color = MaterialTheme.colorScheme.error) },
                            leadingIcon = { Icon(AppIcons.Delete, null, tint = MaterialTheme.colorScheme.error) },
                            onClick = { menu = false; onDelete() },
                        )
                    }
                }
            }
            Text(
                "$targetSets 组 × $targetReps 个 · 休息 ${exercise.restSec} 秒" +
                    if (plans.isNotEmpty()) " · 第 $week 周" else "",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                LinearProgressIndicator(
                    progress = { fraction },
                    modifier = Modifier.weight(1f).height(6.dp),
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    "$effectiveDone/$targetSets 组",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (autoActive) {
                InlineTimer(vm, exercise)
            } else {
                Button(
                    onClick = onComplete,
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !finished,
                ) {
                    Icon(
                        if (finished) AppIcons.CheckCircle else AppIcons.Check,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(if (recovery) "隔天休息" else if (finished) "今天已完成" else "完成一组")
                }
            }
        }
    }
}

@Composable
private fun WorkoutStats(ui: WorkoutUiState) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        StatTile("累计组数", "${ui.summary.totalSets}", "组", Modifier.weight(1f))
        StatTile("训练天数", "${ui.summary.totalDays}", "天", Modifier.weight(1f))
        StatTile("累计次数", "${ui.summary.totalReps}", "次", Modifier.weight(1f))
    }
}

@Composable
private fun StatTile(label: String, value: String, unit: String, modifier: Modifier = Modifier) {
    Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainer, modifier = modifier) {
        Column(Modifier.padding(14.dp)) {
            Text(value, style = MaterialTheme.typography.headlineSmall)
            Text(
                "$label（$unit）",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun PlanDialog(
    exercise: Exercise,
    plans: List<ExercisePlan>,
    origin: Rect = Rect.Zero,
    onSave: (ExercisePlan) -> Unit,
    onDelete: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val maxWeek = maxOf(4, (plans.maxOfOrNull { it.week } ?: 1) + 1)
    fun inherited(w: Int): Int =
        plans.filter { it.week <= w }.maxByOrNull { it.week }?.sets ?: exercise.sets

    com.infinite.progress.ui.component.ContainerTransformOverlay(
        origin = origin,
        onDismiss = onDismiss,
    ) { maxHeight, close ->
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = maxHeight)
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("训练计划 · ${exercise.name}", style = MaterialTheme.typography.titleLarge)
            Column(
                Modifier
                    .weight(1f, fill = false)
                    .heightIn(max = maxHeight - 130.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    "按周递进，没设的周沿用上一周（比如第 1 周 1 组，第 2 周 3 组）",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                (1..maxWeek).forEach { w ->
                    val own = plans.firstOrNull { it.week == w }
                    val current = own?.sets ?: inherited(w)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("第 $w 周", modifier = Modifier.weight(1f))
                        FilledTonalIconButton(
                            onClick = {
                                onSave(ExercisePlan(exercise.id, w, (current - 1).coerceAtLeast(1), exercise.reps))
                            },
                            modifier = Modifier.size(36.dp),
                        ) { Icon(AppIcons.Remove, contentDescription = "第 $w 周减少一组") }
                        Text(
                            "$current 组",
                            style = MaterialTheme.typography.bodyMedium,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.width(64.dp),
                        )
                        FilledTonalIconButton(
                            onClick = {
                                onSave(ExercisePlan(exercise.id, w, (current + 1).coerceAtMost(30), exercise.reps))
                            },
                            modifier = Modifier.size(36.dp),
                        ) { Icon(AppIcons.Add, contentDescription = "第 $w 周增加一组") }
                        if (own != null) {
                            TextButton(onClick = { onDelete(w) }) { Text("清除") }
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = close) { Text("完成") }
            }
        }
    }
}

@Composable
private fun ExerciseEditDialog(
    initial: Exercise?,
    origin: Rect = Rect.Zero,
    onDismiss: () -> Unit,
    onSave: (Exercise) -> Unit,
) {
    var name by remember { mutableStateOf(initial?.name.orEmpty()) }
    var reps by remember { mutableStateOf(initial?.reps ?: 10) }
    var sets by remember { mutableStateOf(initial?.sets ?: 3) }
    var rest by remember { mutableStateOf(initial?.restSec ?: 60) }
    var work by remember { mutableStateOf(initial?.workSec ?: 45) }
    var everyOther by remember { mutableStateOf(initial?.everyOtherDay ?: false) }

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
            Text(if (initial == null) "新增动作" else "编辑动作", style = MaterialTheme.typography.titleLarge)
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("动作名称（必填）") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            StepperRow("每天组数", sets, 1..30) { sets = it }
            StepperRow("每组个数", reps, 1..200) { reps = it }
            StepperRow("每组时长（秒）", work, 5..300, step = 5) { work = it }
            StepperRow("组间休息（秒）", rest, 0..600, step = 10) { rest = it }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("隔天做")
                    Text(
                        "做完一天，次日算完成（只算完成今日，不累加组数/次数）",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = everyOther, onCheckedChange = { everyOther = it })
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = close) { Text("取消") }
                Spacer(Modifier.width(8.dp))
                TextButton(
                    enabled = name.isNotBlank(),
                    onClick = {
                        onSave(
                            (initial ?: Exercise(
                                id = UUID.randomUUID().toString(),
                                name = "",
                                createdAt = System.currentTimeMillis(),
                            )).copy(
                                name = name.trim(),
                                reps = reps,
                                sets = sets,
                                restSec = rest,
                                workSec = work,
                                everyOtherDay = everyOther,
                            ),
                        )
                    },
                ) { Text("保存") }
            }
        }
    }
}

@Composable
private fun StepperRow(
    label: String,
    value: Int,
    range: IntRange,
    step: Int = 1,
    onChange: (Int) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.weight(1f))
        FilledTonalIconButton(
            onClick = { onChange((value - step).coerceIn(range.first, range.last)) },
            modifier = Modifier.size(40.dp),
        ) {
            Icon(AppIcons.Remove, contentDescription = "减少$label")
        }
        Text(
            "$value",
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.width(56.dp).padding(horizontal = 8.dp),
        )
        FilledTonalIconButton(
            onClick = { onChange((value + step).coerceIn(range.first, range.last)) },
            modifier = Modifier.size(40.dp),
        ) {
            Icon(AppIcons.Add, contentDescription = "增加$label")
        }
    }
}
