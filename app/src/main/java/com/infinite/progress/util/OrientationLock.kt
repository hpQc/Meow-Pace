package com.infinite.progress.util

/**
 * 屏幕方向锁定判定（纯函数，便于单测）：
 * 开关开启时锁定竖屏方向；关闭后不限制方向（由系统 / 外部旋转按钮决定，如 GMI 左下角的安卓旋转按钮）。
 * 不再按屏幕宽度区分手机与平板，行为与「锁定方向」这一名称一致。
 */
fun shouldLockPortrait(lockEnabled: Boolean): Boolean = lockEnabled
