package com.infinite.progress.data.agent

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.infinite.progress.data.appDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import java.security.SecureRandom

/** 插件能力声明。严格不含删除 / 清库 / 导入等破坏性权限。 */
enum class AgentPluginCapability(val label: String) {
    TASK_READ("读取任务"),
    TASK_COMPLETE("完成 / 撤回"),
    TASK_WRITE("新建 / 编辑"),
    STATS_READ("每日统计"),
}

/**
 * 权限范围配置。
 * 安全默认值：允许「读取」与「完成任务」，关闭「写入任务」（需用户手动切换开启）。
 */
@Serializable
data class AgentPluginPermissions(
    val allowRead: Boolean = true,
    val allowComplete: Boolean = true,
    val allowWrite: Boolean = false,
) {
    val preset: PermissionPreset
        get() = when {
            allowRead && allowComplete && allowWrite -> PermissionPreset.READ_COMPLETE_WRITE
            allowRead && allowComplete && !allowWrite -> PermissionPreset.READ_COMPLETE
            allowRead && !allowComplete && !allowWrite -> PermissionPreset.READ_ONLY
            else -> PermissionPreset.CUSTOM
        }
}

enum class PermissionPreset(val label: String) {
    READ_ONLY("仅读取"),
    READ_COMPLETE("读 + 完成（默认）"),
    READ_COMPLETE_WRITE("读 + 完成 + 写入"),
    CUSTOM("自定义"),
}

/** 插件清单（仅内置注册表，不做外部动态下载）。 */
data class AgentPluginManifest(
    val id: String,
    val displayName: String,
    val subtitle: String,
    val description: String,
    val version: String,
    val protocol: String,
    val capabilities: List<AgentPluginCapability>,
    val available: Boolean = true,
)

/** 内置插件注册表。后续接入 OpenCode / 其他 Agent 时在此追加实现即可。 */
object AgentPluginRegistry {
    const val DSH_ID = "dsh"

    val builtIn: List<AgentPluginManifest> = listOf(
        AgentPluginManifest(
            id = DSH_ID,
            displayName = "DSH 协同桥",
            subtitle = "局域网 WebSocket · 配对码鉴权 · 断线自动重连",
            description = "手机主动连接电脑端 DSH 插件的 /agent/ws（仅限局域网私有网段），用电脑端配对二维码一次配对；前台服务保持连接、断线自动重连，供 DSH 查询任务、打卡完成或（手动开启写入后）新建/编辑任务。",
            version = "2.0.0",
            protocol = "WS_LAN v2",
            capabilities = listOf(
                AgentPluginCapability.TASK_READ,
                AgentPluginCapability.TASK_COMPLETE,
                AgentPluginCapability.TASK_WRITE,
                AgentPluginCapability.STATS_READ,
            ),
            available = true,
        ),
    )

    fun findById(id: String): AgentPluginManifest? = builtIn.firstOrNull { it.id == id }
}

/** 持久化插件开关、权限与电脑端配对信息（存现有 appDataStore，不升 SQLite schema）。 */
data class AgentPluginConfig(
    val enabled: Boolean = false,
    /** 旧版「手机监听 HTTP」模式的授权 Token，仅保留字段兼容旧 DataStore，不再使用。 */
    val token: String = "",
    /** 旧版固定端口，仅保留字段兼容旧 DataStore，不再使用。 */
    val preferredPort: Int = 0,
    val permissions: AgentPluginPermissions = AgentPluginPermissions(),
    /** 电脑端 DSH 插件面板地址（WebSocket 服务端 host:port）。 */
    val pcHost: String = "",
    val pcPort: Int = DEFAULT_PC_PORT,
    /** 电脑端配对二维码里的配对 Token，用于 `/agent/ws?token=` 握手鉴权。 */
    val pcToken: String = "",
) {
    val paired: Boolean
        get() = pcHost.isNotBlank() && pcPort in 1..65535 && pcToken.isNotBlank()

    companion object {
        const val DEFAULT_PC_PORT = 8790
    }
}

class AgentPluginStore(private val context: Context) {
    private object K {
        val ENABLED = booleanPreferencesKey("agent_plugin_dsh_enabled")
        val TOKEN = stringPreferencesKey("agent_plugin_dsh_token")
        val PORT = intPreferencesKey("agent_plugin_dsh_port")
        val ALLOW_READ = booleanPreferencesKey("agent_plugin_dsh_allow_read")
        val ALLOW_COMPLETE = booleanPreferencesKey("agent_plugin_dsh_allow_complete")
        val ALLOW_WRITE = booleanPreferencesKey("agent_plugin_dsh_allow_write")
        val PC_HOST = stringPreferencesKey("agent_plugin_pc_host")
        val PC_PORT = intPreferencesKey("agent_plugin_pc_port")
        val PC_TOKEN = stringPreferencesKey("agent_plugin_pc_token")
    }

    val config: Flow<AgentPluginConfig> = context.appDataStore.data.map { p ->
        AgentPluginConfig(
            enabled = p[K.ENABLED] ?: false,
            token = p[K.TOKEN] ?: "",
            preferredPort = p[K.PORT] ?: 0,
            permissions = AgentPluginPermissions(
                allowRead = p[K.ALLOW_READ] ?: true,
                allowComplete = p[K.ALLOW_COMPLETE] ?: true,
                allowWrite = p[K.ALLOW_WRITE] ?: false,
            ),
            pcHost = p[K.PC_HOST] ?: "",
            pcPort = p[K.PC_PORT] ?: AgentPluginConfig.DEFAULT_PC_PORT,
            pcToken = p[K.PC_TOKEN] ?: "",
        )
    }

    suspend fun saveEnabled(enabled: Boolean, token: String? = null, port: Int? = null) {
        context.appDataStore.edit { p ->
            p[K.ENABLED] = enabled
            if (token != null) p[K.TOKEN] = token
            if (port != null) p[K.PORT] = port
        }
    }

    suspend fun saveToken(token: String) {
        context.appDataStore.edit { p -> p[K.TOKEN] = token }
    }

    suspend fun savePermissions(perms: AgentPluginPermissions) {
        context.appDataStore.edit { p ->
            p[K.ALLOW_READ] = perms.allowRead
            p[K.ALLOW_COMPLETE] = perms.allowComplete
            p[K.ALLOW_WRITE] = perms.allowWrite
        }
    }

    /** 保存扫码得到的电脑端地址与配对 Token，并默认开启协同桥。 */
    suspend fun savePcTarget(host: String, port: Int, token: String, enabled: Boolean = true) {
        context.appDataStore.edit { p ->
            p[K.PC_HOST] = host.trim()
            p[K.PC_PORT] = port
            p[K.PC_TOKEN] = token.trim()
            p[K.ENABLED] = enabled
        }
    }

    /** 解除电脑端配对并关闭协同桥。 */
    suspend fun clearPcTarget() {
        context.appDataStore.edit { p ->
            p[K.PC_HOST] = ""
            p[K.PC_PORT] = AgentPluginConfig.DEFAULT_PC_PORT
            p[K.PC_TOKEN] = ""
            p[K.ENABLED] = false
        }
    }
}

/** 生成 16 位 URL-safe 十六进制授权 token（既够长又方便拼进短 QR 码）。 */
internal fun generateAgentToken(): String {
    val bytes = ByteArray(8)
    SecureRandom().nextBytes(bytes)
    return bytes.joinToString("") { "%02x".format(it) }
}
