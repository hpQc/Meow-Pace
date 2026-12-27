package com.infinite.progress.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.rememberNavController
import com.infinite.progress.data.DebugConfig
import com.infinite.progress.data.Settings
import com.infinite.progress.di.ServiceLocator
import com.infinite.progress.ui.component.AchievementUnlockBus
import com.infinite.progress.ui.component.AchievementUnlockHost
import com.infinite.progress.ui.component.CompleteFxConfig
import com.infinite.progress.ui.component.CompletionFxBus
import com.infinite.progress.ui.component.FireworksOverlay
import com.infinite.progress.ui.component.FxSound
import com.infinite.progress.ui.component.LocalCompleteFx
import com.infinite.progress.ui.component.OnboardingOverlay
import com.infinite.progress.ui.component.TaskActionOverlayHost
import com.infinite.progress.ui.component.TaskDetailOverlayHost
import com.infinite.progress.ui.screen.diary.DiaryEditOverlayHost
import com.infinite.progress.ui.screen.practice.PracticeStatsOverlayHost
import com.infinite.progress.ui.screen.settings.LanShareOverlayHost
import com.infinite.progress.data.CompleteSound
import com.infinite.progress.ui.nav.ProvideWidthClass
import com.infinite.progress.ui.nav.rememberMotionEnabled
import com.infinite.progress.ui.theme.AppTheme
import com.infinite.progress.ui.theme.LocalMotionEnabled
import kotlinx.coroutines.launch

/**
 * 根：主题注入 + 动效开关 + 自适应断点 + debug 顶部提示。
 *
 * 设置未读到时**不渲染任何内容**（只铺一层底色），避免先用默认白色主题画一帧、
 * DataStore 到达后再切成深色造成的"启动闪屏"。
 */
@Composable
fun AppRoot() {
    // null 表示还没读到设置
    val settings by ServiceLocator.settingsRepository.settings
        .collectAsStateWithLifecycle(initialValue = null)
    val debug by DebugConfig.state.collectAsStateWithLifecycle()
    val nav = rememberNavController()
    val scope = rememberCoroutineScope()

    val s: Settings = settings ?: run {
        // 系统 splash 仍盖着；这里只画纯色底，不做任何主题/布局工作
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background))
        return
    }

    val motion = rememberMotionEnabled(s.motionEnabled)

    AppTheme(
        themeMode = s.themeMode,
        nightMode = s.nightMode,
        monetEnabled = s.monetEnabled,
        colorPreset = s.themeColorPreset,
    ) {
        CompositionLocalProvider(
            LocalMotionEnabled provides motion,
            // 顶层页面标题等直接写在 Box 里的文字，默认取 LocalContentColor；
            // 不注入的话它会退回 Color.Black，夜间模式下与深色底同色而看不见。
            LocalContentColor provides MaterialTheme.colorScheme.onSurface,
            LocalCompleteFx provides CompleteFxConfig(
                effect = s.completeEffect,
                soundEnabled = s.completeSoundMode != CompleteSound.MUTE,
                soundMode = s.completeSoundMode,
                fireworks = s.fireworks,
                fireworksSound = s.fireworksSound,
            ),
        ) {
            // 把当前完成音效模式同步给全局 FxSound，各处 `FxSound.complete()` 即按所选播放/静音。
            SideEffect { FxSound.mode = s.completeSoundMode }
            ProvideWidthClass {
                // 统一铺一层主题底色：预测式返回揭示上一页时，透明根容器会露出系统窗口底色，
                // 看起来像「有些页面颜色没加载」。这里保证所有页面背后永远是主题色。
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                    AppNavHost(nav)
                    // 任务详情浮层：浮在当前页面之上的小卡片（不走二级页），从被点任务卡位置展开/收起。
                    TaskDetailOverlayHost()
                    // 「文本加任务 / 新建·编辑任务」的容器变换浮层（全局挂载）。
                    TaskActionOverlayHost()
                    // 日记编辑浮层（「更多 → 日记」与任务页「记日记」共用同一个）。
                    DiaryEditOverlayHost()
                    // 局域网分享 / 接收的容器变换浮层（全局挂载）。
                    LanShareOverlayHost()
                    // 练习页统计浮层（节拍器 / 运动「统计与热力图」）：全局顶层挂载，
                    // 遮罩盖住底栏，任意点击只收起浮层，不会误触底栏切页。
                    PracticeStatsOverlayHost()
                    val fwKey by CompletionFxBus.fireworks
                    FireworksOverlay(fwKey)
                    LaunchedEffect(s.onboardingDone) {
                        if (s.onboardingDone) AchievementUnlockBus.checkNow()
                    }
                    AchievementUnlockHost(Modifier.align(Alignment.TopCenter))
                    if (!s.onboardingDone) {
                        OnboardingOverlay(
                            onFinish = { scope.launch { ServiceLocator.settingsRepository.setOnboardingDone(true) } },
                        )
                    }
                    // debug 顶部提示：只要 debug 模式开启就常驻；切到测试数据库时额外标注，避免误操作真实数据。
                    if (debug.enabled) {
                        Surface(
                            color = Color(0xFFD32F2F),
                            contentColor = Color.White,
                            shape = RoundedCornerShape(bottomStart = 12.dp, bottomEnd = 12.dp),
                            shadowElevation = 3.dp,
                            modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding(),
                        ) {
                            Text(
                                text = if (debug.enabled && debug.useTestDb) "DEBUG · 测试数据库" else "DEBUG 模式",
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 3.dp),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
            }
        }
    }
}
