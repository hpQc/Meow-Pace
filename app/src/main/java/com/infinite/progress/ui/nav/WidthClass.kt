package com.infinite.progress.ui.nav

import android.app.Activity
import android.provider.Settings
import androidx.compose.material3.windowsizeclass.ExperimentalMaterial3WindowSizeClassApi
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.material3.windowsizeclass.calculateWindowSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext

enum class WidthClass { Compact, Medium, Expanded }

/** 断点由 02 提供，03/04/05 只消费。 */
val LocalWindowWidthClass = staticCompositionLocalOf { WidthClass.Compact }

@OptIn(ExperimentalMaterial3WindowSizeClassApi::class)
@Composable
fun ProvideWidthClass(content: @Composable () -> Unit) {
    val activity = LocalContext.current as? Activity
    val cls = if (activity != null) {
        when (calculateWindowSizeClass(activity).widthSizeClass) {
            WindowWidthSizeClass.Compact -> WidthClass.Compact
            WindowWidthSizeClass.Medium -> WidthClass.Medium
            else -> WidthClass.Expanded
        }
    } else {
        WidthClass.Compact
    }
    CompositionLocalProvider(LocalWindowWidthClass provides cls, content = content)
}

/** 动效实际生效 = App 开关 ∧ 系统 ANIMATOR_DURATION_SCALE > 0（总纲 §5）。 */
@Composable
fun rememberMotionEnabled(appEnabled: Boolean): Boolean {
    val ctx = LocalContext.current
    val scale = runCatching {
        Settings.Global.getFloat(ctx.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
    }.getOrDefault(1f)
    return appEnabled && scale > 0f
}
