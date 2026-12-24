@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.infinite.progress.ui.screen.metronome

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.infinite.progress.ui.component.HeatmapSection
import com.infinite.progress.ui.icons.AppIcons
import com.infinite.progress.ui.screen.practice.PracticeStatsOverlayBus
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private val COMMON_SIGNATURES = listOf(
    2 to 4, 3 to 4, 4 to 4, 5 to 4, 6 to 8, 7 to 8, 9 to 8, 12 to 8,
)

private const val FOCUS_IDLE_TIMEOUT_MS = 30_000L

/** 节拍器顶栏弹层：拍号与细分 / 操作说明（统计与热力图改走 AppRoot 顶层的 PracticeStatsOverlayHost）。 */
enum class MetronomeSheet { Signature, Tips }

/** 由 PracticeScreen 顶栏与 MetronomeScreen 共享的界面状态（专注放大模式 + 顶栏弹层）。 */
@Stable
class MetronomeOverlayState {
    var focusMode by mutableStateOf(false)
    var sheet by mutableStateOf<MetronomeSheet?>(null)
    /** 顶栏 Calendar 图标按钮的 boundsInRoot：统计浮层从这里容器变换展开。 */
    var statsOrigin by mutableStateOf(Rect.Zero)
}

/**
 * 节拍器主页：只保留高频核心（节拍灯 / 360° 连续渐变 BPM 圆环 / 练习计时 / 对称控制栏），
 * 竖屏一屏完整可见不滚屏；统计热力图、拍号细分、操作说明等低频内容收进顶栏入口（对齐番茄钟）。
 * [overlay] 与 PracticeScreen 共享：专注放大模式与顶栏弹层状态都在这里。
 */
