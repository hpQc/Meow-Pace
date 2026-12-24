@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.infinite.progress.ui.screen.tasks

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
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
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.infinite.progress.data.model.Priority
import com.infinite.progress.data.model.Task
import com.infinite.progress.data.model.TaskStatus
import com.infinite.progress.di.ServiceLocator
import com.infinite.progress.ui.component.FxSound
import com.infinite.progress.ui.component.LocalCompleteFx
import com.infinite.progress.ui.component.priorityColor
import com.infinite.progress.ui.component.statusLabel
import com.infinite.progress.ui.component.zh
import com.infinite.progress.ui.icons.AppIcons
import com.infinite.progress.ui.screen.celebrateIfTodayAllDone
import com.infinite.progress.ui.screen.refreshPersistentProgressAfterTaskChange
import com.infinite.progress.util.DateUtils
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 任务详情：正式二级页（替换原来的 [com.infinite.progress.ui.component.TaskDetailDialog] 弹窗）。
 *
 * 从首页「今日待办」或打卡页任务卡点进来，走 [com.infinite.progress.ui.nav.Routes.TASK_DETAIL]，
 * 由 AppNavHost 统一接入整页推入 + 预测返回的双层跟手过渡。
 *
 * 展示沿用原弹窗的「标题 / 等级 / 状态 / 计划 / 备注（可复制）」，并把打卡页原有的操作
 * （完成、撤销、编辑、改时间、归档/取消归档、不做了、恢复、删除）都整合进来。
 */
