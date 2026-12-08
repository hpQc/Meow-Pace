package com.infinite.progress.ui.screen.pomodoro

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.infinite.progress.data.model.Task
import com.infinite.progress.data.model.TaskStatus
import com.infinite.progress.data.pomodoro.PomodoroSnapshot
import com.infinite.progress.ui.icons.AppIcons
import com.infinite.progress.ui.theme.BigNumberStyle
import kotlin.math.cos
import kotlin.math.sin

private const val MINUTE_MS = 60_000L

private val INTERRUPT_REASONS = listOf("临时事务", "他人打扰", "接听电话", "身体/环境", "主动分心", "其他")

private fun formatClock(ms: Long): String {
    val totalSeconds = (ms / 1000).coerceAtLeast(0)
    return "%02d:%02d".format(totalSeconds / 60, totalSeconds % 60)
}

private fun phaseLabel(phase: PomodoroPhase): String = when (phase) {
    PomodoroPhase.FOCUS -> "专注"
    PomodoroPhase.SHORT_BREAK -> "短休息"
    PomodoroPhase.LONG_BREAK -> "长休息"
}

private fun phaseHint(phase: PomodoroPhase): String = when (phase) {
    PomodoroPhase.FOCUS -> "把注意力放在一件事上"
    PomodoroPhase.SHORT_BREAK -> "短暂休息一下"
    PomodoroPhase.LONG_BREAK -> "好好休息一会儿"
}

@Composable
private fun phaseColor(phase: PomodoroPhase): Color = when (phase) {
    PomodoroPhase.FOCUS -> MaterialTheme.colorScheme.primary
    PomodoroPhase.SHORT_BREAK -> MaterialTheme.colorScheme.tertiary
    PomodoroPhase.LONG_BREAK -> MaterialTheme.colorScheme.secondary
}

