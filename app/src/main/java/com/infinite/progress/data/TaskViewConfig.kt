package com.infinite.progress.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * 任务卡片布局的全局可观察状态：横条(false) / 两列瀑布流(true)。
 * 设置开关一拨就同步改这里，页面直接读它（Compose 观察 mutableState 会重组），
 * 避免依赖 DataStore 流的多订阅回传导致"开关拨了但布局不变"。
 */
object TaskViewConfig {
    var waterfall by mutableStateOf(false)
}
