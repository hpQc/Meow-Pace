package com.infinite.progress.ui.component

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.infinite.progress.data.HeatmapSkin
import com.infinite.progress.data.HiddenCheckinMarkerStyle
import com.infinite.progress.data.model.DayActivity
import com.infinite.progress.di.ServiceLocator
import com.infinite.progress.util.DateUtils
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private val CELL = 13.dp
private val GAP = 3.dp
private const val WEEKS = 53
private const val ROWS = 7
private val LABEL_H = 16.dp

private val WEEK_LABELS = listOf("一", "二", "三", "四", "五", "六", "日")

@Composable
fun heatmapColors(customColor: Color? = null): List<Color> {
    val cs = MaterialTheme.colorScheme
    val empty = if (cs.background == Color.Black) cs.outlineVariant else cs.surfaceVariant
    val tones = if (customColor != null) {
        listOf(
            customColor.copy(alpha = 0.28f),
            customColor.copy(alpha = 0.48f),
            customColor.copy(alpha = 0.66f),
            customColor.copy(alpha = 0.84f),
            customColor,
        )
    } else {
        listOf(
            cs.primaryContainer,
            cs.primary.copy(alpha = 0.55f),
            cs.primary.copy(alpha = 0.7f),
            cs.primary.copy(alpha = 0.85f),
            cs.primary,
        )
    }
    return listOf(empty) + tones
}

fun heatmapSummary(data: Collection<DayActivity>): String {
    val active = data.count { it.level > 0 }
    val total = data.sumOf { it.count }
    return "年度热力图，共活跃 $active 天，累计完成 $total 次；点击格子查看详情"
}

fun heatmapGridStart(year: Int): LocalDate {
    val jan1 = LocalDate.of(year, 1, 1)
    // 首列对齐到该年第一天所在周的周一
    return jan1.minusDays((jan1.dayOfWeek.value - 1).toLong())
}

private fun indexOfDate(firstMonday: LocalDate, d: LocalDate): Pair<Int, Int>? {
    val days = java.time.temporal.ChronoUnit.DAYS.between(firstMonday, d).toInt()
    if (days < 0) return null
    val col = days / 7
    val row = days % 7
    if (col !in 0 until WEEKS) return null
    return col to row
}

/**
 * GitHub 风格年度热力图。
 * 关键体验：默认横向滚动到**今天所在列**，打开就能看到今天的情况；
 * 顶部有月份标识、左侧有星期标识、今天有描边高亮。
 */