@Composable
fun MetronomeScreen(
    vm: MetronomeViewModel = viewModel(),
    overlay: MetronomeOverlayState = remember { MetronomeOverlayState() },
) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val beat by vm.beat.collectAsStateWithLifecycle()
    val elapsedSec by vm.elapsedSec.collectAsStateWithLifecycle()

    // 离开页面（切到运动打卡 / 退出练习页）时若统计浮层还开着：立刻清掉，
    // 避免顶层总线继续持有并渲染已过期页面的状态。
    DisposableEffect(Unit) {
        onDispose { PracticeStatsOverlayBus.dismiss() }
    }

    var lastActivityMs by remember { mutableStateOf(System.currentTimeMillis()) }
    val beatPulse = rememberBeatPulse(beat)

    // 停留本页无操作超过 30 秒自动进入专注放大模式（运行中或仅停留都生效）。
    LaunchedEffect(Unit) {
        while (true) {
            delay(1_000)
            if (!overlay.focusMode && System.currentTimeMillis() - lastActivityMs >= FOCUS_IDLE_TIMEOUT_MS) {
                overlay.focusMode = true
            }
        }
    }

    val exitFocus: () -> Unit = {
        overlay.focusMode = false
        lastActivityMs = System.currentTimeMillis()
    }
    val enterFocus: () -> Unit = {
        overlay.focusMode = true
        lastActivityMs = System.currentTimeMillis()
    }
    val onBeatsChange: (Int) -> Unit = { beats -> vm.setSignature(beats, ui.noteValue) }
    val openSignature: () -> Unit = { overlay.sheet = MetronomeSheet.Signature }
    val onCycleSignature: () -> Unit = {
        val idx = COMMON_SIGNATURES.indexOfFirst { it.first == ui.beats && it.second == ui.noteValue }
        val next = COMMON_SIGNATURES[(idx + 1).mod(COMMON_SIGNATURES.size)]
        vm.setSignature(next.first, next.second)
    }

    Box(
        Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        // Initial 阶段只旁路观察，不拦截子组件点击/拖动
                        awaitPointerEvent(PointerEventPass.Initial)
                        lastActivityMs = System.currentTimeMillis()
                    }
                }
            },
    ) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val landscape = maxWidth > maxHeight
            val screenHeight = maxHeight
            if (overlay.focusMode) {
                FocusMetronome(
                    ui = ui,
                    beat = beat,
                    beatPulse = beatPulse,
                    elapsedSec = elapsedSec,
                    landscape = landscape,
                    maxWidth = maxWidth,
                    maxHeight = maxHeight,
                    onBpm = vm::setBpm,
                    onCommit = vm::commitBpm,
                    onBeatsChange = onBeatsChange,
                    onToggle = vm::toggle,
                    onStop = vm::stop,
                    onTap = vm::tapTempo,
                    onOpenSignature = openSignature,
                    onExit = exitFocus,
                )
            } else if (landscape) {
                // 横屏：左侧节拍灯 + 圆环调盘 + 控制栏，右侧只留低频入口快捷按钮
                Row(
                    Modifier.fillMaxSize().padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    Column(
                        Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        BeatLampRow(
                            ui = ui,
                            currentBeat = beat,
                            pulse = beatPulse,
                            large = false,
                            onBeatsChange = onBeatsChange,
                        )
                        Spacer(Modifier.height(12.dp))
                        MetronomeDial(
                            ui = ui,
                            pulse = beatPulse,
                            onBpm = vm::setBpm,
                            onCommit = vm::commitBpm,
                            maxSize = (screenHeight - 190.dp).coerceIn(72.dp, 240.dp),
                            large = false,
                        )
                        Spacer(Modifier.height(12.dp))
                        TransportBar(
                            ui = ui,
                            elapsedSec = elapsedSec,
                            onToggle = vm::toggle,
                            onStop = vm::stop,
                            onTap = vm::tapTempo,
                            onZoom = enterFocus,
                            onSignature = openSignature,
                            onSignatureLongClick = onCycleSignature,
                        )
                    }
                    Column(
                        Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text("快捷入口", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(10.dp))
                        OutlinedButton(onClick = openSignature, modifier = Modifier.fillMaxWidth()) {
                            Text("拍号与细分 · ${ui.signature}")
                        }
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = {
                                PracticeStatsOverlayBus.open(origin = overlay.statsOrigin) { maxHeight, close ->
                                    MetronomeStatsContent(vm = vm, maxHeight = maxHeight, close = close)
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .onGloballyPositioned { coords -> overlay.statsOrigin = coords.boundsInRoot() },
                        ) { Text("统计与热力图") }
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = { overlay.sheet = MetronomeSheet.Tips },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("操作说明") }
                    }
                }
            } else {
                // 竖屏：一屏完整可见（不滚动），只保留节拍灯 / 圆环 / 计时 / 控制栏
                val dialMax = minOf(maxWidth - 64.dp, (screenHeight - 210.dp).coerceIn(120.dp, 280.dp))
                Column(
                    Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Surface(
                        shape = RoundedCornerShape(28.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            Modifier.fillMaxWidth().padding(16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            BeatLampRow(
                                ui = ui,
                                currentBeat = beat,
                                pulse = beatPulse,
                                large = false,
                                onBeatsChange = onBeatsChange,
                            )
                            Spacer(Modifier.height(10.dp))
                            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                MetronomeDial(
                                    ui = ui,
                                    pulse = beatPulse,
                                    onBpm = vm::setBpm,
                                    onCommit = vm::commitBpm,
                                    maxSize = dialMax,
                                    large = false,
                                )
                            }
                            Spacer(Modifier.height(10.dp))
                            TransportBar(
                                ui = ui,
                                elapsedSec = elapsedSec,
                                onToggle = vm::toggle,
                                onStop = vm::stop,
                                onTap = vm::tapTempo,
                                onZoom = enterFocus,
                                onSignature = openSignature,
                                onSignatureLongClick = onCycleSignature,
                            )
                        }
                    }
                }
            }
        }
    }

    MetronomeOverlays(ui = ui, vm = vm, overlay = overlay)
}

/** 节拍器低频弹层：拍号与细分 / 操作说明（统计与热力图已提升到 AppRoot 顶层宿主）。 */
@Composable
private fun MetronomeOverlays(
    ui: MetronomeUiState,
    vm: MetronomeViewModel,
    overlay: MetronomeOverlayState,
) {
    when (overlay.sheet) {
        MetronomeSheet.Signature -> {
            ModalBottomSheet(onDismissRequest = { overlay.sheet = null }) {
                Column(Modifier.fillMaxWidth()) {
                    Text(
                        "拍号与细分",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                    SignaturePicker(ui, vm::setSignature, vm::setSubdivision)
                    Spacer(Modifier.height(24.dp))
                }
            }
        }

        MetronomeSheet.Tips -> {
            AlertDialog(
                onDismissRequest = { overlay.sheet = null },
                title = { Text("操作说明") },
                text = {
                    Text("上方 ─/+ 调拍数，拖圆环调盘调 BPM（转满 6 圈全量程），连点 Tap 测速；30 秒无操作自动放大，点空白处恢复喵")
                },
                confirmButton = {
                    TextButton(onClick = { overlay.sheet = null }) { Text("知道了") }
                },
            )
        }

        null -> Unit
    }
}

/** 节拍器「统计与练习热力图」浮层内容：由 AppRoot 顶层的 PracticeStatsOverlayHost 渲染。 */
@Composable
private fun MetronomeStatsContent(vm: MetronomeViewModel, maxHeight: Dp, close: () -> Unit) {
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
                "统计与练习热力图",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = close) {
                Icon(AppIcons.Close, contentDescription = "关闭")
            }
        }
        StatsRow(ui)
        MetronomeHeatmapCard(ui)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = close) { Text("关闭") }
        }
    }
}

