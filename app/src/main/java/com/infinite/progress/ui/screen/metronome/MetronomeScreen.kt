@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.infinite.progress.ui.screen.metronome

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.infinite.progress.ui.component.HeatmapSection
import com.infinite.progress.ui.component.BackToTopButton
import com.infinite.progress.ui.component.ScrollToTopEffect
import com.infinite.progress.ui.icons.AppIcons
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

private val COMMON_SIGNATURES = listOf(
    2 to 4, 3 to 4, 4 to 4, 5 to 4, 6 to 8, 7 to 8, 9 to 8, 12 to 8,
)

@Composable
fun MetronomeScreen(vm: MetronomeViewModel = viewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val beat by vm.beat.collectAsStateWithLifecycle()

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val landscape = maxWidth > maxHeight
        if (landscape) {
            // 横屏：左轮盘右控制，轮盘尺寸封顶，避免被拉成巨盘
            Row(
                Modifier.fillMaxSize().padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    MetronomeDial(ui = ui, currentBeat = beat, onBpm = vm::setBpm, maxSize = 300.dp)
                }
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    TransportBar(ui, vm::toggle, vm::nudgeBpm, vm::tapTempo)
                    SignaturePicker(ui, vm::setSignature, vm::setSubdivision)
                    StatsRow(ui)
                    Column {
                        Text("练习热力图", style = MaterialTheme.typography.titleLarge)
                        Spacer(Modifier.height(8.dp))
                        HeatmapSection(ui.year, ui.days, todayPrefix = "已练习", todayUnit = "分钟")
                    }
                }
            }
        } else {
            val listState = androidx.compose.foundation.lazy.rememberLazyListState()
            ScrollToTopEffect(listState)
            Box(Modifier.fillMaxSize()) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                item(key = "dial") {
                    Surface(
                        shape = RoundedCornerShape(28.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            Modifier.fillMaxWidth().padding(16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            MetronomeDial(ui = ui, currentBeat = beat, onBpm = vm::setBpm, maxSize = 280.dp)
                            Spacer(Modifier.height(12.dp))
                            TransportBar(ui, vm::toggle, vm::nudgeBpm, vm::tapTempo)
                        }
                    }
                }
                item(key = "signature") {
                    Surface(
                        shape = RoundedCornerShape(24.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        SignaturePicker(ui, vm::setSignature, vm::setSubdivision)
                    }
                }
                item(key = "overview") { StatsRow(ui) }
                item(key = "heat") {
                    Column {
                        Text("练习热力图", style = MaterialTheme.typography.titleLarge)
                        Spacer(Modifier.height(8.dp))
                        HeatmapSection(ui.year, ui.days, todayPrefix = "已练习", todayUnit = "分钟")
                    }
                }
                item(key = "tips") {
                    Text(
                        "转圆盘或点 +/− 调 BPM，跟拍子连点 Tap 可测速喵",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 24.dp),
                    )
                }
            }
            BackToTopButton(
                listState,
                Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = 16.dp),
            )
            }
        }
    }
}