@Composable
fun HeatmapGrid(
    year: Int,
    data: Map<String, DayActivity>,
    levels: List<Color>,
    onCellTap: (DayActivity) -> Unit,
    markerDates: Set<String> = emptySet(),
    markerStyle: HiddenCheckinMarkerStyle = HiddenCheckinMarkerStyle.OUTLINE,
    markerColorOverride: Color? = null,
) {
    val firstMonday = remember(year) { heatmapGridStart(year) }
    val density = LocalDensity.current
    val cellPx = with(density) { CELL.toPx() }
    val gapPx = with(density) { GAP.toPx() }
    val step = cellPx + gapPx
    val scroll = rememberScrollState()
    val today = DateUtils.logicalTodayDate()
    val todayCell = remember(year) { indexOfDate(firstMonday, today) }
    val labelHeightPx = with(density) { LABEL_H.toPx() }
    val textMeasurer = rememberTextMeasurer()
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    val todayRing = MaterialTheme.colorScheme.tertiary
    val markerColor = markerColorOverride ?: MaterialTheme.colorScheme.secondary
    val markerBackdrop = MaterialTheme.colorScheme.surface

    // 首帧把今天滚到视野内（今天永远第一时间可见）
    LaunchedEffect(year, todayCell) {
        val cell = todayCell ?: return@LaunchedEffect
        val target = (cell.first * step - step * 6f).toInt().coerceAtLeast(0)
        scroll.scrollTo(target)
    }

    Box(Modifier.fillMaxWidth()) {
        Row {
            // 星期标识固定在左侧，不随热力图横向滚动（否则滚到今天后左侧会被滚走）
            Column(Modifier.width(18.dp)) {
                Spacer(Modifier.height(LABEL_H))
                Canvas(
                    Modifier
                        .width(18.dp)
                        .height((ROWS * CELL.value + (ROWS - 1) * GAP.value).dp),
                ) {
                    for (row in 0 until ROWS) {
                        if (row !in listOf(0, 2, 4, 6)) continue
                        val layout = textMeasurer.measure(
                            text = WEEK_LABELS[row],
                            style = androidx.compose.ui.text.TextStyle(
                                fontSize = 9.sp,
                                color = labelColor,
                            ),
                        )
                        drawText(layout, topLeft = Offset(0f, row * step))
                    }
                }
            }
            Box(Modifier.horizontalScroll(scroll)) {
                Column {
                    // 月份标识：只在每月第一周上方画一次，避免拥挤
                    Canvas(
                        Modifier
                            .width((WEEKS * CELL.value + (WEEKS - 1) * GAP.value).dp)
                            .height(LABEL_H),
                    ) {
                        var lastMonth = -1
                        for (col in 0 until WEEKS) {
                            val date = firstMonday.plusDays((col * 7).toLong())
                            if (date.monthValue != lastMonth) {
                                lastMonth = date.monthValue
                                val layout = textMeasurer.measure(
                                    text = "${date.monthValue}月",
                                    style = androidx.compose.ui.text.TextStyle(
                                        fontSize = 10.sp,
                                        color = labelColor,
                                    ),
                                )
                                drawText(layout, topLeft = Offset(col * step, 0f))
                            }
                        }
                    }
                    Canvas(
                        Modifier
                            .width((WEEKS * CELL.value + (WEEKS - 1) * GAP.value).dp)
                            .height((ROWS * CELL.value + (ROWS - 1) * GAP.value).dp)
                            .pointerInput(year, data) {
                                detectTapGestures { offset ->
                                    val col = (offset.x / step).toInt()
                                    val row = (offset.y / step).toInt()
                                    if (col in 0 until WEEKS && row in 0 until ROWS) {
                                        val date = firstMonday.plusDays((col * 7 + row).toLong())
                                        data[date.toString()]?.takeIf { it.level > 0 }?.let(onCellTap)
                                    }
                                }
                            }
                            .semantics {
                                contentDescription = heatmapSummary(data.values) +
                                    if (markerDates.isNotEmpty()) "，含隐藏打卡标记" else ""
                            },
                    ) {
                        for (col in 0 until WEEKS) {
                            for (row in 0 until ROWS) {
                                val date = firstMonday.plusDays((col * 7 + row).toLong())
                                val lv = data[date.toString()]?.level ?: 0
                                val topLeft = Offset(col * step, row * step)
                                drawRoundRect(
                                    color = levels[lv.coerceIn(0, levels.size - 1)],
                                    topLeft = topLeft,
                                    size = Size(cellPx, cellPx),
                                    cornerRadius = CornerRadius(cellPx * 0.22f),
                                )
                                // 今天：描边高亮，一眼可辨
                                if (todayCell != null && todayCell.first == col && todayCell.second == row) {
                                    drawRoundRect(
                                        color = todayRing,
                                        topLeft = topLeft,
                                        size = Size(cellPx, cellPx),
                                        cornerRadius = CornerRadius(cellPx * 0.22f),
                                        style = Stroke(width = 1.6.dp.toPx()),
                                    )
                                }
                                // 主热力图的隐藏打卡标记（默认不传就不画，不影响其他独立热力图）。
                                if (markerDates.contains(date.toString())) {
                                    when (markerStyle) {
                                        // 描边：细描边略内缩，避免和 todayRing（外圈）完全重合。
                                        HiddenCheckinMarkerStyle.OUTLINE -> {
                                            val inset = 2.dp.toPx()
                                            drawRoundRect(
                                                color = markerColor,
                                                topLeft = Offset(topLeft.x + inset, topLeft.y + inset),
                                                size = Size(cellPx - inset * 2, cellPx - inset * 2),
                                                cornerRadius = CornerRadius(cellPx * 0.16f),
                                                style = Stroke(width = 1.3.dp.toPx()),
                                            )
                                        }
                                        // 角标点：右上角极小圆点 + 细背景反差环。
                                        HiddenCheckinMarkerStyle.DOT -> {
                                            val c = Offset(
                                                topLeft.x + cellPx - 3.2.dp.toPx(),
                                                topLeft.y + 3.2.dp.toPx(),
                                            )
                                            drawCircle(color = markerBackdrop, radius = 3.4.dp.toPx(), center = c)
                                            drawCircle(color = markerColor, radius = 2.5.dp.toPx(), center = c)
                                        }
                                        // 符号：右上角精致小菱形（自适应格子大小，不覆盖整格颜色）。
                                        HiddenCheckinMarkerStyle.DIAMOND -> {
                                            val cx = topLeft.x + cellPx - 3.6.dp.toPx()
                                            val cy = topLeft.y + 3.6.dp.toPx()
                                            val r = 2.6.dp.toPx()
                                            val path = Path().apply {
                                                moveTo(cx, cy - r)
                                                lineTo(cx + r, cy)
                                                lineTo(cx, cy + r)
                                                lineTo(cx - r, cy)
                                                close()
                                            }
                                            drawPath(path, markerColor)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun HeatmapSection(
    year: Int,
    days: List<DayActivity>,
    todayPrefix: String = "已完成",
    todayUnit: String = "项",
    markerDates: Set<String> = emptySet(),
    markerStyle: HiddenCheckinMarkerStyle = HiddenCheckinMarkerStyle.OUTLINE,
    showMarkerLegend: Boolean = false,
    customBaseColor: Color? = null,
    markerColorOverride: Color? = null,
) {
    val settings by ServiceLocator.settingsRepository.settings
        .collectAsStateWithLifecycle(initialValue = ServiceLocator.settingsRepository.cached)
    val skin = settings?.heatmapSkin ?: HeatmapSkin.DEFAULT

    if (skin == HeatmapSkin.KOKKORO_STAMP) {
        KokkoroMonthHeatmap(
            year = year,
            days = days,
            todayPrefix = todayPrefix,
            todayUnit = todayUnit,
        )
        return
    }

    val data = remember(days) { days.associateBy { it.date } }
    val levels = heatmapColors(customBaseColor)
    var tip by remember { mutableStateOf<DayActivity?>(null) }
    val todayKey = DateUtils.logicalToday()
    val todayCount = data[todayKey]?.count ?: 0
    val legendColor = markerColorOverride ?: MaterialTheme.colorScheme.secondary

    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "今天 ${DateUtils.logicalTodayDate().format(DateTimeFormatter.ofPattern("M月d日"))} · $todayPrefix $todayCount $todayUnit",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "$year 年",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (showMarkerLegend) {
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "· 标记",
                    style = MaterialTheme.typography.labelSmall,
                    color = legendColor,
                )
            }
        }
        HeatmapGrid(
            year = year,
            data = data,
            levels = levels,
            onCellTap = { day -> tip = day },
            markerDates = markerDates,
            markerStyle = markerStyle,
            markerColorOverride = markerColorOverride,
        )
        tip?.let { day ->
            Popup(alignment = Alignment.TopStart, onDismissRequest = { tip = null }) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    tonalElevation = 3.dp,
                    color = MaterialTheme.colorScheme.inverseSurface,
                ) {
                    Text(
                        text = "${day.date} $todayPrefix${day.count}$todayUnit",
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        color = MaterialTheme.colorScheme.inverseOnSurface,
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }
        }
    }
}