/**
 * 练习页顶栏右侧的节拍器功能入口（仅 tab == 0 且非专注模式展示）：
 * 统计与热力图 / 拍号与细分 / 更多（操作说明、进入放大模式）。
 */
@Composable
fun MetronomeTopBarActions(overlay: MetronomeOverlayState, vm: MetronomeViewModel) {
    var moreOpen by remember { mutableStateOf(false) }
    IconButton(
        onClick = {
            PracticeStatsOverlayBus.open(origin = overlay.statsOrigin) { maxHeight, close ->
                MetronomeStatsContent(vm = vm, maxHeight = maxHeight, close = close)
            }
        },
        modifier = Modifier.onGloballyPositioned { coords -> overlay.statsOrigin = coords.boundsInRoot() },
    ) {
        Icon(AppIcons.Calendar, contentDescription = "统计与热力图")
    }
    IconButton(onClick = { overlay.sheet = MetronomeSheet.Signature }) {
        Icon(AppIcons.Settings, contentDescription = "拍号与细分")
    }
    Box {
        IconButton(onClick = { moreOpen = true }) {
            Icon(AppIcons.MoreVert, contentDescription = "更多")
        }
        DropdownMenu(expanded = moreOpen, onDismissRequest = { moreOpen = false }) {
            DropdownMenuItem(
                text = { Text("操作说明") },
                onClick = {
                    moreOpen = false
                    overlay.sheet = MetronomeSheet.Tips
                },
            )
            DropdownMenuItem(
                text = { Text("进入放大模式") },
                onClick = {
                    moreOpen = false
                    overlay.focusMode = true
                },
            )
        }
    }
}

/** 节拍器底部「练习热力图」卡片：与首页/运动页统一为 24dp 圆角 + surfaceContainer 背景。 */
@Composable
private fun MetronomeHeatmapCard(ui: MetronomeUiState) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Text("练习热力图", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            HeatmapSection(ui.year, ui.days, todayPrefix = "已练习", todayUnit = "分钟")
        }
    }
}

/** 每一拍触发一次 1 → 0 的脉冲值，仅在 Canvas / graphicsLayer 内读取，避免整页重组。 */
@Composable
private fun rememberBeatPulse(beat: Int): Animatable<Float, AnimationVector1D> {
    val anim = remember { Animatable(0f) }
    LaunchedEffect(beat) {
        if (beat >= 0) {
            anim.snapTo(1f)
            anim.animateTo(0f, tween(durationMillis = 280, easing = LinearEasing))
        }
    }
    return anim
}

/**
 * 上方并排节拍灯行：`−` + 横向大圆点 + `+`。
 * 当前拍显著放大（高亮 + 外圈脉冲光晕），第 1 拍强拍单独配色。
 */
