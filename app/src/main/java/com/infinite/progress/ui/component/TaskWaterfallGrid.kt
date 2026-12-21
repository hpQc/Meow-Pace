package com.infinite.progress.ui.component

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.infinite.progress.data.model.Task
import com.infinite.progress.data.model.TaskStatus
import com.infinite.progress.ui.icons.AppIcons
import com.infinite.progress.util.DateUtils
import androidx.compose.foundation.BorderStroke
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

private val WaterfallGap = 10.dp
private val WaterfallRangeFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd")

private fun parseIsoDateOrNull(s: String): LocalDate? = runCatching { LocalDate.parse(s) }.getOrNull()

private fun waterfallRangeLabel(task: Task): String {
    val end = task.planEndDate ?: return task.planDate.takeLast(5)
    val startText = parseIsoDateOrNull(task.planDate)?.format(WaterfallRangeFmt) ?: task.planDate.takeLast(5)
    val endText = parseIsoDateOrNull(end)?.format(WaterfallRangeFmt) ?: end.takeLast(5)
    return "$startText – $endText"
}

private fun waterfallRangeStatus(task: Task): String {
    val today = DateUtils.logicalTodayDate()
    val start = parseIsoDateOrNull(task.planDate) ?: return ""
    val end = parseIsoDateOrNull(task.planEndDate ?: task.planDate) ?: return ""
    return when {
        today.isBefore(start) -> "未开始"
        today.isAfter(end) -> "已到期"
        else -> {
            val left = ChronoUnit.DAYS.between(today, end)
            if (left <= 0) "今天截止" else "剩 $left 天"
        }
    }
}

/**
 * 估算单张任务卡的相对高度权重，用于把任务贪心分进左右较短的那一列，
 * 实现左右高度各自独立、自由拼接的真瀑布流。
 */
private fun estimateCardWeight(task: Task, isLongTerm: Boolean, isCompletedStyle: Boolean): Int {
    val titleLen = task.title.length
    val titleLines = ((titleLen + 9) / 10).coerceIn(1, 4)
    val noteLines = if (task.note.isNotBlank() && !isCompletedStyle) {
        ((task.note.lines().firstOrNull()?.length ?: 0) + 12) / 13
    } else {
        0
    }.coerceIn(0, 2)
    val badgeExtra = if (task.daily || isLongTerm) 10 else 0
    return 44 + titleLines * 22 + noteLines * 16 + badgeExtra
}

/**
 * 真·自由两列瀑布流：
 * - 左右两列各自独立的 [Column]，按估算高度分配到当前较短列，互不拉齐留白；
 * - 长文本自然展开（标题最多 4 行 + 备注最多 2 行，超出省略）；
 * - 可选 [menuContent] 复用单列模式的「更多」操作菜单（今日继续做 / 编辑 / 改时间 / 归档 / 撤回 / 删除等）；
 * - 可选 [onReorder] 支持长按卡片跨列拖动排序（松手按落点中心距落位）。
 */
