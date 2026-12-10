package com.infinite.progress.ui.nav

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.infinite.progress.ui.icons.AppIcons
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/**
 * 底部悬浮胶囊（02 §2）：非接触底边、独立 28dp 大圆角、Q 弹指示器、右侧独立添加键。
 */
@Composable
fun FloatingCapsuleBar(
    selected: NavItem,
    onSelect: (NavItem) -> Unit,
    onAdd: () -> Unit,
    motionEnabled: Boolean,
    /** 再次点击「当前已选中」的 Tab 时回调（用于双击回顶）。 */
    onReselect: (NavItem) -> Unit = {},
    /** 是否绘制阴影。预测返回的「预览底栏」不画阴影，避免和真实底栏的阴影叠在一起抽动。 */
    withShadow: Boolean = true,
) {
    val items = NavItem.entries
    val barShape = RoundedCornerShape(28.dp)
    // 颜色提到外面一次取好：底栏在 Tab 间常驻，不该随内部状态反复取色造成闪动
    val barColor = MaterialTheme.colorScheme.surfaceContainer
    val addKeyColor = MaterialTheme.colorScheme.primaryContainer

    Box(
        Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                Modifier
                    .weight(1f)
                    .shadow(elevation = if (withShadow) 12.dp else 0.dp, shape = barShape, clip = false)
                    .background(barColor, barShape)
                    // 关键：把指示器裁进胶囊内，弹簧过冲时不会"超出"到胶囊外面
                    .clip(barShape)
                    .padding(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                NavPillGroup(selected, items, onSelect, motionEnabled, onReselect)
            }
            Surface(
                shape = RoundedCornerShape(50),
                color = addKeyColor,
                shadowElevation = if (withShadow) 12.dp else 0.dp,
            ) {
                FilledIconButton(onClick = onAdd, modifier = Modifier.size(52.dp)) {
                    Icon(AppIcons.Message, contentDescription = "GitHub 留言板")
                }
            }
        }
    }
}

@Composable
private fun NavPillGroup(
    selected: NavItem,
    items: List<NavItem>,
    onSelect: (NavItem) -> Unit,
    motionEnabled: Boolean,
    onReselect: (NavItem) -> Unit,
) {
    val index = remember { Animatable(items.indexOf(selected).toFloat()) }
    LaunchedEffect(selected) {
        val target = items.indexOf(selected).toFloat()
        if (motionEnabled) {
            // 先等页面转场起势，指示器再弹到位，避免瞬切生硬
            delay(90)
            index.animateTo(
                targetValue = target,
                animationSpec = spring(
                    // 原来 MediumBouncy 过冲太大，像水一样冲出边界；改 LowBouncy + 更高刚度
                    dampingRatio = Spring.DampingRatioLowBouncy,
                    stiffness = Spring.StiffnessMedium,
                ),
            )
        } else {
            index.snapTo(target)
        }
    }
    val selectedTint = MaterialTheme.colorScheme.onSecondaryContainer
    val unselectedTint = MaterialTheme.colorScheme.onSurfaceVariant
    val pillColor = MaterialTheme.colorScheme.secondaryContainer

    BoxWithConstraints(Modifier.fillMaxWidth().height(56.dp)) {
        val seg = maxWidth / items.size
        Box(
            Modifier
                .width(seg)
                .height(56.dp)
                .offset { IntOffset((seg * index.value).roundToPx(), 0) }
                .padding(4.dp)
                .background(pillColor, RoundedCornerShape(22.dp)),
        )
        Row(Modifier.fillMaxWidth()) {
            items.forEach { item ->
                NavTab(
                    modifier = Modifier.weight(1f),
                    item = item,
                    sel = item == selected,
                    onClick = { if (item != selected) onSelect(item) else onReselect(item) },
                    selectedTint = selectedTint,
                    unselectedTint = unselectedTint,
                    motionEnabled = motionEnabled,
                )
            }
        }
    }
}

/**
 * 单个 Tab：去掉默认水波纹（深色底上会显示成一圈白框），
 * 按不同图标使用不同按压反馈（弹跳/摇摆/倾斜/气泡），避免全都一个抖动。
 *
 * 着色用每个图标自己的 animateColorAsState：
 * 之前用一个共享的 tintProgress 做交叉淡入，点击瞬间 progress=0 时
 * "未选中"分支取的是 selectedTint，导致所有图标先亮一下再暗下去。
 */
@Composable
private fun RowScope.NavTab(
    modifier: Modifier,
    item: NavItem,
    sel: Boolean,
    onClick: () -> Unit,
    selectedTint: androidx.compose.ui.graphics.Color,
    unselectedTint: androidx.compose.ui.graphics.Color,
    motionEnabled: Boolean,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()

    val targetScale: Float
    val targetRot: Float
    val targetOffsetY: Float
    when (item.pressEffect) {
        PressEffect.Bounce -> { targetScale = 1f; targetRot = 0f; targetOffsetY = -5f }
        PressEffect.Swing -> { targetScale = 1f; targetRot = -16f; targetOffsetY = 0f }
        PressEffect.Tilt -> { targetScale = 0.94f; targetRot = 14f; targetOffsetY = 0f }
        PressEffect.Pop -> { targetScale = 0.78f; targetRot = 0f; targetOffsetY = 0f }
    }
    // 关闭动效时不给任何形变：按压只变颜色，避免"关了还在抖"
    val active = pressed && motionEnabled

    val scale by animateFloatAsState(
        targetValue = if (active) targetScale else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessHigh),
        label = "navScale",
    )
    val rotation by animateFloatAsState(
        targetValue = if (active) targetRot else 0f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "navRotation",
    )
    val offsetY by animateFloatAsState(
        targetValue = if (active) targetOffsetY else 0f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "navOffset",
    )
    // 每个图标独立过渡自己的颜色，互不影响
    val tint by animateColorAsState(
        targetValue = if (sel) selectedTint else unselectedTint,
        animationSpec = tween(durationMillis = if (motionEnabled) 180 else 0),
        label = "navTint",
    )

    Box(
        modifier
            .fillMaxHeight()
            .selectable(
                selected = sel,
                onClick = onClick,
                role = Role.Tab,
                interactionSource = interaction,
                indication = null, // 关掉白框水波纹
            )
            .semantics { contentDescription = item.label },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = item.icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.graphicsLayer {
                scaleX = scale
                scaleY = scale
                rotationZ = rotation
                translationY = offsetY
            },
        )
    }
}
