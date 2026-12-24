package com.infinite.progress.ui.component

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.infinite.progress.ui.icons.AppIcons
import com.infinite.progress.ui.theme.LocalMotionEnabled

private data class OnboardingStep(
    val title: String,
    val description: String,
    val highlight: String? = null,
)

private val OnboardingSteps: List<OnboardingStep> = listOf(
    OnboardingStep(
        title = "欢迎来到喵步同行",
        description = "把「任务打卡、练习、番茄钟、习惯统计」合在一起的清爽工具，每天进步一点点。",
    ),
    OnboardingStep(
        title = "首页与打卡",
        description = "今日待办一目了然：点一下卡片即可完成，长按卡片或点「更多」还有更多操作。",
        highlight = "演示模式不会改动你的真实任务",
    ),
    OnboardingStep(
        title = "练习页单手切换",
        description = "底部右下角的球形 FAB 按钮，在「节拍器 / 运动打卡」之间一键切换；右上角的日历图标可以看居中统计与热力图。",
    ),
    OnboardingStep(
        title = "快捷小技巧：双击底栏回顶",
        description = "在任意长列表页面，双击底部导航栏的图标，就能平滑回到顶部。",
        highlight = "双击底部导航栏图标 → 平滑回到顶部",
    ),
    OnboardingStep(
        title = "按需开启扩展功能",
        description = "「设置」里的灵动岛实时活动（进行中上岛控制 + 早间解锁短暂播报）、常驻进度通知和猫猫提醒，均默认关闭，按需开启更省电。",
        highlight = "均默认关闭 · 按需开启更省电",
    ),
)

/**
 * 新手引导浮层：全屏遮罩 + 5 步图文卡片。
 *
 * 防误触铁律：根节点铺满全屏的 [clickable] 会把所有点击都吃掉（含没写进卡片的空白处），
 * 绝不透传到底下的真实任务卡和底栏 —— 引导只做图文演示，不读写任何真实数据。
 */
@Composable
fun OnboardingOverlay(onFinish: () -> Unit) {
    val motion = LocalMotionEnabled.current
    var step by rememberSaveable { mutableIntStateOf(0) }
    val lastIndex = OnboardingSteps.lastIndex
    val interaction = remember { MutableInteractionSource() }

    // 系统返回键也只在上一步 / 下一步之间走，不关闭引导、不落到真实页面。
    BackHandler {
        if (step > 0) step -= 1
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.56f))
            .clickable(
                indication = null,
                interactionSource = interaction,
            ) {
                // 防误触：遮罩吃掉全部点击，什么都不做。
            },
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 16.dp),
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth().widthIn(max = 480.dp),
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shadowElevation = 16.dp,
            ) {
                Column(Modifier.padding(20.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "第 ${step + 1} / ${OnboardingSteps.size} 步",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = onFinish) { Text("跳过") }
                    }
                    AnimatedContent(
                        targetState = step,
                        transitionSpec = {
                            if (motion) {
                                fadeIn(tween(260)) togetherWith fadeOut(tween(140))
                            } else {
                                fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                            }
                        },
                        label = "onboardingStep",
                    ) { index ->
                        OnboardingStepPane(index)
                    }
                    Spacer(Modifier.height(12.dp))
                    StepDots(count = OnboardingSteps.size, current = step, motion = motion)
                    Spacer(Modifier.height(16.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(
                            onClick = { if (step > 0) step -= 1 },
                            enabled = step > 0,
                        ) { Text("上一步") }
                        Spacer(Modifier.weight(1f))
                        Button(
                            onClick = {
                                if (step < lastIndex) step += 1 else onFinish()
                            },
                        ) { Text(if (step < lastIndex) "下一步" else "开始使用") }
                    }
                }
            }
        }
    }
}

