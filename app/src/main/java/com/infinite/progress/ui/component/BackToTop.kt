package com.infinite.progress.ui.component

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import kotlin.math.roundToInt

/**
 * 回顶事件总线：底栏「双击当前 Tab 图标」时触发，当前页面监听后把自己的列表平滑滚到顶部。
 * 只有正在组合的页面会收到（NavHost 只组合当前页），所以不需要再区分路由。
 */
object ScrollToTopBus {
    private val _tick = mutableLongStateOf(0L)
    val tick: State<Long> get() = _tick

    fun trigger() {
        _tick.value = System.nanoTime()
    }
}

/**
 * 平滑回顶。
 *
 * 统一采用按帧时间（dt）归一化的连续速度控制：
 * - 不依赖一次性的总高度估算，避免 LazyColumn 卡片高度不均（如顶部大图卡 / 下方小行）
 *   在快到达顶部时出现「估算偏短 → 突然加速 → scrollToItem(0) 瞬跳」的问题；
 * - 距顶较远时柔和加速并限速滑行；进入第 0 项后以真实 `firstVisibleItemScrollOffset`
 *   做阻尼减速，连续平稳贴到 0，不会在末尾瞬移。
 */
private suspend fun smoothScrollToTop(state: LazyListState) {
    if (state.firstVisibleItemIndex == 0 && state.firstVisibleItemScrollOffset == 0) return

    val viewportPx = state.layoutInfo.viewportSize.height.coerceAtLeast(480).toFloat()
    val startIndex = state.firstVisibleItemIndex
    // 短列表（如「更多」页）适度柔和限速；长列表提高巡航上限以免拖太久。
    val maxSpeedPxPerSec = when {
        startIndex <= 4 -> viewportPx * 3.0f
        startIndex <= 12 -> viewportPx * 4.5f
        else -> viewportPx * 6.5f
    }

    var lastNanos = withFrameNanos { it }
    var elapsedSec = 0f
    var currentSpeed = 0f
    var guard = 0
    while ((state.firstVisibleItemIndex > 0 || state.firstVisibleItemScrollOffset > 0) && guard < 420) {
        guard++
        val nowNanos = withFrameNanos { it }
        val dt = ((nowNanos - lastNanos) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
        lastNanos = nowNanos
        elapsedSec += dt

        val remainingPx = if (state.firstVisibleItemIndex == 0) {
            state.firstVisibleItemScrollOffset.toFloat()
        } else {
            val vis = state.layoutInfo.visibleItemsInfo
            val avgPx = if (vis.isNotEmpty()) {
                vis.sumOf { it.size }.toFloat() / vis.size
            } else {
                160f
            }
            (state.firstVisibleItemIndex * avgPx + state.firstVisibleItemScrollOffset).coerceAtLeast(1f)
        }

        // 起步 90ms 内平滑提速；接近顶部时按剩余真实/估算距离柔和阻尼收尾
        val rampIn = (elapsedSec / 0.09f).coerceIn(0.18f, 1f)
        val dampedSpeed = remainingPx * 7.5f
        val targetSpeed = minOf(maxSpeedPxPerSec * rampIn, dampedSpeed)
            .coerceAtLeast(if (remainingPx > 4f) 180f else 60f)

        // 对速度做轻度低通平滑，杜绝任何帧间的速度突变
        val blend = (dt * 18f).coerceIn(0f, 1f)
        currentSpeed += (targetSpeed - currentSpeed) * blend

        val step = (currentSpeed * dt).coerceAtMost(remainingPx)
        val consumed = state.scrollBy(-step)
        if (consumed == 0f) break
        if (state.firstVisibleItemIndex == 0 && state.firstVisibleItemScrollOffset <= 2) {
            state.scrollBy(-state.firstVisibleItemScrollOffset.toFloat())
            break
        }
    }
    if (state.firstVisibleItemIndex > 0 || state.firstVisibleItemScrollOffset > 0) {
        state.scrollBy(-state.firstVisibleItemScrollOffset.toFloat())
        if (state.firstVisibleItemIndex > 0) {
            state.scrollToItem(0)
        }
    }
}

/** 页面接收「回顶」事件：双击底栏图标后把该 LazyColumn 平滑滚到顶部。 */
@Composable
fun ScrollToTopEffect(listState: LazyListState) {
    val tick by ScrollToTopBus.tick
    // 只响应「组合之后新发生」的事件：首帧若已有旧的 tick，说明是上次双击残留，
    // 此时（比如预测返回预览从中间位置复现页面）不应把列表又弹回顶部。
    var handled by remember { mutableLongStateOf(tick) }
    LaunchedEffect(tick) {
        if (tick == handled) return@LaunchedEffect
        handled = tick
        if (listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0) {
            smoothScrollToTop(listState)
        }
    }
}

/** ScrollState 版本（宽屏 verticalScroll 与 SOP / PEST·SWOT / 4P 面板）。 */
@Composable
fun ScrollToTopEffect(scrollState: ScrollState) {
    val tick by ScrollToTopBus.tick
    var handled by remember { mutableLongStateOf(tick) }
    LaunchedEffect(tick) {
        if (tick == handled) return@LaunchedEffect
        handled = tick
        if (scrollState.value > 0) {
            val durationMs = (260f + (scrollState.value / 1800f) * 160f).roundToInt().coerceIn(260, 420)
            scrollState.animateScrollTo(0, tween(durationMillis = durationMs, easing = FastOutSlowInEasing))
        }
    }
}
