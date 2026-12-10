package com.infinite.progress.ui.screen.pomodoro

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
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
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.zIndex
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
import java.time.LocalDate

private const val MINUTE_MS = 60_000L

private val INTERRUPT_REASONS = listOf("临时事务", "他人打扰", "接听电话", "身体/环境", "主动分心", "其他")

private val AMBIENT_TYPES = listOf("rain", "waves", "fan")

private fun ambientLabel(type: String): String = when (type) {
    "waves" -> "海浪"
    "fan" -> "风扇"
    else -> "雨声"
}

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

    // 无操作进入 OLED 纯黑省电模式
    val idleEnabled = settings.idleBlackEnabled
    val idleSeconds = settings.idleBlackSeconds
    var idleBlack by remember { mutableStateOf(false) }
    var lastTouchAt by remember { mutableLongStateOf(android.os.SystemClock.elapsedRealtime()) }
    var resumed by remember { mutableStateOf(true) }

    var showTaskPicker by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var showInterrupt by remember { mutableStateOf(false) }
    var showRecords by remember { mutableStateOf(false) }
    var showStats by remember { mutableStateOf(false) }
    var showSplit by remember { mutableStateOf(false) }
    var showMore by remember { mutableStateOf(false) }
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

    // 回到前台校准一次：期间可能已经到点；同时重置"无操作"计时，避免放着不动进黑屏后切回来仍黑。
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    resumed = true
                    lastTouchAt = android.os.SystemClock.elapsedRealtime()
                    vm.refresh()
                }
                Lifecycle.Event.ON_PAUSE -> {
                    resumed = false
                    idleBlack = false
                }
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // 静止计时：只有停留本页（RESUMED）且无操作达到设定秒数才进入纯黑。
    LaunchedEffect(idleEnabled, idleSeconds, resumed) {
        if (!idleEnabled || !resumed) {
            idleBlack = false
            return@LaunchedEffect
        }
        while (true) {
            kotlinx.coroutines.delay(500)
            val idleFor = android.os.SystemClock.elapsedRealtime() - lastTouchAt
            if (!idleBlack && idleFor >= idleSeconds * 1000L) idleBlack = true
        }
    }

    // 纯黑时把系统状态栏/导航栏也隐藏，让整块屏都是黑（更省电、避免状态栏图标烧屏）；退出时恢复。
    val activity = remember(context) { context.findActivityOrNull() }
    DisposableEffect(idleBlack) {
        val window = activity?.window
        if (window != null) {
            val controller = androidx.core.view.WindowCompat.getInsetsController(window, window.decorView)
            if (idleBlack) {
                controller.systemBarsBehavior =
                    androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                controller.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            } else {
                controller.show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            }
        }
        onDispose {
            window?.let {
                androidx.core.view.WindowCompat.getInsetsController(it, it.decorView)
                    .show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    val session = snapshot.session
    val color = phaseColor(session.phase)
    val today = remember(records) { PomodoroStats.today(records, System.currentTimeMillis()) }
    val totalMs = session.durationMs

    // 专注背景音：只在「专注 RUNNING + 开关打开 + 音量>0」时响，暂停/休息/离开页面自动停。
    val ambientPlaying = settings.ambientEnabled && settings.ambientVolume > 0 &&
        session.status == PomodoroStatus.RUNNING && session.phase == PomodoroPhase.FOCUS
    LaunchedEffect(ambientPlaying, settings.ambientType, settings.ambientVolume) {
        if (ambientPlaying) PomodoroAmbient.play(settings.ambientType, settings.ambientVolume)
        else PomodoroAmbient.stop()
    }
    DisposableEffect(Unit) { onDispose { PomodoroAmbient.stop() } }

    Box(
        Modifier
            .fillMaxSize()
            // 任意触摸（按下）都算"有操作"：重置静止计时，并在纯黑时立即退出。
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val e = awaitPointerEvent(PointerEventPass.Initial)
                        if (e.changes.any { it.pressed }) {
                            lastTouchAt = android.os.SystemClock.elapsedRealtime()
                            if (idleBlack) idleBlack = false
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
                    IconButton(onClick = { showRecords = true }) {
                        Icon(AppIcons.Checklist, contentDescription = "专注记录")
                    }
                    IconButton(onClick = { showStats = true }) {
                        Icon(AppIcons.Calendar, contentDescription = "专注统计")
                    }
                    IconButton(onClick = { showSettings = true }) {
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
                onClick = { showTaskPicker = true },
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
                        modifier = Modifier.weight(1f),
                    ) { Text("拆分") }
                }
            }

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
            )
        }
    }

    if (showTaskPicker) {
        TaskPickerDialog(
            tasks = tasks,
            currentId = session.taskId,
            excludeId = snapshot.split?.taskId,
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
            onDismiss = { showSplit = false },
            onConfirm = { notes ->
                vm.splitCurrentTask(notes)
                Toast.makeText(context, "已拆分为 ${notes.size} 份", Toast.LENGTH_SHORT).show()
                showSplit = false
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
            allowBreak = session.phase == PomodoroPhase.FOCUS,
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
        RecordsDialog(records = records, onDismiss = { showRecords = false })
    }

    if (showStats) {
        StatsDialog(records = records, onDismiss = { showStats = false })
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

        if (idleBlack) IdleBlackOverlay(remainingMs = remaining)
    }
}

private enum class ConfirmKind { FINISH, SKIP }

private fun android.content.Context.findActivityOrNull(): android.app.Activity? {
    var c: android.content.Context? = this
    while (c is android.content.ContextWrapper) {
        if (c is android.app.Activity) return c
        c = c.baseContext
    }
    return c as? android.app.Activity
}

/** 记录打断后的三个去向（第一版 3.3：继续专注 / 转为休息 / 结束本次专注）。 */
private enum class InterruptAction { CONTINUE, TO_BREAK, END }

/**
 * OLED 纯黑省电层：铺满纯黑，画几团缓慢移动的暗淡微光（防烧屏），并**保留剩余时间显示**。
 * 时间数字本身也做缓慢漂移，避免长期固定在一点烧屏。
 * 退出由外层 pointerInput 处理（本层不消费触摸事件）。
 */
@Composable
private fun IdleBlackOverlay(remainingMs: Long) {
    val transition = rememberInfiniteTransition(label = "idleGlow")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2 * Math.PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(24000, easing = LinearEasing)),
        label = "idlePhase",
    )
    // 时间数字的缓慢漂移（小范围来回移动，防烧屏又不晃眼）
    val driftX by transition.animateFloat(
        initialValue = -22f,
        targetValue = 22f,
        animationSpec = infiniteRepeatable(tween(13000, easing = LinearEasing), RepeatMode.Reverse),
        label = "idleDx",
    )
    val driftY by transition.animateFloat(
        initialValue = -16f,
        targetValue = 16f,
        animationSpec = infiniteRepeatable(tween(9000, easing = LinearEasing), RepeatMode.Reverse),
        label = "idleDy",
    )
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .zIndex(20f),
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            // 三团微光按不同相位/速度做 Lissajous 漂移，位置一直在变，避免像素长期静止。
            val blobs = listOf(
                Triple(0.30f, 0.34f, 1.0f),
                Triple(0.70f, 0.60f, 1.35f),
                Triple(0.50f, 0.80f, 0.7f),
            )
            blobs.forEachIndexed { i, (bx, by, speed) ->
                val t = phase * speed + i * 1.7f
                val cx = w * (bx + 0.18f * cos(t))
                val cy = h * (by + 0.14f * sin(t * 0.8f))
                val r = w.coerceAtMost(h) * (0.16f + 0.03f * sin(t * 1.3f))
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0xFF12261C), Color.Black),
                        center = Offset(cx, cy),
                        radius = r,
                    ),
                    radius = r,
                    center = Offset(cx, cy),
                )
            }
            // 一个更小、更暗的游动点，进一步打散静止像素
            val dx = w * (0.5f + 0.42f * cos(phase * 0.5f))
            val dy = h * (0.5f + 0.42f * sin(phase * 0.37f))
            drawCircle(Color(0xFF1B3327), radius = w * 0.012f, center = Offset(dx, dy))
        }
        // 剩余时间：纯黑上也保留可读的暗绿色数字（OLED 上低亮度、且缓慢漂移防烧屏）
        Text(
            text = formatClock(remainingMs),
            style = MaterialTheme.typography.displayLarge,
            color = Color(0xFF5B8C74),
            modifier = Modifier
                .align(Alignment.Center)
                .graphicsLayer {
                    translationX = driftX
                    translationY = driftY
                },
        )
    }
}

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
    excludeId: String?,
    onDismiss: () -> Unit,
    onPick: (String?, String?) -> Unit,
) {
    // 拆分期间原任务已拆开，不能再选回；从候选里剔除。
    val candidates = remember(tasks, excludeId) {
        tasks.filter { it.status == TaskStatus.ACTIVE && it.id != excludeId }.take(30)
    }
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
private fun SplitDialog(
    taskTitle: String,
    onDismiss: () -> Unit,
    onConfirm: (List<String>) -> Unit,
) {
    var parts by remember { mutableStateOf(3) }
    // 固定 5 个槽位，按当前份数只显示前 parts 个，切换份数时已填内容不丢。
    val notes = remember { mutableStateListOf("", "", "", "", "") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("拆分为番茄钟内小份") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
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
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm((0 until parts).map { notes[it].trim() }) }) { Text("拆分") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun InterruptDialog(
    allowBreak: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (String?, String?, InterruptAction) -> Unit,
) {
    var reasons by remember { mutableStateOf(setOf<String>()) }
    var note by remember { mutableStateOf("") }
    fun reasonText(): String? = reasons.joinToString("、").ifBlank { null }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("记录打断") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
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
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("取消") } },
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
private fun RecordsDialog(records: List<PomodoroRecord>, onDismiss: () -> Unit) {
    var period by remember { mutableStateOf(PomodoroStats.Period.TODAY) }
    var selected by remember { mutableStateOf<PomodoroRecord?>(null) }
    val now = remember { System.currentTimeMillis() }
    val filtered = remember(records, period) { PomodoroStats.inPeriod(records, period, now) }
    val groups = remember(filtered) {
        filtered.groupBy { PomodoroStats.dateOf(it.startedAt) }
            .toSortedMap(compareByDescending<LocalDate> { it })
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("专注记录") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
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
                        dayRecords.forEach { record -> RecordRow(record) { selected = record } }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
    )
    selected?.let { record -> RecordDetailDialog(record) { selected = null } }
}

@Composable
private fun RecordRow(record: PomodoroRecord, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 4.dp),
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
private fun RecordDetailDialog(record: PomodoroRecord, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("这一段专注") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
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
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
    )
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
private fun StatsDialog(records: List<PomodoroRecord>, onDismiss: () -> Unit) {
    var period by remember { mutableStateOf(PomodoroStats.Period.TODAY) }
    val now = remember { System.currentTimeMillis() }
    val summary = remember(records, period) { PomodoroStats.summarize(records, period, now) }
    val trend = remember(records) { PomodoroStats.lastDays(records, 7, now) }
    val calendar = remember(records) { PomodoroStats.lastDays(records, 35, now) }
    val shares = remember(records, period) { PomodoroStats.byTask(records, period, now) }
    val calendarTotal = calendar.sumOf { it.second.focusCount }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("专注统计") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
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
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
    )
}

private fun resultLabel(result: PomodoroResult): String = when (result) {
    PomodoroResult.COMPLETED -> "完成"
    PomodoroResult.STOPPED -> "主动结束"
    PomodoroResult.SKIPPED -> "跳过"
}

