package com.infinite.progress.util

/**
 * 屏幕方向锁定判定（纯函数，便于单测）：
 * 开关开启且为手机等窄屏（`smallestScreenWidthDp < 600`）时才锁竖屏；
 * 平板 / 展开折叠屏等宽屏（>= 600dp）或用户关闭开关时，返回 false（自由旋转）。
 */
fun shouldLockPortrait(lockEnabled: Boolean, smallestScreenWidthDp: Int): Boolean =
    lockEnabled && smallestScreenWidthDp < 600
