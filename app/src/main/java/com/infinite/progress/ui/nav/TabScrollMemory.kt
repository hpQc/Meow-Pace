package com.infinite.progress.ui.nav

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow

/**
 * 预测返回 A1 预览专用标记：为 true 时，主 Tab 用「上次记住的滚动位置」新建滚动状态，
 * 使预览落在真实返回的同一个位置，而不是从顶部开始。
 * 只在 AppNavHost 的预览层（TabContent）里提供 true，真实页面仍是 false。
 */
val LocalScrollPreview = compositionLocalOf { false }

/**
 * 按路由记住主 Tab 的滚动位置：真实页滚动时持续写入，预测返回预览据此复原。
 * 只存纯数据（index/offset），预览端新建独立实例，绝不与真实列表共用同一个 LazyListState，
 * 避免两者同时挂载（提交后 A1 会多留 ~200ms）时冲突。
 */
object TabScrollMemory {
    private val lazyPositions = HashMap<String, Pair<Int, Int>>()
    private val verticalPositions = HashMap<String, Int>()

    fun lazyPosition(route: String): Pair<Int, Int> = lazyPositions[route] ?: (0 to 0)
    fun verticalPosition(route: String): Int = verticalPositions[route] ?: 0

    fun rememberLazy(route: String, index: Int, offset: Int) {
        lazyPositions[route] = index to offset
    }

    fun rememberVertical(route: String, value: Int) {
        verticalPositions[route] = value
    }
}

/**
 * 主 Tab 的 LazyListState：
 * - 预览：按记住的位置新建一个（不同实例），让预览反映真实滚动位置；
 * - 真实页：正常 remember，并把滚动位置写进 [TabScrollMemory]。
 */
@Composable
fun rememberTabLazyState(route: String): LazyListState {
    if (LocalScrollPreview.current) {
        val (index, offset) = TabScrollMemory.lazyPosition(route)
        return remember(route) { LazyListState(index, offset) }
    }
    val state = rememberLazyListState()
    LaunchedEffect(state, route) {
        snapshotFlow { state.firstVisibleItemIndex to state.firstVisibleItemScrollOffset }
            .collect { (index, offset) -> TabScrollMemory.rememberLazy(route, index, offset) }
    }
    return state
}

/** ScrollState 版本（宽屏 verticalScroll 布局）。 */
@Composable
fun rememberTabScrollState(route: String): ScrollState {
    if (LocalScrollPreview.current) {
        val value = TabScrollMemory.verticalPosition(route)
        return remember(route) { ScrollState(value) }
    }
    val state = remember(route) { ScrollState(TabScrollMemory.verticalPosition(route)) }
    LaunchedEffect(state, route) {
        snapshotFlow { state.value }.collect { TabScrollMemory.rememberVertical(route, it) }
    }
    return state
}