/**
 * 番茄闹钟（二级页面）。
 * 布局自上而下：当前任务 → 阶段与轮次 → 环形倒计时 → 提示 → 主操作 → 次级操作 → 今日数据。
 * 背景计时靠 App 级控制器，本页离开/销毁都不影响计时。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PomodoroScreen(onBack: () -> Unit) {
    val vm: PomodoroViewModel = viewModel()
    val snapshot by vm.snapshot.collectAsStateWithLifecycle()
    val remaining by vm.remaining.collectAsStateWithLifecycle()
    val records by vm.records.collectAsStateWithLifecycle()
    val tasks by vm.tasks.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val streak by vm.streak.collectAsStateWithLifecycle()

    var showTaskPicker by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var showInterrupt by remember { mutableStateOf(false) }
    var showRecords by remember { mutableStateOf(false) }
    var resetRequest by remember { mutableStateOf(false) }
    var confirmAction by remember { mutableStateOf<ConfirmKind?>(null) }

    // 阶段结束要发通知；Android 13+ 没授权就静默失败，所以第一次开始时就地问一次。
    val context = LocalContext.current
    val notifyPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { /* 拒绝也不影响计时与记录，只是少一条提醒 */ }
    fun ensureNotifyPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted) notifyPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    // 回到前台校准一次：期间可能已经到点
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) vm.refresh()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val session = snapshot.session
    val color = phaseColor(session.phase)
    val today = remember(records) { PomodoroStats.today(records, System.currentTimeMillis()) }
    val totalMs = session.durationMs

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("番茄闹钟") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(AppIcons.ArrowBack, contentDescription = "返回") }
                },
                actions = {
                    IconButton(onClick = { showSettings = true }) {
                        Icon(AppIcons.Brush, contentDescription = "番茄钟设置")
                    }
                },
            )
        },
    ) { pad ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(pad)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(top = 4.dp, bottom = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            TaskCard(
                title = session.taskTitle ?: "自由专注",
                subtitle = when {
                    session.status != PomodoroStatus.IDLE -> "计时中已锁定"
                    session.taskId != null -> "点这里更换任务"
                    else -> "点这里选一个任务"
                },
                locked = session.status != PomodoroStatus.IDLE,
                onClick = { showTaskPicker = true },
            )

            Spacer(Modifier.height(14.dp))

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(phaseLabel(session.phase), style = MaterialTheme.typography.labelLarge, color = color)
                Text(
                    "第 ${snapshot.position.position} / ${snapshot.position.interval} 轮",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Spacer(Modifier.height(6.dp))

            RingTimer(
                remainingMs = remaining,
                totalMs = totalMs,
                color = color,
                hint = phaseHint(session.phase),
                modifier = Modifier.fillMaxWidth(0.82f),
            )

            Text(
                text = nextStepHint(session, snapshot),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 6.dp, bottom = 16.dp),
            )

            PrimaryControls(
                session = session,
                onPrimary = {
                    when (session.status) {
                        PomodoroStatus.IDLE -> {
                            ensureNotifyPermission()
                            vm.start()
                        }
                        PomodoroStatus.RUNNING -> vm.pause()
                        PomodoroStatus.PAUSED -> vm.resume()
                    }
                },
                onInterrupt = { showInterrupt = true },
            )

            Spacer(Modifier.height(10.dp))

            SecondaryControls(
                session = session,
                onFinish = { confirmAction = ConfirmKind.FINISH },
                onSkip = { confirmAction = ConfirmKind.SKIP },
                onReset = { resetRequest = true },
                onConvertToBreak = { vm.convertToBreak() },
            )

            Spacer(Modifier.height(18.dp))

            TodayCard(
                today = today,
                streak = streak,
                goal = settings.dailyGoal,
                onOpenRecords = { showRecords = true },
            )
        }
    }

    if (showTaskPicker) {
        TaskPickerDialog(
            tasks = tasks,
            currentId = session.taskId,
            onDismiss = { showTaskPicker = false },
            onPick = { id, title ->
                vm.selectTask(id, title)
                showTaskPicker = false
            },
        )
    }

    if (showSettings) {
        SettingsDialog(
            initial = settings,
            onDismiss = { showSettings = false },
            onSave = { next ->
                vm.saveSettings(next)
                showSettings = false
            },
        )
    }

    if (showInterrupt) {
        InterruptDialog(
            onDismiss = { showInterrupt = false },
            onConfirm = { reason, note ->
                vm.interrupt(reason, note)
                showInterrupt = false
            },
        )
    }

    if (showRecords) {
        RecordsDialog(records = records, onDismiss = { showRecords = false })
    }

    if (resetRequest) {
        val spent = snapshot.elapsedMs
        AlertDialog(
            onDismissRequest = { resetRequest = false },
            title = { Text("重置当前阶段") },
            text = {
                Text(
                    if (spent >= MINUTE_MS) {
                        "已投入 ${spent / MINUTE_MS} 分钟。要留一条未完成记录吗？"
                    } else {
                        "会清空当前阶段的进度。"
                    },
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.reset(saveRecord = spent >= MINUTE_MS)
                    resetRequest = false
                }) { Text(if (spent >= MINUTE_MS) "保存并重置" else "重置") }
            },
            dismissButton = {
                if (spent >= MINUTE_MS) {
                    TextButton(onClick = {
                        vm.reset(saveRecord = false)
                        resetRequest = false
                    }) { Text("直接重置") }
                } else {
                    TextButton(onClick = { resetRequest = false }) { Text("取消") }
                }
            },
        )
    }

    confirmAction?.let { kind ->
        val spent = snapshot.elapsedMs
        AlertDialog(
            onDismissRequest = { confirmAction = null },
            title = { Text(if (kind == ConfirmKind.FINISH) "结束本次专注" else "跳过当前阶段") },
            text = {
                Text(
                    when {
                        spent < MINUTE_MS -> "当前阶段还没投入多少时间，确定吗？"
                        kind == ConfirmKind.FINISH ->
                            "已投入 ${spent / MINUTE_MS} 分钟，会记为「主动结束」，不计入完成番茄数。"
                        else ->
                            "已投入 ${spent / MINUTE_MS} 分钟，会记为「跳过」，不计入完成番茄数。"
                    },
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    if (kind == ConfirmKind.FINISH) vm.finish() else vm.skip()
                    confirmAction = null
                }) { Text(if (kind == ConfirmKind.FINISH) "结束并保存" else "跳过") }
            },
            dismissButton = {
                TextButton(onClick = { confirmAction = null }) { Text("取消") }
            },
        )
    }
}

private enum class ConfirmKind { FINISH, SKIP }

private fun nextStepHint(session: PomodoroSession, snapshot: PomodoroSnapshot): String {
    val cfg = snapshot.config
    return when (session.phase) {
        PomodoroPhase.FOCUS -> {
            if (session.status == PomodoroStatus.IDLE) "开始后专注 ${cfg.focusMinutes} 分钟"
            else "完成后休息 ${if (snapshot.position.completed + 1 >= cfg.longBreakInterval) cfg.longBreakMinutes else cfg.shortBreakMinutes} 分钟"
        }
        PomodoroPhase.SHORT_BREAK -> "休息结束后回到专注"
        PomodoroPhase.LONG_BREAK -> "长休息结束后，下一轮专注开始"
    }
}

