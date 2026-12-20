package com.infinite.progress.data.agent

import com.infinite.progress.data.TaskRepository
import com.infinite.progress.data.model.DailyTaskTally
import com.infinite.progress.data.model.DayActivity
import com.infinite.progress.data.model.StatsOverview
import com.infinite.progress.data.model.Task
import com.infinite.progress.data.model.TaskQuery
import com.infinite.progress.data.model.TaskStatus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentPluginBridgeTest {
    private class FakeTaskRepo(initial: List<Task> = emptyList()) : TaskRepository {
        private val state = MutableStateFlow(initial)
        override val allTasks: StateFlow<List<Task>> = state
        var createCount = 0
        var completeCount = 0

        override fun observeTasks(query: TaskQuery): Flow<List<Task>> = flowOf(state.value)
        override suspend fun create(task: Task) {
            createCount++
            state.value = state.value.filterNot { it.id == task.id } + task
        }
        override suspend fun complete(id: String) {
            completeCount++
            state.value = state.value.map {
                if (it.id == id) it.copy(status = TaskStatus.COMPLETED) else it
            }
        }
        override suspend fun uncomplete(id: String) {
            state.value = state.value.map {
                if (it.id == id) it.copy(status = TaskStatus.ACTIVE) else it
            }
        }
        override suspend fun postpone(id: String) {}
        override suspend fun abandon(id: String) {}
        override suspend fun restore(id: String) {}
        override suspend fun archive(id: String) {}
        override suspend fun unarchive(id: String) {}
        override suspend fun delete(id: String) = error("delete must never be called by plugin bridge")
        override suspend fun reorder(orderedIds: List<String>) {}
        override suspend fun getById(id: String): Task? = state.value.firstOrNull { it.id == id }
        override suspend fun statsOverview(): StatsOverview = StatsOverview()
        override suspend fun dailyTally(): List<DailyTaskTally> = emptyList()
        override suspend fun heatmap(year: Int): List<DayActivity> = emptyList()
        override suspend fun rollDaily() {}
        override fun refresh() {}
    }

    private fun req(
        method: String,
        path: String,
        token: String? = "tok-1234",
        body: String = "",
        remoteIp: String = "192.168.1.20",
        headers: Map<String, String> = emptyMap(),
    ): BridgeHttpRequest {
        val allHeaders = headers.toMutableMap()
        if (token != null) allHeaders["authorization"] = "Bearer $token"
        return BridgeHttpRequest(method, path, emptyMap(), allHeaders, body, remoteIp)
    }

    @Test
    fun defaultPermissionsAllowReadAndCompleteButDenyWrite() {
        val perms = AgentPluginPermissions()
        assertTrue(perms.allowRead)
        assertTrue(perms.allowComplete)
        assertFalse(perms.allowWrite)
        assertEquals(PermissionPreset.READ_COMPLETE, perms.preset)
    }

    @Test
    fun remoteIpAllowlistRejectsPublicAddresses() {
        assertTrue(isAllowedRemoteIp("127.0.0.1"))
        assertTrue(isAllowedRemoteIp("::1"))
        assertTrue(isAllowedRemoteIp("192.168.31.10"))
        assertTrue(isAllowedRemoteIp("10.0.0.5"))
        assertTrue(isAllowedRemoteIp("172.16.0.9"))
        assertTrue(isAllowedRemoteIp("::ffff:192.168.1.5"))
        assertFalse(isAllowedRemoteIp("8.8.8.8"))
        assertFalse(isAllowedRemoteIp("172.32.0.1"))
    }

    @Test
    fun bridgeEnforcesTokenAndPermissionsAndBlocksDelete() {
        val repo = FakeTaskRepo(
            listOf(Task(id = "t1", title = "练琴", planDate = "2026-12-20", createdAt = 1L)),
        )
        val bridge = AgentPluginBridge(repo, AgentPluginAudit())
        bridge.rotateToken("tok-1234")
        bridge.updatePermissions(AgentPluginPermissions())

        // 错 token → 401
        assertEquals(401, bridge.dispatch(req("GET", "/agent/v1/tasks", token = "bad")).statusCode)
        // 公网来源 → 403
        assertEquals(403, bridge.dispatch(req("GET", "/agent/v1/tasks", remoteIp = "8.8.8.8")).statusCode)
        // 默认允许读取
        assertEquals(200, bridge.dispatch(req("GET", "/agent/v1/tasks")).statusCode)
        // 默认禁止新建写入
        assertEquals(403, bridge.dispatch(req("POST", "/agent/v1/tasks", body = """{"title":"x"}""")).statusCode)
        // 默认允许完成
        assertEquals(200, bridge.dispatch(req("POST", "/agent/v1/tasks/t1/complete")).statusCode)
        assertEquals(1, repo.completeCount)
        // 永远禁止删除
        assertEquals(403, bridge.dispatch(req("DELETE", "/agent/v1/tasks/t1")).statusCode)

        // 手动切开写入权限后，POST 新建与幂等去重生效
        bridge.updatePermissions(AgentPluginPermissions(allowRead = true, allowComplete = true, allowWrite = true))
        val createReq = req(
            "POST",
            "/agent/v1/tasks",
            body = """{"title":"新任务","planDate":"2026-12-20"}""",
            headers = mapOf("x-request-id" to "req-1"),
        )
        assertEquals(201, bridge.dispatch(createReq).statusCode)
        assertEquals(201, bridge.dispatch(createReq).statusCode)
        assertEquals(1, repo.createCount)
    }
}
