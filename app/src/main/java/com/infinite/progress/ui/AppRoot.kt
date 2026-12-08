package com.infinite.progress.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.rememberNavController
import com.infinite.progress.data.Settings
import com.infinite.progress.di.ServiceLocator
import com.infinite.progress.ui.component.CompleteFxConfig
import com.infinite.progress.ui.component.CompletionFxBus
import com.infinite.progress.ui.component.FireworksOverlay
import com.infinite.progress.ui.component.LocalCompleteFx
import com.infinite.progress.ui.nav.ProvideWidthClass
import com.infinite.progress.ui.nav.rememberMotionEnabled
import com.infinite.progress.ui.theme.AppTheme
import com.infinite.progress.ui.theme.LocalMotionEnabled

/**
 * 根：主题注入 + 动效开关 + 自适应断点。
 *
 * 设置未读到时**不渲染任何内容**（只铺一层底色），避免先用默认白色主题画一帧、
 * DataStore 到达后再切成深色造成的"启动闪屏"。
 */
@Composable
fun AppRoot() {
    // null 表示还没读到设置
    val settings by ServiceLocator.settingsRepository.settings
        .collectAsStateWithLifecycle(initialValue = null)
    val nav = rememberNavController()

    val s: Settings = settings ?: run {
        // 系统 splash 仍盖着；这里只画纯色底，不做任何主题/布局工作
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background))
        return
    }

    val motion = rememberMotionEnabled(s.motionEnabled)
    // 应用启动/设置变化时，把瀑布流开关同步到全局可观察状态
    LaunchedEffect(s.taskWaterfall) { com.infinite.progress.data.TaskViewConfig.waterfall = s.taskWaterfall }

    AppTheme(themeMode = s.themeMode, nightMode = s.nightMode, monetEnabled = s.monetEnabled) {
        CompositionLocalProvider(
            LocalMotionEnabled provides motion,
            // 顶层页面标题等直接写在 Box 里的文字，默认取 LocalContentColor；
            // 不注入的话它会退回 Color.Black，夜间模式下与深色底同色而看不见。
            LocalContentColor provides MaterialTheme.colorScheme.onSurface,
            LocalCompleteFx provides CompleteFxConfig(
                effect = s.completeEffect,
                soundEnabled = s.completeSound,
                fireworks = s.fireworks,
                fireworksSound = s.fireworksSound,
            ),
        ) {
            ProvideWidthClass {
                // 统一铺一层主题底色：预测式返回揭示上一页时，透明根容器会露出系统窗口底色，
                // 看起来像「有些页面颜色没加载」。这里保证所有页面背后永远是主题色。
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                    AppNavHost(nav)
                    val fwKey by CompletionFxBus.fireworks
                    FireworksOverlay(fwKey)
                }
            }
        }
    }
}
