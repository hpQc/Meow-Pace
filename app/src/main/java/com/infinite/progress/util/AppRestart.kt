package com.infinite.progress.util

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Process
import com.infinite.progress.MainActivity

/**
 * 自杀式重启：debug 模式切换数据库后需要重新打开 SQLite（Rust 的 initDb 是一次性 OnceLock，
 * 运行中换库不安全），所以切库后让用户重启 App。
 *
 * 用 [Intent.makeRestartActivityTask]：这是官方推荐的"重启应用"Intent，会把 MainActivity 作为
 * 新任务的根重新拉起；随后结束本进程，等系统在新进程里重建 Activity，于是 Rust 会重新 initDb。
 * （实测：AlarmManager 排 PendingIntent 会被 Android 12+ 的后台启动限制拦掉，不能用。）
 */
object AppRestart {
    fun restart(context: Context) {
        val app = context.applicationContext
        val intent = Intent.makeRestartActivityTask(ComponentName(app, MainActivity::class.java))
        app.startActivity(intent)
        Process.killProcess(Process.myPid())
        Runtime.getRuntime().exit(0)
    }
}