@Composable
private fun TaskCard(title: String, subtitle: String, locked: Boolean, onClick: () -> Unit) {
    Card(
        onClick = onClick,
        enabled = !locked,
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(horizontal = 18.dp, vertical = 14.dp)) {
            Text(
                "当前专注任务",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun RingTimer(remainingMs: Long, totalMs: Long, color: Color, hint: String, modifier: Modifier = Modifier) {
    val ratio = if (totalMs <= 0L) 1f else (remainingMs.toFloat() / totalMs).coerceIn(0f, 1f)
    val trackColor = MaterialTheme.colorScheme.surfaceVariant
    val tickColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)

    Box(modifier.aspectRatio(1f), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = 12.dp.toPx()
            val radius = (size.minDimension - stroke) / 2f
            val center = this.center

            drawCircle(trackColor, radius = radius, center = center, style = Stroke(width = stroke))

            val inner = radius - 18.dp.toPx()
            val outer = radius - 7.dp.toPx()
            repeat(60) { i ->
                val angle = Math.toRadians(i * 6.0 - 90.0)
                drawLine(
                    color = tickColor,
                    start = Offset(center.x + (cos(angle) * inner).toFloat(), center.y + (sin(angle) * inner).toFloat()),
                    end = Offset(center.x + (cos(angle) * outer).toFloat(), center.y + (sin(angle) * outer).toFloat()),
                    strokeWidth = 2.dp.toPx(),
                    cap = StrokeCap.Round,
                )
            }

            drawArc(
                color = color,
                startAngle = -90f,
                sweepAngle = 360f * ratio,
                useCenter = false,
                topLeft = Offset(center.x - radius, center.y - radius),
                size = Size(radius * 2, radius * 2),
                style = Stroke(width = stroke, cap = StrokeCap.Round),
            )
        }

        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(formatClock(remainingMs), style = BigNumberStyle)
            Text(
                hint,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 8.dp),
            )
        }
    }
}

@Composable
private fun PrimaryControls(
    session: PomodoroSession,
    onPrimary: () -> Unit,
    onInterrupt: () -> Unit,
) {
    val label = when (session.status) {
        PomodoroStatus.IDLE -> "开始"
        PomodoroStatus.RUNNING -> "暂停"
        PomodoroStatus.PAUSED -> "继续"
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Button(
            onClick = onPrimary,
            shape = RoundedCornerShape(28.dp),
            modifier = Modifier.weight(1f).height(56.dp),
        ) {
            Text(label, style = MaterialTheme.typography.titleMedium)
        }
        if (session.status == PomodoroStatus.RUNNING) {
            OutlinedButton(
                onClick = onInterrupt,
                shape = RoundedCornerShape(28.dp),
                modifier = Modifier.height(56.dp),
            ) {
                Icon(AppIcons.Bolt, contentDescription = "记录打断")
            }
        }
    }
}

@Composable
private fun SecondaryControls(
    session: PomodoroSession,
    onFinish: () -> Unit,
    onSkip: () -> Unit,
    onReset: () -> Unit,
    onConvertToBreak: () -> Unit,
) {
    val canFinish = session.startedAt != null
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = onFinish, enabled = canFinish, modifier = Modifier.weight(1f)) { Text("结束") }
        OutlinedButton(onClick = onSkip, modifier = Modifier.weight(1f)) { Text("跳过") }
        OutlinedButton(onClick = onReset, modifier = Modifier.weight(1f)) { Text("重置") }
    }
    if (session.status == PomodoroStatus.PAUSED && session.phase == PomodoroPhase.FOCUS) {
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = onConvertToBreak, modifier = Modifier.fillMaxWidth()) { Text("转为休息") }
    }
}

