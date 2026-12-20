@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.infinite.progress.ui.component

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import com.infinite.progress.R
import com.infinite.progress.data.model.DayActivity
import com.infinite.progress.util.DateUtils
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** 印泥红：可可萝印章固定使用的红色。 */
private val KOKKORO_STAMP_RED = Color(0xFFE53935)
private val KOKKORO_PINK = Color(0xFFD84382)
private val KOKKORO_CLOUD_GOLD = Color(0xFFF2CC3D)
private val KOKKORO_CLOUD_FILL = Color(0xFFFFF8D2)
private val KOKKORO_BLUE_INK = Color(0xFF36669E)

private val KOKKORO_WASHI_COLORS = listOf(
    Color(0xFF82C9BC), // 薄荷青
    Color(0xFFC5A3DA), // 淡粉紫
    Color(0xFFE3C690), // 暖麦色
)

private val KOKKORO_SLOT_FRAMES = listOf(
    Color(0xFF77B4E8) to Color(0xFFE2F1FD), // 蓝框
    Color(0xFFE4A476) to Color(0xFFFFF1E0), // 橙框
    Color(0xFF84CC94) to Color(0xFFE6F6E9), // 绿框
    Color(0xFFB799E2) to Color(0xFFF3EBFC), // 紫框
    Color(0xFFE494B4) to Color(0xFFFCE6EF), // 粉框
)

/**
 * 可可萝签到纸（「主人应援印章」游戏同款排版）：
 * - 月份切换与打卡统计放在信纸外顶部栏，信纸内部只保留游戏原版元素，不堆砌日历控件
 * - 5 列排布（每行 5 天，5/10/15/20/25/月末自然落在行尾，和游戏完全一致），格子间距充裕、和纸胶带清晰透出
 * - 顶部双挂绳打孔 + 彩纸屑 +「Start! 主人 [应援] 印章」「每天都来盖章吧！」
 * - 游戏同款双层圆角道具槽 + 半透明红印泥可可萝印章
 */
