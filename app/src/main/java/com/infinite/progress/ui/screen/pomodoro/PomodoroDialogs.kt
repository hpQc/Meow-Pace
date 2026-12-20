package com.infinite.progress.ui.screen.pomodoro

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.infinite.progress.data.model.Task
import com.infinite.progress.data.model.TaskStatus
import com.infinite.progress.ui.component.ContainerTransformOverlay
import com.infinite.progress.ui.icons.AppIcons
import java.time.LocalDate

/**
 * 番茄钟页面的弹窗与图表组件（原 [PomodoroScreen] 文件内的私有组件搬到这里）。
 * 入口级弹窗对同包的其他文件可见（internal），内部小助手仍为 private，行为与拆分前一致。
 */

private const val MINUTE_MS = 60_000L

private val INTERRUPT_REASONS = listOf("临时事务", "他人打扰", "接听电话", "身体/环境", "主动分心", "其他")

private val AMBIENT_TYPES = listOf("rain", "waves", "fan")

private fun ambientLabel(type: String): String = when (type) {
    "waves" -> "海浪"
    "fan" -> "风扇"
    else -> "雨声"
}

internal fun phaseLabel(phase: PomodoroPhase): String = when (phase) {
    PomodoroPhase.FOCUS -> "专注"
    PomodoroPhase.SHORT_BREAK -> "短休息"
    PomodoroPhase.LONG_BREAK -> "长休息"
}

private fun resultLabel(result: PomodoroResult): String = when (result) {
    PomodoroResult.COMPLETED -> "完成"
    PomodoroResult.STOPPED -> "主动结束"
    PomodoroResult.SKIPPED -> "跳过"
}

/** 记录打断后的三个去向（第一版 3.3：继续专注 / 转为休息 / 结束本次专注）。 */
internal enum class InterruptAction { CONTINUE, TO_BREAK, END }

@Composable
internal fun TaskPickerDialog(
    tasks: List<Task>,
    currentId: String?,
    excludeId: String?,
    origin: Rect = Rect.Zero,
    onDismiss: () -> Unit,
    onPick: (String?, String?) -> Unit,
) {
    // 拆分期间原任务已拆开，不能再选回；从候选里剔除。
    val candidates = remember(tasks, excludeId) {
        tasks.filter { it.status == TaskStatus.ACTIVE && it.id != excludeId }.take(30)
    }
    ContainerTransformOverlay(origin = origin, onDismiss = onDismiss) { maxHeight, close ->
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = maxHeight)
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OverlayHeader(title = "本次专注做什么", onClose = close)
            Column(
                Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                TextButton(onClick = { onPick(null, null) }, modifier = Modifier.fillMaxWidth()) {
                    Text(if (currentId == null) "自由专注（当前）" else "自由专注")
                }
                candidates.forEach { task ->
                    TextButton(
                        onClick = { onPick(task.id, task.title) },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            if (task.id == currentId) "${task.title}（当前）" else task.title,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (candidates.isEmpty()) {
                    Text(
                        "还没有待办任务，直接自由专注也可以。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
internal fun SplitDialog(
    taskTitle: String,
    origin: Rect = Rect.Zero,
    onDismiss: () -> Unit,
    onConfirm: (List<String>) -> Unit,
) {
    var parts by remember { mutableStateOf(3) }
    // 固定 5 个槽位，按当前份数只显示前 parts 个，切换份数时已填内容不丢。
    val notes = remember { mutableStateListOf("", "", "", "", "") }
    ContainerTransformOverlay(origin = origin, onDismiss = onDismiss) { maxHeight, close ->
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = maxHeight)
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OverlayHeader(title = "拆分为番茄钟内小份", onClose = close)
            Text(
                "把「$taskTitle」拆成几份？每份写一句要做什么。只在本次番茄钟内，不进任务列表。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                (2..5).forEach { n ->
                    FilterChip(
                        selected = parts == n,
                        onClick = { parts = n },
                        label = { Text("$n 份", style = MaterialTheme.typography.labelSmall) },
                    )
                }
            }
            (0 until parts).forEach { i ->
                OutlinedTextField(
                    value = notes[i],
                    onValueChange = { notes[i] = it.take(40) },
                    label = { Text("第 ${i + 1}/${parts} 份备注") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = close) { Text("取消") }
                TextButton(onClick = { onConfirm((0 until parts).map { notes[it].trim() }) }) { Text("拆分") }
            }
        }
    }
}

@Composable
internal fun InterruptDialog(
    allowBreak: Boolean,
    origin: Rect = Rect.Zero,
    onDismiss: () -> Unit,
    onConfirm: (String?, String?, InterruptAction) -> Unit,
) {
    var reasons by remember { mutableStateOf(setOf<String>()) }
    var note by remember { mutableStateOf("") }
    fun reasonText(): String? = reasons.joinToString("、").ifBlank { null }
    ContainerTransformOverlay(origin = origin, onDismiss = onDismiss) { maxHeight, close ->
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = maxHeight)
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OverlayHeader(title = "记录打断", onClose = close)
            Text(
                "计时会暂停，打断时长不计入有效专注。记录后选一个去向。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                INTERRUPT_REASONS.take(3).forEach { item ->
                    FilterChip(
                        selected = item in reasons,
                        onClick = { reasons = if (item in reasons) reasons - item else reasons + item },
                        label = { Text(item, style = MaterialTheme.typography.labelSmall) },
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                INTERRUPT_REASONS.drop(3).forEach { item ->
                    FilterChip(
                        selected = item in reasons,
                        onClick = { reasons = if (item in reasons) reasons - item else reasons + item },
                        label = { Text(item, style = MaterialTheme.typography.labelSmall) },
                    )
                }
            }
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it.take(120) },
                    label = { Text("备注（可选）") },
                    singleLine = true,
                )
                Button(
                    onClick = { onConfirm(reasonText(), note.ifBlank { null }, InterruptAction.CONTINUE) },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("记录并继续专注") }
                if (allowBreak) {
                    OutlinedButton(
                        onClick = { onConfirm(reasonText(), note.ifBlank { null }, InterruptAction.TO_BREAK) },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("记录并转为休息") }
                }
                OutlinedButton(
                    onClick = { onConfirm(reasonText(), note.ifBlank { null }, InterruptAction.END) },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("记录并结束本次专注") }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = close) { Text("取消") }
                }
            }
        }
    }

