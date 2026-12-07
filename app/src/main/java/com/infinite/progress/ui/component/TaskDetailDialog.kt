package com.infinite.progress.ui.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.infinite.progress.data.model.Task
import com.infinite.progress.ui.icons.AppIcons
import kotlinx.coroutines.delay

/**
 * 任务详情弹层（二级菜单）：点任务卡弹出，展示任务标题、等级与备注。
 * 点右上角叉、点卡片外空白处或按返回键都能关闭。
 */
@Composable
fun TaskDetailDialog(task: Task, onDismiss: () -> Unit) {
    val clipboard = LocalClipboardManager.current
    var copied by remember(task.id) { mutableStateOf(false) }
    // 「已复制」提示 1.5s 后自动还原，避免一直停在已复制
    LaunchedEffect(copied) {
        if (copied) {
            delay(1500)
            copied = false
        }
    }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(dismissOnClickOutside = true, dismissOnBackPress = true),
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 6.dp,
            modifier = Modifier
                .fillMaxWidth()
                .semantics { contentDescription = "任务详情：${task.title}" },
        ) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        task.title,
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = onDismiss, modifier = Modifier.size(40.dp)) {
                        Icon(AppIcons.Close, contentDescription = "关闭任务详情")
                    }
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PriorityBadge(task.priority)
                    Text(
                        "状态：${statusLabel(task.status)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    "计划：${taskPlanText(task)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "备注",
                        style = MaterialTheme.typography.labelMedium,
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
                    if (task.note.isBlank()) "无备注" else task.note,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (task.note.isBlank()) {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                )
            }
        }
    }
}

/** 等级徽标：低 / 中 / 高 / 紧急，配上对应颜色，比单看圆点更清楚。 */
@Composable
private fun PriorityBadge(priority: com.infinite.progress.data.model.Priority) {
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
