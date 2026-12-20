package com.infinite.progress.data

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import kotlin.random.Random

/**
 * 局域网分享（数据导出 → 同 Wi-Fi 另一台手机下载）。
 *
 * 发送端：调用现有 [ExportImportManager.exportTo] 生成临时 zip，在后台协程起一个极简
 * `java.net.ServerSocket` HTTP 服务（监听 0.0.0.0 随机端口），只有带正确 6 位 token 的
 * `/backup?token=xxxxxx` 请求才返回 `application/zip`。
 * 接收端：`HttpURLConnection` 下载 zip 到缓存，再交给 [ExportImportManager.importFrom] 做校验与导入。
 */
class LanShareManager(
    private val context: Context,
    private val exportImportManager: ExportImportManager,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** 一次分享会话：关闭时停 ServerSocket 并删掉临时 zip。 */
    class Session internal constructor(
        val host: String,
        val port: Int,
        val token: String,
        val url: String,
        internal val file: File,
        private val server: ServerSocket,
        private val job: Job,
    ) {
        @Volatile
        private var stopped = false

        fun stop() {
            if (stopped) return
            stopped = true
            runCatching { server.close() }
            job.cancel()
            runCatching { file.delete() }
        }
    }

    /** 生成临时 zip 并启动 HTTP 分享服务。 */
    suspend fun start(): Result<Session> = withContext(Dispatchers.IO) {
        var file: File? = null
        try {
            val token = Random.nextInt(100_000, 1_000_000).toString()
            val zip = File(context.cacheDir, "lanshare-${System.currentTimeMillis()}.zip")
            file = zip
            exportImportManager.exportTo(Uri.fromFile(zip)).getOrThrow()
            val ip = findLanIpv4() ?: error("没有找到可用的局域网 IPv4 地址，请先连接 Wi-Fi")
            val server = ServerSocket(0)
            val port = server.localPort
            val url = "http://$ip:$port/backup?token=$token"
            val job = scope.launch(Dispatchers.IO) { acceptLoop(server, token, zip) }
            Result.success(Session(ip, port, token, url, zip, server, job))
        } catch (t: Throwable) {
            runCatching { file?.delete() }
            Result.failure(t)
        }
    }

    /** 接收端：解析 IP:端口 / URL + 配对码，下载 zip 并调用现有导入逻辑（含 schema / 校验和检查）。 */
    suspend fun receive(hostOrUrl: String, token: String): Result<Unit> = withContext(Dispatchers.IO) {
        var tmp: File? = null
        try {
            val url = buildShareUrl(hostOrUrl, token) ?: error("请输入对方的 IP:端口 或分享链接")
            val conn = URL(url).openConnection() as HttpURLConnection
            conn.connectTimeout = 8_000
            conn.readTimeout = 20_000
            conn.requestMethod = "GET"
            try {
                val code = conn.responseCode
                check(code == HttpURLConnection.HTTP_OK) { "对方返回 HTTP $code，请检查地址与配对码" }
                tmp = File(context.cacheDir, "lanshare-recv-${System.currentTimeMillis()}.zip")
                conn.inputStream.use { input -> tmp.outputStream().use { out -> input.copyTo(out) } }
            } finally {
                conn.disconnect()
            }
            exportImportManager.importFrom(Uri.fromFile(tmp)).getOrThrow()
            Result.success(Unit)
        } catch (t: Throwable) {
            Result.failure(t)
        } finally {
            runCatching { tmp?.delete() }
        }
    }

    private fun acceptLoop(server: ServerSocket, token: String, file: File) {
        while (!server.isClosed) {
            val socket = try {
                server.accept()
            } catch (_: Throwable) {
                break
            }
            try {
                handle(socket, token, file)
            } catch (_: Throwable) {
                runCatching { socket.close() }
            }
        }
    }

    /** 极简 HTTP/1.1：GET /backup?token=xxxxxx → application/zip；其它 403/404。 */
    private fun handle(socket: Socket, token: String, file: File) {
        socket.use { s ->
            s.soTimeout = 5000
            val reader = s.getInputStream().bufferedReader(Charsets.UTF_8)
            val requestLine = reader.readLine() ?: return
            while (true) {
                val line = reader.readLine() ?: break
                if (line.isEmpty()) break
            }
            val target = requestLine.split(' ').getOrNull(1) ?: ""
            val path = target.substringBefore('?')
            val query = target.substringAfter('?', "")
            val got = query.split('&').firstOrNull { it.startsWith("token=") }?.substringAfter("token=")
            val out = s.getOutputStream()
            if (path == "/backup" && got == token) {
                val bytes = file.readBytes()
                val head = "HTTP/1.1 200 OK\r\n" +
                    "Content-Type: application/zip\r\n" +
                    "Content-Length: ${bytes.size}\r\n" +
                    "Content-Disposition: attachment; filename=\"infinite-progress-backup.zip\"\r\n" +
                    "Connection: close\r\n\r\n"
                out.write(head.toByteArray(Charsets.US_ASCII))
                out.write(bytes)
            } else {
                val body = "forbidden".toByteArray(Charsets.UTF_8)
                val head = "HTTP/1.1 403 Forbidden\r\n" +
                    "Content-Type: text/plain; charset=utf-8\r\n" +
                    "Content-Length: ${body.size}\r\n" +
                    "Connection: close\r\n\r\n"
                out.write(head.toByteArray(Charsets.US_ASCII))
                out.write(body)
            }
            out.flush()
        }
    }
}

/** 把用户输入（IP:端口 / 完整 URL）补全成分享 URL。 */
internal fun buildShareUrl(input: String, token: String): String? {
    val raw = input.trim()
    if (raw.isEmpty()) return null
    val lower = raw.lowercase()
    if (lower.startsWith("http://") || lower.startsWith("https://")) {
        return if (raw.contains("token=")) raw else raw.trimEnd('/') + "/backup?token=" + token.trim()
    }
    val host = raw.trimEnd('/')
    if (host.isEmpty()) return null
    val path = if (host.contains('/')) host else "$host/backup"
    return "http://$path?token=${token.trim()}"
}

/** 遍历 NetworkInterface，找非回环、私有网段 IPv4（10/8、172.16/12、192.168/16）。 */
internal fun findLanIpv4(): String? {
    val ifaces = runCatching { NetworkInterface.getNetworkInterfaces() }.getOrNull() ?: return null
    val candidates = ArrayList<String>()
    for (ni in ifaces) {
        if (!ni.isUp || ni.isLoopback) continue
        for (addr in ni.inetAddresses) {
            val v4 = addr as? Inet4Address ?: continue
            if (v4.isLoopbackAddress || v4.isLinkLocalAddress) continue
            val ip = v4.hostAddress ?: continue
            if (isPrivateIpv4(ip)) candidates.add(ip)
        }
    }
    // 常见家用 Wi-Fi 段优先
    return candidates.firstOrNull { it.startsWith("192.168.") } ?: candidates.firstOrNull()
}

private fun isPrivateIpv4(ip: String): Boolean {
    val p = ip.split('.').mapNotNull { it.toIntOrNull() }
    if (p.size != 4) return false
    return p[0] == 10 ||
        (p[0] == 172 && p[1] in 16..31) ||
        (p[0] == 192 && p[1] == 168)
}
