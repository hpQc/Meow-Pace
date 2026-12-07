package com.infinite.progress.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import com.infinite.progress.util.Http
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * 应用内「检查更新」：读 GitHub Releases 的最新版本，比对后**手动**下载并安装。
 *
 * 设计取舍：
 * - 仓库保持 Public，所以这里用未登录的 Releases API，App 里不存任何 Token。
 * - 只做「检测 + 手动安装」，不静默下载安装（Android 也不允许静默安装）。
 * - 下载走独立 OkHttp（读超时拉长），安装走 FileProvider + 系统安装器。
 */
object Updater {
    // 仓库坐标（GitHub 账号 hpQc / 仓库 Meow-Pace）。
    const val OWNER = "hpQc"
    const val REPO = "Meow-Pace"
    const val RELEASES_PAGE = "https://github.com/$OWNER/$REPO/releases/latest"

    data class ReleaseInfo(val version: String, val notes: String, val apkUrl: String?)

    /** a 是否比 b 新（按点分数字比较，忽略前缀 v）。 */
    fun isNewer(a: String, b: String): Boolean {
        fun parts(v: String): List<Int> =
            v.trim().removePrefix("v").removePrefix("V")
                .split('.', '-', '+', ' ')
                .mapNotNull { it.toIntOrNull() }
        val pa = parts(a)
        val pb = parts(b)
        for (i in 0 until maxOf(pa.size, pb.size)) {
            val x = pa.getOrElse(i) { 0 }
            val y = pb.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    suspend fun fetchLatest(): Result<ReleaseInfo> = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder()
                .url("https://api.github.com/repos/$OWNER/$REPO/releases/latest")
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", Http.USER_AGENT)
                .build()
            Http.client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("HTTP ${resp.code}")
                val body = resp.body?.string().orEmpty()
                val root = Json.parseToJsonElement(body).jsonObject
                val tag = root["tag_name"]?.jsonPrimitive?.contentOrNull ?: "0.0.0"
                val notes = root["body"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val assets = root["assets"]?.jsonArray ?: kotlinx.serialization.json.JsonArray(emptyList())
                val apk = assets.firstOrNull {
                    it.jsonObject["name"]?.jsonPrimitive?.contentOrNull?.endsWith(".apk") == true
                }
                val url = apk?.jsonObject?.get("browser_download_url")?.jsonPrimitive?.contentOrNull
                ReleaseInfo(tag.removePrefix("v").removePrefix("V"), notes, url)
            }
        }
    }

    /** 下载 APK 到 cache/update，返回文件；失败返回 null。 */
    suspend fun downloadApk(context: Context, url: String): File? = withContext(Dispatchers.IO) {
        runCatching {
            val dir = File(context.cacheDir, "update").apply { mkdirs() }
            // 清掉上次残留
            dir.listFiles()?.forEach { it.delete() }
            val out = File(dir, "MeowPace-update.apk")
            val client: OkHttpClient = Http.client.newBuilder()
                .readTimeout(60, TimeUnit.SECONDS)
                .build()
            val req = Request.Builder().url(url).header("User-Agent", Http.USER_AGENT).build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("HTTP ${resp.code}")
                val body = resp.body ?: error("empty body")
                body.byteStream().use { input ->
                    out.outputStream().use { input.copyTo(it) }
                }
            }
            out
        }.getOrNull()
    }

    /** 用系统安装器安装下载好的 APK（需用户允许「安装未知应用」）。 */
    fun installApk(context: Context, file: File) {
        val uri: Uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    /** 直接用浏览器打开 Releases 页（没有 APK 附件时兜底）。 */
    fun openReleasesPage(context: Context) {
        runCatching {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(RELEASES_PAGE))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }
}
