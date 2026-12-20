package com.infinite.progress.ui.screen.agent

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.infinite.progress.data.agent.AgentAuditEntry
import com.infinite.progress.data.agent.AgentBridgeState
import com.infinite.progress.data.agent.AgentPluginConfig
import com.infinite.progress.data.agent.AgentPluginPermissions
import com.infinite.progress.data.agent.AgentPluginPairing
import com.infinite.progress.data.agent.AgentPluginPairingClient
import com.infinite.progress.data.agent.AgentPluginRegistry
import com.infinite.progress.data.agent.PermissionPreset
import com.infinite.progress.data.agent.generateAgentToken
import com.infinite.progress.data.model.Priority
import com.infinite.progress.data.model.Task
import com.infinite.progress.data.model.TaskStatus
import com.infinite.progress.di.ServiceLocator
import com.infinite.progress.util.DateUtils
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

data class AgentPluginUiState(
    val config: AgentPluginConfig = AgentPluginConfig(),
    val bridge: AgentBridgeState = AgentBridgeState(),
    val todayTasks: List<Task> = emptyList(),
    val auditEntries: List<AgentAuditEntry> = emptyList(),
    val message: String? = null,
    /** 正在向 DSH 插件端提交反向配对。 */
    val pairingBusy: Boolean = false,
    /** 最近一次反向配对成功的插件端地址（http://host:port）。 */
    val pairedPcUrl: String? = null,
)

class AgentPluginViewModel : ViewModel() {
    private val store = ServiceLocator.agentPluginStore
    private val bridge = ServiceLocator.agentPluginBridge
    private val audit = ServiceLocator.agentPluginAudit
    private val taskRepo = ServiceLocator.taskRepository

    private val _ui = MutableStateFlow(AgentPluginUiState())
    val ui: StateFlow<AgentPluginUiState> = _ui.asStateFlow()

    val plugins = AgentPluginRegistry.builtIn

    init {
        viewModelScope.launch {
            store.config.collect { cfg ->
                _ui.update { it.copy(config = cfg) }
                bridge.updatePermissions(cfg.permissions)
            }
        }
        viewModelScope.launch {
            bridge.state.collect { b -> _ui.update { it.copy(bridge = b) } }
        }
        viewModelScope.launch {
            audit.entries.collect { list -> _ui.update { it.copy(auditEntries = list) } }
        }
        viewModelScope.launch {
            taskRepo.allTasks.collect { all ->
                val today = DateUtils.today()
                val items = all.filter { t ->
                    t.status == TaskStatus.ACTIVE && (t.planDate == today || (t.daily && t.planDate <= today))
                }.sortedWith(compareBy<Task> { it.sort }.thenByDescending { it.createdAt })
                _ui.update { it.copy(todayTasks = items) }
            }
        }
    }

    /** 开关插件：开启时自动生成授权 Token（若已有则保留，避免重复配对）并启动 0.0.0.0 局域网服务。 */
    fun setEnabled(enable: Boolean) = viewModelScope.launch {
        val cfg = _ui.value.config
        if (enable) {
            val token = cfg.token.ifBlank { generateAgentToken() }
            val result = bridge.start(
                token = token,
                permissions = cfg.permissions,
                preferredPort = cfg.preferredPort,
            )
            result.onSuccess { st ->
                store.saveEnabled(enabled = true, token = st.token, port = st.port)
                _ui.update {
                    it.copy(
                        message = if (st.lanHost != null) {
                            "已开启协同桥并自动生成授权码（${st.lanHost}:${st.port}）"
                        } else {
                            "已开启本机监听（127.0.0.1:${st.port}），连上 Wi-Fi 后重启服务可局域网访问"
                        },
                    )
                }
            }.onFailure { err ->
                store.saveEnabled(enabled = false)
                _ui.update { it.copy(message = "启动失败：${err.message ?: "未知错误"}") }
            }
        } else {
            bridge.stop()
            store.saveEnabled(enabled = false)
            _ui.update { it.copy(message = "已关闭 DSH 协同桥") }
        }
    }

    /** 轮换授权 Token：旧 Token 立即失效。 */
    fun rotateToken() = viewModelScope.launch {
        val next = generateAgentToken()
        store.saveToken(next)
        bridge.rotateToken(next)
        _ui.update { it.copy(message = "已重新生成授权 Token，旧 Token 已失效") }
    }

