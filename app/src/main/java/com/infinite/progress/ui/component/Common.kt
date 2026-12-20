package com.infinite.progress.ui.component

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.infinite.progress.data.model.Priority
import com.infinite.progress.data.model.Task
import com.infinite.progress.data.model.TaskStatus
import com.infinite.progress.ui.icons.AppIcons
import com.infinite.progress.ui.theme.LocalMotionEnabled

fun Priority.zh(): String = when (this) {
    Priority.LOW -> "低"
    Priority.MEDIUM -> "中"
    Priority.HIGH -> "高"
    Priority.URGENT -> "紧急"
}

fun statusLabel(status: TaskStatus): String = when (status) {
    TaskStatus.ACTIVE -> "进行中"
    TaskStatus.COMPLETED -> "已完成"
    TaskStatus.ARCHIVED -> "已归档"
    TaskStatus.ABANDONED -> "已放弃"
}

fun buildTaskSemantics(t: Task): String =
    "${t.title}，优先级${t.priority.zh()}，计划${t.planDate}"

/** 等级配色，供圆点与详情弹层共用，避免两处各写一套 when。 */
@Composable
fun priorityColor(priority: Priority): Color = when (priority) {
    Priority.LOW -> MaterialTheme.colorScheme.onSurfaceVariant
    Priority.MEDIUM -> MaterialTheme.colorScheme.primary
    Priority.HIGH -> MaterialTheme.colorScheme.tertiary
    Priority.URGENT -> MaterialTheme.colorScheme.error
}

@Composable
fun PriorityDot(priority: Priority) {
    Surface(shape = CircleShape, color = priorityColor(priority), modifier = Modifier.size(10.dp)) {}
}

/** 「每日必做」小徽标，用来和普通待办区分。 */
@Composable
fun DailyBadge() {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = MaterialTheme.colorScheme.tertiaryContainer,
    ) {
        Text(
            text = "每日",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onTertiaryContainer,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
        )
    }
}

@Composable
fun SectionScaffold(
    title: String,
    count: Int? = null,
    actionText: String? = null,
    onAction: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text(
                text = if (count != null) "$title（$count）" else title,
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.weight(1f),
            )
            if (actionText != null && onAction != null) {
                TextButton(onClick = onAction) { Text(actionText) }
            }
        }
        content()
    }
}

@Composable
fun EmptyHint(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
    )
}

/**
 * 折叠分区（03 §3/§6）：标题行可点击展开，语义带 stateDescription；动效受全局开关约束。
 */
@Composable
fun CollapsibleSection(
    title: String,
    subtitle: String?,
    initiallyExpanded: Boolean,
    content: @Composable () -> Unit,
) {
    var expanded by rememberSaveable { mutableStateOf(initiallyExpanded) }
    val motion = LocalMotionEnabled.current
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button) { expanded = !expanded }
                .semantics(mergeDescendants = true) {
                    contentDescription = title
                    stateDescription = if (expanded) "已展开" else "已收起"
                }
                .padding(vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                subtitle?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Icon(
                imageVector = if (expanded) AppIcons.ExpandLess else AppIcons.ExpandMore,
                contentDescription = null, // 状态已由 stateDescription 表达
            )
        }
        if (motion) {
            AnimatedVisibility(visible = expanded) { content() }
        } else if (expanded) {
            content()
        }
    }
}

@Composable
fun SettingsGroup(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Text(
            title,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(bottom = 8.dp),
        )
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
        ) {
            Column(Modifier.padding(horizontal = 12.dp, vertical = 4.dp), content = content)
        }
    }
}

@Composable
fun SettingSwitchRow(
    label: String,
    subtitle: String?,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    disabledStateDesc: String? = null,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(enabled = disabledStateDesc == null, role = Role.Switch) { onChange(!checked) }
            .padding(vertical = 12.dp)
            .semantics(mergeDescendants = true) {
                contentDescription = if (subtitle != null) "$label，$subtitle" else label
                stateDescription = disabledStateDesc ?: if (checked) "已开启" else "已关闭"
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            subtitle?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Switch(checked = checked, onCheckedChange = null, enabled = disabledStateDesc == null)
    }
}

@Composable
fun SettingSliderRow(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    enabled: Boolean,
    onChange: (Float) -> Unit,
    valueDesc: String,
    /** 松手时回调（拖动过程中 onChange 会连续触发，落库/启动服务这类重活放这里）。 */
    onChangeFinished: (() -> Unit)? = null,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp)
            .semantics(mergeDescendants = true) {
                contentDescription = label
                stateDescription = valueDesc
            },
    ) {
        Row(Modifier.fillMaxWidth()) {
            Text(label, modifier = Modifier.weight(1f))
            Text(valueDesc, style = MaterialTheme.typography.bodySmall)
        }
        Slider(
            value = value,
            onValueChange = onChange,
            valueRange = range,
            enabled = enabled,
            onValueChangeFinished = { onChangeFinished?.invoke() },
        )
    }
}
