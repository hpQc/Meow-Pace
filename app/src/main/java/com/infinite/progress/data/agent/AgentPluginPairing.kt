package com.infinite.progress.data.agent

import com.infinite.progress.data.AppJson
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder

/**
 * DSH 插件端「配对二维码」载荷（配对方向：插件端展示 → 手机 App 扫码 / 粘贴）。
 *
 * 载荷形如 `meowpace://pair?host=192.168.1.5&port=8790&token=<插件端配对 Token>`；
 * 也兼容 `http://host:port/api/pair?token=...`、`host:port#t=token` 等写法。
 */
data class AgentPluginPairing(
    val host: String,
    val port: Int,
    val token: String,
) {
    val baseUrl: String get() = "http://$host:$port"
    val pairEndpoint: String get() = "$baseUrl/api/pair"

    companion object {
        /** 宽松解析插件端配对码；解析失败返回 null（不发起任何请求）。 */
        fun parse(raw: String?): AgentPluginPairing? {
            val text = raw?.trim()?.trim('"', '\'') ?: return null
            if (text.isEmpty()) return null

            val q = text.indexOf('?')
            val hash = text.indexOf('#')
            var query = ""
            if (q >= 0) {
                query = text.substring(q + 1)
                if (hash > q) query = query.substringBefore('#')
            } else if (hash >= 0) {
                query = text.substring(hash + 1).trimStart('#')
            }
            val params = parseParams(query)
            val token = (params["token"] ?: params["t"] ?: "").trim()

            val hostParam = (params["host"] ?: params["ip"] ?: params["h"] ?: "").trim()
            val portParam = (params["port"] ?: params["p"] ?: "").toIntOrNull()
            if (hostParam.isNotEmpty() && portParam != null) {
                return build(hostParam, portParam, token)
            }

            // 没有 host/port 参数时，从 URL / host:port 的 authority 里取。
            val base = text.substringBefore('?').substringBefore('#').trim()
            val withoutScheme = base.substringAfter("://", base)
            val authority = withoutScheme.substringBefore('/').substringAfterLast('@')
            val colon = authority.lastIndexOf(':')
            if (colon <= 0) return null
            return build(authority.substring(0, colon), authority.substring(colon + 1).toIntOrNull(), token)
        }

        private fun build(host: String, port: Int?, token: String): AgentPluginPairing? {
            val h = host.trim().trim('[', ']')
            if (h.isEmpty() || h.any { it.isWhitespace() }) return null
            if (port == null || port !in 1..65535) return null
            val t = token.trim()
            if (t.isEmpty()) return null
            return AgentPluginPairing(h, port, t)
        }

        private fun parseParams(query: String): Map<String, String> {
            if (query.isEmpty()) return emptyMap()
            return query.split('&').mapNotNull { part ->
                val i = part.indexOf('=')
                if (i <= 0) null
                else decode(part.substring(0, i)).lowercase() to decode(part.substring(i + 1))
            }.toMap()
        }

        private fun decode(s: String): String =
            runCatching { URLDecoder.decode(s, "UTF-8") }.getOrDefault(s)
    }
}

@Serializable
private data class AgentPluginPairRequest(
    val pairingToken: String,
    val baseUrl: String,
    val token: String,
    val app: String = "喵步同行",
    val protocolVersion: Int = 1,
)

/** 手机端向 DSH 插件 `POST /api/pair` 提交自己的局域网地址 + 授权 Token，完成反向配对。 */
object AgentPluginPairingClient {
    data class Result(val ok: Boolean, val message: String)

    fun submit(pairing: AgentPluginPairing, phoneBaseUrl: String, phoneToken: String): Result {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(pairing.pairEndpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 5000
                readTimeout = 5000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
            val body = AppJson.encodeToString(
                AgentPluginPairRequest(
                    pairingToken = pairing.token,
                    baseUrl = phoneBaseUrl,
                    token = phoneToken,
                ),
            )
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            if (code in 200..299) {
                Result(true, "配对成功：DSH 插件已保存手机端连接信息")
            } else {
                val err = runCatching { conn.errorStream?.bufferedReader()?.use { it.readText() } }.getOrNull()
                val tail = err?.takeIf { it.isNotBlank() }?.let { "：${it.take(200)}" } ?: ""
                Result(false, "配对失败（HTTP $code）$tail")
            }
        } catch (e: Exception) {
            Result(false, "配对失败：${e.message ?: "网络异常"}")
        } finally {
            conn?.disconnect()
        }
    }
}
