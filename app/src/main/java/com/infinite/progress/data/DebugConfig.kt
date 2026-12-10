package com.infinite.progress.data

import android.content.Context
import android.content.SharedPreferences
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * debug 模式的本地开关。
 *
 * 为什么不用 DataStore：启动早期（AppBootstrap）、小组件进程、以及任意后台线程都要能**同步**读到
 * 「这次该打开哪个 SQLite 文件」。DataStore 只能异步读，第一次发射前拿不到值；SharedPreferences 可以
 * 在任意线程同步读，且同一 App 各进程（同 uid）都能读到同一份文件。
 */
data class DebugState(
    val enabled: Boolean = false,
    val useTestDb: Boolean = false,
)

object DebugConfig {
    private const val PREFS = "debug_prefs"
    private const val K_ENABLED = "debug_enabled"
    private const val K_TEST_DB = "debug_use_test_db"

    /** 真实数据库文件名（与历史一致，不能改，否则丢掉老数据）。 */
    const val REAL_DB_NAME = "app.db"
    /** 测试数据库文件名：完全独立的空库，与真实库互不影响。 */
    const val TEST_DB_NAME = "app_test.db"

    @Volatile
    private var prefs: SharedPreferences? = null

    private val _state = MutableStateFlow(DebugState())
    val state: StateFlow<DebugState> = _state.asStateFlow()

    /** 幂等初始化；进程内多次调用只重新读一次值。 */
    fun init(context: Context) {
        if (prefs != null) {
            reload()
            return
        }
        prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        reload()
    }

    private fun reload() {
        val p = prefs ?: return
        _state.value = DebugState(
            enabled = p.getBoolean(K_ENABLED, false),
            useTestDb = p.getBoolean(K_TEST_DB, false),
        )
    }

    val enabled: Boolean get() = _state.value.enabled

    /** 存储里的「测试数据库」开关（即使 debug 关着也可能为 true）。 */
    val useTestDb: Boolean get() = _state.value.useTestDb

    /** 当前是否真正落在测试库：必须 debug 开启且测试库开关打开。 */
    val onTestDb: Boolean get() = enabled && useTestDb

    /** 顶部是否显示 DEBUG 提示：只要打开 debug 就显示。 */
    val bannerVisible: Boolean get() = enabled

    fun setEnabled(v: Boolean) {
        prefs?.edit()?.putBoolean(K_ENABLED, v)?.apply()
        _state.value = _state.value.copy(enabled = v)
    }

    fun setUseTestDb(v: Boolean) {
        prefs?.edit()?.putBoolean(K_TEST_DB, v)?.apply()
        _state.value = _state.value.copy(useTestDb = v)
    }

    /** 当前应使用的 SQLite 文件。 */
    fun dbFile(filesDir: File): File =
        if (onTestDb) File(filesDir, TEST_DB_NAME) else File(filesDir, REAL_DB_NAME)

    /** 便捷重载（小组件/启动早期用字符串路径）。 */
    fun dbPath(filesDirPath: String): String = dbFile(File(filesDirPath)).absolutePath
}
