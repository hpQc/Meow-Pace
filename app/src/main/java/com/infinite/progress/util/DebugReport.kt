package com.infinite.progress.util

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import com.infinite.progress.BuildConfig
import com.infinite.progress.data.DebugConfig
import com.infinite.progress.di.ServiceLocator
import com.infinite.progress.rust.NativeBridge
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Debug 模式专用：把「运行日志 + 设备/数据库/设置摘要 + 常用排查命令」打包成一份文本，
 * 通过系统分享直接发给 DSH / 其他 Agent（或粘贴到对话框），用来排查 App 上的问题。
 *
 * 内容尽量只读、不包含隐私凭据（设置里的 GitHub Cookie 不导出）。
 */
object DebugReport {

    suspend fun build(context: Context): String = withContext(Dispatchers.IO) {
        val sb = StringBuilder()
        val now = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date())
        sb.appendLine("=== 喵步同行 · 调试报告 ===")
        sb.appendLine("时间: $now")
        sb.appendLine("版本: ${BuildConfig.VERSION_NAME} (versionCode ${BuildConfig.VERSION_CODE})")
        sb.appendLine("包名: ${context.packageName}")
        sb.appendLine(
            "设备: ${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT}) · " +
                Build.SUPPORTED_ABIS.joinToString(),
        )
        sb.appendLine("原生库可用: ${NativeBridge.available}")
        sb.appendLine("debug 模式: ${DebugConfig.enabled}；当前数据库: ${if (DebugConfig.onTestDb) "测试库 app_test.db" else "真实库 app.db"}")
        val dbFile = DebugConfig.dbFile(context.filesDir)
        sb.appendLine("数据库文件: ${dbFile.name} · ${dbFile.length()} bytes")
        val schema = runCatching { NativeBridge.schemaVersion() }.getOrDefault(-1)
        sb.appendLine("数据库 schema: v$schema")
        sb.appendLine("各表条数: " + runCatching { NativeBridge.dataStats() }.getOrDefault("{}"))

        val s = runCatching { ServiceLocator.settingsRepository.snapshot() }.getOrNull()
        if (s != null) {
            sb.appendLine(
                "设置摘要: theme=${s.themeMode} night=${s.nightMode} motion=${s.motionEnabled} " +
                    "island=${s.islandEnabled} pomodoroIdle=${s.pomodoroIdleBlackSeconds}s " +
                    "newVersion=${s.newVersionAvailable ?: "-"}",
            )
        }

        sb.appendLine()
        sb.appendLine("=== 本应用 logcat（最近 2000 行，受系统权限限制可能为空）===")
        sb.appendLine(captureLogcat())
        sb.appendLine()
        sb.appendLine("=== 常用排查命令（在电脑上 adb 执行）===")
        sb.appendLine("adb logcat -d -v time | findstr ${context.packageName}")
        sb.appendLine("adb shell dumpsys activity activities | findstr ${context.packageName}")
        sb.appendLine("adb shell dumpsys package ${context.packageName}")
        sb.appendLine("adb shell dumpsys notification --noredact | findstr ${context.packageName}")
        sb.appendLine("adb shell ls -l /data/data/${context.packageName}/files  # 需 run-as/root")
        sb.appendLine("adb shell am force-stop ${context.packageName}")
        sb.toString()
    }

    private fun captureLogcat(): String = runCatching {
        val process = ProcessBuilder("logcat", "-d", "-v", "time", "-t", "2000")
            .redirectErrorStream(true)
            .start()
        val text = process.inputStream.bufferedReader().use { it.readText() }
        process.waitFor()
        val trimmed = text.takeLast(200_000)
        if (trimmed.isBlank()) "(无日志：系统限制了应用内读取 logcat，请用上方 adb 命令)" else trimmed
    }.getOrElse { "(读取 logcat 失败：${it.message})" }

    /** 写入 cache/update（FileProvider 已暴露该目录），然后弹系统分享。 */
    fun share(context: Context, text: String) {
        runCatching {
            val dir = File(context.cacheDir, "update").apply { mkdirs() }
            val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
            val file = File(dir, "debug-report-$stamp.txt")
            file.writeText(text)
            val uri: Uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "喵步同行 调试报告 $stamp")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(Intent.createChooser(intent, "分享调试报告给 Agent").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}