@Composable
fun TaskWaterfallGrid(
    tasks: List<Task>,
    onPrimaryAction: (Task) -> Unit,
    onOpenTask: (String, Rect) -> Unit,
    modifier: Modifier = Modifier,
    onAnimStart: (String) -> Unit = {},
    isCompletedStyle: Boolean = false,
    isLongTerm: Boolean = false,
    onReorder: ((List<String>) -> Unit)? = null,
    menuContent: (@Composable (task: Task, bounds: Rect, expanded: Boolean, onDismiss: () -> Unit) -> Unit)? = null,
) {
    // 拖动状态：按下长按后悬浮当前卡片，松手按中心点距离最近的卡片交换位置
    var draggingId by remember { mutableStateOf<String?>(null) }
    var dragOffset by remember { mutableStateOf(Offset.Zero) }
    val cardBounds = remember { mutableStateMapOf<String, Rect>() }
    val currentIds = tasks.map { it.id }
    LaunchedEffect(currentIds) {
        cardBounds.keys.retainAll(currentIds.toSet())
    }

    val (leftItems, rightItems) = remember(tasks, isLongTerm, isCompletedStyle) {
        val left = ArrayList<Task>()
        val right = ArrayList<Task>()
        var leftHeight = 0
        var rightHeight = 0
        tasks.forEach { task ->
            val h = estimateCardWeight(task, isLongTerm, isCompletedStyle)
            if (leftHeight <= rightHeight) {
                left.add(task)
                leftHeight += h
            } else {
                right.add(task)
                rightHeight += h
            }
        }
        left to right
    }

    fun finishDrag(id: String) {
        val originRect = cardBounds[id]
        if (originRect != null && onReorder != null && tasks.size > 1) {
            val dropCenter = originRect.center + dragOffset
            val targetId = cardBounds.entries
                .filter { it.key != id }
                .minByOrNull { (_, r) -> (r.center - dropCenter).getDistanceSquared() }
                ?.key
            if (targetId != null) {
                val targetRect = cardBounds[targetId]
                val distSq = targetRect?.let { (it.center - dropCenter).getDistanceSquared() } ?: Float.MAX_VALUE
                val originDistSq = (originRect.center - dropCenter).getDistanceSquared()
                if (distSq < originDistSq) {
                    val order = tasks.map { it.id }.toMutableList()
                    val from = order.indexOf(id)
                    val to = order.indexOf(targetId)
                    if (from >= 0 && to >= 0 && from != to) {
                        val moved = order.removeAt(from)
                        order.add(to, moved)
                        onReorder(order)
                    }
                }
            }
        }
        draggingId = null
        dragOffset = Offset.Zero
    }

    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(WaterfallGap),
        verticalAlignment = Alignment.Top,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(WaterfallGap),
        ) {
            leftItems.forEach { task ->
                key(task.id) {
                    val isDragging = draggingId == task.id
                    TaskWaterfallCard(
                        task = task,
                        onPrimaryAction = { onPrimaryAction(task) },
                        onOpenTask = onOpenTask,
                        onAnimStart = { onAnimStart(task.id) },
                        isCompletedStyle = isCompletedStyle,
                        isLongTerm = isLongTerm,
                        isDragging = isDragging,
                        dragOffset = if (isDragging) dragOffset else Offset.Zero,
                        onBoundsChanged = { r -> cardBounds[task.id] = r },
                        onDragStart = if (onReorder != null) {
                            {
                                draggingId = task.id
                                dragOffset = Offset.Zero
                            }
                        } else null,
                        onDrag = if (onReorder != null) {
                            { delta -> if (draggingId == task.id) dragOffset += delta }
                        } else null,
                        onDragEnd = if (onReorder != null) {
                            { finishDrag(task.id) }
                        } else null,
                        onDragCancel = if (onReorder != null) {
                            {
                                draggingId = null
                                dragOffset = Offset.Zero
                            }
                        } else null,
                        menuContent = menuContent,
                    )
                }
            }
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(WaterfallGap),
        ) {
            rightItems.forEach { task ->
                key(task.id) {
                    val isDragging = draggingId == task.id
                    TaskWaterfallCard(
                        task = task,
                        onPrimaryAction = { onPrimaryAction(task) },
                        onOpenTask = onOpenTask,
                        onAnimStart = { onAnimStart(task.id) },
                        isCompletedStyle = isCompletedStyle,
                        isLongTerm = isLongTerm,
                        isDragging = isDragging,
                        dragOffset = if (isDragging) dragOffset else Offset.Zero,
                        onBoundsChanged = { r -> cardBounds[task.id] = r },
                        onDragStart = if (onReorder != null) {
                            {
                                draggingId = task.id
                                dragOffset = Offset.Zero
                            }
                        } else null,
                        onDrag = if (onReorder != null) {
                            { delta -> if (draggingId == task.id) dragOffset += delta }
                        } else null,
                        onDragEnd = if (onReorder != null) {
                            { finishDrag(task.id) }
                        } else null,
                        onDragCancel = if (onReorder != null) {
                            {
                                draggingId = null
                                dragOffset = Offset.Zero
                            }
                        } else null,
                        menuContent = menuContent,
                    )
                }
            }
        }
    }
}

