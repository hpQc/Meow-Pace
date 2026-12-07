package com.infinite.progress.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp

/** CJK 行高约 +7%（老文档 5.3），字号用 sp 以支持系统字号缩放。 */
val AppTypography: Typography = Typography().let { base ->
    base.copy(
        displayLarge = base.displayLarge.copy(lineHeight = 68.sp),
        headlineSmall = base.headlineSmall.copy(lineHeight = 34.sp),
        titleLarge = base.titleLarge.copy(lineHeight = 30.sp),
        titleMedium = base.titleMedium.copy(lineHeight = 26.sp),
        bodyLarge = base.bodyLarge.copy(lineHeight = 26.sp, letterSpacing = 0.5.sp),
        bodyMedium = base.bodyMedium.copy(lineHeight = 23.sp),
        bodySmall = base.bodySmall.copy(lineHeight = 20.sp),
        labelLarge = base.labelLarge.copy(lineHeight = 20.sp),
    )
}

val BigNumberStyle: TextStyle = TextStyle(fontSize = 48.sp, lineHeight = 56.sp)