@Composable
private fun TodayCard(today: PomodoroStats.Day, streak: Int, goal: Int, onOpenRecords: () -> Unit) {
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(18.dp)) {
            Text(
                "今日专注",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                StatCell("${today.focusCount}", "个番茄")
                StatCell("${today.focusMs / MINUTE_MS}", "分钟专注")
                StatCell("${(today.completionRate * 100).toInt()}%", "完成率")
            }
            Spacer(Modifier.height(12.dp))
            LinearProgressIndicator(
                progress = { (today.focusCount.toFloat() / goal.coerceAtLeast(1)).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(
                    "每日目标 $goal 个 · 已完成 ${today.focusCount} · 连续 $streak 天",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(onClick = onOpenRecords) { Text("查看记录") }
            }
        }
    }
}

@Composable
private fun StatCell(value: String, label: String) {
    Column {
        Text(value, style = MaterialTheme.typography.headlineSmall)
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun TaskPickerDialog(
    tasks: List<Task>,
    currentId: String?,
    onDismiss: () -> Unit,
    onPick: (String?, String?) -> Unit,
) {
    val candidates = remember(tasks) { tasks.filter { it.status == TaskStatus.ACTIVE }.take(30) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("本次专注做什么") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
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
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
    )
}

@Composable
private fun InterruptDialog(onDismiss: () -> Unit, onConfirm: (String?, String?) -> Unit) {
    var reason by remember { mutableStateOf<String?>(null) }
    var note by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("记录打断") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "计时会暂停，打断时长不计入有效专注。记录后可以继续、结束或转为休息。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    INTERRUPT_REASONS.take(3).forEach { item ->
                        FilterChip(
                            selected = reason == item,
                            onClick = { reason = if (reason == item) null else item },
                            label = { Text(item, style = MaterialTheme.typography.labelSmall) },
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    INTERRUPT_REASONS.drop(3).forEach { item ->
                        FilterChip(
                            selected = reason == item,
                            onClick = { reason = if (reason == item) null else item },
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
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(reason, note.ifBlank { null }) }) { Text("记录并暂停") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun SettingsDialog(
    initial: PomodoroSettingsUi,
    onDismiss: () -> Unit,
    onSave: (PomodoroSettingsUi) -> Unit,
) {
    var draft by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("番茄钟设置") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                StepperRow("专注时长", draft.focusMinutes, "分钟", 1, 180) { draft = draft.copy(focusMinutes = it) }
                StepperRow("短休息", draft.shortBreakMinutes, "分钟", 1, 60) { draft = draft.copy(shortBreakMinutes = it) }
                StepperRow("长休息", draft.longBreakMinutes, "分钟", 1, 120) { draft = draft.copy(longBreakMinutes = it) }
                StepperRow("长休息间隔", draft.longBreakInterval, "个", 2, 12) { draft = draft.copy(longBreakInterval = it) }
                StepperRow("每日目标", draft.dailyGoal, "个", 1, 40) { draft = draft.copy(dailyGoal = it) }
                SwitchRow("自动开始下一阶段", draft.autoStartNext) { draft = draft.copy(autoStartNext = it) }
                SwitchRow("声音提醒", draft.soundEnabled) { draft = draft.copy(soundEnabled = it) }
                SwitchRow("振动提醒", draft.vibrationEnabled) { draft = draft.copy(vibrationEnabled = it) }
                Text(
                    "运行中的阶段沿用开始时的时长，改动从下一阶段生效。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        },
        confirmButton = { TextButton(onClick = { onSave(draft) }) { Text("保存") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun StepperRow(
    label: String,
    value: Int,
    unit: String,
    min: Int,
    max: Int,
    onChange: (Int) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { onChange((value - 1).coerceAtLeast(min)) }) {
                Icon(AppIcons.Remove, contentDescription = "减少$label", modifier = Modifier.size(18.dp))
            }
            Text("$value $unit", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 4.dp))
            IconButton(onClick = { onChange((value + 1).coerceAtMost(max)) }) {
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
private fun RecordsDialog(records: List<PomodoroRecord>, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("专注记录") },
        text = {
            if (records.isEmpty()) {
                Text("还没有记录，先专注一次吧。", style = MaterialTheme.typography.bodyMedium)
            } else {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    records.take(30).forEach { record ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    record.taskTitle ?: "自由专注",
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    "${PomodoroStats.dateOf(record.startedAt)} · ${phaseLabel(record.phase)} · ${resultLabel(record.result)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Text(
                                "${record.effectiveMs / MINUTE_MS} 分钟",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
    )
}

private fun resultLabel(result: PomodoroResult): String = when (result) {
    PomodoroResult.COMPLETED -> "完成"
    PomodoroResult.STOPPED -> "主动结束"
    PomodoroResult.SKIPPED -> "跳过"
}

