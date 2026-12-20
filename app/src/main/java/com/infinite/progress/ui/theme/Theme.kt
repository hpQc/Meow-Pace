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
import com.infinite.progress.data.ThemeColorPreset
import com.infinite.progress.data.ThemeMode

/** 四主题并列：日间白 / 夜间深灰 / 夜间纯黑(AMOLED) / 莫奈（总纲 §4、06 §3）。 */
@Composable
fun AppTheme(
    themeMode: ThemeMode,
    nightMode: NightMode,
    monetEnabled: Boolean,
    colorPreset: ThemeColorPreset = ThemeColorPreset.GREEN,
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
                presetColorScheme(colorPreset, dark = sysDark)
            }
        }
        // 日间白：可开莫奈动态取色（取壁纸浅色）
        ThemeMode.WHITE ->
            if (canMonet && monetEnabled) dynamicLightColorScheme(ctx) else presetColorScheme(colorPreset, dark = false)
        // 夜间深灰：可开莫奈动态取色（取壁纸深色）
        ThemeMode.DARK_GRAY ->
            if (canMonet && monetEnabled) dynamicDarkColorScheme(ctx) else presetColorScheme(colorPreset, dark = true)
        // 纯黑（AMOLED）用固定黑，不支持壁纸取色
        ThemeMode.DARK_BLACK -> amoledBlackScheme()
        // 兼容旧设置：界面已移除「莫奈」主题，若历史值仍是 MONET 则按壁纸取色、日夜跟随系统
        ThemeMode.MONET -> when {
            canMonet && monetEnabled -> if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
            else -> presetColorScheme(colorPreset, dark)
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

/** 在两种颜色之间按比例线性混合（用于从预设种子色派生容器色 / 对比色）。 */
private fun Color.mix(other: Color, fraction: Float): Color = Color(
    red = red + (other.red - red) * fraction,
    green = green + (other.green - green) * fraction,
    blue = blue + (other.blue - blue) * fraction,
    alpha = alpha,
)

/**
 * 用 [ThemeColorPreset] 的种子色生成一套协调的浅色 / 深色配色方案。
 * 未启用莫奈动态取色（或设备不支持）时，日间白 / 夜间深灰走这里。
 */
private fun presetColorScheme(preset: ThemeColorPreset, dark: Boolean): ColorScheme {
    val seed = Color(preset.seed)
    val white = Color.White
    val black = Color.Black
    return if (dark) {
        darkColorScheme(
            primary = seed.mix(white, 0.55f),
            onPrimary = seed.mix(black, 0.7f),
            primaryContainer = seed.mix(black, 0.45f),
            onPrimaryContainer = seed.mix(white, 0.78f),
            secondary = seed.mix(white, 0.45f),
            onSecondary = seed.mix(black, 0.75f),
            secondaryContainer = seed.mix(black, 0.55f),
            onSecondaryContainer = seed.mix(white, 0.8f),
            tertiary = seed.mix(white, 0.68f),
            onTertiary = seed.mix(black, 0.75f),
            tertiaryContainer = seed.mix(black, 0.55f),
            onTertiaryContainer = seed.mix(white, 0.85f),
        )
    } else {
        lightColorScheme(
            primary = seed,
            onPrimary = white,
            primaryContainer = seed.mix(white, 0.82f),
            onPrimaryContainer = seed.mix(black, 0.55f),
            secondary = seed.mix(black, 0.12f),
            onSecondary = white,
            secondaryContainer = seed.mix(white, 0.86f),
            onSecondaryContainer = seed.mix(black, 0.55f),
            tertiary = seed.mix(white, 0.28f),
            onTertiary = white,
            tertiaryContainer = seed.mix(white, 0.8f),
            onTertiaryContainer = seed.mix(black, 0.55f),
        )
    }
}