@Composable
internal fun SettingsDialog(
    initial: PomodoroSettingsUi,
    origin: Rect,
    onDismiss: () -> Unit,
    onSave: (PomodoroSettingsUi) -> Unit,
) {
    var draft by remember { mutableStateOf(initial) }
    ContainerTransformOverlay(origin = origin, onDismiss = onDismiss) { maxHeight, close ->
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = maxHeight)
                .padding(horizontal = 20.dp, vertical = 20.dp),
        ) {
            OverlayHeader(title = "番茄钟设置", onClose = close)
            Column(
                Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                StepperRow("专注时长", draft.focusMinutes, "分钟", 1, 180) { draft = draft.copy(focusMinutes = it) }
                StepperRow("短休息", draft.shortBreakMinutes, "分钟", 1, 60) { draft = draft.copy(shortBreakMinutes = it) }
                StepperRow("长休息", draft.longBreakMinutes, "分钟", 1, 120) { draft = draft.copy(longBreakMinutes = it) }
                StepperRow("长休息间隔", draft.longBreakInterval, "个", 2, 12) { draft = draft.copy(longBreakInterval = it) }
                SwitchRow("自动开始下一阶段", draft.autoStartNext) { draft = draft.copy(autoStartNext = it) }
                SwitchRow("声音提醒", draft.soundEnabled) { draft = draft.copy(soundEnabled = it) }
                SwitchRow("振动提醒", draft.vibrationEnabled) { draft = draft.copy(vibrationEnabled = it) }
                SwitchRow("专注背景音", draft.ambientEnabled) { draft = draft.copy(ambientEnabled = it) }
                if (draft.ambientEnabled) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        AMBIENT_TYPES.forEach { type ->
                            FilterChip(
                                selected = draft.ambientType == type,
                                onClick = { draft = draft.copy(ambientType = type) },
                                label = { Text(ambientLabel(type), style = MaterialTheme.typography.labelSmall) },
                            )
                        }
                    }
                    StepperRow("背景音音量", draft.ambientVolume, "%", 0, 100, step = 10) {
                        draft = draft.copy(ambientVolume = it)
                    }
                    Text(
                        "只在专注进行中播放，暂停自动停；与提醒音分开控制。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    "运行中的阶段沿用开始时的时长，改动从下一阶段生效。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
                SwitchRow("无操作进入纯黑省电", draft.idleBlackEnabled) { draft = draft.copy(idleBlackEnabled = it) }
                if (draft.idleBlackEnabled) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(30, 60, 120).forEach { secs ->
                            FilterChip(
                                selected = draft.idleBlackSeconds == secs,
                                onClick = { draft = draft.copy(idleBlackSeconds = secs) },
                                label = { Text("${secs}秒", style = MaterialTheme.typography.labelSmall) },
                            )
                        }
                    }
                    Text(
                        "停留本页且无操作超过所选时间后整页变纯黑，只留缓慢移动的微光（OLED 省电、防烧屏）；点一下屏幕即可恢复。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(top = 12.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = close) { Text("取消") }
                Spacer(Modifier.width(8.dp))
                Button(onClick = { onSave(draft) }) { Text("保存") }
            }
        }
    }
}

