package com.infinite.progress

import android.content.Context
import com.infinite.progress.di.ServiceLocator
import com.infinite.progress.rust.NativeBridge
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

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
                runCatching { NativeBridge.initDb(File(app.filesDir, "app.db").absolutePath) }
            }
            // 主动读一次设置：既预热 DataStore（避免首屏白闪），也保证 splash 的
            // keepOnScreen 条件一定会解除；超时兜底防止 DataStore 异常时卡在启动页。
            withTimeoutOrNull(3000) {
                runCatching { ServiceLocator.settingsRepository.snapshot() }
            }
            _ready.value = true
        }
    }
}
