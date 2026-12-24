package com.infinite.progress.ui.screen.practice

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.infinite.progress.ui.component.ContainerTransformOverlay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 练习页统计浮层的全局请求总线（节拍器「统计与练习热力图」/ 运动「运动统计与热力图」）。
 *
 * 与 [com.infinite.progress.ui.component.TaskDetailOverlayBus] 同构：页面里点顶栏的 Calendar 图标时，
 * 把「按钮在 root 中的 bounds」和要展示的浮层内容投进来，由 AppRoot 顶层的 [PracticeStatsOverlayHost]
 * 用 [ContainerTransformOverlay] 渲染。
 *
 * 之前统计浮层挂在 PracticeScreen 的页面内部，层级低于底栏：半透明遮罩盖不住 FloatingCapsuleBar，
 * 误触底栏就会直接切页。提到 AppRoot 的顶层 Box 后，遮罩覆盖整个窗口（含底栏与状态栏附近），
 * 任意位置的点击都只会收起浮层，绝不会穿透切页。
 */
object PracticeStatsOverlayBus {
    data class Request(
        val origin: Rect,
        val content: @Composable (maxHeight: Dp, close: () -> Unit) -> Unit,
    )

    private val _request = MutableStateFlow<Request?>(null)
    val request: StateFlow<Request?> = _request.asStateFlow()

    fun open(origin: Rect, content: @Composable (maxHeight: Dp, close: () -> Unit) -> Unit) {
        _request.value = Request(origin, content)
    }

    /** 立即清除当前浮层（不播收起动画）：页面离开组合时的兜底，避免持有过期页面状态。 */
    fun dismiss() {
        _request.value = null
    }
}

/** 顶层宿主：挂在 AppRoot 最外层 Box（AppNavHost 之后、底栏之上），订阅总线渲染统计浮层。 */
@Composable
fun PracticeStatsOverlayHost() {
    val request by PracticeStatsOverlayBus.request.collectAsStateWithLifecycle()
    val req = request ?: return
    ContainerTransformOverlay(
        origin = req.origin,
        onDismiss = { PracticeStatsOverlayBus.dismiss() },
    ) { maxHeight, close ->
        req.content(maxHeight, close)
    }
}