@Composable
private fun StepperRow(
    label: String,
    value: Int,
    unit: String,
    min: Int,
    max: Int,
    step: Int = 1,
    onChange: (Int) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { onChange((value - step).coerceAtLeast(min)) }) {
                Icon(AppIcons.Remove, contentDescription = "减少$label", modifier = Modifier.size(18.dp))
            }
            Text("$value $unit", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 4.dp))
            IconButton(onClick = { onChange((value + step).coerceAtMost(max)) }) {
                Icon(AppIcons.Add, contentDescription = "增加$label", modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun PeriodChips(period: PomodoroStats.Period, onSelect: (PomodoroStats.Period) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        PomodoroStats.Period.entries.forEach { p ->
            FilterChip(
                selected = period == p,
                onClick = { onSelect(p) },
                label = { Text(p.label, style = MaterialTheme.typography.labelSmall) },
            )
        }
    }
}

@Composable
internal fun RecordsDialog(records: List<PomodoroRecord>, origin: Rect, onDismiss: () -> Unit) {
    var period by remember { mutableStateOf(PomodoroStats.Period.TODAY) }
    var selected by remember { mutableStateOf<PomodoroRecord?>(null) }
    var detailOrigin by remember { mutableStateOf(Rect.Zero) }
    val now = remember { System.currentTimeMillis() }
    val filtered = remember(records, period) { PomodoroStats.inPeriod(records, period, now) }
    val groups = remember(filtered) {
        filtered.groupBy { PomodoroStats.dateOf(it.startedAt) }
            .toSortedMap(compareByDescending<LocalDate> { it })
    }
    ContainerTransformOverlay(origin = origin, onDismiss = onDismiss) { maxHeight, close ->
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = maxHeight)
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OverlayHeader(title = "专注记录", onClose = close)
            PeriodChips(period) { period = it }
            if (filtered.isEmpty()) {
                Text(
                    "这段时间还没有记录。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                groups.forEach { (date, dayRecords) ->
                    val day = PomodoroStats.forDate(records, date)
                    Text(
                        "${date.monthValue}月${date.dayOfMonth}日 · ${day.focusCount} 个 · ${day.focusMs / MINUTE_MS} 分钟",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    dayRecords.forEach { record ->
                        RecordRow(record) { rect ->
                            detailOrigin = rect
                            selected = record
                        }
                    }
                }
            }
        }
    }
    selected?.let { record ->
        RecordDetailDialog(record = record, origin = detailOrigin) { selected = null }
    }
}

/** 浮层卡片的通用标题栏：左侧标题 + 右侧关闭按钮。 */
@Composable
private fun OverlayHeader(title: String, onClose: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            title,
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = onClose) {
            Icon(AppIcons.Close, contentDescription = "关闭")
        }
    }
}

@Composable
private fun RecordRow(record: PomodoroRecord, onClick: (Rect) -> Unit) {
    var bounds by remember { mutableStateOf(Rect.Zero) }
    Row(
        Modifier
            .fillMaxWidth()
            .onGloballyPositioned { bounds = it.boundsInRoot() }
            .clickable { onClick(bounds) }
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                record.taskTitle ?: "自由专注",
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                "${PomodoroStats.clockOf(record.startedAt)} · ${phaseLabel(record.phase)} · ${resultLabel(record.result)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text("${record.effectiveMs / MINUTE_MS} 分钟", style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun DetailRow(name: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(name, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun RecordDetailDialog(
    record: PomodoroRecord,
    origin: Rect = Rect.Zero,
    onDismiss: () -> Unit,
) {
    ContainerTransformOverlay(origin = origin, onDismiss = onDismiss) { maxHeight, close ->
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = maxHeight)
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            OverlayHeader(title = "这一段专注", onClose = close)
            DetailRow("阶段", phaseLabel(record.phase))
            DetailRow("结果", resultLabel(record.result))
            DetailRow("任务", record.taskTitle ?: "自由专注")
            DetailRow("开始", "${PomodoroStats.dayLabel(record.startedAt)} ${PomodoroStats.clockOf(record.startedAt)}")
            DetailRow("结束", PomodoroStats.clockOf(record.endedAt))
            DetailRow("计划时长", "${record.plannedMs / MINUTE_MS} 分钟")
            DetailRow("有效时长", "${record.effectiveMs / MINUTE_MS} 分钟")
            if (record.interruptionCount > 0) {
                DetailRow("打断", "${record.interruptionCount} 次 · ${record.interruptionMs / MINUTE_MS} 分钟")
                record.interruptions.forEach { item ->
                    val minutes = item.endedAt?.let { (it - item.startedAt) / MINUTE_MS }
                    DetailRow(item.reason ?: "未填原因", minutes?.let { "$it 分钟" } ?: "未结束")
                }
            }
        }
    }
}

