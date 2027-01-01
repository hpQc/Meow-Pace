package com.infinite.progress.data.agent

import com.infinite.progress.data.AppJson
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.EOFException
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.URLDecoder
import java.net.UnknownHostException

@OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
@Serializable
private data class WsHelloMsg(
    @kotlinx.serialization.EncodeDefault val type: String = "hello",
    @kotlinx.serialization.EncodeDefault val protocol: String = "dsh-agent-bridge",
    @kotlinx.serialization.EncodeDefault val protocolVersion: Int = 2,
    val device: String,
    val appVersion: String,
    val permissions: AgentPluginPermissions,
)

@OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
@Serializable
private data class WsPermissionsMsg(
    @kotlinx.serialization.EncodeDefault val type: String = "permissions",
    val permissions: AgentPluginPermissions,
)

private data class BridgeTarget(val host: String, val port: Int, val token: String)

/**
 * 协同桥连接管理器：手机作为 WebSocket 客户端主动连接电脑端 DSH 插件的 `/agent/ws`。
 *
 * - 连接成功后发送 hello（设备名、版本、权限），电脑端回 hello_ack 才算连上；
 * - 电脑端通过 `{type:"req", id, method, path, body}` 下发任务接口调用，本类转给
 *   [AgentPluginBridge.dispatch]（trusted=true）执行后回 `{type:"res", id, status, data}`；
 * - 断线后按 1s→2s→4s→…→30s 指数退避自动重连；[wake] 可由网络恢复广播立即唤醒重试；
 * - 心跳：收到电脑端 WS Ping 自动回 Pong，同时自己每 10s 发 Ping、45s 无任何入站帧判为断线。
 *
 * 生命周期由前台服务 [com.infinite.progress.util.AgentBridgeService] 驱动；本类不依赖 Android API，
 * 可在纯 JVM 单测里配合本地 WebSocket 服务端验证。
 */