@Composable
internal fun KokkoroMonthHeatmap(
    year: Int,
    days: List<DayActivity>,
    todayPrefix: String,
    todayUnit: String,
) {
    val data = remember(days) { days.associateBy { it.date } }
    val now = DateUtils.logicalTodayDate()
    var month by remember(year) {
        mutableStateOf(if (now.year == year) YearMonth.from(now) else YearMonth.of(year, 12))
    }
    var half by remember(year) {
        mutableStateOf(if (now.year == year && now.dayOfMonth > 15) 1 else 0)
    }
    var tip by remember { mutableStateOf<DayActivity?>(null) }
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f

    val paperTop = Color(0xFFF7F0DC)
    val paperBottom = Color(0xFFEDE0BE)
    val paperBorder = Color(0xFFDCC89E)

    val todayCount = data[now.toString()]?.count ?: 0
    val length = month.lengthOfMonth()
    val startDay = if (half == 0) 1 else 16
    val endDay = if (half == 0) minOf(15, length) else length
    val sheetDates = remember(month, half) { (startDay..endDay).map { month.atDay(it) } }
    val checkedDays = remember(sheetDates, data) {
        sheetDates.count { date ->
            (data[date.toString()]?.count ?: 0) > 0
        }
    }

    Column(Modifier.fillMaxWidth()) {
        // 顶部信息栏放在信纸外面，FlowRow 自适应换行，大字体下也不会挤在一起
        FlowRow(
            Modifier.fillMaxWidth().padding(bottom = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = "今天 ${now.format(DateTimeFormatter.ofPattern("M月d日"))} · $todayPrefix $todayCount $todayUnit",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.align(Alignment.CenterVertically),
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(
                    onClick = {
                        if (half == 1) half = 0
                        else {
                            month = month.minusMonths(1)
                            half = 1
                        }
                    },
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                    modifier = Modifier.height(28.dp),
                ) {
                    Text("‹", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                }
                Text(
                    "${month.year}年${month.monthValue}月 · ${if (half == 0) "上半" else "下半"} $checkedDays/${sheetDates.size}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                )
                TextButton(
                    onClick = {
                        if (half == 0) half = 1
                        else {
                            month = month.plusMonths(1)
                            half = 0
                        }
                    },
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                    modifier = Modifier.height(28.dp),
                ) {
                    Text("›", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        Surface(
            shape = RoundedCornerShape(18.dp),
            color = paperTop,
            border = BorderStroke(1.dp, paperBorder),
            shadowElevation = 2.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Box(Modifier.fillMaxWidth()) {
                // 背景信纸：羊皮纸渐变、纸张纤维、顶部双打孔麻绳、上下彩纸屑
                Canvas(Modifier.matchParentSize()) {
                    drawRect(
                        brush = Brush.verticalGradient(listOf(paperTop, paperBottom)),
                        size = size,
                    )
                    drawKokkoroPaperTexture()
                    drawKokkoroConfetti(topY = 10.dp.toPx(), bottomY = size.height - 9.dp.toPx())
                    drawKokkoroHangingRopes()
                }

                if (dark) {
                    Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.14f)))
                }

                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 22.dp),
                ) {
                    // 左上角页数标注（参考图1「100 张」，这里显示本页 15/16 天）
                    Text(
                        "${sheetDates.size} 天",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = KOKKORO_BLUE_INK,
                        modifier = Modifier.padding(start = 4.dp),
                    )

                    Spacer(Modifier.height(4.dp))

                    // 游戏原版标题横幅
                    KokkoroTitleBanner(Modifier.fillMaxWidth())

                    Spacer(Modifier.height(10.dp))

                    // 5 列印章格子（15~16 天 = 3 行或 4 行，每行 5 天，日期数字印在纸张背景上）
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        sheetDates.chunked(5).forEachIndexed { rowIndex, rowDates ->
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(top = 15.dp),
                            ) {
                                // 每行背后一条居中横贯的和纸胶带（高度约 18dp，在格子间隙清晰可见）
                                Canvas(
                                    Modifier
                                        .fillMaxWidth()
                                        .height(18.dp)
                                        .align(Alignment.Center),
                                ) {
                                    drawKokkoroWashiTape(rowIndex, dark)
                                }

                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    for (col in 0 until 5) {
                                        val date = rowDates.getOrNull(col)
                                        Box(Modifier.weight(1f)) {
                                            if (date == null) {
                                                Spacer(Modifier.aspectRatio(1f))
                                            } else {
                                                KokkoroDayCell(
                                                    date = date,
                                                    activity = data[date.toString()],
                                                    isToday = date == now,
                                                    isLastDay = date.dayOfMonth == endDay,
                                                    onClick = {
                                                        data[date.toString()]?.takeIf { it.count > 0 }?.let { tip = it }
                                                    },
                                                )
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

/**
 * 标题横幅：还原游戏内「Start! ✿ 主人 [应援云朵] 印章 ✿」与右下「每天都来盖章吧！」。
 */
@Composable
private fun KokkoroTitleBanner(modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth()) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(48.dp),
            contentAlignment = Alignment.Center,
        ) {
            Row(
                Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "Start!",
                    color = KOKKORO_PINK,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier.graphicsLayer { rotationZ = -14f },
                )
                Canvas(Modifier.size(22.dp).padding(start = 2.dp)) {
                    drawKokkoro4PetalFlower(Offset(size.width * 0.6f, size.height * 0.5f), size.minDimension * 0.34f, KOKKORO_PINK)
                    drawKokkoroSparkle(Offset(size.width * 0.18f, size.height * 0.22f), size.minDimension * 0.14f, KOKKORO_PINK)
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    "主人",
                    color = KOKKORO_PINK,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.ExtraBold,
                )
                Box(
                    Modifier
                        .size(width = 82.dp, height = 38.dp)
                        .drawBehind { drawKokkoroScallopedCloud() },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "应 援",
                        color = KOKKORO_PINK,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.ExtraBold,
                    )
                }
                Text(
                    "印章",
                    color = KOKKORO_PINK,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.ExtraBold,
                )
            }

            Canvas(
                Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 4.dp)
                    .size(26.dp),
            ) {
                drawKokkoro4PetalFlower(Offset(size.width * 0.45f, size.height * 0.52f), size.minDimension * 0.34f, KOKKORO_PINK)
                drawKokkoroSparkle(Offset(size.width * 0.85f, size.height * 0.24f), size.minDimension * 0.13f, KOKKORO_PINK)
                drawKokkoroSparkle(Offset(size.width * 0.82f, size.height * 0.82f), size.minDimension * 0.10f, KOKKORO_PINK)
            }
        }

        Box(Modifier.fillMaxWidth().padding(end = 6.dp), contentAlignment = Alignment.CenterEnd) {
            Text(
                "每天都来盖章吧！",
                color = KOKKORO_BLUE_INK,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.graphicsLayer { rotationZ = -4f },
            )
        }
    }
}

/** 纸张微纤维肌理。 */
private fun DrawScope.drawKokkoroPaperTexture() {
    val fiber = Color(0xFFD4C196).copy(alpha = 0.22f)
    val stepX = 34.dp.toPx()
    val stepY = 28.dp.toPx()
    var row = 0
    var y = 18.dp.toPx()
    while (y < size.height - 16.dp.toPx()) {
        var x = (row % 2) * (stepX * 0.5f) + 12.dp.toPx()
        var col = 0
        while (x < size.width - 12.dp.toPx()) {
            val angle = ((row * 37 + col * 53) % 180) * PI.toFloat() / 180f
            val len = 3.5.dp.toPx()
            drawLine(
                color = fiber,
                start = Offset(x, y),
                end = Offset(x + cos(angle) * len, y + sin(angle) * len),
                strokeWidth = 0.7.dp.toPx(),
                cap = StrokeCap.Round,
            )
            x += stepX
            col++
        }
        y += stepY
        row++
    }
}

/** 顶部与底部彩纸屑圆点。 */
private fun DrawScope.drawKokkoroConfetti(topY: Float, bottomY: Float) {
    val palette = listOf(
        Color(0xFFE05353),
        Color(0xFF47A89A),
        Color(0xFFE8B931),
        Color(0xFF8C6BB1),
        Color(0xFFE67E45),
        Color(0xFF66B86B),
    )
    val count = 26
    for (i in 0 until count) {
        val x = size.width * ((i + 0.5f) / count)
        val jitterY = ((i * 19) % 11 - 5) * 1.1.dp.toPx()
        val r = (1.6f + (i % 3) * 0.55f).dp.toPx()
        drawCircle(
            color = palette[i % palette.size].copy(alpha = 0.85f),
            radius = r,
            center = Offset(x, topY + jitterY),
        )
        drawCircle(
            color = palette[(i + 2) % palette.size].copy(alpha = 0.85f),
            radius = r * 0.9f,
            center = Offset(x, bottomY - jitterY * 0.6f),
        )
    }
}

/** 顶部双打孔 + 麻绳双挂绳。 */
private fun DrawScope.drawKokkoroHangingRopes() {
    val holeY = 14.dp.toPx()
    val holeR = 4.5.dp.toPx()
    val leftX = size.width * 0.35f
    val rightX = size.width * 0.65f
    listOf(leftX, rightX).forEach { hx ->
        drawCircle(Color(0xFF6E5338), radius = holeR + 1.2.dp.toPx(), center = Offset(hx, holeY))
        drawCircle(Color(0xFF2B1E14), radius = holeR, center = Offset(hx, holeY))
        drawLine(
            color = Color(0xFF7D6147),
            start = Offset(hx, holeY - 1.dp.toPx()),
            end = Offset(hx, 0f),
            strokeWidth = 4.2.dp.toPx(),
            cap = StrokeCap.Round,
        )
        drawLine(
            color = Color(0xFF543E2B),
            start = Offset(hx - 1.dp.toPx(), holeY - 4.dp.toPx()),
            end = Offset(hx + 1.dp.toPx(), 1.dp.toPx()),
            strokeWidth = 1.1.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 2.5.dp.toPx()), 0f),
        )
    }
}

/** 金色波浪云朵框（包裹「应援」）。 */
private fun DrawScope.drawKokkoroScallopedCloud() {
    val cx = size.width / 2f
    val cy = size.height / 2f
    val rx = size.width * 0.44f
    val ry = size.height * 0.39f
    val lobes = 14
    val path = Path()
    for (i in 0 until lobes) {
        val a0 = (i.toFloat() / lobes) * 2f * PI.toFloat()
        val a1 = ((i + 0.5f) / lobes) * 2f * PI.toFloat()
        val a2 = ((i + 1f) / lobes) * 2f * PI.toFloat()
        val x0 = cx + cos(a0) * rx
        val y0 = cy + sin(a0) * ry
        val xc = cx + cos(a1) * (rx + 4.5.dp.toPx())
        val yc = cy + sin(a1) * (ry + 4.5.dp.toPx())
        val x2 = cx + cos(a2) * rx
        val y2 = cy + sin(a2) * ry
        if (i == 0) path.moveTo(x0, y0)
        path.quadraticTo(xc, yc, x2, y2)
    }
    path.close()
    drawPath(path, KOKKORO_CLOUD_FILL)
    drawPath(
        path,
        KOKKORO_CLOUD_GOLD,
        style = Stroke(width = 2.dp.toPx(), join = StrokeJoin.Round),
    )
    drawKokkoroStar(Offset(cx - rx - 5.dp.toPx(), cy - ry * 0.5f), 2.5.dp.toPx(), Color(0xFF66BB6A))
    drawKokkoroStar(Offset(cx + rx + 5.dp.toPx(), cy - ry * 0.4f), 2.5.dp.toPx(), KOKKORO_CLOUD_GOLD)
}

/** 四叶小花。 */
private fun DrawScope.drawKokkoro4PetalFlower(center: Offset, r: Float, color: Color) {
    repeat(4) { i ->
        val ang = (i * 90f + 45f) * PI.toFloat() / 180f
        drawCircle(
            color = color.copy(alpha = 0.88f),
            radius = r * 0.52f,
            center = Offset(center.x + cos(ang) * r * 0.52f, center.y + sin(ang) * r * 0.52f),
        )
    }
    drawCircle(color = KOKKORO_CLOUD_FILL, radius = r * 0.24f, center = center)
}

/** 四角星光。 */
private fun DrawScope.drawKokkoroSparkle(center: Offset, r: Float, color: Color) {
    val path = Path().apply {
        moveTo(center.x, center.y - r)
        quadraticTo(center.x, center.y, center.x + r, center.y)
        quadraticTo(center.x, center.y, center.x, center.y + r)
        quadraticTo(center.x, center.y, center.x - r, center.y)
        quadraticTo(center.x, center.y, center.x, center.y - r)
        close()
    }
    drawPath(path, color)
}

/** 每行背后的斜纹和纸胶带横条。 */
private fun DrawScope.drawKokkoroWashiTape(index: Int, dark: Boolean) {
    val base = KOKKORO_WASHI_COLORS[index % KOKKORO_WASHI_COLORS.size]
    val radius = CornerRadius(2.dp.toPx(), 2.dp.toPx())
    drawRoundRect(
        color = base.copy(alpha = if (dark) 0.48f else 0.78f),
        cornerRadius = radius,
        size = size,
    )
    val tapePath = Path().apply {
        addRoundRect(RoundRect(0f, 0f, size.width, size.height, radius))
    }
    clipPath(tapePath) {
        val step = 11.dp.toPx()
        var x = -size.height
        while (x < size.width + size.height) {
            drawLine(
                color = Color.White.copy(alpha = if (dark) 0.18f else 0.48f),
                start = Offset(x, size.height),
                end = Offset(x + size.height * 0.75f, 0f),
                strokeWidth = 3.5.dp.toPx(),
            )
            x += step
        }
    }
}

/** 五角小星星。 */
private fun DrawScope.drawKokkoroStar(center: Offset, radius: Float, color: Color) {
    val path = Path()
    val points = 5
    for (i in 0 until points * 2) {
        val r = if (i % 2 == 0) radius else radius * 0.44f
        val ang = (-90f + i * 180f / points) * PI.toFloat() / 180f
        val x = center.x + cos(ang) * r
        val y = center.y + sin(ang) * r
        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    path.close()
    drawPath(path, color)
}

/**
 * 每天的签到槽（5 列大格子版本）：
 * - 游戏同款双层圆角道具方框（外深描边 + 白内框 + 彩色内边 + 柔和渐变底）
 * - 今日格子带有金色外发光高亮
 * - 格内绘制迷你游戏道具图标（扫荡券 / 玛那袋 / 体力药水 / 宝石 / 扭蛋券）
 * - 左上角外侧数字标注（每 5 天与月末加手绘粉圈；今日红圈白字）
 * - 盖章时叠加微倾斜半透明红印泥可可萝印章（略大于方框，还原手盖质感）
 */
@Composable
private fun KokkoroDayCell(
    date: LocalDate,
    activity: DayActivity?,
    isToday: Boolean,
    isLastDay: Boolean,
    onClick: () -> Unit = {},
) {
    val count = activity?.count ?: 0
    val stampScale = remember { Animatable(1f) }
    LaunchedEffect(count, isToday) {
        if (isToday && count > 0) {
            stampScale.snapTo(1.55f)
            stampScale.animateTo(
                targetValue = 1f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessMediumLow,
                ),
            )
        } else {
            stampScale.snapTo(1f)
        }
    }

    val (frameColor, innerGlow) = KOKKORO_SLOT_FRAMES[(date.dayOfMonth * 3 + date.dayOfMonth / 5) % KOKKORO_SLOT_FRAMES.size]
    val isMilestone = date.dayOfMonth % 5 == 0 || isLastDay
    val stampTilt = remember(date.dayOfMonth) {
        -11f + (date.dayOfMonth % 5) * 2.2f
    }
    val iconTilt = remember(date.dayOfMonth) {
        ((date.dayOfMonth % 3) - 1) * 4f
    }
    val rewardCountLabel = remember(date.dayOfMonth) {
        when (date.dayOfMonth % 8) {
            0 -> "×2"
            1 -> "×15"
            2 -> "×1500"
            3 -> "×10"
            4 -> "×80"
            5 -> "×1"
            6 -> "×3"
            else -> "×20"
        }
    }

    Box(
        Modifier
            .aspectRatio(1f)
            .drawBehind {
                val radius = CornerRadius(7.dp.toPx(), 7.dp.toPx())
                if (isToday) {
                    drawRoundRect(
                        color = Color(0xFFFFF59D).copy(alpha = 0.82f),
                        topLeft = Offset(-3.5.dp.toPx(), -3.5.dp.toPx()),
                        size = Size(size.width + 7.dp.toPx(), size.height + 7.dp.toPx()),
                        cornerRadius = CornerRadius(10.dp.toPx(), 10.dp.toPx()),
                    )
                }
                drawRoundRect(
                    color = Color.Black.copy(alpha = 0.11f),
                    topLeft = Offset(0f, 1.5.dp.toPx()),
                    size = size,
                    cornerRadius = radius,
                )
                drawRoundRect(color = Color.White, cornerRadius = radius)
                val inset = 2.8.dp.toPx()
                drawRoundRect(
                    brush = Brush.radialGradient(
                        colors = listOf(Color.White, innerGlow),
                        center = center,
                        radius = size.minDimension * 0.65f,
                    ),
                    topLeft = Offset(inset, inset),
                    size = Size(size.width - inset * 2, size.height - inset * 2),
                    cornerRadius = CornerRadius(4.5.dp.toPx(), 4.5.dp.toPx()),
                )
                drawRoundRect(
                    color = frameColor,
                    topLeft = Offset(inset, inset),
                    size = Size(size.width - inset * 2, size.height - inset * 2),
                    cornerRadius = CornerRadius(4.5.dp.toPx(), 4.5.dp.toPx()),
                    style = Stroke(width = 1.3.dp.toPx()),
                )
                drawRoundRect(
                    color = if (isToday) KOKKORO_STAMP_RED else Color(0xFF566373),
                    cornerRadius = radius,
                    style = Stroke(width = if (isToday) 1.6.dp.toPx() else 1.1.dp.toPx()),
                )
            }
            .clickable(enabled = count > 0) { onClick() },
    ) {
        // 格内丰富手绘风迷你道具图标（8 种轮换 + 轻微倾角）
        Canvas(
            Modifier
                .fillMaxSize()
                .padding(8.dp)
                .graphicsLayer { rotationZ = iconTilt },
        ) {
            drawKokkoroSlotRewardIcon(date.dayOfMonth % 8)
        }

        // 格子右下角游戏同款数量小标（×15 / ×1500 / ×80 等）
        Text(
            text = rewardCountLabel,
            fontSize = 7.5.sp,
            lineHeight = 8.sp,
            fontWeight = FontWeight.ExtraBold,
            color = Color(0xFF323E4D),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 4.dp, bottom = 3.dp),
        )

        // 背景纸面手写风日期数字（置于格子上方背景纸上，不在白框内）
        Box(
            Modifier
                .align(Alignment.TopStart)
                .offset(x = (-2).dp, y = (-16).dp)
                .size(20.dp),
            contentAlignment = Alignment.Center,
        ) {
            when {
                isToday -> {
                    Canvas(Modifier.fillMaxSize()) {
                        drawCircle(
                            color = KOKKORO_STAMP_RED.copy(alpha = 0.90f),
                            radius = size.minDimension * 0.44f,
                            style = Stroke(width = 1.5.dp.toPx()),
                        )
                    }
                }
                isMilestone -> {
                    Canvas(Modifier.fillMaxSize()) {
                        drawCircle(
                            color = KOKKORO_PINK.copy(alpha = 0.85f),
                            radius = size.minDimension * 0.44f,
                            style = Stroke(width = 1.25.dp.toPx()),
                        )
                    }
                }
            }
            Text(
                "${date.dayOfMonth}",
                fontSize = 10.sp,
                lineHeight = 10.sp,
                fontWeight = if (isToday || isMilestone) FontWeight.ExtraBold else FontWeight.SemiBold,
                color = if (isToday) KOKKORO_STAMP_RED else if (isMilestone) KOKKORO_PINK else KOKKORO_BLUE_INK.copy(alpha = 0.82f),
                modifier = Modifier.graphicsLayer { rotationZ = -6f },
            )
        }

        // 已盖章：使用图片版可可萝红印泥印章（透明底 + 半透明叠色，透出底层道具）
        if (count > 0) {
            Image(
                painter = painterResource(R.drawable.ic_kokkoro_stamp),
                contentDescription = "已盖章",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = stampScale.value * 1.18f
                        scaleY = stampScale.value * 1.18f
                        rotationZ = stampTilt
                        alpha = 0.88f
                    },
            )
        }

        // 月末 Goal! 标记与小星星
        if (isLastDay) {
            Row(
                Modifier
                    .align(Alignment.BottomEnd)
                    .offset(x = 4.dp, y = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Canvas(Modifier.size(10.dp)) {
                    drawKokkoroStar(center, size.minDimension / 2f, Color(0xFFE6B800))
                }
                Text(
                    "Goal!",
                    fontSize = 7.5.sp,
                    lineHeight = 8.sp,
                    color = KOKKORO_PINK,
                    fontWeight = FontWeight.ExtraBold,
                )
            }
        }
    }
}

/** 格内游戏同款迷你道具图标（8 种轮换：扫荡券 / 玛那袋 / 体力药水 / 彩虹宝石 / 公主扭蛋券 / 守护盾 / 经验瓶 / 草莓蛋糕）。 */
private fun DrawScope.drawKokkoroSlotRewardIcon(kind: Int) {
    val s = size.minDimension
    val cx = size.width / 2f
    val cy = size.height / 2f
    when (kind) {
        1 -> {
            // 扫荡券：蓝白票券 + 高光圈 + 折角
            rotate(-16f, pivot = Offset(cx, cy)) {
                val w = s * 0.84f
                val h = s * 0.46f
                drawRoundRect(
                    color = Color(0xFF3E78CC),
                    topLeft = Offset(cx - w / 2f, cy - h / 2f),
                    size = Size(w, h),
                    cornerRadius = CornerRadius(3.dp.toPx()),
                )
                drawRoundRect(
                    color = Color(0xFFAAD2FF),
                    topLeft = Offset(cx - w * 0.42f, cy - h * 0.32f),
                    size = Size(w * 0.84f, h * 0.64f),
                    cornerRadius = CornerRadius(2.dp.toPx()),
                )
                drawCircle(Color.White, radius = s * 0.09f, center = Offset(cx + w * 0.16f, cy))
                drawLine(Color.White.copy(alpha = 0.8f), Offset(cx - w * 0.25f, cy - h * 0.1f), Offset(cx - w * 0.02f, cy - h * 0.1f), strokeWidth = 1.6.dp.toPx(), cap = StrokeCap.Round)
                drawLine(Color.White.copy(alpha = 0.8f), Offset(cx - w * 0.28f, cy + h * 0.1f), Offset(cx - w * 0.08f, cy + h * 0.1f), strokeWidth = 1.6.dp.toPx(), cap = StrokeCap.Round)
            }
        }
        2 -> {
            // 玛那袋：鼓囊翡翠袋 + 红绳结 + 金币 + 星光
            drawCircle(Color(0xFF4C9B9E), radius = s * 0.28f, center = Offset(cx - s * 0.04f, cy + s * 0.04f))
            drawCircle(Color(0xFF79C7CA), radius = s * 0.14f, center = Offset(cx - s * 0.06f, cy - s * 0.22f))
            drawLine(
                color = Color(0xFFE55353),
                start = Offset(cx - s * 0.16f, cy - s * 0.12f),
                end = Offset(cx + s * 0.08f, cy - s * 0.12f),
                strokeWidth = 2.dp.toPx(),
                cap = StrokeCap.Round,
            )
            drawCircle(Color(0xFFF6C445), radius = s * 0.09f, center = Offset(cx + s * 0.16f, cy + s * 0.22f))
            drawCircle(Color(0xFFFFDF70), radius = s * 0.07f, center = Offset(cx + s * 0.26f, cy + s * 0.16f))
            drawKokkoroSparkle(Offset(cx + s * 0.24f, cy - s * 0.18f), s * 0.09f, Color(0xFFFFCA28))
        }
        3 -> {
            // 体力药水：软木塞 + 透明瓶身 + 紫罗兰星辉药水
            drawRoundRect(
                color = Color(0xFFC58940),
                topLeft = Offset(cx - s * 0.09f, cy - s * 0.36f),
                size = Size(s * 0.18f, s * 0.14f),
                cornerRadius = CornerRadius(1.5.dp.toPx()),
            )
            drawCircle(Color(0xFFDCEEFB), radius = s * 0.28f, center = Offset(cx, cy + s * 0.08f))
            drawCircle(Color(0xFF8C7AE6), radius = s * 0.22f, center = Offset(cx, cy + s * 0.10f))
            drawKokkoroStar(Offset(cx, cy + s * 0.10f), s * 0.09f, Color(0xFFFFE082))
        }
        4 -> {
            // 彩虹宝石：多面切割 + 高光星芒
            val diamond = Path().apply {
                moveTo(cx, cy - s * 0.36f)
                lineTo(cx + s * 0.30f, cy - s * 0.06f)
                lineTo(cx, cy + s * 0.36f)
                lineTo(cx - s * 0.30f, cy - s * 0.06f)
                close()
            }
            drawPath(
                diamond,
                brush = Brush.linearGradient(
                    listOf(Color(0xFFFF85C0), Color(0xFFFFF176), Color(0xFF7AF0FF), Color(0xFFA7FF83)),
                ),
            )
            drawPath(diamond, Color(0xFF607D8B), style = Stroke(width = 1.dp.toPx()))
            drawLine(Color.White.copy(alpha = 0.85f), Offset(cx, cy - s * 0.36f), Offset(cx, cy + s * 0.36f), strokeWidth = 0.9.dp.toPx())
            drawKokkoroSparkle(Offset(cx + s * 0.26f, cy - s * 0.26f), s * 0.09f, Color(0xFFFFF59D))
        }
        5 -> {
            // 公主扭蛋券：粉红花边票 + 皇冠点缀
            rotate(-14f, pivot = Offset(cx, cy)) {
                val w = s * 0.82f
                val h = s * 0.45f
                drawRoundRect(
                    color = Color(0xFFF08CAE),
                    topLeft = Offset(cx - w / 2f, cy - h / 2f),
                    size = Size(w, h),
                    cornerRadius = CornerRadius(3.dp.toPx()),
                )
                drawRoundRect(
                    color = Color(0xFFFFDCE8),
                    topLeft = Offset(cx - w * 0.40f, cy - h * 0.30f),
                    size = Size(w * 0.80f, h * 0.60f),
                    cornerRadius = CornerRadius(2.dp.toPx()),
                )
                drawCircle(Color(0xFFE91E63), radius = s * 0.09f, center = Offset(cx, cy))
                drawCircle(Color(0xFFFFD54F), radius = s * 0.045f, center = Offset(cx - w * 0.24f, cy))
                drawCircle(Color(0xFFFFD54F), radius = s * 0.045f, center = Offset(cx + w * 0.24f, cy))
            }
        }
        6 -> {
            // 守护盾牌/装备碎片
            val shield = Path().apply {
                moveTo(cx, cy - s * 0.34f)
                lineTo(cx + s * 0.28f, cy - s * 0.20f)
                quadraticTo(cx + s * 0.26f, cy + s * 0.16f, cx, cy + s * 0.36f)
                quadraticTo(cx - s * 0.26f, cy + s * 0.16f, cx - s * 0.28f, cy - s * 0.20f)
                close()
            }
            drawPath(shield, Color(0xFF66BB6A))
            drawPath(shield, Color(0xFF2E7D32), style = Stroke(width = 1.2.dp.toPx(), join = StrokeJoin.Round))
            drawKokkoroSparkle(Offset(cx, cy), s * 0.14f, Color(0xFFE8F5E9))
        }
        7 -> {
            // 金色经验药剂瓶
            drawRoundRect(
                color = Color(0xFF8D6E63),
                topLeft = Offset(cx - s * 0.08f, cy - s * 0.36f),
                size = Size(s * 0.16f, s * 0.12f),
                cornerRadius = CornerRadius(1.5.dp.toPx()),
            )
            drawCircle(Color(0xFFFFF8E1), radius = s * 0.27f, center = Offset(cx, cy + s * 0.07f))
            drawCircle(Color(0xFFFFB300), radius = s * 0.21f, center = Offset(cx, cy + s * 0.09f))
            drawCircle(Color.White.copy(alpha = 0.85f), radius = s * 0.06f, center = Offset(cx - s * 0.08f, cy))
        }
        else -> {
            // 草莓奶油蛋糕（羁绊点心）
            drawRoundRect(
                color = Color(0xFFFFF3E0),
                topLeft = Offset(cx - s * 0.28f, cy - s * 0.02f),
                size = Size(s * 0.56f, s * 0.26f),
                cornerRadius = CornerRadius(3.dp.toPx()),
            )
            drawRoundRect(
                color = Color(0xFFFFB74D),
                topLeft = Offset(cx - s * 0.28f, cy + s * 0.14f),
                size = Size(s * 0.56f, s * 0.10f),
                cornerRadius = CornerRadius(2.dp.toPx()),
            )
            drawCircle(Color(0xFFE53935), radius = s * 0.11f, center = Offset(cx, cy - s * 0.10f))
            drawCircle(Color(0xFF66BB6A), radius = s * 0.045f, center = Offset(cx + s * 0.06f, cy - s * 0.20f))
        }
    }
}

/**
 * 游戏原版同款 Q 版可可萝红印泥章：
 * - 12 瓣波浪花边外圈 + 细手绘内环（非生硬锯齿）
 * - 右上角 5 瓣樱花发饰
 * - 圆润精灵尖耳
 * - 斜扫不规则刘海（半遮左眼，右眼灵动露出）
 * - 温柔弯月笑嘴 + 腮红斜线
 */
internal fun DrawScope.drawKokkoroStamp(color: Color, alpha: Float = 1f) {
    if (alpha <= 0f) return
    val s = minOf(size.width, size.height)
    val c = Offset(size.width / 2f, size.height / 2f)
    rotate(degrees = -8f, pivot = c) {
        val a = alpha.coerceIn(0f, 1f)
        val ink = color.copy(alpha = a)
        val line = color.copy(alpha = 0.92f * a)
        val soft = color.copy(alpha = 0.42f * a)
        val stroke = s * 0.030f

        val lobes = 12
        val baseR = s * 0.39f
        val scallop = Path()
        for (i in 0 until lobes) {
            val a0 = (i.toFloat() / lobes) * 2f * PI.toFloat()
            val a1 = ((i + 0.5f) / lobes) * 2f * PI.toFloat()
            val a2 = ((i + 1f) / lobes) * 2f * PI.toFloat()
            val x0 = c.x + cos(a0) * baseR
            val y0 = c.y + sin(a0) * baseR
            val xc = c.x + cos(a1) * (baseR + s * 0.075f)
            val yc = c.y + sin(a1) * (baseR + s * 0.075f)
            val x2 = c.x + cos(a2) * baseR
            val y2 = c.y + sin(a2) * baseR
            if (i == 0) scallop.moveTo(x0, y0)
            scallop.quadraticTo(xc, yc, x2, y2)
        }
        scallop.close()
        drawPath(scallop, ink, style = Stroke(width = stroke * 1.15f, join = StrokeJoin.Round))

        drawCircle(
            color = line,
            radius = s * 0.355f,
            center = c,
            style = Stroke(width = stroke * 0.65f),
        )

        val earL = Path().apply {
            moveTo(c.x - s * 0.21f, c.y - s * 0.09f)
            quadraticTo(c.x - s * 0.36f, c.y - s * 0.20f, c.x - s * 0.34f, c.y - s * 0.29f)
            quadraticTo(c.x - s * 0.22f, c.y - s * 0.24f, c.x - s * 0.14f, c.y - s * 0.18f)
            close()
        }
        drawPath(earL, line, style = Stroke(width = stroke * 0.9f, join = StrokeJoin.Round))

        val earR = Path().apply {
            moveTo(c.x + s * 0.21f, c.y - s * 0.09f)
            quadraticTo(c.x + s * 0.36f, c.y - s * 0.20f, c.x + s * 0.34f, c.y - s * 0.29f)
            quadraticTo(c.x + s * 0.22f, c.y - s * 0.24f, c.x + s * 0.14f, c.y - s * 0.18f)
            close()
        }
        drawPath(earR, line, style = Stroke(width = stroke * 0.9f, join = StrokeJoin.Round))

        val headCenter = Offset(c.x, c.y + s * 0.035f)
        drawCircle(
            color = line,
            radius = s * 0.225f,
            center = headCenter,
            style = Stroke(width = stroke),
        )

        val bangs = Path().apply {
            moveTo(c.x - s * 0.23f, c.y + s * 0.02f)
            cubicTo(
                c.x - s * 0.25f, c.y - s * 0.16f,
                c.x - s * 0.06f, c.y - s * 0.25f,
                c.x + s * 0.14f, c.y - s * 0.20f,
            )
            cubicTo(
                c.x + s * 0.22f, c.y - s * 0.17f,
                c.x + s * 0.25f, c.y - s * 0.06f,
                c.x + s * 0.23f, c.y + s * 0.04f,
            )
            lineTo(c.x + s * 0.15f, c.y - s * 0.06f)
            lineTo(c.x + s * 0.08f, c.y - s * 0.01f)
            lineTo(c.x - s * 0.02f, c.y - s * 0.09f)
            lineTo(c.x - s * 0.11f, c.y + s * 0.06f)
            lineTo(c.x - s * 0.17f, c.y - s * 0.02f)
            close()
        }
        drawPath(bangs, ink.copy(alpha = 0.22f * a))
        drawPath(bangs, line, style = Stroke(width = stroke * 0.95f, join = StrokeJoin.Round))

        val rightEyeCenter = Offset(c.x + s * 0.105f, c.y + s * 0.045f)
        drawCircle(color = ink, radius = s * 0.036f, center = rightEyeCenter)
        drawCircle(
            color = Color.White.copy(alpha = 0.92f * a),
            radius = s * 0.013f,
            center = Offset(rightEyeCenter.x - s * 0.010f, rightEyeCenter.y - s * 0.012f),
        )
        drawArc(
            color = soft,
            startAngle = 200f,
            sweepAngle = 140f,
            useCenter = false,
            topLeft = Offset(c.x - s * 0.14f, c.y + s * 0.025f),
            size = Size(s * 0.07f, s * 0.04f),
            style = Stroke(width = stroke * 0.7f, cap = StrokeCap.Round),
        )

        drawArc(
            color = ink,
            startAngle = 20f,
            sweepAngle = 140f,
            useCenter = false,
            topLeft = Offset(c.x - s * 0.055f, c.y + s * 0.085f),
            size = Size(s * 0.11f, s * 0.08f),
            style = Stroke(width = stroke * 0.95f, cap = StrokeCap.Round),
        )

        listOf(-1f, 1f).forEach { dir ->
            val bx = c.x + dir * s * 0.145f
            val by = c.y + s * 0.115f
            drawLine(soft, Offset(bx - s * 0.02f, by + s * 0.015f), Offset(bx + s * 0.005f, by - s * 0.015f), strokeWidth = stroke * 0.65f, cap = StrokeCap.Round)
            drawLine(soft, Offset(bx + s * 0.005f, by + s * 0.015f), Offset(bx + s * 0.03f, by - s * 0.015f), strokeWidth = stroke * 0.65f, cap = StrokeCap.Round)
        }

        val fx = c.x + s * 0.25f
        val fy = c.y - s * 0.20f
        repeat(5) { i ->
            val ang = (i * 72f - 90f) * PI.toFloat() / 180f
            val px = fx + cos(ang) * s * 0.052f
            val py = fy + sin(ang) * s * 0.052f
            drawCircle(
                color = Color(0xFFFFF8E8).copy(alpha = 0.85f * a),
                radius = s * 0.038f,
                center = Offset(px, py),
            )
            drawCircle(
                color = ink,
                radius = s * 0.038f,
                center = Offset(px, py),
                style = Stroke(width = stroke * 0.8f),
            )
        }
        drawCircle(color = ink, radius = s * 0.020f, center = Offset(fx, fy))
    }
}