@Composable
private fun StatBox(value: String, label: String, modifier: Modifier = Modifier) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = modifier,
    ) {
        Column(Modifier.padding(10.dp)) {
            Text(value, style = MaterialTheme.typography.headlineSmall)
            Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun TrendBars(days: List<Pair<LocalDate, PomodoroStats.Day>>) {
    val peak = (days.maxOfOrNull { it.second.focusMs } ?: 0L).coerceAtLeast(1L)
    val barColor = MaterialTheme.colorScheme.primary
    Row(
        Modifier.fillMaxWidth().height(96.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        days.forEach { (date, day) ->
            val ratio = (day.focusMs.toFloat() / peak).coerceIn(0f, 1f)
            val barHeight = if (day.focusMs == 0L) 2.dp else (6f + ratio * 66f).dp
            Column(
                Modifier.weight(1f).fillMaxHeight(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Bottom,
            ) {
                Box(Modifier.fillMaxWidth().height(barHeight).background(barColor, RoundedCornerShape(2.dp)))
                Spacer(Modifier.height(2.dp))
                Text(
                    "${date.dayOfMonth}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun CalendarHeat(days: List<Pair<LocalDate, PomodoroStats.Day>>) {
    val peak = (days.maxOfOrNull { it.second.focusCount } ?: 0).coerceAtLeast(1)
    val base = MaterialTheme.colorScheme.primary
    val empty = MaterialTheme.colorScheme.surfaceVariant
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        days.chunked(7).forEach { week ->
            Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                week.forEach { (_, day) ->
                    val level = if (day.focusCount == 0) 0 else ((day.focusCount * 4 + peak - 1) / peak).coerceIn(1, 4)
                    val color = if (level == 0) empty else base.copy(alpha = 0.15f + level * 0.2f)
                    Box(Modifier.size(14.dp).background(color, RoundedCornerShape(3.dp)))
                }
            }
        }
    }
}

@Composable
internal fun StatsDialog(records: List<PomodoroRecord>, origin: Rect, onDismiss: () -> Unit) {
    var period by remember { mutableStateOf(PomodoroStats.Period.TODAY) }
    val now = remember { System.currentTimeMillis() }
    val summary = remember(records, period) { PomodoroStats.summarize(records, period, now) }
    val trend = remember(records) { PomodoroStats.lastDays(records, 7, now) }
    val calendar = remember(records) { PomodoroStats.lastDays(records, 35, now) }
    val shares = remember(records, period) { PomodoroStats.byTask(records, period, now) }
    val calendarTotal = calendar.sumOf { it.second.focusCount }
    ContainerTransformOverlay(origin = origin, onDismiss = onDismiss) { maxHeight, close ->
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = maxHeight)
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OverlayHeader(title = "专注统计", onClose = close)
            PeriodChips(period) { period = it }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatBox("${summary.focusCount}", "完成番茄", Modifier.weight(1f))
                StatBox("${summary.focusMs / MINUTE_MS}", "有效专注 · 分钟", Modifier.weight(1f))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatBox("${(summary.completionRate * 100).toInt()}%", "完成率 · 尝试 ${summary.attempts} 次", Modifier.weight(1f))
                StatBox("${summary.interruptionCount}", "打断次数", Modifier.weight(1f))
            }
            Text("近 7 天", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            TrendBars(trend)
            Text(
                "专注日历 · 近 5 周 共 $calendarTotal 个",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            CalendarHeat(calendar)
            Text("按任务", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (shares.isEmpty()) {
                Text(
                    "这段时间还没有专注投入。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                shares.take(6).forEach { share ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(
                            share.label,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            "${share.focusMs / MINUTE_MS} 分钟 · ${share.focusCount} 个",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun StatCell(value: String, label: String) {
    Column {
        Text(value, style = MaterialTheme.typography.headlineSmall)
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
