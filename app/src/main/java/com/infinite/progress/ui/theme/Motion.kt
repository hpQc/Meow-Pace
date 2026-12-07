package com.infinite.progress.ui.theme

import androidx.compose.runtime.staticCompositionLocalOf

/**
 * 全局动效开关（总纲 §5）：App 开关 ∧ 系统 ANIMATOR_DURATION_SCALE>0。
 * 所有动画必须读它，禁止组件私自播放。
 */
val LocalMotionEnabled = staticCompositionLocalOf { true }
