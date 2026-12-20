package com.infinite.progress.ui.screen.data

import androidx.compose.runtime.Composable

/**
 * 「老吴对对碰」接口占位（当前无 UI 入口）。
 *
 * 0.4.9 起：`app/src/main/assets/laowu_duel/` 的 demo 资源已移除（避免增大 APK 体积，
 * 也移除不可直接发布的演示内容），数据页里的可见入口也已隐藏。
 * 这里只保留清晰的接口契约，正式版接入时按下面的约定接：
 *   1. 实现 [LaowuDuelHost]，向对局提供真实快照 [LaowuDuelSnapshot]、接收 [LaowuDuelResult]；
 *   2. 在数据页/更多页按需注册入口并调用 [LaowuDuelScreen]；
 *   3. 不要恢复从 `assets/laowu_duel/index.html` 加载 WebView 的旧实现。
 */
data class LaowuDuelSnapshot(
    val checkinDays: Int = 0,
    val pomodoroMin: Long = 0,
    val workoutSets: Int = 0,
    val practiceMin: Long = 0,
    val tasksDone: Int = 0,
)

/** 一局对局结束后的回传结果（预留）。 */
data class LaowuDuelResult(
    val score: Int = 0,
    val finishedAt: Long = 0L,
)

/** 正式版「老吴对对碰」的数据/回调接口。 */
interface LaowuDuelHost {
    fun snapshot(): LaowuDuelSnapshot
    fun onDuelFinished(result: LaowuDuelResult) {}
}

/**
 * 占位 Composable：只保留接口，不加载任何 assets、不建 WebView。
 * 当前没有调用方（数据页入口已移除），正式版接入时再挂回导航。
 */
@Composable
fun LaowuDuelScreen(onBack: () -> Unit, host: LaowuDuelHost? = null) {
    // 预留：正式版在这里根据 host.snapshot() 渲染对局面板；demo 资源已删除，不再加载 assets。
}