@Composable
private fun TaskWaterfallCard(
    task: Task,
    onPrimaryAction: () -> Unit,
    onOpenTask: (String, Rect) -> Unit,
    onAnimStart: () -> Unit = {},
    isCompletedStyle: Boolean = false,
    isLongTerm: Boolean = false,
    isDragging: Boolean = false,
    dragOffset: Offset = Offset.Zero,
    onBoundsChanged: (Rect) -> Unit = {},
    onDragStart: (() -> Unit)? = null,
    onDrag: ((Offset) -> Unit)? = null,
    onDragEnd: (() -> Unit)? = null,
    onDragCancel: (() -> Unit)? = null,
    menuContent: (@Composable (task: Task, bounds: Rect, expanded: Boolean, onDismiss: () -> Unit) -> Unit)? = null,
) {
    var bounds by remember { mutableStateOf(Rect.Zero) }
    var menuExpanded by remember { mutableStateOf(false) }
    val fx = LocalCompleteFx.current
    val done = isCompletedStyle || task.status == TaskStatus.COMPLETED
    val longTerm = !done && (isLongTerm || !task.planEndDate.isNullOrBlank())

    // 背景色与单列模式严格一致：长期目标 = primaryContainer、已完成 = secondaryContainer、普通 = surfaceVariant
    val containerColor = when {
        done -> MaterialTheme.colorScheme.secondaryContainer
        longTerm -> MaterialTheme.colorScheme.primaryContainer
        else -> MaterialTheme.colorScheme.surfaceVariant
    }
    val contentColor = when {
        done -> MaterialTheme.colorScheme.onSecondaryContainer
        longTerm -> MaterialTheme.colorScheme.onPrimaryContainer
        else -> MaterialTheme.colorScheme.onSurface
    }
    val mutedColor = contentColor.copy(alpha = 0.72f)
    val accentTint = when {
        done -> MaterialTheme.colorScheme.onSecondaryContainer
        longTerm -> MaterialTheme.colorScheme.onPrimaryContainer
        else -> MaterialTheme.colorScheme.primary
    }

    val dateLabel = remember(task.planDate, task.planEndDate, longTerm) {
        when {
            longTerm && !task.planEndDate.isNullOrBlank() -> waterfallRangeLabel(task)
            !task.planEndDate.isNullOrBlank() -> "${task.planDate.takeLast(5)} ~ ${task.planEndDate.takeLast(5)}"
            task.planDate.isNotBlank() -> task.planDate.takeLast(5)
            else -> ""
        }
    }
    val longTermStatus = remember(task.planDate, task.planEndDate, longTerm) {
        if (longTerm && !task.planEndDate.isNullOrBlank()) waterfallRangeStatus(task) else ""
    }
    val notePreview = remember(task.note) {
        task.note.lines().firstOrNull()?.trim().orEmpty()
    }
    val showTopBadge = longTerm || (task.daily && !done) || done

    val dragModifier = if (onDragStart != null && onDrag != null && onDragEnd != null && onDragCancel != null) {
        Modifier.pointerInput(task.id) {
            detectDragGesturesAfterLongPress(
                onDragStart = { onDragStart() },
                onDragEnd = { onDragEnd() },
                onDragCancel = { onDragCancel() },
                onDrag = { change, amount ->
                    change.consume()
                    onDrag(amount)
                },
            )
        }
    } else {
        Modifier
    }

    val cardContent: @Composable ((() -> Unit)?) -> Unit = { trigger ->
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .zIndex(if (isDragging) 10f else 0f)
                .graphicsLayer {
                    translationX = dragOffset.x
                    translationY = dragOffset.y
                    scaleX = if (isDragging) 1.03f else 1f
                    scaleY = if (isDragging) 1.03f else 1f
                }
                .onGloballyPositioned {
                    val r = it.boundsInRoot()
                    bounds = r
                    onBoundsChanged(r)
                }
                .then(dragModifier)
                .clickable { onOpenTask(task.id, bounds) }
                .semantics(mergeDescendants = true) {
                    contentDescription = if (done) "已完成：${task.title}" else buildTaskSemantics(task)
                },
            shape = RoundedCornerShape(18.dp),
            color = containerColor,
            border = BorderStroke(
                width = if (longTerm) 1.dp else 0.75.dp,
                color = contentColor.copy(alpha = if (longTerm) 0.14f else 0.08f),
            ),
            shadowElevation = if (isDragging) 8.dp else 0.dp,
        ) {
            Column(
                modifier = Modifier.padding(start = 12.dp, end = 6.dp, top = 10.dp, bottom = 6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (showTopBadge) {
                    // 长期 / 每日 / 已完成：顶栏放精致状态胶囊，避免空荡
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        when {
                            done -> {
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = contentColor.copy(alpha = 0.12f),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                                    ) {
                                        Icon(
                                            AppIcons.CheckCircle,
                                            contentDescription = null,
                                            tint = contentColor,
                                            modifier = Modifier.size(12.dp),
                                        )
                                        Text(
                                            "已完成",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = contentColor,
                                        )
                                    }
                                }
                            }
                            longTerm -> {
                                PriorityDot(task.priority)
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = contentColor.copy(alpha = 0.14f),
                                ) {
                                    Text(
                                        if (longTermStatus.isNotBlank()) "长期 · $longTermStatus" else "长期",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                                        color = contentColor,
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                    )
                                }
                            }
                            task.daily -> {
                                PriorityDot(task.priority)
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = accentTint.copy(alpha = 0.14f),
                                ) {
                                    Text(
                                        "每日打卡",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                                        color = accentTint,
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.weight(1f))
                        if (menuContent != null) {
                            Box {
                                IconButton(
                                    onClick = { menuExpanded = true },
                                    modifier = Modifier.size(28.dp),
                                ) {
                                    Icon(
                                        AppIcons.MoreVert,
                                        contentDescription = "更多操作：${task.title}",
                                        tint = mutedColor,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                                menuContent(task, bounds, menuExpanded) { menuExpanded = false }
                            }
                        }
                    }

                    // 标题自然展开（最多 4 行）
                    Text(
                        task.title,
                        style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                        color = contentColor,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(end = 6.dp),
                    )
                } else {
                    // 普通任务：优先级圆点与标题同行，去掉空荡的独立顶栏
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(modifier = Modifier.padding(top = 6.dp)) {
                            PriorityDot(task.priority)
                        }
                        Text(
                            task.title,
                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                            color = contentColor,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (menuContent != null) {
                            Box {
                                IconButton(
                                    onClick = { menuExpanded = true },
                                    modifier = Modifier.size(26.dp),
                                ) {
                                    Icon(
                                        AppIcons.MoreVert,
                                        contentDescription = "更多操作：${task.title}",
                                        tint = mutedColor,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                                menuContent(task, bounds, menuExpanded) { menuExpanded = false }
                            }
                        }
                    }
                }

                if (notePreview.isNotBlank() && !done) {
                    Text(
                        notePreview,
                        style = MaterialTheme.typography.bodySmall,
                        color = mutedColor,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(end = 6.dp),
                    )
                }

                // 底栏：左侧日期（长期目标附日历图标）+ 右侧操作按钮（撤销 / 恢复 / 完成）
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (longTerm) {
                        Icon(
                            AppIcons.Calendar,
                            contentDescription = null,
                            tint = mutedColor,
                            modifier = Modifier.size(13.dp),
                        )
                    }
                    Text(
                        dateLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = mutedColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (done) {
                        TextButton(onClick = onPrimaryAction) {
                            Text("撤销", style = MaterialTheme.typography.labelMedium, color = contentColor)
                        }
                    } else if (task.status == TaskStatus.ARCHIVED || task.status == TaskStatus.ABANDONED) {
                        TextButton(onClick = onPrimaryAction) {
                            Text("恢复", style = MaterialTheme.typography.labelMedium, color = contentColor)
                        }
                    } else {
                        IconButton(
                            onClick = { trigger?.invoke() ?: onPrimaryAction() },
                            modifier = Modifier.size(32.dp),
                        ) {
                            Icon(
                                AppIcons.CheckCircle,
                                contentDescription = "完成任务",
                                tint = accentTint,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }
                }
            }
        }
    }

    if (done || task.status == TaskStatus.ARCHIVED || task.status == TaskStatus.ABANDONED) {
        cardContent(null)
    } else {
        CompletionEffectBox(
            effect = fx.effect,
            soundEnabled = fx.soundEnabled,
            onFinished = onPrimaryAction,
            onAnimStart = onAnimStart,
            modifier = Modifier.fillMaxWidth(),
        ) { trigger ->
            cardContent(trigger)
        }
    }
}
