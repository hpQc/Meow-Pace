@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
)

package com.infinite.progress.ui.component

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.infinite.progress.ui.theme.LocalMotionEnabled
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * 通用「容器变换」浮层（Container Transform）：从触发控件 [origin] 的屏幕位置平滑展开成大卡片，
 * 退出时反向收缩回原位，并支持 Android 预测式返回（侧滑时卡片跟手缩放/位移预览）。
 *
 * 这是从原 [TaskDetailOverlay] 抽离出的可复用容器：任务详情、番茄钟「专注记录 / 专注统计」等
 * 详情类浮层都复用它，从而拥有一致的展开/缩回与预测返回手感。
 *
 * @param origin 触发控件的 bounds（root 坐标系）。宽高过小/为零时退化为屏幕中心展开。
 * @param onDismiss 完全收起后回调（宿主据此关闭浮层）。
 * @param content 卡片正文。参数 `maxHeight` 为可用高度上限，`close` 触发带收起动画的关闭。
 */
@Composable
fun ContainerTransformOverlay(
    origin: Rect,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    maxCardWidth: Dp = 520.dp,
    startCornerRadius: Dp = 16.dp,
    endCornerRadius: Dp = 28.dp,
    content: @Composable (maxHeight: Dp, close: () -> Unit) -> Unit,
) {
    val motion = LocalMotionEnabled.current
    val scope = rememberCoroutineScope()
    // 0 = 完全贴回原控件（收起），1 = 完全展开成浮层卡片。
    val progress = remember { Animatable(0f) }
    // overlay 自身在 root 坐标系的位置：调用方传进来的 origin 是 boundsInRoot()（窗口根坐标），
    // 而内部 layout() 的坐标是相对 overlay 父容器（本 BoxWithConstraints）的，必须减去这个偏移，
    // 否则挂在 Scaffold / TopAppBar / 带 padding 容器里的浮层展开起点会整体偏移。
    var overlayPosition by remember { mutableStateOf(Offset.Zero) }
    var overlayPositioned by remember { mutableStateOf(false) }

    // 等拿到 overlay 的 root 位置后再开始展开，避免第一帧用错坐标系。
    LaunchedEffect(overlayPositioned) {
        if (overlayPositioned) {
            progress.animateTo(1f, tween(durationMillis = if (motion) 320 else 0, easing = FastOutSlowInEasing))
        }
    }

    fun closeAnimated() {
        scope.launch {
            progress.animateTo(0f, tween(durationMillis = if (motion) 240 else 0, easing = FastOutSlowInEasing))
            onDismiss()
        }
    }

    // 预测式返回：跟手把 progress 从 1 拉到 0；松手确认后再补到 0 并收掉；取消则回弹到 1。
    PredictiveBackHandler(enabled = true) { backEvents ->
        try {
            backEvents.collect { event ->
                val target = (1f - event.progress).coerceIn(0f, 1f)
                progress.snapTo(target)
            }
            progress.animateTo(0f, tween(durationMillis = if (motion) 160 else 0))
            onDismiss()
        } catch (c: CancellationException) {
            progress.animateTo(1f, tween(durationMillis = if (motion) 200 else 0, easing = FastOutSlowInEasing))
            throw c
        }
    }

    BoxWithConstraints(
        modifier
            .fillMaxSize()
            .onGloballyPositioned {
                overlayPosition = it.positionInRoot()
                overlayPositioned = true
            },
    ) {
        val density = LocalDensity.current
        val hPadPx = with(density) { 20.dp.toPx() }
        val rootW = with(density) { maxWidth.toPx() }
        val rootH = with(density) { maxHeight.toPx() }
        // 把窗口根坐标的 origin 换算到本 overlay 的局部坐标系。
        val localOrigin = remember(origin, overlayPosition) {
            Rect(
                left = origin.left - overlayPosition.x,
                top = origin.top - overlayPosition.y,
                right = origin.right - overlayPosition.x,
                bottom = origin.bottom - overlayPosition.y,
            )
        }
        val cardWpx = minOf(rootW - hPadPx * 2f, with(density) { maxCardWidth.toPx() }).coerceAtLeast(1f)
        val maxCardHeightPx = (rootH - with(density) { 112.dp.toPx() }).coerceAtLeast(1f)
        val maxCardHeight = with(density) { maxCardHeightPx.toDp() }

        // 半透明遮罩：点击空白处收起；透明度随展开进度渐变，避免突兀的纯黑闪屏。
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.34f * progress.value))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                ) { closeAnimated() },
        )

        // 正文透明度：progress < 0.35 时柔和淡入/淡出，避免小窗口里露出一截被裁切的文字。
        val contentAlpha = { ((progress.value - 0.12f) / 0.23f).coerceIn(0f, 1f) }

        // 场景层：负责把「容器窗口」摆到 origin.center → 屏幕居中的插值位置上。
        Layout(
            modifier = Modifier.fillMaxSize(),
            content = {
                TransformWindow(
                    progress = { progress.value },
                    origin = localOrigin,
                    cardWpx = cardWpx,
                    maxCardHeightPx = maxCardHeightPx,
                    startCornerRadius = startCornerRadius,
                    endCornerRadius = endCornerRadius,
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .graphicsLayer { alpha = contentAlpha() },
                    ) {
                        content(maxCardHeight, { closeAnimated() })
                    }
                }
            },
        ) { measurables, constraints ->
            val child = measurables.first().measure(
                Constraints(maxWidth = constraints.maxWidth, maxHeight = constraints.maxHeight),
            )
            val t = progress.value
            val hasOrigin = localOrigin.width > 1f && localOrigin.height > 1f
            val startCx = if (hasOrigin) localOrigin.center.x else rootW / 2f
            val startCy = if (hasOrigin) localOrigin.center.y else rootH / 2f
            val cx = lerpF(startCx, rootW / 2f, t)
            val cy = lerpF(startCy, rootH / 2f, t)
            val x = (cx - child.width / 2f).roundToInt()
            val y = (cy - child.height / 2f).roundToInt()
            layout(constraints.maxWidth, constraints.maxHeight) {
                child.placeRelative(x, y)
            }
        }
    }
}

