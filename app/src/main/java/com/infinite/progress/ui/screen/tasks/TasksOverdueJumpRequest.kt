package com.infinite.progress.ui.screen.tasks

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 首页逾期提醒点击 → 切到任务页并滚到「逾期」分组的跨层信号（与 EveningBriefOpenRequest 同构）。
 *
 * 用时间戳而不是布尔量：Tab 切换若被去抖闸门拦下，旧请求会在 [takeIfFresh] 里自动作废，
 * 不会在用户很久之后手动进任务页时突然乱跳。
 */
object TasksOverdueJumpRequest {
    private val _requestAt = MutableStateFlow(0L)
    val requestAt: StateFlow<Long> = _requestAt.asStateFlow()

    fun request() {
        _requestAt.value = System.currentTimeMillis()
    }

    /** 取出并消费一次请求；超过 [maxAgeMs] 的旧请求返回 false。 */
    fun takeIfFresh(maxAgeMs: Long = 3000L): Boolean {
        val at = _requestAt.value
        if (at == 0L) return false
        _requestAt.value = 0L
        return System.currentTimeMillis() - at <= maxAgeMs
    }
}
