package com.infinite.progress.ui.component

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.infinite.progress.ui.icons.AppIcons
import kotlinx.coroutines.launch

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
    LaunchedEffect(tick) {
        if (tick != 0L && (listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0)) {
            listState.animateScrollToItem(0)
        }
    }
}

/** ScrollState 版本（宽屏 verticalScroll 布局）。 */
@Composable
fun ScrollToTopEffect(scrollState: ScrollState) {
    val tick by ScrollToTopBus.tick
    LaunchedEffect(tick) {
        if (tick != 0L && scrollState.value > 0) {
            scrollState.animateScrollTo(0)
        }
    }
}

/**
 * 「一键回到顶部」浮钮：向下滚过一段距离才淡入；点它**平滑动画回到顶部**，到顶后消失。
 * 调用方用 Modifier.align(Alignment.BottomEnd) 摆位；颜色跟随主题。
 *
 * 出现阈值保持原样（滚过 600px 或非首项才淡入）；滚动过程中保持可见（goingTop），
 * 避免"按钮先消失、页面又继续滚"。
 */
@Composable
fun BackToTopButton(
    listState: LazyListState,
    modifier: Modifier = Modifier,
) {
    val scrolledEnough by remember {
        derivedStateOf {
            listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 600
        }
    }
    var goingTop by remember { mutableStateOf(false) }
    val visible = goingTop || scrolledEnough
    val scope = rememberCoroutineScope()
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(180)) + scaleIn(tween(180), initialScale = 0.7f),
        exit = fadeOut(tween(120)) + scaleOut(tween(120), targetScale = 0.7f),
        modifier = modifier,
    ) {
        FloatingActionButton(
            onClick = {
                goingTop = true
                scope.launch {
                    listState.animateScrollToItem(0)
                    goingTop = false
                }
            },
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        ) {
            Icon(AppIcons.ArrowUp, contentDescription = "回到顶部")
        }
    }
}
