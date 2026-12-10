package com.infinite.progress

import android.content.Context
import com.infinite.progress.data.DebugConfig
import com.infinite.progress.di.ServiceLocator
import com.infinite.progress.rust.NativeBridge
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 段一：异步加载 Rust 库 + 打开 SQLite + 预热设置，不阻塞主线程。
 * ready=true 时系统 splash 让位。
 */
object AppBootstrap {
    private val _ready = MutableStateFlow(false)
    val ready: StateFlow<Boolean> = _ready.asStateFlow()

    fun start(context: Context, scope: CoroutineScope) {
        if (_ready.value) return
        val app = context.applicationContext
        scope.launch(Dispatchers.IO) {
            val loaded = NativeBridge.load()
            if (loaded) {
                // 按 debug 开关选库：测试库是独立文件 app_test.db，与真实库完全隔离。
                runCatching { NativeBridge.initDb(DebugConfig.dbPath(app.filesDir.absolutePath)) }
            }
            // 主动读一次设置：既预热 DataStore（避免首屏白闪），也保证 splash 的
            // keepOnScreen 条件一定会解除；超时兜底防止 DataStore 异常时卡在启动页。
            withTimeoutOrNull(3000) {
                runCatching { ServiceLocator.settingsRepository.snapshot() }
            }
            // 番茄钟状态已迁到 SQLite，必须在 initDb 之后再创建控制器（否则读到的是空状态）；
            // 放在设置预热之后，创建时就能用上用户已保存的时长配置。
            runCatching { ServiceLocator.ensurePomodoro() }
            _ready.value = true
        }
    }
}
