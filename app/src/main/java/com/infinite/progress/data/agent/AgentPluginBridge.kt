package com.infinite.progress.data.agent

import com.infinite.progress.data.AppJson
import com.infinite.progress.data.TaskRepository
import com.infinite.progress.data.model.DailyTaskTally
import com.infinite.progress.data.model.Page
import com.infinite.progress.data.model.Priority
import com.infinite.progress.data.model.Task
import com.infinite.progress.data.model.TaskStatus
import com.infinite.progress.util.DateUtils
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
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

/**
 * 当前协同桥运行态快照（v2：手机作为 WebSocket 客户端主动连接电脑端 DSH 插件）。
 * 由 [AgentBridgeClient] 维护，UI / 通知直接读 [statusText]。
 */
data class AgentBridgeState(
    val enabled: Boolean = false,
    val configured: Boolean = false,
    val connecting: Boolean = false,
    val connected: Boolean = false,
    val pcHost: String = "",
    val pcPort: Int = 0,
    val connectedAt: Long = 0L,
    val lastMessageAt: Long = 0L,
    val retryAttempt: Int = 0,
    /** 息屏且电脑端连续离线达到阈值后挂起重试，等待亮屏/解锁/切网/回到 App 再立即重连。 */
    val waitingForWake: Boolean = false,
    val error: String? = null,
) {
    val pcLabel: String?
        get() = if (configured && pcHost.isNotBlank() && pcPort > 0) "$pcHost:$pcPort" else null

    val statusText: String
        get() = when {
            !enabled -> "未开启"
            !configured -> "未配对电脑端"
            connected -> "已连接电脑端 · ${pcLabel ?: ""}"
            connecting -> "正在连接 ${pcLabel ?: "电脑端"}…"
            waitingForWake -> "电脑端离线，息屏暂停重试（亮屏或切网后自动重连）"
            retryAttempt > 0 -> "连接断开，正在重试（第 $retryAttempt 次）"
            else -> "等待连接 ${pcLabel ?: "电脑端"}"
        }
}

/** HTTP 响应容器（便于纯 JVM 单测直接调用路由分发）。 */
internal data class BridgeHttpResponse(
    val statusCode: Int,
    val statusText: String,
    val jsonBody: String,
)

/** 解析后的 HTTP 请求（便于单测；WS 转发过来的请求也会组装成这个结构）。 */
internal data class BridgeHttpRequest(
    val method: String,
    val path: String,
    val query: Map<String, String>,
    val headers: Map<String, String>,
    val body: String,
    val remoteIp: String,
)

/**
 * 协同桥请求路由：把 `/agent/v1/...` 的请求落到 [TaskRepository]。
 *
 * 传输层已改为「手机主动连电脑端的 WebSocket」（见 [AgentWsConnection] / [AgentBridgeClient]），
 * 本类只保留路由、权限校验、幂等去重等纯逻辑：
 * - 经 WebSocket 转发来的请求已由插件端配对 Token 鉴权（`trusted=true`），不再重复校验来源 IP / Token；
 * - 直接调用 [dispatch]（单测 / 其它传输）时仍执行私有网段来源 + Bearer Token 校验；
 * - 严格走 [TaskRepository] 唯一写入口，只读/完成/写入受独立开关控制，绝不暴露 delete/clearAll/importFrom。
 */
class AgentPluginBridge(
    private val taskRepository: TaskRepository,
    private val audit: AgentPluginAudit,
    private val json: Json = AppJson,
) {
    @Volatile
    private var currentToken: String = ""

    @Volatile
    private var currentPermissions: AgentPluginPermissions = AgentPluginPermissions()

    // 幂等去重：X-Request-Id → (记录时间戳, 响应快照)，窗口 24h
    private val requestCache = ConcurrentHashMap<String, Pair<Long, BridgeHttpResponse>>()

    fun updatePermissions(permissions: AgentPluginPermissions) {
        currentPermissions = permissions
    }

    /** 旧版 HTTP 直连模式的授权 Token（保留给单测 / 兼容旧调用）。 */
    fun rotateToken(newToken: String) {
        currentToken = newToken
        requestCache.clear()
        audit.record("本地", "轮换授权 Token", true, "旧 Token 已立即失效")
    }

    internal fun dispatch(req: BridgeHttpRequest, trusted: Boolean = false): BridgeHttpResponse {
        if (req.method == "OPTIONS") {
            return BridgeHttpResponse(204, "No Content", "")
        }

        if (!trusted) {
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
