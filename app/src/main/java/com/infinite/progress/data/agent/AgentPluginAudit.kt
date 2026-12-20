package com.infinite.progress.data.agent

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 一次 Agent 联动操作的内存审计记录（环形保留最近 200 条）。 */
data class AgentAuditEntry(
    val id: Long,
    val timeMillis: Long,
    val source: String,
    val action: String,
    val ok: Boolean,
    val detail: String,
)

class AgentPluginAudit(private val maxEntries: Int = 200) {
    private val lock = Any()
    private var seq = 0L
    private val buffer = ArrayDeque<AgentAuditEntry>(maxEntries)
    private val _entries = MutableStateFlow<List<AgentAuditEntry>>(emptyList())
    val entries: StateFlow<List<AgentAuditEntry>> = _entries.asStateFlow()

    fun record(source: String, action: String, ok: Boolean, detail: String) {
        synchronized(lock) {
            val entry = AgentAuditEntry(
                id = ++seq,
                timeMillis = System.currentTimeMillis(),
                source = source,
                action = action,
                ok = ok,
                detail = detail,
            )
            buffer.addFirst(entry)
            while (buffer.size > maxEntries) {
                buffer.removeLast()
            }
            _entries.value = buffer.toList()
        }
    }

    fun clear() {
        synchronized(lock) {
            buffer.clear()
            _entries.value = emptyList()
        }
    }
}
