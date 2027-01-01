package com.infinite.progress

import android.content.Context
import android.util.Log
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
    private const val TAG = "AppBootstrap"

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
                    .onFailure { Log.w(TAG, "initDb failed", it) }
            }
            // 主动读一次设置：既预热 DataStore（避免首屏白闪），也保证 splash 的
            // keepOnScreen 条件一定会解除；超时兜底防止 DataStore 异常时卡在启动页。
            withTimeoutOrNull(3000) {
                runCatching { ServiceLocator.settingsRepository.snapshot() }
                    .onFailure { Log.w(TAG, "settings snapshot warmup failed", it) }
            }
            // 番茄钟状态已迁到 SQLite，必须在 initDb 之后再创建控制器（否则读到的是空状态）；
            // 放在设置预热之后，创建时就能用上用户已保存的时长配置。
            runCatching { ServiceLocator.ensurePomodoro() }
                .onFailure { Log.w(TAG, "ensurePomodoro failed", it) }
            // DSH 协同桥已改为「手机主动连电脑端 WebSocket」：连接由前台服务 AgentBridgeService
            // 维护，开机 / App 回到前台时按 DataStore 配置拉起（见 MainActivity.onResume 与
            // AgentBridgeRestartReceiver）；此处不再直接启动任何监听端口。
            _ready.value = true
        }
    }
}
