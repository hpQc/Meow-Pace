package com.infinite.progress.ui.screen.pomodoro

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.infinite.progress.data.pomodoro.PomodoroSnapshot
import com.infinite.progress.ui.icons.AppIcons
import com.infinite.progress.ui.theme.BigNumberStyle
import kotlin.math.cos
import kotlin.math.sin

private const val MINUTE_MS = 60_000L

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
 *
 * 非渲染副作用（通知权限 / 生命周期 / OLED 纯黑 / 背景音）已抽到 PomodoroEffects.kt；
 * 弹窗与图表组件抽到 PomodoroDialogs.kt，本文件只保留页面骨架与基础渲染组件。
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
    var showStats by remember { mutableStateOf(false) }
    var showSplit by remember { mutableStateOf(false) }
    var showMore by remember { mutableStateOf(false) }
    var resetRequest by remember { mutableStateOf(false) }
    var resetCycleRequest by remember { mutableStateOf(false) }
    var confirmAction by remember { mutableStateOf<ConfirmKind?>(null) }
    // 记录 / 统计 / 设置浮层的展开原点（顶栏图标位置），用于容器变换动效。
    var recordsOrigin by remember { mutableStateOf(Rect.Zero) }
    var statsOrigin by remember { mutableStateOf(Rect.Zero) }
    var settingsOrigin by remember { mutableStateOf(Rect.Zero) }
    var splitOrigin by remember { mutableStateOf(Rect.Zero) }
    var taskPickerOrigin by remember { mutableStateOf(Rect.Zero) }
    var interruptOrigin by remember { mutableStateOf(Rect.Zero) }

    val context = LocalContext.current
    // 阶段结束要发通知；Android 13+ 没授权就静默失败，所以第一次开始时就地问一次。
    val ensureNotifyPermission = rememberNotificationPermissionRequester()

    // 无操作进入 OLED 纯黑省电模式（生命周期 + 静止计时 + 系统栏隐藏，全部封在副作用组件里）。
    val idle = rememberPomodoroIdleBlack(
        idleEnabled = settings.idleBlackEnabled,
        idleSeconds = settings.idleBlackSeconds,
        onResume = { vm.refresh() },
    )

    val session = snapshot.session
    val color = phaseColor(session.phase)
    val today = remember(records) { PomodoroStats.today(records, System.currentTimeMillis()) }
    val totalMs = session.durationMs

    // 专注背景音：只在「专注 RUNNING + 开关打开 + 音量>0」时响，暂停/休息/离开页面自动停。
    PomodoroAmbientEffect(settings = settings, session = session)

    Box(
        Modifier
            .fillMaxSize()
            // 任意触摸（按下）都算"有操作"：重置静止计时，并在纯黑时立即退出。
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val e = awaitPointerEvent(PointerEventPass.Initial)
                        if (e.changes.any { it.pressed }) {
                            idle.onTouch()
                        }
                    }
                }
            },
    ) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("番茄闹钟") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(AppIcons.ArrowBack, contentDescription = "返回") }
                },
                actions = {
                    // 记录 / 统计 入口移到顶栏，与设置同排；放松时光(Lo-Fi) 入口先占位。
                    IconButton(
                        onClick = { showRecords = true },
                        modifier = Modifier.onGloballyPositioned { recordsOrigin = it.boundsInRoot() },
                    ) {
                        Icon(AppIcons.Checklist, contentDescription = "专注记录")
                    }
                    IconButton(
                        onClick = { showStats = true },
                        modifier = Modifier.onGloballyPositioned { statsOrigin = it.boundsInRoot() },
                    ) {
                        Icon(AppIcons.Calendar, contentDescription = "专注统计")
                    }
                    IconButton(
                        onClick = { showSettings = true },
                        modifier = Modifier.onGloballyPositioned { settingsOrigin = it.boundsInRoot() },
                    ) {
                        Icon(AppIcons.Brush, contentDescription = "番茄钟设置")
                    }
                    Box {
                        IconButton(onClick = { showMore = true }) {
                            Icon(AppIcons.MoreVert, contentDescription = "更多")
                        }
                        DropdownMenu(expanded = showMore, onDismissRequest = { showMore = false }) {
                            DropdownMenuItem(
                                text = { Text("放松时光 (Lo-Fi)") },
                                onClick = {
                                    showMore = false
                                    openLofi(context)
                                },
                            )
                        }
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
            val split = snapshot.split
            val currentPart = split?.currentPart
            val taskTitleText = when {
                split != null && currentPart != null ->
                    "${split.taskTitle} · 第 ${currentPart.index}/${split.parts.size}" +
                        if (currentPart.note.isNotBlank()) "：${currentPart.note}" else ""
                split != null -> "${split.taskTitle}（拆分全部完成）"
                else -> session.taskTitle ?: "自由专注"
            }
            TaskCard(
                title = taskTitleText,
                subtitle = when {
                    split != null -> "已拆分为 ${split.parts.size} 份，逐份完成"
                    session.status != PomodoroStatus.IDLE -> "计时中已锁定"
                    session.taskId != null -> "点这里更换任务"
                    else -> "点这里选一个任务"
                },
                locked = session.status != PomodoroStatus.IDLE,
                onClick = { rect -> taskPickerOrigin = rect; showTaskPicker = true },
            )

            if (split != null) {
                Spacer(Modifier.height(8.dp))
                SplitChecklist(
                    split = split,
                    onCompletePart = { vm.completeSplitPart(it) },
                    onCompleteOriginal = {
                        vm.completeOriginalTask()
                        Toast.makeText(context, "已标记原任务完成", Toast.LENGTH_SHORT).show()
                    },
                )
            } else if (session.taskId != null) {
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            vm.completeCurrentTask()
                            Toast.makeText(context, "已标记完成", Toast.LENGTH_SHORT).show()
                        },
                        modifier = Modifier.weight(1f),
                    ) { Text("标记完成") }
                    OutlinedButton(
                        onClick = { showSplit = true },
                        modifier = Modifier
                            .weight(1f)
                            .onGloballyPositioned { splitOrigin = it.boundsInRoot() },
                    ) { Text("拆分") }
                }
            }

            Spacer(Modifier.height(14.dp))

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(phaseLabel(session.phase), style = MaterialTheme.typography.labelLarge, color = color)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "第 ${snapshot.position.position} / ${snapshot.position.interval} 轮",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.width(4.dp))
                    TextButton(
                        onClick = {
                            val busy = session.status != PomodoroStatus.IDLE
                            val notFirst = snapshot.position.position != 1
                            if (busy || notFirst) {
                                resetCycleRequest = true
                            } else {
                                vm.resetCycle()
                                Toast.makeText(context, "已重置为第 1 轮", Toast.LENGTH_SHORT).show()
                            }
                        },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                        modifier = Modifier.height(32.dp),
                    ) {
                        Text("重置轮次", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
            Text(
                "每日 04:00 自动重置",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.End,
                modifier = Modifier.fillMaxWidth(),
            )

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
                onInterrupt = { rect -> interruptOrigin = rect; showInterrupt = true },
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
            )
        }
    }

    if (showTaskPicker) {
        TaskPickerDialog(
            tasks = tasks,
            currentId = session.taskId,
            excludeId = snapshot.split?.taskId,
            origin = taskPickerOrigin,
            onDismiss = { showTaskPicker = false },
            onPick = { id, title ->
                vm.selectTask(id, title)
                showTaskPicker = false
            },
        )
    }

    val splitTitle = session.taskTitle
    if (showSplit && splitTitle != null) {
        SplitDialog(
            taskTitle = splitTitle,
            origin = splitOrigin,
            onDismiss = { showSplit = false },
            onConfirm = { notes ->
                vm.splitCurrentTask(notes)
                Toast.makeText(context, "已拆分为 ${notes.size} 份", Toast.LENGTH_SHORT).show()
                showSplit = false
            },
        )
    }

    if (showInterrupt) {
        InterruptDialog(
            allowBreak = session.phase == PomodoroPhase.FOCUS,
            origin = interruptOrigin,
            onDismiss = { showInterrupt = false },
            onConfirm = { reason, note, action ->
                vm.interrupt(reason, note)
                when (action) {
                    InterruptAction.CONTINUE -> vm.resume()
                    InterruptAction.TO_BREAK -> vm.convertToBreak()
                    InterruptAction.END -> vm.finish()
                }
                showInterrupt = false
            },
        )
    }

    if (showRecords) {
        RecordsDialog(records = records, origin = recordsOrigin, onDismiss = { showRecords = false })
    }

    if (showStats) {
        StatsDialog(records = records, origin = statsOrigin, onDismiss = { showStats = false })
    }

    // 设置浮层与记录 / 统计同层级，铺满根 Box（容器变换展开卡片）。
    if (showSettings) {
        SettingsDialog(
            initial = settings,
            origin = settingsOrigin,
            onDismiss = { showSettings = false },
            onSave = { next ->
                vm.saveSettings(next)
                showSettings = false
            },
        )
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

    if (resetCycleRequest) {
        AlertDialog(
            onDismissRequest = { resetCycleRequest = false },
            title = { Text("重置番茄轮次？") },
            text = { Text("将当前轮次归零并回到第 1 轮专注阶段，已记录的今日专注统计不会受影响。") },
            confirmButton = {
                TextButton(onClick = {
                    vm.resetCycle()
                    resetCycleRequest = false
                    Toast.makeText(context, "已重置为第 1 轮", Toast.LENGTH_SHORT).show()
                }) { Text("重置") }
            },
            dismissButton = {
                TextButton(onClick = { resetCycleRequest = false }) { Text("取消") }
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

        if (idle.idleBlack) IdleBlackOverlay(remainingMs = remaining)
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

/**
 * 预留入口：未来接入「放松时光：与你共享 Lo-Fi 故事」。
 * TODO(lofi): 在此打开 Lo-Fi 故事 / 音频页面；当前为空实现，仅提示占位，保证不报错。
 */
private fun openLofi(context: Context) {
    Toast.makeText(context, "放松时光（Lo-Fi）即将上线", Toast.LENGTH_SHORT).show()
}

@Composable
private fun TaskCard(title: String, subtitle: String, locked: Boolean, onClick: (Rect) -> Unit) {
    var bounds by remember { mutableStateOf(Rect.Zero) }
    Card(
        onClick = { onClick(bounds) },
        enabled = !locked,
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier
            .fillMaxWidth()
            .onGloballyPositioned { bounds = it.boundsInRoot() },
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
private fun SplitChecklist(
    split: PomodoroSplit,
    onCompletePart: (Int) -> Unit,
    onCompleteOriginal: () -> Unit,
) {
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text(
                "拆分清单 · ${split.parts.count { it.done }}/${split.parts.size}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(6.dp))
            split.parts.forEach { part ->
                val isCurrent = !part.done && split.currentPart?.index == part.index
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable(enabled = !part.done) { onCompletePart(part.index) }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = if (part.done) AppIcons.CheckCircle else AppIcons.Check,
                        contentDescription = if (part.done) "已完成" else "未完成，点击标记完成",
                        tint = if (part.done || isCurrent) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.size(8.dp))
                    Text(
                        "第 ${part.index}/${split.parts.size}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(Modifier.size(8.dp))
                    Text(
                        text = part.note.ifBlank { "（无备注）" },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        textDecoration = if (part.done) TextDecoration.LineThrough else TextDecoration.None,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        if (part.done) "已完成" else "点完成",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (part.done) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            if (split.allDone) {
                Button(onClick = onCompleteOriginal, modifier = Modifier.fillMaxWidth()) { Text("完成原任务") }
            } else {
                Text(
                    "全部子任务完成后，才可以完成原任务。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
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
    onInterrupt: (Rect) -> Unit,
) {
    var interruptBounds by remember { mutableStateOf(Rect.Zero) }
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
                onClick = { onInterrupt(interruptBounds) },
                shape = RoundedCornerShape(28.dp),
                modifier = Modifier
                    .height(56.dp)
                    .onGloballyPositioned { interruptBounds = it.boundsInRoot() },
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
private fun TodayCard(
    today: PomodoroStats.Day,
    streak: Int,
) {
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
            Spacer(Modifier.height(8.dp))
            Text(
                "今日已完成 ${today.focusCount} 个 · 连续 $streak 天",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
