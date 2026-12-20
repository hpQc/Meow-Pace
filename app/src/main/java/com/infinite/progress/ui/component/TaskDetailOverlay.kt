@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
)

package com.infinite.progress.ui.component

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.infinite.progress.data.model.Priority
import com.infinite.progress.data.model.Task
import com.infinite.progress.data.model.TaskStatus
import com.infinite.progress.di.ServiceLocator
import com.infinite.progress.ui.icons.AppIcons
import com.infinite.progress.ui.screen.tasks.DeleteConfirmDialog
import com.infinite.progress.ui.theme.LocalMotionEnabled
import com.infinite.progress.util.DateUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * 任务详情浮层的全局请求总线：页面里点某张任务卡时，把「任务 id + 该卡在 root 中的 bounds」投进来，
 * 由 AppRoot 顶层的 [TaskDetailOverlayHost] 浮在当前页面之上渲染小卡片。
 *
 * 用总线而不是二级页路由，是为了满足「任务详情回到浮层卡片、不走二级页导航」，
 * 同时 origin bounds 能驱动类 Gmail 的容器展开/收起动效。
 */
object TaskDetailOverlayBus {
    data class Request(val taskId: String, val origin: Rect)

    private val _request = MutableStateFlow<Request?>(null)
    val request: StateFlow<Request?> = _request.asStateFlow()

    fun open(taskId: String, origin: Rect) {
        _request.value = Request(taskId, origin)
    }

    fun close() {
        _request.value = null
    }
}

/** 顶层宿主：订阅总线，查任务并渲染浮层。放在 AppRoot 最外层 Box（坐标原点与 boundsInRoot 一致）。 */
@Composable
fun TaskDetailOverlayHost() {
    val req by TaskDetailOverlayBus.request.collectAsStateWithLifecycle()
    val repo = remember { ServiceLocator.taskRepository }
    val all by repo.allTasks.collectAsStateWithLifecycle()
    val request = req
    if (request == null) return

    val task = all.firstOrNull { it.id == request.taskId }
    if (task == null) {
        // 任务被删掉（比如在别处删除）→ 自动收起，避免留下空壳
        LaunchedEffect(request.taskId) { TaskDetailOverlayBus.close() }
        return
    }
    TaskDetailOverlay(task = task, origin = request.origin, onDismiss = { TaskDetailOverlayBus.close() })
}

/**
 * 任务详情浮层：从被点任务卡的 [origin] 位置平滑展开成小卡片，退出时反向收缩回原位置。
 * 复用通用 [ContainerTransformOverlay]，与番茄钟「专注记录 / 专注统计」等浮层共享同一套
 * 容器变换与预测式返回手感。
 */
@Composable
private fun TaskDetailOverlay(task: Task, origin: Rect, onDismiss: () -> Unit) {
    ContainerTransformOverlay(
        origin = origin,
        onDismiss = onDismiss,
    ) { maxHeight, close ->
        TaskDetailContent(
            task = task,
            onClose = close,
            maxHeight = maxHeight,
        )
    }
}

@Composable
private fun TaskDetailContent(task: Task, onClose: () -> Unit, maxHeight: Dp) {
    val repo = remember { ServiceLocator.taskRepository }
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val fx = LocalCompleteFx.current

    var copied by remember(task.id) { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            kotlinx.coroutines.delay(1500)
            copied = false
        }
    }
    var editBounds by remember(task.id) { mutableStateOf(Rect.Zero) }
    var confirmDelete by remember(task.id) { mutableStateOf(false) }

    val doneDaily = task.daily && task.lastDoneDate == DateUtils.today() && task.status == TaskStatus.ACTIVE
    val canComplete = (task.status == TaskStatus.ACTIVE && !doneDaily) || task.status == TaskStatus.ARCHIVED
    val canUndo = task.status == TaskStatus.COMPLETED || doneDaily

    Column(
        Modifier
            .fillMaxWidth()
            .heightIn(max = maxHeight)
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                task.title,
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onClose, modifier = Modifier.size(40.dp)) {
                Icon(AppIcons.Close, contentDescription = "关闭")
            }
        }

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            DetailPriorityBadge(task.priority)
            DetailStatusPill(text = statusLabel(task.status), active = task.status == TaskStatus.COMPLETED)
            if (doneDaily) DetailStatusPill(text = "今日已打卡", active = true)
            else if (task.daily) DetailStatusPill(text = "每日重复", active = false)
        }

        val planText = if (task.planEndDate != null) {
            task.planDate + " ~ " + task.planEndDate
        } else {
            task.planDate
        }
        Text(
            "计划：$planText",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        if (task.tags.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                task.tags.forEach { tag ->
                    Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.secondaryContainer) {
                        Text(
                            "#$tag",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                }
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "备注",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.weight(1f),
            )
            if (task.note.isNotBlank()) {
                TextButton(onClick = {
                    clipboard.setText(AnnotatedString(task.note))
                    copied = true
                }) {
                    Icon(AppIcons.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(if (copied) "已复制" else "复制", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
        Text(
            if (task.note.isBlank()) "暂无备注" else task.note,
            style = MaterialTheme.typography.bodyMedium,
            color = if (task.note.isBlank()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
        )

        // 主操作：标记完成 / 恢复未完成
        if (canComplete) {
            Button(
                onClick = {
                    if (fx.soundEnabled) FxSound.complete()
                    scope.launch { runCatching { repo.complete(task.id) } }
                },
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth().height(50.dp),
            ) {
                Icon(AppIcons.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("标记完成", style = MaterialTheme.typography.titleSmall)
            }
        } else if (canUndo) {
            Button(
                onClick = { scope.launch { runCatching { repo.uncomplete(task.id) } } },
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth().height(50.dp),
            ) {
                Icon(AppIcons.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("恢复未完成", style = MaterialTheme.typography.titleSmall)
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(
                onClick = {
                    TaskDetailOverlayBus.close()
                    TaskActionOverlayBus.openTaskEdit(editBounds, task.id)
                },
                modifier = Modifier.weight(1f).onGloballyPositioned { editBounds = it.boundsInRoot() },
            ) {
                Icon(AppIcons.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("编辑")
            }
            OutlinedButton(
                onClick = { confirmDelete = true },
                modifier = Modifier.weight(1f),
                colors = androidx.compose.material3.ButtonDefaults.outlinedButtonColors(
                    contentColor = MaterialTheme.colorScheme.error,
                ),
            ) {
                Icon(AppIcons.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("删除任务")
            }
        }
    }

    if (confirmDelete) {
        DeleteConfirmDialog(
            task = task,
            onConfirm = {
                scope.launch { runCatching { repo.delete(task.id) } }
                confirmDelete = false
                onClose()
            },
            onDismiss = { confirmDelete = false },
        )
    }
}

/** 等级徽标（与列表/详情页配色一致）。 */
@Composable
private fun DetailPriorityBadge(priority: Priority) {
    val color = priorityColor(priority)
    Surface(shape = RoundedCornerShape(50), color = color.copy(alpha = 0.14f)) {
        Row(
            Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(shape = CircleShape, color = color, modifier = Modifier.size(8.dp)) {}
            Spacer(Modifier.width(6.dp))
            Text("等级 · ${priority.zh()}", style = MaterialTheme.typography.labelMedium, color = color)
        }
    }
}

@Composable
private fun DetailStatusPill(text: String, active: Boolean) {
    Surface(
        shape = RoundedCornerShape(50),
        color = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            color = if (active) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}