@Composable
private fun BeatLampRow(
    ui: MetronomeUiState,
    currentBeat: Int,
    pulse: Animatable<Float, AnimationVector1D>,
    large: Boolean,
    onBeatsChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val beats = ui.beats.coerceIn(1, 16)
    val primary = MaterialTheme.colorScheme.primary
    val tertiary = MaterialTheme.colorScheme.tertiary
    val neutral = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FilledTonalIconButton(
            onClick = { onBeatsChange(beats - 1) },
            enabled = beats > 1,
            modifier = Modifier.size(if (large) 44.dp else 38.dp),
        ) {
            Icon(AppIcons.Remove, contentDescription = "减少每小节拍数")
        }
        BoxWithConstraints(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            val gap = when {
                beats <= 6 -> if (large) 10.dp else 8.dp
                beats <= 10 -> 5.dp
                else -> 2.dp
            }
            val maxDot = if (large) 46.dp else 34.dp
            val raw = (maxWidth - gap * (beats - 1)) / beats.toFloat()
            val dot = raw.coerceIn(8.dp, maxDot)
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(gap, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                for (i in 0 until beats) {
                    val active = ui.running && i == currentBeat
                    val isDownbeat = i == 0
                    Box(Modifier.size(dot), contentAlignment = Alignment.Center) {
                        Canvas(Modifier.fillMaxSize()) {
                            val c = Offset(size.width / 2f, size.height / 2f)
                            val maxR = size.minDimension / 2f
                            val p = pulse.value
                            if (active) {
                                val accent = if (isDownbeat) primary else tertiary
                                drawCircle(
                                    brush = Brush.radialGradient(
                                        colors = listOf(
                                            accent.copy(alpha = 0.55f * (0.6f + 0.4f * p)),
                                            accent.copy(alpha = 0.24f * (0.5f + 0.5f * p)),
                                            Color.Transparent,
                                        ),
                                        center = c,
                                        radius = maxR,
                                    ),
                                    radius = maxR,
                                    center = c,
                                )
                                drawCircle(
                                    color = accent.copy(alpha = 0.55f + 0.45f * p),
                                    radius = maxR * (0.86f + 0.10f * p),
                                    center = c,
                                    style = Stroke(width = maxR * 0.14f),
                                )
                                drawCircle(
                                    color = accent,
                                    radius = maxR * (0.72f + 0.08f * p),
                                    center = c,
                                )
                                drawCircle(
                                    color = Color.White.copy(alpha = 0.34f),
                                    radius = maxR * 0.16f,
                                    center = Offset(c.x - maxR * 0.22f, c.y - maxR * 0.22f),
                                )
                            } else {
                                val base = if (isDownbeat) primary else neutral
                                val alpha = if (isDownbeat) {
                                    if (ui.running) 0.82f else 0.95f
                                } else {
                                    0.42f
                                }
                                drawCircle(
                                    color = base.copy(alpha = 0.16f),
                                    radius = maxR * 0.78f,
                                    center = c,
                                    style = Stroke(width = maxR * 0.10f),
                                )
                                drawCircle(
                                    color = base.copy(alpha = alpha),
                                    radius = maxR * (if (isDownbeat) 0.46f else 0.34f),
                                    center = c,
                                )
                            }
                        }
                    }
                }
            }
        }
        FilledTonalIconButton(
            onClick = { onBeatsChange(beats + 1) },
            enabled = beats < 16,
            modifier = Modifier.size(if (large) 44.dp else 38.dp),
        ) {
            Icon(AppIcons.Add, contentDescription = "增加每小节拍数")
        }
    }
}

/**
 * 控制栏：练习计时 mm:ss 居中 + Tap / 重置 / 播放·暂停 / 拍号 / 放大（未放大模式按键加大，易盲按防误触）。
 * 拍号圆钮点击直接打开「拍号与细分」弹层，长按保留原来快速轮换常用拍号的手感。
 */