class AgentBridgeClient(
    private val router: AgentPluginBridge,
    private val audit: AgentPluginAudit,
    private val json: Json = AppJson,
    private val deviceName: String = "Android",
    private val appVersion: String = "",
    private val connectTimeoutMs: Int = 5000,
    private val backoffBaseMs: Long = 1000L,
    // 断线重试上限 5 分钟：DSH 长时间没开时不再每 30 秒戳一次，避免无谓耗电；
    // 网络恢复 / 用户打开 App / 重新配对会立即唤醒并重置退避。
    private val backoffMaxMs: Long = 300_000L,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow(AgentBridgeState())
    val state: StateFlow<AgentBridgeState> = _state.asStateFlow()

    @Volatile
    private var permissions: AgentPluginPermissions = AgentPluginPermissions()

    @Volatile
    private var target: BridgeTarget? = null

    @Volatile
    private var generation: Long = 0

    private var loopJob: Job? = null

    @Volatile
    private var connection: AgentWsConnection? = null

    private val wakeSignal = Channel<Unit>(Channel.CONFLATED)

    @Volatile
    private var resetBackoffRequested: Boolean = false

    /** 屏幕交互状态：由前台服务监听亮屏/息屏广播维护；息屏且电脑端长时间离线时暂停一切重试。 */
    @Volatile
    private var screenInteractive: Boolean = true

    @Volatile
    private var lastAuditError: String? = null

    /**
     * 更新屏幕交互状态（亮屏/息屏/解锁）。亮屏或解锁时立即唤醒重连并重置退避；
     * 息屏不会主动断连（睡觉时电脑还开着就继续用现有长连接），只有连续失败达到阈值才进入省电暂停。
     */
    fun setScreenInteractive(on: Boolean) {
        screenInteractive = on
        if (on) wake(resetBackoff = true)
    }

    /**
     * 根据持久化配置同步连接：开关开且已配对 → 建立/保持连接；关闭或未配对 → 断开。
     * 配置流每次变化都会调用（Android 端由前台服务收集 DataStore）。
     */
    @Synchronized
    fun sync(config: AgentPluginConfig) {
        permissions = config.permissions
        val host = config.pcHost.trim()
        val port = config.pcPort
        val token = config.pcToken.trim()
        val ready = config.enabled && config.paired
        if (!ready) {
            stopLoopInternal()
            _state.update {
                AgentBridgeState(
                    // 旧版只存过 enabled / token / port，没有电脑端配对信息：按「未配对」处理，开关显示为关闭。
                    enabled = config.enabled && config.paired,
                    configured = config.paired,
                    pcHost = host,
                    pcPort = port,
                    error = if (config.enabled && !config.paired) "尚未配对电脑端：请扫描电脑端 DSH 面板上的配对二维码" else null,
                )
            }
            return
        }
        val next = BridgeTarget(host, port, token)
        val changed = next != target
        target = next
        _state.update {
            it.copy(enabled = true, configured = true, pcHost = host, pcPort = port)
        }
        val running = loopJob?.isActive == true
        if (running && !changed) {
            sendPermissionsIfConnected()
            return
        }
        restartLoop()
    }

    /** 停止连接（关闭协同桥或服务销毁时调用）。 */
    @Synchronized
    fun stop() {
        target = null
        stopLoopInternal()
        _state.update { AgentBridgeState() }
    }

    /**
     * 唤醒退避中的重连循环。
     * [resetBackoff] = true 时把退避重置回 1s（网络切换到新网络 / 用户回到 App / 重新配对）；
     * 否则只打断当前等待、保持已累计的退避等级，避免频繁唤醒导致退避失效。
     */
    fun wake(resetBackoff: Boolean = false) {
        if (resetBackoff) resetBackoffRequested = true
        wakeSignal.trySend(Unit)
    }

    @Synchronized
    private fun stopLoopInternal() {
        generation += 1
        loopJob?.cancel()
        loopJob = null
        val old = connection
        connection = null
        if (old != null) runCatching { old.close(1000, "bye") }
    }

    @Synchronized
    private fun restartLoop() {
        generation += 1
        val gen = generation
        loopJob?.cancel()
        val old = connection
        connection = null
        if (old != null) runCatching { old.close(4001, "reconnect") }
        loopJob = scope.launch { runLoop(gen) }
    }

    private fun sendPermissionsIfConnected() {
        val conn = connection ?: return
        if (!conn.isOpen) return
        runCatching { conn.sendText(json.encodeToString(WsPermissionsMsg(permissions = permissions))) }
    }

    private suspend fun runLoop(gen: Long) {
        var attempt = 0
        while (currentCoroutineContext().isActive && gen == generation) {
            val t = target ?: break
            _state.update {
                if (gen == generation) {
                    it.copy(connecting = true, connected = false, error = null, retryAttempt = attempt, waitingForWake = false)
                } else {
                    it
                }
            }
            var conn: AgentWsConnection? = null
            try {
                conn = AgentWsConnection.open(t.host, t.port, t.token, connectTimeoutMs)
                connection = conn
                conn.setReadTimeout(REQUEST_ACK_TIMEOUT_MS)
                conn.sendText(
                    json.encodeToString(
                        WsHelloMsg(device = deviceName, appVersion = appVersion, permissions = permissions),
                    ),
                )
                val ackType = readAckType(conn)
                if (ackType != "hello_ack") throw IOException("电脑端握手响应异常")

                attempt = 0
                resetBackoffRequested = false
                lastAuditError = null
                val now = System.currentTimeMillis()
                _state.update {
                    if (gen == generation) {
                        it.copy(
                            connecting = false,
                            connected = true,
                            connectedAt = now,
                            lastMessageAt = now,
                            error = null,
                            retryAttempt = 0,
                            pcHost = t.host,
                            pcPort = t.port,
                        )
                    } else {
                        it
                    }
                }
                audit.record("网络", "连接 DSH 插件", true, "${t.host}:${t.port}")

                serve(gen, conn)
                // 对端正常关闭也要走重连。
                throw IOException("电脑端已关闭连接")
            } catch (ce: CancellationException) {
                throw ce
            } catch (t2: Throwable) {
                if (gen == generation) {
                    val friendly = friendlyError(t2)
                    _state.update {
                        it.copy(
                            connecting = false,
                            connected = false,
                            error = friendly,
                            retryAttempt = attempt,
                            waitingForWake = false,
                        )
                    }
                    if (friendly != lastAuditError) {
                        lastAuditError = friendly
                        audit.record("网络", "连接 DSH 插件", false, friendly)
                    }
                }
            } finally {
                if (connection === conn) connection = null
                if (conn != null) runCatching { conn.close() }
            }

            if (!currentCoroutineContext().isActive || gen != generation) break
            attempt += 1
            _state.update {
                if (gen == generation) it.copy(retryAttempt = attempt) else it
            }

            // 夜间/息屏且电脑端已连续失败若干次：彻底挂起重试（不发任何网络请求、不设闹钟），
            // 直到亮屏/解锁、切到新网络、回到 App 或重新配对时由 wake(resetBackoff=true) 立即重连。
            // 若电脑还开着（连接正常），息屏不会触发这里，现有连接会继续保持。
            if (!screenInteractive && attempt >= QUIET_AFTER_ATTEMPTS) {
                if (resetBackoffRequested) {
                    resetBackoffRequested = false
                    attempt = 0
                    continue
                }
                // 清掉之前残留的非重置唤醒信号，避免刚挂起就被旧信号叫醒又白试一轮。
                while (wakeSignal.tryReceive().isSuccess) {
                    // drain stale signals
                }
                _state.update { if (gen == generation) it.copy(waitingForWake = true) else it }
                wakeSignal.receive()
                if (gen != generation) break
                resetBackoffRequested = false
                attempt = 0
                continue
            }

            val delayMs = backoffMs(attempt)
            val woken = withTimeoutOrNull(delayMs) { wakeSignal.receive() } != null
            if (woken && resetBackoffRequested) {
                resetBackoffRequested = false
                attempt = 0
            }
        }
    }

    private fun readAckType(conn: AgentWsConnection): String? {
        val deadline = System.currentTimeMillis() + REQUEST_ACK_TIMEOUT_MS
        while (System.currentTimeMillis() < deadline) {
            val text = conn.readText() ?: return null
            val obj = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull() ?: continue
            return obj["type"]?.jsonPrimitive?.contentOrNull
        }
        return null
    }

    /**
     * 已连接后的读循环：电脑端每 45 秒发一次 WS Ping，[AgentWsConnection.readText] 会自动回 Pong；
     * 手机端不再自己定时 Ping、也不做 5 秒轮询读超时（那会让 CPU/协程每分钟醒 12 次）。
     * 这里只挂一个 120 秒的兜底读超时：超过 3 个心跳周期没有任何入站帧就判死重连。
     */
    private suspend fun serve(gen: Long, conn: AgentWsConnection) {
        conn.setReadTimeout(HEARTBEAT_DEAD_MS)
        while (currentCoroutineContext().isActive && gen == generation && conn.isOpen) {
            val text: String? = try {
                conn.readText()
            } catch (_: SocketTimeoutException) {
                throw IOException("心跳超时")
            }
            if (text == null) return
            handleServerMessage(conn, text)
        }
    }

    private fun handleServerMessage(conn: AgentWsConnection, text: String) {
        val obj = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return
        when (obj["type"]?.jsonPrimitive?.contentOrNull) {
            "ping" -> runCatching { conn.sendText("""{"type":"pong"}""") }
            "req" -> handleRequest(conn, obj)
        }
    }

    private fun handleRequest(conn: AgentWsConnection, obj: JsonObject) {
        val id = obj["id"]?.jsonPrimitive?.contentOrNull ?: return
        val method = obj["method"]?.jsonPrimitive?.contentOrNull?.uppercase() ?: return
        val rawPath = obj["path"]?.jsonPrimitive?.contentOrNull ?: "/"
        val bodyEl = obj["body"]
        val body = when {
            bodyEl == null || bodyEl is JsonNull -> ""
            bodyEl is JsonPrimitive && bodyEl.isString -> bodyEl.content
            else -> bodyEl.toString()
        }
        val pathPart = rawPath.substringBefore('?')
        val queryPart = rawPath.substringAfter('?', "")
        val req = BridgeHttpRequest(
            method = method,
            path = pathPart,
            query = parseQuery(queryPart),
            headers = emptyMap(),
            body = body,
            remoteIp = "网络",
        )
        scope.launch {
            val resp = runCatching { router.dispatch(req, trusted = true) }.getOrElse { err ->
                val bodyJson = json.encodeToString(
                    AgentErrorEnvelope(
                        AgentErrorBody("INTERNAL_ERROR", err.message ?: "手机端处理请求失败"),
                    ),
                )
                BridgeHttpResponse(500, "Internal Server Error", bodyJson)
            }
            val dataEl = runCatching { json.parseToJsonElement(resp.jsonBody) }.getOrElse { JsonNull }
            val out = buildJsonObject {
                put("type", JsonPrimitive("res"))
                put("id", JsonPrimitive(id))
                put("status", JsonPrimitive(resp.statusCode))
                put("data", dataEl)
            }
            runCatching { conn.sendText(out.toString()) }
        }
    }

    private fun parseQuery(raw: String): Map<String, String> {
        if (raw.isEmpty()) return emptyMap()
        return raw.split('&').mapNotNull { pair ->
            val idx = pair.indexOf('=')
            if (idx <= 0) null
            else {
                val k = runCatching { URLDecoder.decode(pair.substring(0, idx), "UTF-8") }.getOrDefault(pair.substring(0, idx))
                val v = runCatching { URLDecoder.decode(pair.substring(idx + 1), "UTF-8") }.getOrDefault(pair.substring(idx + 1))
                k to v
            }
        }.toMap()
    }

    private fun backoffMs(attempt: Int): Long = bridgeBackoffDelayMs(attempt, backoffBaseMs, backoffMaxMs)

    private fun friendlyError(t: Throwable): String = when (t) {
        is AgentWsHandshakeException -> when (t.status) {
            401 -> "配对码已失效：请重新扫描电脑端 DSH 面板二维码"
            403 -> "连接被电脑端拒绝（HTTP 403）：请确认电脑端插件已更新（重启 DSH），且手机与电脑在同一局域网"
            404 -> "电脑端插件版本过旧（缺少 /agent/ws），请重启 DSH 更新插件"
            else -> "电脑端拒绝连接（HTTP ${t.status}）"
        }
        is SocketTimeoutException -> "连接电脑端超时（请确认电脑端 DSH 已开启、在同一 Wi-Fi）"
        is ConnectException -> "连不上电脑端（请确认电脑端 DSH 已开启、在同一 Wi-Fi）"
        is UnknownHostException -> "找不到电脑端地址（请重新扫码配对）"
        is NoRouteToHostException -> "网络不可达（请检查手机与电脑是否在同一局域网）"
        is EOFException -> "电脑端已断开连接"
        is IOException -> t.message?.takeIf { it.isNotBlank() } ?: "连接断开"
        else -> t.message?.takeIf { it.isNotBlank() } ?: "连接异常"
    }

    private companion object {
        const val REQUEST_ACK_TIMEOUT_MS = 6000
        /** 电脑端心跳周期 45s；超过 120s 无任何入站帧才判死，避免每 5 秒超时轮询耗电。 */
        const val HEARTBEAT_DEAD_MS = 120_000
        /** 息屏状态下连续失败达到此次数（约 30 秒内）就挂起重试，睡觉关电脑后不再有任何网络活动。 */
        const val QUIET_AFTER_ATTEMPTS = 6
    }
}

/**
 * 断线重连退避：`base * 2^(attempt-1)`，上限 [maxMs]；
 * 超过 2 秒的长间隔加 ±15% 抖动，避免多台设备在同一时刻集中重连；短间隔保持精确以尽快恢复。
 * 抽成 internal 纯函数便于单测验证「不是每时每刻都在请求」。
 */
internal fun bridgeBackoffDelayMs(attempt: Int, baseMs: Long, maxMs: Long): Long {
    val safeBase = baseMs.coerceAtLeast(1L)
    val safeMax = maxMs.coerceAtLeast(safeBase)
    val shift = (attempt - 1).coerceIn(0, 20)
    val raw = if (shift >= 62) Long.MAX_VALUE else safeBase shl shift
    val capped = raw.coerceAtMost(safeMax)
    val jitter = if (capped <= 2000L) 1.0 else kotlin.random.Random.nextDouble(0.85, 1.15)
    return (capped * jitter).toLong().coerceAtLeast(100L)
}