@Composable
private fun OnboardingStepPane(index: Int) {
    val item = OnboardingSteps[index]
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        OnboardingIllustration(index)
        Spacer(Modifier.height(16.dp))
        Text(
            item.title,
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            item.description,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        item.highlight?.let { hl ->
            Spacer(Modifier.height(10.dp))
            Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.primaryContainer) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        AppIcons.Bolt,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        hl,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

@Composable
private fun StepDots(count: Int, current: Int, motion: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        repeat(count) { i ->
            val active = i == current
            val dotWidth by animateDpAsState(
                targetValue = if (active) 22.dp else 8.dp,
                animationSpec = tween(durationMillis = if (motion) 220 else 0),
                label = "onboardingDotWidth",
            )
            Box(
                Modifier
                    .size(width = dotWidth, height = 8.dp)
                    .background(
                        if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                        CircleShape,
                    ),
            )
        }
    }
}

@Composable
private fun OnboardingIllustration(index: Int) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(176.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f))
            .padding(14.dp),
        contentAlignment = Alignment.Center,
    ) {
        when (index) {
            0 -> WelcomeArt()
            1 -> HomeCheckArt()
            2 -> PracticeArt()
            3 -> DoubleTapArt()
            else -> ExtensionsArt()
        }
    }
}

@Composable
private fun WelcomeArt() {
    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FeatureChip(AppIcons.Checklist, "任务打卡")
            FeatureChip(AppIcons.Metronome, "练习")
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FeatureChip(AppIcons.Timer, "番茄钟")
            FeatureChip(AppIcons.Star, "习惯统计")
        }
    }
}

@Composable
private fun FeatureChip(icon: ImageVector, label: String) {
    Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
            Text(label, style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun HomeCheckArt() {
    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("今日待办", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.weight(1f))
                Text("2 项", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            MockTaskRow("写好今天的计划", done = true)
            MockTaskRow("读书 20 分钟", done = false)
            Text(
                "点卡片完成 · 长按 / 点「更多」有更多操作",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun MockTaskRow(text: String, done: Boolean) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = AppIcons.CheckCircle,
            contentDescription = null,
            tint = if (done) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
            modifier = Modifier.size(18.dp),
        )
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            color = if (done) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun PracticeArt() {
    Box(Modifier.fillMaxSize()) {
        Surface(
            modifier = Modifier.align(Alignment.TopEnd),
            shape = RoundedCornerShape(50),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    AppIcons.Calendar,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp),
                )
                Text("统计 · 热力图", style = MaterialTheme.typography.labelSmall)
            }
        }
        Row(
            modifier = Modifier.align(Alignment.Center),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PracticeModePill("节拍器", active = true)
            Text("⇄", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            PracticeModePill("运动打卡", active = false)
        }
        Surface(
            modifier = Modifier.align(Alignment.BottomEnd).size(58.dp),
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primary,
            shadowElevation = 6.dp,
        ) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Icon(
                    AppIcons.Metronome,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(28.dp),
                )
            }
        }
        Text(
            "右下角 · 单手切换",
            modifier = Modifier.align(Alignment.BottomStart),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun PracticeModePill(label: String, active: Boolean) {
    Surface(
        shape = RoundedCornerShape(50),
        color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
        )
    }
}

@Composable
private fun DoubleTapArt() {
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("任意长列表页面", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(8.dp))
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shadowElevation = 2.dp,
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(22.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                listOf(AppIcons.Home, AppIcons.Checklist, AppIcons.Metronome, AppIcons.More).forEach { icon ->
                    Icon(
                        icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Icon(
                AppIcons.ArrowUp,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(16.dp),
            )
            Text("双击底栏图标", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
private fun ExtensionsArt() {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        ExtensionRow(AppIcons.Bolt, "灵动岛实时活动")
        ExtensionRow(AppIcons.Timer, "常驻进度通知")
        ExtensionRow(AppIcons.CatFace, "猫猫提醒")
    }
}

@Composable
private fun ExtensionRow(icon: ImageVector, title: String) {
    Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(8.dp))
            Text(title, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
            Text("默认关闭", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
