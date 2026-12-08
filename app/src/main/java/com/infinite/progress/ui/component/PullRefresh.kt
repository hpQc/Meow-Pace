package com.infinite.progress.ui.component

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/**
 * 首页下拉刷新（自绘，替代会偶发"卡住不回缩"的 Material PullToRefresh）：
 * - 顶部下拉时整页跟随手指下移一点并出现转圈（有回弹手感）；
 * - 松手：超过阈值触发刷新，否则立刻弹回；
 * - 刷新结束由 `refreshing` 驱动一定弹回 0，不会停在半空；
 * - 只消费列表消费不完的顶部越界量，不会把整页拉变形。
 */
@Composable
fun PullRefreshContainer(
    refreshing: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    val trigger = with(density) { 64.dp.toPx() }
    val maxPull = with(density) { 120.dp.toPx() }
    var pull by remember { mutableFloatStateOf(0f) }

    suspend fun animatePull(target: Float) {
        animate(initialValue = pull, targetValue = target, animationSpec = tween(220)) { v, _ ->
            pull = v
        }
    }

    // 刷新中停在触发位显示转圈；刷新结束一定弹回 0
    LaunchedEffect(refreshing) {
        if (refreshing) animatePull(trigger) else animatePull(0f)
    }

    // 兜底：松手若不带惯性（onPreFling 可能不触发），pull 会卡在中间 → 表现为一直转圈/不回退。
    // 位移停止变化 ~380ms 视为松手：过阈值就刷新，否则弹回。
    LaunchedEffect(pull, refreshing) {
        if (refreshing || pull <= 0f) return@LaunchedEffect
        delay(380)
        if (!refreshing && pull > 0f) {
            if (pull >= trigger) onRefresh() else animatePull(0f)
        }
    }

    val connection = remember(refreshing) {
        object : NestedScrollConnection {
            // 反向（手指往上）时先把拉出来的位移收回去，不影响列表正常滚动
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (available.y < 0f && pull > 0f) {
                    val target = (pull + available.y).coerceAtLeast(0f)
                    val consumed = pull - target
                    pull = target
                    return Offset(0f, -consumed)
                }
                return Offset.Zero
            }

            // available 是列表消费不完的越界量；顶部继续下拉时累加位移并吃掉（避免系统过度滚动拉伸整页）
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (!refreshing && available.y > 0f) {
                    pull = (pull + available.y * 0.5f).coerceAtMost(maxPull)
                    return Offset(0f, available.y)
                }
                return Offset.Zero
            }

            // 松手：到位就刷新，否则弹回原位
            override suspend fun onPreFling(available: Velocity): Velocity {
                if (!refreshing && pull > 0f) {
                    if (pull >= trigger) onRefresh() else animatePull(0f)
                }
                return Velocity.Zero
            }
        }
    }

    // clipToBounds：下拉把内容整体下移时，裁到本容器内（容器在底栏之上），避免内容盖住下面的底栏。
    Box(modifier.nestedScroll(connection).clipToBounds()) {
        Box(Modifier.fillMaxSize().graphicsLayer { translationY = pull }) {
            content()
        }
        if (pull > 0f) {
            CircularProgressIndicator(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 10.dp)
                    .size(22.dp)
                    .graphicsLayer { alpha = (pull / trigger).coerceIn(0f, 1f) },
                strokeWidth = 2.dp,
            )
        }
    }
}