/** 播放/停止 + BPM 微调 + Tap，放在圆盘外，避免遮挡与"中心按钮有点抽象喵"。 */
@Composable
private fun TransportBar(
    ui: MetronomeUiState,
    onToggle: () -> Unit,
    onNudge: (Int) -> Unit,
    onTap: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        FilledTonalIconButton(onClick = { onNudge(-1) }, modifier = Modifier.size(52.dp)) {
            Icon(AppIcons.Remove, contentDescription = "BPM 减 1")
        }
        Button(
            onClick = onToggle,
            shape = CircleShape,
            modifier = Modifier.weight(1f).height(56.dp),
        ) {
            Icon(
                imageVector = if (ui.running) AppIcons.Pause else AppIcons.Play,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(if (ui.running) "停止" else "开始", style = MaterialTheme.typography.titleMedium)
        }
        FilledTonalIconButton(onClick = { onNudge(1) }, modifier = Modifier.size(52.dp)) {
            Icon(AppIcons.Add, contentDescription = "BPM 加 1")
        }
        FilledTonalIconButton(onClick = onTap, modifier = Modifier.size(52.dp)) {
            Text("Tap", style = MaterialTheme.typography.labelMedium)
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

/**
 * BPM 圆盘：中心显示 BPM 数字，外圈是拍点指示（当前拍高亮放大），
 * 拖动圆盘任意位置改变 BPM。
 */
@Composable
private fun MetronomeDial(
    ui: MetronomeUiState,
    currentBeat: Int,
    onBpm: (Int) -> Unit,
    maxSize: androidx.compose.ui.unit.Dp,
) {
    val primary = MaterialTheme.colorScheme.primary
    val track = MaterialTheme.colorScheme.surfaceVariant
    val onSurface = MaterialTheme.colorScheme.onSurface
    val tertiary = MaterialTheme.colorScheme.tertiary

    // 修复：pointerInput(Unit) 会捕获首次的 bpm 导致后续拖动都用旧值 → 用 rememberUpdatedState
    val latestBpm by rememberUpdatedState(ui.bpm)
    var lastAngle by remember { mutableFloatStateOf(Float.NaN) }

    Box(
        Modifier
            .sizeIn(maxWidth = maxSize, maxHeight = maxSize)
            .aspectRatio(1f)
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { pos ->
                        lastAngle = angleOf(pos, size.width / 2f, size.height / 2f)
                    },
                    onDragEnd = { lastAngle = Float.NaN },
                    onDragCancel = { lastAngle = Float.NaN },
                ) { change, _ ->
                    val cx = size.width / 2f
                    val cy = size.height / 2f
                    val a = angleOf(change.position, cx, cy)
                    if (!lastAngle.isNaN()) {
                        var delta = a - lastAngle
                        if (delta > 180f) delta -= 360f
                        if (delta < -180f) delta += 360f
                        // 一整圈 = 280 BPM
                        val step = (delta / 360f * 280f)
                        if (kotlin.math.abs(step) >= 1f) {
                            onBpm((latestBpm + step).toInt())
                        }
                    }
                    lastAngle = a
                    change.consume()
                }
            }
            .semantics { contentDescription = "BPM 圆盘，当前 ${ui.bpm}，拖动调节" },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val radius = size.minDimension / 2f
            val ring = radius * 0.80f

            drawCircle(color = track, radius = ring, style = Stroke(width = radius * 0.09f))

            // BPM 进度弧
            val frac = ((ui.bpm - 20) / 280f).coerceIn(0f, 1f)
            drawArc(
                color = primary,
                startAngle = -90f,
                sweepAngle = 360f * frac,
                useCenter = false,
                style = Stroke(width = radius * 0.09f, cap = StrokeCap.Round),
                topLeft = Offset(center.x - ring, center.y - ring),
                size = androidx.compose.ui.geometry.Size(ring * 2, ring * 2),
            )

            // 拍点指示：沿外圈排布，当前拍放大并高亮
            val dots = ui.beats
            for (i in 0 until dots) {
                val ang = Math.toRadians((-90.0 + i * (360.0 / dots)))
                val px = center.x + (cos(ang) * ring).toFloat()
                val py = center.y + (sin(ang) * ring).toFloat()
                val active = ui.running && i == currentBeat
                val r = if (active) radius * 0.085f else radius * 0.045f
                drawCircle(
                    color = when {
                        active -> tertiary
                        i == 0 -> primary.copy(alpha = 0.85f)
                        else -> onSurface.copy(alpha = 0.35f)
                    },
                    radius = r,
                    center = Offset(px, py),
                )
                if (active) {
                    drawCircle(
                        color = tertiary.copy(alpha = 0.35f),
                        radius = r * 1.9f,
                        center = Offset(px, py),
                    )
                }
            }
        }

        // 中心：BPM 数字 + 拍号（不再放按钮）
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = "${ui.bpm}",
                style = MaterialTheme.typography.displayMedium,
                color = onSurface,
            )
            Text(
                text = "BPM · ${ui.signature}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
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
