package com.infinite.progress.data

import android.content.Context
import android.net.Uri
import com.infinite.progress.rust.NativeBridge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 导出/导入（06 §7）。SAF Uri → 临时文件 → Native 打包/校验/事务替换；
 * 导入前 Rust 侧校验 schema 与校验和，失败不覆盖当前数据。
 */
class ExportImportManager(
    private val context: Context,
    private val settingsRepository: SettingsRepository,
) {
    suspend fun exportTo(uri: Uri): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val settingsJson = settingsRepository.toJson()
            val tmp = File(context.cacheDir, "export-${System.currentTimeMillis()}.zip")
            try {
                check(NativeBridge.exportTo(tmp.absolutePath, settingsJson)) { "导出失败了喵" }
                val out = context.contentResolver.openOutputStream(uri) ?: error("写不进目标文件喵")
                out.use { os -> tmp.inputStream().use { it.copyTo(os) } }
                Unit
            } finally {
                tmp.delete()
                // 导出中途失败/被杀时也不会留下半截临时包（清理同类残留）
                context.cacheDir.listFiles { f -> f.name.startsWith("export-") }?.forEach { it.delete() }
            }
        }
    }

    suspend fun importFrom(uri: Uri): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val tmp = File(context.cacheDir, "import-${System.currentTimeMillis()}.zip")
            try {
                (context.contentResolver.openInputStream(uri)
                    ?: error("读不了所选文件喵")).use { input ->
                    tmp.outputStream().use { input.copyTo(it) }
                }
                check(NativeBridge.importFrom(tmp.absolutePath)) {
                    "导入失败：格式 / schema / 校验和没过"
                }
                // DB 已替换成功；再尽力恢复设置（zip 内 settings.json），失败不影响数据导入。
                restoreSettings(tmp)
            } finally {
                tmp.delete()
                context.cacheDir.listFiles { f -> f.name.startsWith("import-") }?.forEach { it.delete() }
            }
        }
    }

    /** 从导出包读 settings.json 并整体写回 DataStore（06 §7"配置可以读取喵"）。 */
    private suspend fun restoreSettings(zip: File) {
        val text = readZipEntry(zip, "settings.json") ?: return
        runCatching { AppJson.decodeFromString(Settings.serializer(), text) }
            .onSuccess { settingsRepository.apply(it) }
    }

    private fun readZipEntry(zip: File, name: String): String? = runCatching {
        java.util.zip.ZipFile(zip).use { zf ->
            val entry = zf.getEntry(name) ?: return@use null
            zf.getInputStream(entry).bufferedReader().use { it.readText() }
        }
    }.getOrNull()

    suspend fun clearAll(): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching { NativeBridge.clearAll() }
    }
}
