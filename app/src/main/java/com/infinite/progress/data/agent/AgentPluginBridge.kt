package com.infinite.progress.data.agent

import com.infinite.progress.data.AppJson
import com.infinite.progress.data.TaskRepository
import com.infinite.progress.data.findLanIpv4
import com.infinite.progress.data.model.DailyTaskTally
import com.infinite.progress.data.model.Page
import com.infinite.progress.data.model.Priority
import com.infinite.progress.data.model.Task
import com.infinite.progress.data.model.TaskStatus
import com.infinite.progress.util.DateUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

@Serializable
data class AgentErrorBody(val code: String, val message: String)

@Serializable
data class AgentErrorEnvelope(val error: AgentErrorBody)

@Serializable
data class AgentPingResponse(
    val protocol: String = "dsh-agent-bridge",
    val protocolVersion: Int = 1,
    val app: String = "喵步同行",
    val allowRead: Boolean,
    val allowComplete: Boolean,
    val allowWrite: Boolean,
)

@Serializable
data class AgentCreateTaskRequest(
    val title: String,
    val note: String = "",
    val priority: Priority = Priority.MEDIUM,
    val planDate: String? = null,
    val planEndDate: String? = null,
    val daily: Boolean = false,
    val tags: List<String> = emptyList(),
)

@Serializable
data class AgentPatchTaskRequest(
    val title: String? = null,
    val note: String? = null,
    val priority: Priority? = null,
    val planDate: String? = null,
    val planEndDate: String? = null,
    val tags: List<String>? = null,
)

@Serializable
data class AgentActionResponse(
    val ok: Boolean,
    val id: String,
    val task: Task? = null,
)

/** 当前桥接服务运行态快照。 */
data class AgentBridgeState(
    val running: Boolean = false,
    val lanHost: String? = null,
    val port: Int = 0,
    val token: String = "",
    val error: String? = null,
) {
    val lanUrl: String?
        get() = if (running && !lanHost.isNullOrBlank() && port > 0) "http://$lanHost:$port" else null
    val localUrl: String?
        get() = if (running && port > 0) "http://127.0.0.1:$port" else null
    /** 短配对 URI（稳妥落在 QrCode 版本 1~5 容量内）。 */
    val pairingQrPayload: String?
        get() = lanUrl?.let { "$it#t=$token" }
}

/** HTTP 响应容器（便于纯 JVM 单测直接调用路由分发）。 */
internal data class BridgeHttpResponse(
    val statusCode: Int,
    val statusText: String,
    val jsonBody: String,
)

/** 解析后的 HTTP 请求（便于单测）。 */
internal data class BridgeHttpRequest(
    val method: String,
    val path: String,
    val query: Map<String, String>,
    val headers: Map<String, String>,
    val body: String,
    val remoteIp: String,
)

/**
 * 本地局域网 Agent 联动 HTTP 服务。
 *
 * 复用 [com.infinite.progress.data.LanShareManager] 的 `ServerSocket` 模式：
 * - 绑定 `0.0.0.0:<port>`（同 Wi-Fi 可访问），但严格拒绝非私有网段/非回环来源 IP；
 * - 每次开启自动生成随机 token（支持一键轮换），所有端点强制 `Authorization: Bearer <token>` 或 `?token=`；
 * - 严格走 [TaskRepository] 唯一写入口，只读/完成/写入受独立开关控制，绝不暴露 delete/clearAll/importFrom。
 */
