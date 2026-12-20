package com.infinite.progress.data.agent

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.infinite.progress.data.appDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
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
            subtitle = "局域网 HTTP · 配对码鉴权 · 实时联动任务",
            description = "在手机端开启 0.0.0.0 本地 HTTP 服务（仅限同 Wi-Fi 私有网段与本机回环），" +
                "开启时自动生成随机授权 Token，供 DSH 查询任务、打卡完成或（手动开启写入后）新建/编辑任务。",
            version = "1.0.0",
            protocol = "HTTP_LAN v1",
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

/** 持久化插件开关、权限与当前授权 token（存现有 appDataStore，不升 SQLite schema）。 */
data class AgentPluginConfig(
    val enabled: Boolean = false,
    val token: String = "",
    val preferredPort: Int = 0,
    val permissions: AgentPluginPermissions = AgentPluginPermissions(),
)

class AgentPluginStore(private val context: Context) {
    private object K {
        val ENABLED = booleanPreferencesKey("agent_plugin_dsh_enabled")
        val TOKEN = stringPreferencesKey("agent_plugin_dsh_token")
        val PORT = intPreferencesKey("agent_plugin_dsh_port")
        val ALLOW_READ = booleanPreferencesKey("agent_plugin_dsh_allow_read")
        val ALLOW_COMPLETE = booleanPreferencesKey("agent_plugin_dsh_allow_complete")
        val ALLOW_WRITE = booleanPreferencesKey("agent_plugin_dsh_allow_write")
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
}

/** 生成 16 位 URL-safe 十六进制授权 token（既够长又方便拼进短 QR 码）。 */
internal fun generateAgentToken(): String {
    val bytes = ByteArray(8)
    SecureRandom().nextBytes(bytes)
    return bytes.joinToString("") { "%02x".format(it) }
}