    /**
     * 反向配对：扫描 / 粘贴 DSH 插件端展示的配对二维码后，把手机端当前局域网地址与授权 Token
     * POST 到插件端的 `/api/pair`（插件端配对 Token 校验通过即保存连接信息）。
     */
    fun pairWithPlugin(raw: String) = viewModelScope.launch {
        val pairing = AgentPluginPairing.parse(raw)
        if (pairing == null) {
            _ui.update { it.copy(message = "配对码无效：请扫描 DSH 插件端「配对二维码」，或粘贴完整插件配对码") }
            return@launch
        }
        val st = _ui.value.bridge
        val phoneUrl = st.lanUrl
        if (!st.running || phoneUrl == null) {
            _ui.update { it.copy(message = "请先打开上方「局域网服务」开关，并确认手机与电脑在同一 Wi-Fi") }
            return@launch
        }
        _ui.update { it.copy(pairingBusy = true, message = "正在向 ${pairing.host}:${pairing.port} 发送配对信息…") }
        val result = withContext(Dispatchers.IO) {
            AgentPluginPairingClient.submit(pairing, phoneUrl, st.token)
        }
        audit.record("本地", "扫码配对 DSH 插件", result.ok, "${pairing.host}:${pairing.port}")
        _ui.update {
            it.copy(
                pairingBusy = false,
                pairedPcUrl = if (result.ok) pairing.baseUrl else it.pairedPcUrl,
                message = result.message,
            )
        }
    }

    /** 快捷切换权限档位。 */
    fun applyPreset(preset: PermissionPreset) = viewModelScope.launch {
        val next = when (preset) {
            PermissionPreset.READ_ONLY -> AgentPluginPermissions(allowRead = true, allowComplete = false, allowWrite = false)
            PermissionPreset.READ_COMPLETE -> AgentPluginPermissions(allowRead = true, allowComplete = true, allowWrite = false)
            PermissionPreset.READ_COMPLETE_WRITE -> AgentPluginPermissions(allowRead = true, allowComplete = true, allowWrite = true)
            PermissionPreset.CUSTOM -> return@launch
        }
        savePermissions(next)
    }

    fun setPermissions(read: Boolean? = null, complete: Boolean? = null, write: Boolean? = null) = viewModelScope.launch {
        val cur = _ui.value.config.permissions
        val next = cur.copy(
            allowRead = read ?: cur.allowRead,
            allowComplete = complete ?: cur.allowComplete,
            allowWrite = write ?: cur.allowWrite,
        )
        savePermissions(next)
    }

    private suspend fun savePermissions(next: AgentPluginPermissions) {
        store.savePermissions(next)
        bridge.updatePermissions(next)
        audit.record(
            "本地",
            "变更权限",
            true,
            "读=${if (next.allowRead) "开" else "关"} · 完成=${if (next.allowComplete) "开" else "关"} · 写入=${if (next.allowWrite) "开" else "关"}",
        )
    }

    fun toggleComplete(task: Task) = viewModelScope.launch {
        val today = DateUtils.today()
        val isDoneToday = task.daily && task.lastDoneDate == today
        if (isDoneToday) {
            taskRepo.uncomplete(task.id)
            audit.record("面板", "撤回完成", true, task.title.take(24))
        } else {
            taskRepo.complete(task.id)
            audit.record("面板", "打卡完成", true, task.title.take(24))
        }
    }

    fun quickCreate(title: String) = viewModelScope.launch {
        val trimmed = title.trim()
        if (trimmed.isEmpty()) return@launch
        val task = Task(
            id = UUID.randomUUID().toString(),
            title = trimmed,
            priority = Priority.MEDIUM,
            planDate = DateUtils.today(),
            createdAt = DateUtils.nowMillis(),
            status = TaskStatus.ACTIVE,
        )
        taskRepo.create(task)
        audit.record("面板", "新建任务", true, trimmed.take(24))
        _ui.update { it.copy(message = "已新建「$trimmed」") }
    }

    fun clearAudit() {
        audit.clear()
    }

    fun consumeMessage() {
        _ui.update { it.copy(message = null) }
    }
}