class AgentPluginBridge(
    private val taskRepository: TaskRepository,
    private val audit: AgentPluginAudit,
    private val json: Json = AppJson,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow(AgentBridgeState())
    val state: StateFlow<AgentBridgeState> = _state.asStateFlow()

    @Volatile
    private var serverSocket: ServerSocket? = null

    @Volatile
    private var acceptJob: Job? = null

    @Volatile
    private var currentToken: String = ""

    @Volatile
    private var currentPermissions: AgentPluginPermissions = AgentPluginPermissions()

    // 幂等去重：X-Request-Id → (记录时间戳, 响应快照)，窗口 24h
    private val requestCache = ConcurrentHashMap<String, Pair<Long, BridgeHttpResponse>>()

    fun updatePermissions(permissions: AgentPluginPermissions) {
        currentPermissions = permissions
    }

    fun rotateToken(newToken: String) {
        currentToken = newToken
        requestCache.clear()
        val cur = _state.value
        _state.value = cur.copy(token = newToken)
        audit.record("本地", "轮换授权 Token", true, "旧 Token 已立即失效")
    }

    @Synchronized
    fun start(
        token: String,
        permissions: AgentPluginPermissions,
        preferredPort: Int = 0,
    ): Result<AgentBridgeState> {
        val effectiveToken = token.ifBlank { generateAgentToken() }
        currentToken = effectiveToken
        currentPermissions = permissions
        stopInternal(silent = true)

        return try {
            val socket = openSocket(preferredPort)
            val port = socket.localPort
            val ip = findLanIpv4()
            serverSocket = socket
            val next = AgentBridgeState(
                running = true,
                lanHost = ip,
                port = port,
                token = effectiveToken,
                error = null,
            )
            _state.value = next
            acceptJob = scope.launch(Dispatchers.IO) { acceptLoop(socket) }
            audit.record(
                "本地",
                "启动服务",
                true,
                "监听 0.0.0.0:$port（局域网 ${ip ?: "未连 Wi-Fi"}）",
            )
            Result.success(next)
        } catch (t: Throwable) {
            val msg = t.message ?: "启动 HTTP 服务失败"
            _state.value = AgentBridgeState(running = false, token = effectiveToken, error = msg)
            audit.record("本地", "启动服务", false, msg)
            Result.failure(t)
        }
    }

    @Synchronized
    fun stop() {
        stopInternal(silent = false)
    }

    private fun stopInternal(silent: Boolean) {
        val wasRunning = serverSocket != null
        runCatching { serverSocket?.close() }
        serverSocket = null
        acceptJob?.cancel()
        acceptJob = null
        _state.value = _state.value.copy(running = false, port = 0, lanHost = null, error = null)
        if (!silent && wasRunning) {
            audit.record("本地", "停止服务", true, "已关闭监听端口")
        }
    }

    private fun openSocket(preferredPort: Int): ServerSocket {
        val bindAddr = InetAddress.getByName("0.0.0.0")
        if (preferredPort in 1024..65535) {
            runCatching {
                return ServerSocket(preferredPort, 16, bindAddr)
            }
        }
        return ServerSocket(0, 16, bindAddr)
    }

    private fun acceptLoop(server: ServerSocket) {
        while (!server.isClosed) {
            val socket = try {
                server.accept()
            } catch (_: Throwable) {
                break
            }
            scope.launch(Dispatchers.IO) {
                try {
                    handleSocket(socket)
                } catch (_: Throwable) {
                    runCatching { socket.close() }
                }
            }
        }
    }

    private fun handleSocket(socket: Socket) {
        socket.use { s ->
            s.soTimeout = 10_000
            val remoteIp = s.inetAddress?.hostAddress ?: ""
            val req = readHttpRequest(s.getInputStream(), remoteIp) ?: return
            val resp = dispatch(req)
            val bytes = resp.jsonBody.toByteArray(Charsets.UTF_8)
            val head = "HTTP/1.1 ${resp.statusCode} ${resp.statusText}\r\n" +
                "Content-Type: application/json; charset=utf-8\r\n" +
                "Content-Length: ${bytes.size}\r\n" +
                "Access-Control-Allow-Origin: *\r\n" +
                "Access-Control-Allow-Headers: Authorization, Content-Type, X-Request-Id\r\n" +
                "Access-Control-Allow-Methods: GET, POST, PATCH, OPTIONS\r\n" +
                "Connection: close\r\n\r\n"
            val out = s.getOutputStream()
            out.write(head.toByteArray(Charsets.US_ASCII))
            out.write(bytes)
            out.flush()
        }
    }

    internal fun dispatch(req: BridgeHttpRequest): BridgeHttpResponse {
        if (req.method == "OPTIONS") {
            return BridgeHttpResponse(204, "No Content", "")
        }

        // 1) 来源 IP 校验：仅允许回环与私有局域网段
        if (!isAllowedRemoteIp(req.remoteIp)) {
            audit.record(req.remoteIp, "${req.method} ${req.path}", false, "拒绝非局域网来源")
            return err(403, "Forbidden", "FORBIDDEN_ORIGIN", "仅允许本机回环或局域网私有地址访问")
        }

        // 2) Token 校验：Bearer header 或 ?token=
        val providedToken = extractToken(req)
        if (currentToken.isBlank() || providedToken != currentToken) {
            audit.record(req.remoteIp, "${req.method} ${req.path}", false, "Token 校验失败")
            return err(401, "Unauthorized", "UNAUTHORIZED", "缺少或无效的授权 Token")
        }

        // 3) 幂等缓存清理与命中
        val reqId = req.headers["x-request-id"]?.trim().orEmpty()
        if (req.method == "POST" && reqId.isNotEmpty()) {
            pruneRequestCache()
            requestCache[reqId]?.second?.let { return it }
        }

        val perms = currentPermissions
        val path = req.path.trimEnd('/').ifEmpty { "/" }

        val resp = when {
            req.method == "GET" && path == "/agent/v1/ping" -> {
                ok(
                    json.encodeToString(
                        AgentPingResponse(
                            allowRead = perms.allowRead,
                            allowComplete = perms.allowComplete,
                            allowWrite = perms.allowWrite,
                        ),
                    ),
                )
            }

            req.method == "GET" && path == "/agent/v1/tasks" -> {
                if (!perms.allowRead) return denied(req, "READ_DISABLED", "未开启「允许读取任务」权限")
                handleListTasks(req)
            }

            req.method == "GET" && path.startsWith("/agent/v1/tasks/") -> {
                if (!perms.allowRead) return denied(req, "READ_DISABLED", "未开启「允许读取任务」权限")
                val id = decodePathSegment(path.removePrefix("/agent/v1/tasks/"))
                if (id.contains('/')) return err(404, "Not Found", "NOT_FOUND", "未知接口")
                handleGetTask(req, id)
            }

            req.method == "GET" && path == "/agent/v1/daily-tally" -> {
                if (!perms.allowRead) return denied(req, "READ_DISABLED", "未开启「允许读取任务」权限")
                val tally: List<DailyTaskTally> = runBlocking { taskRepository.dailyTally() }
                audit.record(req.remoteIp, "GET daily-tally", true, "返回 ${tally.size} 条统计")
                ok(json.encodeToString(tally))
            }

            req.method == "POST" && path == "/agent/v1/tasks" -> {
                if (!perms.allowWrite) return denied(req, "WRITE_DISABLED", "未开启「允许写入任务」权限（请在手机端手动切换开启）")
                handleCreateTask(req)
            }

            req.method == "POST" && path.startsWith("/agent/v1/tasks/") && path.endsWith("/complete") -> {
                if (!perms.allowComplete) return denied(req, "COMPLETE_DISABLED", "未开启「允许完成任务」权限")
                val id = decodePathSegment(path.removePrefix("/agent/v1/tasks/").removeSuffix("/complete"))
                handleCompleteTask(req, id, done = true)
            }

            req.method == "POST" && path.startsWith("/agent/v1/tasks/") && path.endsWith("/uncomplete") -> {
                if (!perms.allowComplete) return denied(req, "COMPLETE_DISABLED", "未开启「允许完成任务」权限")
                val id = decodePathSegment(path.removePrefix("/agent/v1/tasks/").removeSuffix("/uncomplete"))
                handleCompleteTask(req, id, done = false)
            }

            req.method == "PATCH" && path.startsWith("/agent/v1/tasks/") -> {
                if (!perms.allowWrite) return denied(req, "WRITE_DISABLED", "未开启「允许写入任务」权限（请在手机端手动切换开启）")
                val id = decodePathSegment(path.removePrefix("/agent/v1/tasks/"))
                if (id.contains('/')) return err(404, "Not Found", "NOT_FOUND", "未知接口")
                handlePatchTask(req, id)
            }

            req.method == "DELETE" -> {
                audit.record(req.remoteIp, "DELETE $path", false, "插件严禁删除操作")
                err(403, "Forbidden", "DELETE_FORBIDDEN", "插件接口禁止删除任务或清空数据")
            }

            else -> err(404, "Not Found", "NOT_FOUND", "不支持的端点：${req.method} $path")
        }

        if (req.method == "POST" && reqId.isNotEmpty() && resp.statusCode in 200..299) {
            requestCache[reqId] = System.currentTimeMillis() to resp
        }
        return resp
    }

    private fun handleListTasks(req: BridgeHttpRequest): BridgeHttpResponse {
        val from = req.query["from"]?.takeIf { it.isNotBlank() }
        val to = req.query["to"]?.takeIf { it.isNotBlank() }
        val kw = req.query["keyword"]?.trim().orEmpty()
        val limit = (req.query["limit"]?.toIntOrNull() ?: 100).coerceIn(1, 200)
        val statusFilter = req.query["status"]
            ?.split(',')
            ?.mapNotNull { raw -> runCatching { TaskStatus.valueOf(raw.trim().uppercase()) }.getOrNull() }
            ?.toSet()
            ?.takeIf { it.isNotEmpty() }
            ?: setOf(TaskStatus.ACTIVE, TaskStatus.COMPLETED)

        val sourceTasks = taskRepository.allTasks.value.ifEmpty {
            runBlocking { taskRepository.allTasksNow() }
        }
        val matched = sourceTasks.asSequence()
            .filter { it.status in statusFilter }
            .filter { t -> from == null || t.planDate >= from }
            .filter { t -> to == null || t.planDate <= to }
            .filter { t ->
                kw.isEmpty() ||
                    t.title.contains(kw, ignoreCase = true) ||
                    t.note.contains(kw, ignoreCase = true) ||
                    t.tags.any { tag -> tag.contains(kw, ignoreCase = true) }
            }
            .sortedWith(compareByDescending<Task> { it.planDate }.thenByDescending { it.createdAt })
            .toList()
        val items = matched.take(limit)
        val page = Page(
            items = items,
            total = matched.size,
            hasMore = matched.size > limit,
        )
        audit.record(req.remoteIp, "GET tasks", true, "返回 ${items.size}/${matched.size} 条")
        return ok(json.encodeToString(page))
    }

    private fun handleGetTask(req: BridgeHttpRequest, id: String): BridgeHttpResponse {
        val task = runBlocking { taskRepository.getById(id) }
            ?: return err(404, "Not Found", "TASK_NOT_FOUND", "未找到任务：$id")
        return ok(json.encodeToString(task))
    }

    private fun handleCreateTask(req: BridgeHttpRequest): BridgeHttpResponse {
        val body = runCatching { json.decodeFromString<AgentCreateTaskRequest>(req.body) }
            .getOrElse {
                return err(400, "Bad Request", "INVALID_JSON", "请求体不是有效 JSON")
            }
        val title = body.title.trim()
        if (title.isEmpty()) {
            return err(400, "Bad Request", "EMPTY_TITLE", "title 不能为空")
        }
        val planDate = body.planDate?.trim().takeUnless { it.isNullOrEmpty() } ?: DateUtils.today()
        val task = Task(
            id = UUID.randomUUID().toString(),
            title = title,
            note = body.note,
            priority = body.priority,
            planDate = planDate,
            planEndDate = body.planEndDate?.trim()?.ifEmpty { null },
            daily = body.daily,
            tags = body.tags,
            createdAt = DateUtils.nowMillis(),
            status = TaskStatus.ACTIVE,
        )
        runBlocking { taskRepository.create(task) }
        audit.record(req.remoteIp, "POST tasks", true, "新建「${title.take(24)}」")
        return BridgeHttpResponse(201, "Created", json.encodeToString(AgentActionResponse(true, task.id, task)))
    }

    private fun handleCompleteTask(req: BridgeHttpRequest, id: String, done: Boolean): BridgeHttpResponse {
        val existing = runBlocking { taskRepository.getById(id) }
            ?: return err(404, "Not Found", "TASK_NOT_FOUND", "未找到任务：$id")
        runBlocking {
            if (done) taskRepository.complete(id) else taskRepository.uncomplete(id)
        }
        val updated = runBlocking { taskRepository.getById(id) }
        val actionLabel = if (done) "完成任务" else "撤回任务"
        audit.record(req.remoteIp, actionLabel, true, existing.title.take(24))
        return ok(json.encodeToString(AgentActionResponse(true, id, updated)))
    }

    private fun handlePatchTask(req: BridgeHttpRequest, id: String): BridgeHttpResponse {
        val existing = runBlocking { taskRepository.getById(id) }
            ?: return err(404, "Not Found", "TASK_NOT_FOUND", "未找到任务：$id")
        val patch = runCatching { json.decodeFromString<AgentPatchTaskRequest>(req.body) }
            .getOrElse {
                return err(400, "Bad Request", "INVALID_JSON", "请求体不是有效 JSON")
            }
        val nextTitle = patch.title?.trim()?.ifEmpty { existing.title } ?: existing.title
        val updated = existing.copy(
            title = nextTitle,
            note = patch.note ?: existing.note,
            priority = patch.priority ?: existing.priority,
            planDate = patch.planDate?.trim()?.ifEmpty { existing.planDate } ?: existing.planDate,
            planEndDate = if (patch.planEndDate != null) patch.planEndDate.trim().ifEmpty { null } else existing.planEndDate,
            tags = patch.tags ?: existing.tags,
        )
        runBlocking { taskRepository.create(updated) }
        audit.record(req.remoteIp, "PATCH task", true, "更新「${updated.title.take(24)}」")
        return ok(json.encodeToString(AgentActionResponse(true, id, updated)))
    }

    private fun denied(req: BridgeHttpRequest, code: String, msg: String): BridgeHttpResponse {
        audit.record(req.remoteIp, "${req.method} ${req.path}", false, msg)
        return err(403, "Forbidden", code, msg)
    }

    private fun ok(body: String) = BridgeHttpResponse(200, "OK", body)

    private fun err(code: Int, text: String, errCode: String, msg: String) = BridgeHttpResponse(
        statusCode = code,
        statusText = text,
        jsonBody = json.encodeToString(AgentErrorEnvelope(AgentErrorBody(errCode, msg))),
    )

    private fun pruneRequestCache() {
        val cutoff = System.currentTimeMillis() - 24L * 60L * 60L * 1000L
        requestCache.entries.removeIf { it.value.first < cutoff }
    }
}