@Composable
fun TaskDetailScreen(
    taskId: String,
    onBack: () -> Unit,
) {
    val repo = remember { ServiceLocator.taskRepository }
    val settingsRepo = remember { ServiceLocator.settingsRepository }
    val scope = rememberCoroutineScope()
    val fx = LocalCompleteFx.current

    val all by repo.allTasks.collectAsStateWithLifecycle()
    val task = all.firstOrNull { it.id == taskId }

    val clipboard = LocalClipboardManager.current
    var copied by remember(taskId) { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(1500)
            copied = false
        }
    }

    var editing by remember { mutableStateOf(false) }
    var editOrigin by remember { mutableStateOf(Rect.Zero) }
    var changingTime by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var confirmUndo by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("任务详情") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(AppIcons.ArrowBack, contentDescription = "返回") }
                },
            )
        },
    ) { pad ->
        if (task == null) {
            Box(Modifier.fillMaxSize().padding(pad), contentAlignment = Alignment.Center) {
                Text(
                    "任务不存在或已被删除",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            val t = task
            val doneDaily = t.daily && t.lastDoneDate == DateUtils.today() && t.status == TaskStatus.ACTIVE
            val canComplete = (t.status == TaskStatus.ACTIVE && !doneDaily) || t.status == TaskStatus.ARCHIVED
            val canUndo = t.status == TaskStatus.COMPLETED || doneDaily

            Column(
                Modifier
                    .fillMaxSize()
                    .padding(pad)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // 概览卡片：等级 + 状态 + 标题 + 计划时间 + 标签
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            PriorityBadge(t.priority)
                            StatusPill(
                                text = statusLabel(t.status),
                                active = t.status == TaskStatus.COMPLETED,
                            )
                            if (doneDaily) {
                                StatusPill(text = "今日已打卡", active = true)
                            } else if (t.daily) {
                                StatusPill(text = "每日重复", active = false)
                            }
                        }

                        Text(
                            t.title,
                            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
                            modifier = Modifier.fillMaxWidth(),
                        )

                        InfoLine("计划", taskPlanText(t))

                        if (t.tags.isNotEmpty()) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                t.tags.forEach { tag ->
                                    Surface(
                                        shape = RoundedCornerShape(50),
                                        color = MaterialTheme.colorScheme.secondaryContainer,
                                    ) {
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
                    }
                }

                // 备注卡片（可一键复制）
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "备注",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.weight(1f),
                            )
                            if (t.note.isNotBlank()) {
                                Surface(
                                    onClick = {
                                        clipboard.setText(AnnotatedString(t.note))
                                        copied = true
                                    },
                                    shape = RoundedCornerShape(50),
                                    color = if (copied) {
                                        MaterialTheme.colorScheme.primaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.surfaceContainerHigh
                                    },
                                ) {
                                    Text(
                                        if (copied) "已复制" else "复制",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (copied) {
                                            MaterialTheme.colorScheme.onPrimaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                                    )
                                }
                            }
                        }
                        Text(
                            if (t.note.isBlank()) "暂无备注" else t.note,
                            style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 22.sp),
                            color = if (t.note.isBlank()) {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                        )
                    }
                }

                // 主操作：完成 / 撤销完成
                if (canComplete) {
                    Button(
                        onClick = {
                            if (fx.soundEnabled) FxSound.complete()
                            scope.launch {
                                repo.complete(t.id)
                                celebrateIfTodayAllDone(repo, settingsRepo)
                                refreshPersistentProgressAfterTaskChange()
                            }
                        },
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth().height(50.dp),
                    ) {
                        Icon(AppIcons.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("完成打卡", style = MaterialTheme.typography.titleSmall)
                    }
                } else if (canUndo) {
                    Button(
                        onClick = {
                            if (t.planDate == DateUtils.today()) {
                                scope.launch {
                                    repo.uncomplete(t.id)
                                    refreshPersistentProgressAfterTaskChange()
                                }
                            } else {
                                confirmUndo = true
                            }
                        },
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth().height(50.dp),
                    ) {
                        Icon(AppIcons.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("撤销完成", style = MaterialTheme.typography.titleSmall)
                    }
                }

                // 快捷操作卡片
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            "快捷操作",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (t.status == TaskStatus.ACTIVE && DateUtils.isPast(t.planDate)) {
                                AssistChip(onClick = { scope.launch { repo.postpone(t.id) } }, label = { Text("今日继续做") })
                            }
                            AssistChip(
                                onClick = { editing = true },
                                leadingIcon = { Icon(AppIcons.Edit, contentDescription = null, modifier = Modifier.size(16.dp)) },
                                label = { Text("编辑") },
                                modifier = Modifier.onGloballyPositioned { editOrigin = it.boundsInRoot() },
                            )
                            AssistChip(onClick = { changingTime = true }, label = { Text("改时间") })
                            when (t.status) {
                                TaskStatus.ACTIVE -> {
                                    AssistChip(onClick = { scope.launch { repo.archive(t.id) } }, label = { Text("归档") })
                                    AssistChip(onClick = { scope.launch { repo.abandon(t.id) } }, label = { Text("不做了") })
                                }
                                TaskStatus.ARCHIVED -> AssistChip(onClick = { scope.launch { repo.unarchive(t.id) } }, label = { Text("取消归档") })
                                TaskStatus.ABANDONED -> AssistChip(onClick = { scope.launch { repo.restore(t.id) } }, label = { Text("恢复") })
                                TaskStatus.COMPLETED -> Unit
                            }
                            AssistChip(
                                onClick = { confirmDelete = true },
                                colors = AssistChipDefaults.assistChipColors(labelColor = MaterialTheme.colorScheme.error),
                                label = { Text("删除") },
                            )
                        }
                    }
                }
            }

            // 编辑 / 改时间 / 删除 / 撤回确认
            if (editing) {
                TaskEditDialog(
                    initial = t,
                    origin = editOrigin,
                    onDismiss = { editing = false },
                    onSave = { draft ->
                        scope.launch { repo.create(draft) }
                        editing = false
                    },
                )
            }
            if (changingTime) {
                ChangeTimeDialog(
                    task = t,
                    onConfirm = { start, end ->
                        scope.launch { repo.create(t.copy(planDate = start, planEndDate = end)) }
                        changingTime = false
                    },
                    onDismiss = { changingTime = false },
                )
            }
            if (confirmDelete) {
                DeleteConfirmDialog(
                    task = t,
                    onConfirm = {
                        scope.launch { repo.delete(t.id) }
                        confirmDelete = false
                        onBack()
                    },
                    onDismiss = { confirmDelete = false },
                )
            }
            if (confirmUndo) {
                AlertDialog(
                    onDismissRequest = { confirmUndo = false },
                    title = { Text("确认撤回？") },
                    text = { Text("「${t.title}」是 ${t.planDate} 的任务，撤回后需要重新打卡。确认撤回吗？") },
                    confirmButton = {
                        TextButton(onClick = {
                            scope.launch { repo.uncomplete(t.id) }
                            confirmUndo = false
                        }) {
                            Text("确认撤回", color = MaterialTheme.colorScheme.error)
                        }
                    },
                    dismissButton = { TextButton(onClick = { confirmUndo = false }) { Text("取消") } },
                )
            }
        }
    }
}

@Composable
private fun InfoLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(44.dp),
        )
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun StatusPill(text: String, active: Boolean) {
    Surface(
        shape = RoundedCornerShape(50),
        color = if (active) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        },
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            color = if (active) {
                MaterialTheme.colorScheme.onPrimaryContainer
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

/** 等级徽标：低 / 中 / 高 / 紧急，配色与圆点一致。 */
@Composable
private fun PriorityBadge(priority: Priority) {
    val color = priorityColor(priority)
    Surface(shape = RoundedCornerShape(50), color = color.copy(alpha = 0.14f)) {
        Row(
            Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(shape = CircleShape, color = color, modifier = Modifier.size(8.dp)) {}
            Spacer(Modifier.width(6.dp))
            Text(
                "等级 · ${priority.zh()}",
                style = MaterialTheme.typography.labelMedium,
                color = color,
            )
        }
    }
}

private fun taskPlanText(task: Task): String =
    if (task.planEndDate != null) "${task.planDate} ~ ${task.planEndDate}" else task.planDate
