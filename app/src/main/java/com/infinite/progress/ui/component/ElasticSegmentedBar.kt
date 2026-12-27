package com.infinite.progress.ui.component

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.infinite.progress.ui.theme.LocalMotionEnabled

/**
 * 橡皮筋（弹性延迟跟随）分段选择条：选中态的背景胶囊不是瞬移，而是「一端先跑、另一端追上」的滑块。
 *
 * 实现要点：用 [BoxWithConstraints] 量出每格宽度，滑块的左右边界分别由两个 [animateDpAsState] 驱动——
 * 向右滑时右边用更快的 [Spring.StiffnessMedium]、左边用更慢带阻尼的 [Spring.StiffnessLow]，
 * 向左滑则反过来，于是滑块会先被拉长再回弹缩回，像橡皮筋一样丝滑。
 *
 * - [selectedIndex] 传 null 表示「当前选中项不在预设里」（如手选了自定义日期）：滑块淡出隐藏，避免误标。
 * - [LocalMotionEnabled] 关闭时全部用 `snap()`，瞬时切换，和全 App 无障碍/省电偏好一致。
 */
@Composable
fun ElasticSegmentedBar(
    labels: List<String>,
    selectedIndex: Int?,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    itemHeight: Dp = 36.dp,
    spacing: Dp = 6.dp,
    selectedContainerColor: Color = MaterialTheme.colorScheme.primaryContainer,
    selectedBorderColor: Color = MaterialTheme.colorScheme.primary,
    selectedContentColor: Color = MaterialTheme.colorScheme.onPrimaryContainer,
    unselectedContentColor: Color = MaterialTheme.colorScheme.onSurface,
    itemDescription: ((Int) -> String?)? = null,
) {
    if (labels.isEmpty()) return
    val motion = LocalMotionEnabled.current
    val shape = RoundedCornerShape(50)

    BoxWithConstraints(modifier.fillMaxWidth()) {
        val cellWidth = (maxWidth - spacing * (labels.size - 1)) / labels.size
        val validIndex = selectedIndex?.takeIf { it in labels.indices }

        // 记住最近一次有效的选中下标：选中项落到预设之外（null）时滑块原地淡出，不回弹到第 0 格。
        var lastValid by remember { mutableStateOf(validIndex ?: 0) }
        if (validIndex != null && validIndex != lastValid) lastValid = validIndex
        val activeIndex = validIndex ?: lastValid

        // 方向只在选中项真的变化时更新，避免动画途中因为重组把快慢 spring 对调。
        var direction by remember { mutableStateOf(1) }
        var prevActive by remember { mutableStateOf(activeIndex) }
        if (activeIndex != prevActive) {
            direction = if (activeIndex > prevActive) 1 else -1
            prevActive = activeIndex
        }
        val movingRight = direction >= 0

        val targetLeading = cellWidth * activeIndex + spacing * activeIndex
        val targetTrailing = targetLeading + cellWidth

        val fastSpec: AnimationSpec<Dp> =
            spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessMedium)
        val slowSpec: AnimationSpec<Dp> =
            spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessLow)
        val leadingSpec: AnimationSpec<Dp> = when {
            !motion -> snap()
            movingRight -> slowSpec
            else -> fastSpec
        }
        val trailingSpec: AnimationSpec<Dp> = when {
            !motion -> snap()
            movingRight -> fastSpec
            else -> slowSpec
        }
        val leading by animateDpAsState(
            targetValue = targetLeading,
            animationSpec = leadingSpec,
            label = "elasticLeading",
        )
        val trailing by animateDpAsState(
            targetValue = targetTrailing,
            animationSpec = trailingSpec,
            label = "elasticTrailing",
        )
        val sliderAlpha by animateFloatAsState(
            targetValue = if (validIndex != null) 1f else 0f,
            animationSpec = if (motion) tween(180) else snap(),
            label = "elasticSliderAlpha",
        )
        val pillContainer by animateColorAsState(
            targetValue = selectedContainerColor,
            animationSpec = if (motion) tween(220) else snap(),
            label = "elasticContainer",
        )
        val pillBorder by animateColorAsState(
            targetValue = selectedBorderColor,
            animationSpec = if (motion) tween(220) else snap(),
            label = "elasticBorder",
        )

        Box(Modifier.fillMaxWidth().height(itemHeight)) {
            // 滑块（画在文字下层）：左右边界独立求值 → 拉伸 / 回弹的橡皮筋观感。
            Box(
                Modifier
                    .offset(x = leading)
                    .width((trailing - leading).coerceAtLeast(0.dp))
                    .height(itemHeight)
                    .graphicsLayer { alpha = sliderAlpha }
                    .clip(shape)
                    .background(pillContainer)
                    .border(1.dp, pillBorder, shape),
            )
            Row(
                Modifier.fillMaxWidth().height(itemHeight),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                labels.forEachIndexed { index, label ->
                    val selected = validIndex == index
                    Box(
                        Modifier
                            .weight(1f)
                            .height(itemHeight)
                            .clip(shape)
                            .clickable(role = Role.Button) { onSelect(index) }
                            .then(
                                if (itemDescription != null) {
                                    Modifier.semantics { contentDescription = itemDescription(index) ?: label }
                                } else {
                                    Modifier
                                },
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelLarge,
                            color = if (selected) selectedContentColor else unselectedContentColor,
                            maxLines = 1,
                            softWrap = false,
                            textAlign = TextAlign.Center,
                        )
                    }
                    if (index != labels.lastIndex) Spacer(Modifier.width(spacing))
                }
            }
        }
    }
}
