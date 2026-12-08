package com.infinite.progress.util

import kotlinx.coroutines.flow.MutableStateFlow

/**
 * 通知点击「回到番茄钟」的跨层信号。
 * MainActivity 收到 Intent extra 时 [request]，导航宿主消费后 [consume]。
 */
object PomodoroOpenRequest {
    val pending = MutableStateFlow(false)

    fun request() {
        pending.value = true
    }

    fun consume() {
        pending.value = false
    }
}
