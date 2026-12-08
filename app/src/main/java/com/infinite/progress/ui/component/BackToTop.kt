package com.infinite.progress.ui.component

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue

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
            listState.animateScrollToItem(0)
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
