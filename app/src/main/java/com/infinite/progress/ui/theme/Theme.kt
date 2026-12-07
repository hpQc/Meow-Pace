package com.infinite.progress.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import com.infinite.progress.data.NightMode
import com.infinite.progress.data.ThemeMode

/** 四主题并列：日间白 / 夜间深灰 / 夜间纯黑(AMOLED) / 莫奈（总纲 §4、06 §3）。 */
@Composable
fun AppTheme(
    themeMode: ThemeMode,
    nightMode: NightMode,
    monetEnabled: Boolean,
    content: @Composable () -> Unit,
) {
    val ctx = LocalContext.current
    val sysDark = isSystemInDarkTheme()
    val dark = when (nightMode) {
        NightMode.LIGHT -> false
        NightMode.DARK -> true
        NightMode.FOLLOW_SYSTEM -> sysDark
    }
    val canMonet = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    val scheme: ColorScheme = when (themeMode) {
        // 跟随手机明暗：系统浅色→日间白，系统深色→夜间深灰（莫奈开时取对应壁纸色）
        ThemeMode.FOLLOW_SYSTEM -> {
            if (canMonet && monetEnabled) {
                if (sysDark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
            } else {
                if (sysDark) darkColorScheme(primary = SeedGreen) else lightColorScheme(primary = SeedGreen)
            }
        }
        // 日间白：可开莫奈动态取色（取壁纸浅色）
        ThemeMode.WHITE ->
            if (canMonet && monetEnabled) dynamicLightColorScheme(ctx) else lightColorScheme(primary = SeedGreen)
        // 夜间深灰：可开莫奈动态取色（取壁纸深色）
        ThemeMode.DARK_GRAY ->
            if (canMonet && monetEnabled) dynamicDarkColorScheme(ctx) else darkColorScheme(primary = SeedGreen)
        // 纯黑（AMOLED）用固定黑，不支持壁纸取色
        ThemeMode.DARK_BLACK -> amoledBlackScheme()
        // 兼容旧设置：界面已移除「莫奈」主题，若历史值仍是 MONET 则按壁纸取色、日夜跟随系统
        ThemeMode.MONET -> when {
            canMonet && monetEnabled -> if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
            else -> if (dark) darkColorScheme(primary = SeedGreen) else lightColorScheme(primary = SeedGreen)
        }
    }

    MaterialTheme(
        colorScheme = scheme,
        typography = AppTypography,
        shapes = AppShapes,
        content = content,
    )
}

/** 纯黑：surface 全黑，层级靠 outline 描边（纯黑无法靠提亮分层，总纲 §4）。 */
private fun amoledBlackScheme(): ColorScheme {
    val base = darkColorScheme()
    return base.copy(
        background = Color.Black,
        surface = Color.Black,
        surfaceContainerLowest = Color.Black,
        surfaceContainerLow = Color.Black,
        surfaceContainer = Color.Black,
        surfaceContainerHigh = Color.Black,
        surfaceContainerHighest = Color.Black,
        outline = AmoledOutline,
        outlineVariant = AmoledOutlineVariant,
    )
}
