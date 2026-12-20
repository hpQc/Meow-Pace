package com.infinite.progress.ui.component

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
 * 为什么不用 [LazyListState.animateScrollToItem]：它在超长列表里会「先顿一下、再继续往上」，
 * 且总时长随距离线性增长（几百个 item 时非常久）。这里改成按帧匀速 scrollBy：
 * 每帧上滚约 1/10 视口高度，起步就有速度、连续不断，接近顶部再收尾；极端长列表兜底瞬跳。
 */
private suspend fun smoothScrollToTop(state: LazyListState) {
    if (state.firstVisibleItemIndex == 0 && state.firstVisibleItemScrollOffset == 0) return
    var guard = 0
    while ((state.firstVisibleItemIndex > 0 || state.firstVisibleItemScrollOffset > 0) && guard < 360) {
        guard++
        val viewport = state.layoutInfo.viewportSize.height
        val step = (viewport * 0.045f).coerceAtLeast(18f)
        val consumed = state.scrollBy(-step)
        if (consumed == 0f) break
        withFrameNanos { }
    }
    if (state.firstVisibleItemIndex > 0 || state.firstVisibleItemScrollOffset > 0) {
        state.scrollToItem(0)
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

/** ScrollState 版本（宽屏 verticalScroll 布局）。 */
@Composable
fun ScrollToTopEffect(scrollState: ScrollState) {
    val tick by ScrollToTopBus.tick
    var handled by remember { mutableLongStateOf(tick) }
    LaunchedEffect(tick) {
        if (tick == handled) return@LaunchedEffect
        handled = tick
        if (scrollState.value > 0) {
            scrollState.animateScrollTo(0)
        }
    }
}
