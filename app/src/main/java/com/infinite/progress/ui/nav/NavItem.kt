package com.infinite.progress.ui.nav

import androidx.compose.ui.graphics.vector.ImageVector
import com.infinite.progress.ui.icons.AppIcons

/** 同一套 NavItem：窄屏渲染为底部胶囊，宽屏渲染为 NavigationRail（02 §2/§3）。 */
enum class NavItem(
    val route: String,
    val icon: ImageVector,
    val label: String,
    /** 每个图标的按压反馈不同，避免所有图标做同一个抖动显得单调。 */
    val pressEffect: PressEffect,
) {
    HOME(Routes.HOME, AppIcons.Home, "主页", PressEffect.Bounce),
    TASKS(Routes.TASKS, AppIcons.Checklist, "打卡待办", PressEffect.Swing),
    FEATURE3(Routes.FEATURE3, AppIcons.Metronome, "练习", PressEffect.Tilt),
    MORE(Routes.MORE, AppIcons.More, "更多", PressEffect.Pop),
}

enum class PressEffect {
    /** 轻微上下弹一下。 */
    Bounce,

    /** 左右摇摆（钟摆感）。 */
    Swing,

    /** 单侧倾斜。 */
    Tilt,

    /** 缩小后弹回（气泡感）。 */
    Pop,
}
