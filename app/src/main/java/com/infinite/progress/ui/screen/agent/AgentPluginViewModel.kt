package com.infinite.progress.ui.screen.agent

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.infinite.progress.data.agent.AgentAuditEntry
import com.infinite.progress.data.agent.AgentBridgeState
import com.infinite.progress.data.agent.AgentPluginConfig
import com.infinite.progress.data.agent.AgentPluginPermissions
import com.infinite.progress.data.agent.AgentPluginPairing
import com.infinite.progress.data.agent.AgentPluginRegistry
import com.infinite.progress.data.agent.PermissionPreset
import com.infinite.progress.data.model.Priority
import com.infinite.progress.data.model.Task
import com.infinite.progress.data.model.TaskStatus
import com.infinite.progress.di.ServiceLocator
import com.infinite.progress.util.AgentBridgeService
import com.infinite.progress.util.DateUtils
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

data class AgentPluginUiState(
    val config: AgentPluginConfig = AgentPluginConfig(),
    val bridge: AgentBridgeState = AgentBridgeState(),
    val todayTasks: List<Task> = emptyList(),
    val auditEntries: List<AgentAuditEntry> = emptyList(),
    val message: String? = null,
    /** 正在保存配对并准备连接电脑端。 */
    val pairingBusy: Boolean = false,
)

class AgentPluginViewModel : ViewModel() {
    private val store = ServiceLocator.agentPluginStore
    private val client = ServiceLocator.agentBridgeClient
    private val audit = ServiceLocator.agentPluginAudit
    private val taskRepo = ServiceLocator.taskRepository
    private val appContext = ServiceLocator.appContext

    private val _ui = MutableStateFlow(AgentPluginUiState())
    val ui: StateFlow<AgentPluginUiState> = _ui.asStateFlow()

    val plugins = AgentPluginRegistry.builtIn

    init {
        // 连接状态由前台服务（AgentBridgeService）驱动：它收集 store.config → client.sync。
        // 这里只做 UI 镜像，不直接起连接，避免和 Service 生命周期打架。
        viewModelScope.launch {
            store.config.collect { cfg ->
                _ui.update { it.copy(config = cfg) }
            }
        }
        viewModelScope.launch {
            client.state.collect { b -> _ui.update { it.copy(bridge = b) } }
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

    /** 开关协同桥：开启时由前台服务维持「手机 → 电脑端」WebSocket 连接并自动重连。 */
    fun setEnabled(enable: Boolean) = viewModelScope.launch {
        val cfg = _ui.value.config
        if (enable) {
            if (!cfg.paired) {
                _ui.update { it.copy(message = "请先扫描 / 粘贴电脑端 DSH 面板上的配对二维码") }
                return@launch
            }
            store.saveEnabled(true)
            AgentBridgeService.start(appContext)
            _ui.update { it.copy(message = "已开启协同桥，正在连接电脑端 ${cfg.pcHost}:${cfg.pcPort}…") }
        } else {
            AgentBridgeService.stop(appContext)
            store.saveEnabled(false)
            _ui.update { it.copy(message = "已关闭 DSH 协同桥") }
        }
    }

    /**
     * 扫码 / 粘贴电脑端配对码：保存电脑端地址与配对 Token 并启动前台服务连接。
     * 配对码来自电脑端 DSH「喵步同行」面板的二维码（meowpace://pair?host=..&port=..&token=..）。
     */
    fun pairWithPlugin(raw: String) = viewModelScope.launch {
        val pairing = AgentPluginPairing.parse(raw)
        if (pairing == null) {
            _ui.update { it.copy(message = "配对码无效：请扫描电脑端 DSH 面板的配对二维码，或粘贴完整配对码（meowpace://pair?...）") }
            return@launch
        }
        _ui.update { it.copy(pairingBusy = true, message = "已读取电脑端 ${pairing.host}:${pairing.port}，正在保存配对…") }
        store.savePcTarget(pairing.host, pairing.port, pairing.token, enabled = true)
        AgentBridgeService.start(appContext)
        audit.record("本地", "配对 DSH 插件", true, "${pairing.host}:${pairing.port}")
        _ui.update { it.copy(pairingBusy = false, message = "配对已保存，正在连接 ${pairing.host}:${pairing.port}…") }
    }

    /** 解除电脑端配对：清空地址与配对 Token，并关闭连接。 */
    fun unpair() = viewModelScope.launch {
        AgentBridgeService.stop(appContext)
        store.clearPcTarget()
        audit.record("本地", "解除 DSH 配对", true, "已清除电脑端地址与配对 Token")
        _ui.update { it.copy(message = "已解除电脑端配对") }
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
        // 写入 DataStore 后，前台服务的 config 收集器会调用 client.sync → 把新权限发给电脑端。
        store.savePermissions(next)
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