private fun extractToken(req: BridgeHttpRequest): String {
    val auth = req.headers["authorization"]?.trim().orEmpty()
    if (auth.startsWith("Bearer ", ignoreCase = true)) {
        return auth.substring(7).trim()
    }
    return req.query["token"]?.trim().orEmpty()
}

private fun decodePathSegment(raw: String): String =
    runCatching { URLDecoder.decode(raw, "UTF-8") }.getOrDefault(raw)

/** 仅允许回环与私有局域网 IPv4（防止公网误暴露）。 */
internal fun isAllowedRemoteIp(rawIp: String): Boolean {
    val ip = rawIp.trim().removePrefix("::ffff:")
    if (ip.isEmpty()) return false
    if (ip == "127.0.0.1" || ip == "::1" || ip == "0:0:0:0:0:0:0:1") return true
    val p = ip.split('.').mapNotNull { it.toIntOrNull() }
    if (p.size != 4 || p.any { it !in 0..255 }) return false
    return p[0] == 10 ||
        p[0] == 127 ||
        (p[0] == 172 && p[1] in 16..31) ||
        (p[0] == 192 && p[1] == 168)
}

/** 按字节读取 HTTP 请求（兼容中文 UTF-8 Content-Length body）。 */
private fun readHttpRequest(stream: java.io.InputStream, remoteIp: String): BridgeHttpRequest? {
    val input = BufferedInputStream(stream)
    val headerBuf = ByteArrayOutputStream()
    var matched = 0
    val sep = byteArrayOf('\r'.code.toByte(), '\n'.code.toByte(), '\r'.code.toByte(), '\n'.code.toByte())
    while (headerBuf.size() < 32 * 1024) {
        val b = input.read()
        if (b < 0) return null
        headerBuf.write(b)
        matched = if (b.toByte() == sep[matched]) matched + 1 else if (b.toByte() == sep[0]) 1 else 0
        if (matched == 4) break
    }
    val headerText = headerBuf.toString(Charsets.ISO_8859_1.name())
    val lines = headerText.split("\r\n").filter { it.isNotEmpty() }
    val requestLine = lines.firstOrNull() ?: return null
    val parts = requestLine.split(' ')
    val method = parts.getOrNull(0)?.uppercase() ?: return null
    val target = parts.getOrNull(1) ?: "/"
    val path = target.substringBefore('?')
    val rawQuery = target.substringAfter('?', "")
    val query = if (rawQuery.isEmpty()) emptyMap() else rawQuery.split('&').mapNotNull { pair ->
        val idx = pair.indexOf('=')
        if (idx <= 0) null
        else {
            val k = decodePathSegment(pair.substring(0, idx))
            val v = decodePathSegment(pair.substring(idx + 1))
            k to v
        }
    }.toMap()

    val headers = HashMap<String, String>()
    for (i in 1 until lines.size) {
        val idx = lines[i].indexOf(':')
        if (idx > 0) {
            headers[lines[i].substring(0, idx).trim().lowercase()] = lines[i].substring(idx + 1).trim()
        }
    }

    val contentLength = (headers["content-length"]?.toIntOrNull() ?: 0).coerceIn(0, 1024 * 1024)
    val body = if (contentLength > 0) {
        val buf = ByteArray(contentLength)
        var read = 0
        while (read < contentLength) {
            val n = input.read(buf, read, contentLength - read)
            if (n < 0) break
            read += n
        }
        String(buf, 0, read, Charsets.UTF_8)
    } else {
        ""
    }
    return BridgeHttpRequest(method, path, query, headers, body, remoteIp)
}