@Composable
private fun TransportBar(
    ui: MetronomeUiState,
    elapsedSec: Int,
    onToggle: () -> Unit,
    onStop: () -> Unit,
    onTap: () -> Unit,
    onZoom: () -> Unit,
    onSignature: () -> Unit,
    onSignatureLongClick: () -> Unit,
) {
    val timeText = "%02d:%02d".format(elapsedSec / 60, elapsedSec % 60)
    val canReset = ui.running || elapsedSec > 0
    Column(
        Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // 练习计时 mm:ss 居中显示（拍号已移至下方按钮行右侧，避免重复）
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Text(
                text = timeText,
                fontSize = 26.sp,
                lineHeight = 30.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.semantics { contentDescription = "练习计时 $timeText" },
            )
        }
        // 主按钮「开始/暂停」居中突出，附属功能对称分列左右，避免误触。
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            // 左侧：Tap 测速
            Box(
                Modifier
                    .size(50.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .clickable(onClick = onTap)
                    .semantics { contentDescription = "Tap 测速" },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "Tap",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            // 左侧：停止
            Box(
                Modifier
                    .size(50.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .clickable(enabled = canReset, onClick = onStop)
                    .semantics { contentDescription = "重置计时" },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = AppIcons.Close,
                    contentDescription = null,
                    tint = if (canReset) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                    },
                    modifier = Modifier.size(22.dp),
                )
            }
            // 正中间：播放 / 暂停（64dp 大主按钮）
            Box(
                Modifier
                    .size(64.dp)
                    .clip(CircleShape)
                    .background(
                        if (ui.running) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary,
                    )
                    .clickable(onClick = onToggle)
                    .semantics { contentDescription = if (ui.running) "暂停" else "播放" },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (ui.running) AppIcons.Pause else AppIcons.Play,
                    contentDescription = null,
                    tint = if (ui.running) MaterialTheme.colorScheme.onTertiary else MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(30.dp),
                )
            }
            // 右侧：拍号与细分（点击打开设置弹层，长按快速轮换常用拍号）
            Box(
                Modifier
                    .size(50.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .combinedClickable(onClick = onSignature, onLongClick = onSignatureLongClick)
                    .semantics { contentDescription = "当前拍号 ${ui.signature}，点击打开拍号与细分设置" },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    ui.signature,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            // 右侧：手动进入专注放大模式
            Box(
                Modifier
                    .size(50.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .clickable(onClick = onZoom)
                    .semantics { contentDescription = "进入放大模式" },
                contentAlignment = Alignment.Center,
            ) {
                FullscreenGlyph(
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Composable
private fun FullscreenGlyph(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val arm = size.minDimension * 0.34f
        val stroke = size.minDimension * 0.11f
        // 左上
        drawLine(color, Offset(0f, arm), Offset(0f, 0f), strokeWidth = stroke, cap = StrokeCap.Round)
        drawLine(color, Offset(0f, 0f), Offset(arm, 0f), strokeWidth = stroke, cap = StrokeCap.Round)
        // 右上
        drawLine(color, Offset(w - arm, 0f), Offset(w, 0f), strokeWidth = stroke, cap = StrokeCap.Round)
        drawLine(color, Offset(w, 0f), Offset(w, arm), strokeWidth = stroke, cap = StrokeCap.Round)
        // 左下
        drawLine(color, Offset(0f, h - arm), Offset(0f, h), strokeWidth = stroke, cap = StrokeCap.Round)
        drawLine(color, Offset(0f, h), Offset(arm, h), strokeWidth = stroke, cap = StrokeCap.Round)
        // 右下
        drawLine(color, Offset(w - arm, h), Offset(w, h), strokeWidth = stroke, cap = StrokeCap.Round)
        drawLine(color, Offset(w, h - arm), Offset(w, h), strokeWidth = stroke, cap = StrokeCap.Round)
    }
}

/**
 * 专注放大模式：只保留顶部并排大节拍灯 + 超大 BPM 圆环 + 极简播放/停止；
 * 右上角独立一行两个小圆点：拍号圆点真正打开「拍号与细分」弹层，关闭圆点退出放大模式。
 * 练习时间 mm:ss 清晰居中显示在圆环与播放按钮之间。点击空白处同样退出放大模式并重置 30 秒空闲计时。
 */
@Composable
private fun FocusMetronome(
    ui: MetronomeUiState,
    beat: Int,
    beatPulse: Animatable<Float, AnimationVector1D>,
    elapsedSec: Int,
    landscape: Boolean,
    maxWidth: Dp,
    maxHeight: Dp,
    onBpm: (Int) -> Unit,
    onCommit: () -> Unit,
    onBeatsChange: (Int) -> Unit,
    onToggle: () -> Unit,
    onStop: () -> Unit,
    onTap: () -> Unit,
    onOpenSignature: () -> Unit,
    onExit: () -> Unit,
) {
    Box(Modifier.fillMaxSize()) {
        // 点击空白处恢复完整界面
        Box(
            Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onExit,
                )
                .semantics { contentDescription = "点击空白处恢复完整界面" },
        )
        Column(Modifier.fillMaxSize()) {
            // 右上角小圆点：拍号点打开「拍号与细分」弹层；关闭点退出放大模式。
            Row(
                Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 12.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CornerDot(
                    description = "当前拍号 ${ui.signature}，点击打开拍号与细分设置",
                    onClick = onOpenSignature,
                ) {
                    Text(
                        ui.signature,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                Spacer(Modifier.width(8.dp))
                CornerDot(description = "退出放大模式", onClick = onExit) {
                    Icon(
                        AppIcons.Close,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }

            if (landscape) {
                Row(
                    Modifier.weight(1f).fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(24.dp),
                ) {
                    Column(
                        Modifier.weight(1f),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        BeatLampRow(
                            ui = ui,
                            currentBeat = beat,
                            pulse = beatPulse,
                            large = true,
                            onBeatsChange = onBeatsChange,
                        )
                        Spacer(Modifier.height(12.dp))
                        val dialMax = minOf(maxWidth * 0.44f, maxHeight * 0.62f).coerceAtLeast(150.dp)
                        MetronomeDial(
                            ui = ui,
                            pulse = beatPulse,
                            onBpm = onBpm,
                            onCommit = onCommit,
                            maxSize = dialMax,
                            large = true,
                        )
                    }
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        FocusTimeText(elapsedSec)
                        FocusTransport(
                            ui = ui,
                            elapsedSec = elapsedSec,
                            onToggle = onToggle,
                            onStop = onStop,
                            onTap = onTap,
                        )
                    }
                }
            } else {
                Column(
                    Modifier.weight(1f).fillMaxWidth().padding(horizontal = 20.dp).padding(top = 4.dp, bottom = 28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    BeatLampRow(
                        ui = ui,
                        currentBeat = beat,
                        pulse = beatPulse,
                        large = true,
                        onBeatsChange = onBeatsChange,
                    )
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        val dialMax = minOf(maxWidth - 48.dp, maxHeight * 0.56f).coerceAtLeast(150.dp)
                        MetronomeDial(
                            ui = ui,
                            pulse = beatPulse,
                            onBpm = onBpm,
                            onCommit = onCommit,
                            maxSize = dialMax,
                            large = true,
                        )
                    }
                    FocusTimeText(elapsedSec)
                    Spacer(Modifier.height(8.dp))
                    FocusTransport(
                        ui = ui,
                        elapsedSec = elapsedSec,
                        onToggle = onToggle,
                        onStop = onStop,
                        onTap = onTap,
                    )
                }
            }
        }
    }
}

/** 放大模式下的练习计时：大号 mm:ss 清晰居中，独立一行，不遮挡圆环或按钮。 */
@Composable
private fun FocusTimeText(elapsedSec: Int) {
    val timeText = "%02d:%02d".format(elapsedSec / 60, elapsedSec % 60)
    Text(
        text = timeText,
        fontSize = 30.sp,
        lineHeight = 34.sp,
        fontWeight = FontWeight.SemiBold,
        textAlign = TextAlign.Center,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.semantics { contentDescription = "练习计时 $timeText" },
    )
}

@Composable
private fun CornerDot(
    description: String,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    Box(
        Modifier
            .size(38.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) { content() }
}

@Composable
private fun FocusTransport(
    ui: MetronomeUiState,
    elapsedSec: Int,
    onToggle: () -> Unit,
    onStop: () -> Unit,
    onTap: () -> Unit,
) {
    val canReset = ui.running || elapsedSec > 0
    // 对称三键：左 Tap 54dp / 中 播放·暂停 72dp / 右 重置 54dp，间距 24dp。
    // 总宽 54 + 24 + 72 + 24 + 54，中间按钮天然严格对齐 BPM 圆环中心。
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        // 左侧：Tap 测速
        Box(
            Modifier
                .size(54.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .clickable(onClick = onTap)
                .semantics { contentDescription = "Tap 测速" },
            contentAlignment = Alignment.Center,
        ) {
            Text(
                "Tap",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
        // 正中间：播放 / 暂停（72dp 大主按钮）
        Box(
            Modifier
                .size(72.dp)
                .clip(CircleShape)
                .background(
                    if (ui.running) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary,
                )
                .clickable(onClick = onToggle)
                .semantics { contentDescription = if (ui.running) "暂停" else "播放" },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (ui.running) AppIcons.Pause else AppIcons.Play,
                contentDescription = null,
                tint = if (ui.running) MaterialTheme.colorScheme.onTertiary else MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.size(32.dp),
            )
        }
        // 右侧：重置计时
        Box(
            Modifier
                .size(54.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .clickable(enabled = canReset, onClick = onStop)
                .semantics { contentDescription = "重置计时" },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = AppIcons.Close,
                contentDescription = null,
                tint = if (canReset) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                },
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

@Composable
private fun SignaturePicker(
    ui: MetronomeUiState,
    onSignature: (Int, Int) -> Unit,
    onSubdivision: (Int) -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("拍号", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            Text(
                ui.signature,
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.semantics { contentDescription = "当前拍号 ${ui.signature}" },
            )
        }
        // 常见拍号快选
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            COMMON_SIGNATURES.forEach { (b, n) ->
                FilterChip(
                    selected = ui.beats == b && ui.noteValue == n,
                    onClick = { onSignature(b, n) },
                    label = { Text("$b/$n") },
                )
            }
        }
        // 自定义：分子 1..16，分母 4/8/16
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("每小节拍数", modifier = Modifier.weight(1f))
            FilledTonalIconButton(onClick = { onSignature(ui.beats - 1, ui.noteValue) }, modifier = Modifier.size(40.dp)) {
                Icon(AppIcons.Remove, contentDescription = "减少每小节拍数")
            }
            Text(
                "${ui.beats}",
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center,
                modifier = Modifier.width(48.dp),
            )
            FilledTonalIconButton(onClick = { onSignature(ui.beats + 1, ui.noteValue) }, modifier = Modifier.size(40.dp)) {
                Icon(AppIcons.Add, contentDescription = "增加每小节拍数")
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("以几分音符为一拍", modifier = Modifier.weight(1f))
            listOf(4, 8, 16).forEach { n ->
                FilterChip(
                    selected = ui.noteValue == n,
                    onClick = { onSignature(ui.beats, n) },
                    label = { Text("1/$n") },
                    modifier = Modifier.padding(start = 6.dp),
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("每拍细分", modifier = Modifier.weight(1f))
            listOf(1, 2, 3, 4).forEach { s ->
                FilterChip(
                    selected = ui.subdivision == s,
                    onClick = { onSubdivision(s) },
                    label = { Text(if (s == 1) "无" else "$s") },
                    modifier = Modifier.padding(start = 6.dp),
                )
            }
        }
    }
}

@Composable
private fun StatsRow(ui: MetronomeUiState) {
    val seconds = ui.summary.totalSeconds
    val durationText = if (seconds in 1..59) "$seconds" else "${ui.totalMinutes}"
    val durationUnit = if (seconds in 1..59) "秒" else "分钟"
    Row(
        Modifier.fillMaxWidth().height(IntrinsicSize.Max),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        MetricCard("陪伴", "${ui.companionDays}", "天", Modifier.weight(1f).fillMaxHeight())
        MetricCard("练习天数", "${ui.summary.totalDays}", "天", Modifier.weight(1f).fillMaxHeight())
        MetricCard("累计时长", durationText, durationUnit, Modifier.weight(1f).fillMaxHeight())
    }
}

@Composable
private fun MetricCard(label: String, value: String, unit: String, modifier: Modifier = Modifier) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = modifier.semantics(mergeDescendants = true) { contentDescription = "$label $value $unit" },
    ) {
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

private fun tempoTerm(bpm: Int): String = when {
    bpm < 40 -> "Grave"
    bpm < 60 -> "Largo"
    bpm < 76 -> "Adagio"
    bpm < 108 -> "Andante"
    bpm < 120 -> "Moderato"
    bpm < 156 -> "Allegro"
    bpm < 176 -> "Vivace"
    else -> "Presto"
}

/**
 * 一整圈 360° 连续渐变色 BPM 圆环（不再切成 6 段）：
 *  - 圆环轨道上绘制跟随当前 BPM 的滑块小球（清晰描边 + 微光），一眼知道滑到哪里；
 *  - 环形拖动需要连续转满 6 圈才覆盖 20–300 BPM 全量程（每圈 ≈ 46.67 BPM），细调很精准；
 *  - 中心大号显示 BPM + 超大数字 + 速度术语，每拍轻微脉动/发光。
 */
@Composable
private fun MetronomeDial(
    ui: MetronomeUiState,
    pulse: Animatable<Float, AnimationVector1D>,
    onBpm: (Int) -> Unit,
    onCommit: () -> Unit,
    maxSize: Dp,
    large: Boolean,
) {
    val primary = MaterialTheme.colorScheme.primary
    val track = MaterialTheme.colorScheme.surfaceVariant
    val onSurface = MaterialTheme.colorScheme.onSurface
    val tertiary = MaterialTheme.colorScheme.tertiary
    val surface = MaterialTheme.colorScheme.surface

    val latestBpm by rememberUpdatedState(ui.bpm)
    val latestOnBpm by rememberUpdatedState(onBpm)
    val latestOnCommit by rememberUpdatedState(onCommit)

    Box(
        Modifier
            .sizeIn(maxWidth = maxSize, maxHeight = maxSize)
            .aspectRatio(1f)
            .pointerInput(Unit) {
                var startBpm = 0f
                var lastAngle = Float.NaN
                var circularDelta = 0f
                // 6 圈覆盖全量程 20–300 BPM：每转 1 圈 ≈ 46.67 BPM，细调非常精准。
                val bpmPerTurn = 280f / 6f
                detectDragGestures(
                    onDragStart = { pos ->
                        circularDelta = 0f
                        startBpm = latestBpm.toFloat()
                        lastAngle = angleOf(pos, size.width / 2f, size.height / 2f)
                    },
                    onDragEnd = {
                        lastAngle = Float.NaN
                        latestOnCommit()
                    },
                    onDragCancel = {
                        lastAngle = Float.NaN
                        latestOnCommit()
                    },
                ) { change, _ ->
                    val cx = size.width / 2f
                    val cy = size.height / 2f
                    val a = angleOf(change.position, cx, cy)
                    if (!lastAngle.isNaN()) {
                        var d = a - lastAngle
                        if (d > 180f) d -= 360f
                        if (d < -180f) d += 360f
                        circularDelta += d
                        // 连续转满 6 圈 = 280 BPM（每圈 ≈ 46.67 BPM），不再锁死横向/纵向分支，360° 起手都丝滑
                        latestOnBpm((startBpm + circularDelta / 360f * bpmPerTurn).roundToInt().coerceIn(20, 300))
                    }
                    lastAngle = a
                    change.consume()
                }
            }
            .semantics { contentDescription = "BPM 圆环调盘，当前 ${ui.bpm}，环形拖动 6 圈覆盖全量程" },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val radius = size.minDimension / 2f
            val ring = radius * 0.80f
            val stroke = radius * 0.085f
            val p = pulse.value
            if (p > 0.001f) {
                drawCircle(
                    color = primary.copy(alpha = 0.10f + 0.16f * p),
                    radius = ring,
                    center = center,
                    style = Stroke(width = stroke * (1.6f + 0.6f * p)),
                )
            }

            val frac = ((ui.bpm - 20) / 280f).coerceIn(0f, 1f)
            // 一整圈 360° 连续渐变色圆环：不再切成 6 段，首尾同色所以 12 点处接缝也是连续的。
            drawCircle(
                color = track,
                radius = ring,
                center = center,
                style = Stroke(width = stroke),
            )
            val ringBrush = Brush.sweepGradient(
                colors = listOf(primary, tertiary, primary),
                center = center,
            )
            rotate(degrees = -90f, pivot = center) {
                drawCircle(
                    brush = ringBrush,
                    radius = ring,
                    center = center,
                    style = Stroke(width = stroke, cap = StrokeCap.Round),
                )
            }

            // 拖动指引小球（滑块）：1:1 跟随「当前圈内相位」（每转满 1 圈 ≈ 46.67 BPM），滑到哪小球就在哪。
            val bpmPerTurn = 280f / 6f
            val turnFrac = (((ui.bpm - 20f).coerceAtLeast(0f)) % bpmPerTurn) / bpmPerTurn
            val ballAngle = Math.toRadians(-90.0 + 360.0 * turnFrac)
            val ballCenter = Offset(
                x = center.x + (cos(ballAngle) * ring).toFloat(),
                y = center.y + (sin(ballAngle) * ring).toFloat(),
            )
            val ballRadius = stroke * 0.78f
            drawCircle(
                color = primary.copy(alpha = 0.22f + 0.20f * p),
                radius = ballRadius * 1.9f,
                center = ballCenter,
            )
            drawCircle(
                color = surface,
                radius = ballRadius,
                center = ballCenter,
            )
            drawCircle(
                color = primary,
                radius = ballRadius * 0.72f,
                center = ballCenter,
            )
            drawCircle(
                color = Color.White.copy(alpha = 0.55f),
                radius = ballRadius * 0.20f,
                center = Offset(ballCenter.x - ballRadius * 0.30f, ballCenter.y - ballRadius * 0.30f),
            )

            // 当前拍轻微发光（圆环内侧）
            if (ui.running && p > 0.001f) {
                drawCircle(
                    color = tertiary.copy(alpha = 0.12f * p),
                    radius = ring * 0.68f,
                    center = center,
                )
            }
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(if (large) 2.dp else 0.dp),
            modifier = Modifier.graphicsLayer {
                val s = 1f + pulse.value * (if (large) 0.035f else 0.03f)
                scaleX = s
                scaleY = s
            },
        ) {
            Text(
                text = "BPM",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = "${ui.bpm}",
                fontSize = if (large) 76.sp else 58.sp,
                lineHeight = if (large) 80.sp else 62.sp,
                fontWeight = FontWeight.Bold,
                color = onSurface,
            )
            Text(
                text = tempoTerm(ui.bpm),
                style = if (large) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = primary,
            )
            if (ui.subdivision > 1) {
                Text(
                    text = "细分 ${ui.subdivision}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

private fun angleOf(pos: Offset, cx: Float, cy: Float): Float {
    val deg = Math.toDegrees(atan2((pos.y - cy).toDouble(), (pos.x - cx).toDouble())).toFloat()
    return (deg + 360f) % 360f
}
