package com.infinite.progress.ui.component

import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.infinite.progress.ui.icons.AppIcons
import kotlin.math.roundToInt

/**
 * 任务排序（参考设置里「首页模块」的拖动）：
 * - 整行长按后拖动，左侧手柄只作视觉提示；
 * - 不等高行按真实高度累加算目标位；
 * - 首/末边界把位移钳住，避免方向反转时“鬼畜”。
 */
@Composable
fun <T> ReorderableColumn(
    items: List<T>,
    keyOf: (T) -> String,
    onOrderChange: (List<String>) -> Unit,
    modifier: Modifier = Modifier,
    spacing: Dp = 8.dp,
    itemContent: @Composable (T) -> Unit,
) {
    val keys = items.map(keyOf)
    val byKey = items.associateBy(keyOf)
    var order by remember(keys) { mutableStateOf(keys) }
    val orderRef = rememberUpdatedState(order)
    var draggingKey by remember { mutableStateOf<String?>(null) }
    var dragOffset by remember { mutableFloatStateOf(0f) }
    var dragHeight by remember { mutableFloatStateOf(0f) }
    var startOrder by remember { mutableStateOf(emptyList<String>()) }
    var startTop by remember { mutableFloatStateOf(0f) }
    var totalDrag by remember { mutableFloatStateOf(0f) }
    val heights = remember { mutableStateMapOf<String, Float>() }

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(spacing)) {
        order.forEach { k ->
            val item = byKey[k] ?: return@forEach
            key(k) {
                val isDragging = draggingKey == k
                Row(
                    Modifier
                        .fillMaxWidth()
                        .zIndex(if (isDragging) 1f else 0f)
                        .graphicsLayer { translationY = if (isDragging) dragOffset else 0f }
                        .onSizeChanged { heights[k] = it.height.toFloat() }
                        .semantics { contentDescription = "任务，长按拖动排序" }
                        .pointerInput(k) {
                            var workOrder: List<String> = emptyList()
                            detectDragGesturesAfterLongPress(
                                onDragStart = {
                                    draggingKey = k
                                    dragOffset = 0f
                                    totalDrag = 0f
                                    workOrder = orderRef.value
                                    startOrder = workOrder
                                    val idx = startOrder.indexOf(k)
                                    startTop = startOrder.take(idx).sumOf { (heights[it] ?: 0f).toDouble() }.toFloat()
                                    dragHeight = heights[k] ?: 0f
                                },
                                onDrag = { change, amount ->
                                    change.consume()
                                    totalDrag += amount.y
                                    if (dragHeight <= 0f || startOrder.isEmpty()) {
                                        return@detectDragGesturesAfterLongPress
                                    }
                                    val listH = startOrder.sumOf { (heights[it] ?: 0f).toDouble() }.toFloat()
                                    // 以“按下时的快照 + 累计位移”算目标索引，绝不依赖当前重排后的索引，
                                    // 避免布局变化反过来影响判定造成上下循环。
                                    val centerY = startTop + dragHeight / 2f + totalDrag
                                    var acc = 0f
                                    var target = startOrder.lastIndex
                                    for (i in startOrder.indices) {
                                        val h = heights[startOrder[i]] ?: 0f
                                        if (h <= 0f) continue
                                        if (centerY < acc + h) {
                                            target = i
                                            break
                                        }
                                        acc += h
                                    }
                                    val startIdx = startOrder.indexOf(k)
                                    val targetTop = startOrder.take(target)
                                        .sumOf { (heights[it] ?: 0f).toDouble() }.toFloat()
                                    workOrder = startOrder.toMutableList().apply {
                                        add(target, removeAt(startIdx))
                                    }
                                    // 拖动过程中不重排列表，只让被拖行浮动，避免布局反复重排导致抽搐
                                    val maxOffset = (listH - startTop - dragHeight).coerceAtLeast(0f)
                                    dragOffset = totalDrag.coerceIn(-startTop, maxOffset)
                                },
                                onDragEnd = {
                                    draggingKey = null
                                    dragOffset = 0f
                                    if (workOrder.isNotEmpty()) {
                                        order = workOrder
                                        onOrderChange(workOrder)
                                    }
                                    workOrder = emptyList()
                                },
                                onDragCancel = {
                                    draggingKey = null
                                    dragOffset = 0f
                                    workOrder = emptyList()
                                },
                            )
                        },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.weight(1f)) { itemContent(item) }
                }
            }
        }
    }
}