/**
 * 真正的 Gmail 式容器变换（Container Transform）：不做整卡纵向 scaleY 压扁。
 *
 * 正文始终按最终自适应尺寸（cardW × cardH）正常排版，本布局只负责一块「可视窗口」：
 *  - 窗口宽高从 origin.width × origin.height 平滑插值到 cardW × cardH；
 *  - 圆角从 [startCornerRadius] 插值到 [endCornerRadius]（在 graphicsLayer 里按 progress 计算并裁剪）；
 *  - 窗口内的正文按原尺寸居中摆放，超出的部分被窗口 clip 裁掉。
 */
@Composable
private fun TransformWindow(
    progress: () -> Float,
    origin: Rect,
    cardWpx: Float,
    maxCardHeightPx: Float,
    startCornerRadius: Dp,
    endCornerRadius: Dp,
    content: @Composable () -> Unit,
) {
    val bg = MaterialTheme.colorScheme.surfaceContainerHigh
    Layout(
        content = { content() },
        modifier = Modifier
            // 吃掉卡片内的空白点击，避免落到下层遮罩导致误关；卡片内的按钮仍会优先响应。
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) {}
            .graphicsLayer {
                clip = true
                val t = progress()
                val start = startCornerRadius.value
                val end = endCornerRadius.value
                val radiusPx = (start + (end - start) * t) * density
                shape = RoundedCornerShape(radiusPx)
                val edgeFade = (t / 0.18f).coerceIn(0f, 1f)
                alpha = edgeFade
                shadowElevation = 12.dp.toPx() * t * edgeFade
            }
            .drawBehind { drawRect(bg) },
    ) { measurables, constraints ->
        val placeable = measurables.first().measure(
            Constraints(
                minWidth = cardWpx.roundToInt(),
                maxWidth = cardWpx.roundToInt(),
                minHeight = 0,
                maxHeight = maxCardHeightPx.roundToInt().coerceAtLeast(1),
            ),
        )
        val cardW = placeable.width
        val cardH = placeable.height
        val t = progress()
        val hasOrigin = origin.width > 1f && origin.height > 1f
        val startW = if (hasOrigin) origin.width.coerceIn(1f, cardW.toFloat()) else cardW * 0.6f
        val startH = if (hasOrigin) origin.height.coerceIn(1f, cardH.toFloat()) else cardH * 0.35f
        val w = lerpF(startW, cardW.toFloat(), t).coerceAtLeast(1f)
        val h = lerpF(startH, cardH.toFloat(), t).coerceAtLeast(1f)
        val winW = w.roundToInt().coerceAtLeast(1)
        val winH = h.roundToInt().coerceAtLeast(1)
        val contentX = ((winW - cardW) / 2f).roundToInt()
        val contentY = ((winH - cardH) / 2f).roundToInt()
        layout(winW, winH) {
            placeable.place(contentX, contentY)
        }
    }
}

/** 线性插值：容器窗口宽高/位置从 origin 平滑过渡到最终卡片。 */
private fun lerpF(start: Float, stop: Float, fraction: Float): Float =
    start + (stop - start) * fraction.coerceIn(0f, 1f)
