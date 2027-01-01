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
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.BufferedInputStream
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** 纯 JVM 的极简 WebSocket 服务端（仅测试用）：校验 token、读客户端掩码帧、发服务端非掩码帧。 */
private class FakeWsServer(var expectedToken: String = "tok-123") : AutoCloseable {
    private val server = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
    private val pool = Executors.newCachedThreadPool()
    private val clients = CopyOnWriteArrayList<Socket>()
    private val writeLock = Any()
    val port: Int get() = server.localPort
    val received = LinkedBlockingQueue<String>()
    val pongCount = AtomicInteger(0)
    @Volatile var rejectStatus: Int? = null
    @Volatile var connections = AtomicInteger(0)

    fun start() {
        pool.execute {
            while (!server.isClosed) {
                val s = try {
                    server.accept()
                } catch (_: Exception) {
                    break
                }
                clients.add(s)
                pool.execute { serve(s) }
            }
        }
    }

    private fun serve(s: Socket) {
        try {
            val input = BufferedInputStream(s.getInputStream())
            val out = s.getOutputStream()
            val requestLine = readLine(input) ?: return
            val headers = HashMap<String, String>()
            while (true) {
                val line = readLine(input) ?: break
                if (line.isEmpty()) break
                val idx = line.indexOf(':')
                if (idx > 0) headers[line.substring(0, idx).trim().lowercase()] = line.substring(idx + 1).trim()
            }
            val path = requestLine.split(' ').getOrNull(1) ?: ""
            val token = path.substringAfter("token=", "").substringBefore('&')
            val reject = rejectStatus
            if (reject != null || token != expectedToken) {
                val code = reject ?: 401
                out.write("HTTP/1.1 $code Unauthorized\r\nConnection: close\r\nContent-Length: 0\r\n\r\n".toByteArray())
                out.flush()
                s.close()
                return
            }
            val key = headers["sec-websocket-key"] ?: return
            val accept = Base64.getEncoder().encodeToString(
                MessageDigest.getInstance("SHA-1")
                    .digest((key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").toByteArray()),
            )
            out.write(
                ("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n" +
                    "Sec-WebSocket-Accept: $accept\r\n\r\n").toByteArray(),
            )
            out.flush()
            connections.incrementAndGet()
            while (!s.isClosed) {
                val b0 = input.read()
                if (b0 < 0) break
                val b1 = input.read()
                if (b1 < 0) break
                val opcode = b0 and 0x0f
                var len = (b1 and 0x7f).toLong()
                if (len == 126L) len = ((input.read() shl 8) or input.read()).toLong()
                if (len == 127L) {
                    var v = 0L
                    repeat(8) { v = (v shl 8) or input.read().toLong() }
                    len = v
                }
                val mask = ByteArray(4)
                readFully(input, mask)
                val payload = ByteArray(len.toInt())
                readFully(input, payload)
                for (i in payload.indices) payload[i] = (payload[i].toInt() xor mask[i and 3].toInt()).toByte()
                when (opcode) {
                    0x1 -> received.offer(String(payload))
                    0x8 -> break
                    0x9 -> synchronized(writeLock) { sendFrame(out, 0xA, payload) }
                    0xA -> pongCount.incrementAndGet()
                }
            }
        } catch (_: Exception) {
            // 连接关闭/测试结束
        } finally {
            runCatching { s.close() }
            clients.remove(s)
        }
    }

    fun sendText(text: String) = broadcast(0x1, text.toByteArray())

    fun sendPing() = broadcast(0x9, byteArrayOf(1, 2, 3))

    private fun broadcast(opcode: Int, payload: ByteArray) {
        val alive = clients.toList()
        synchronized(writeLock) {
            alive.forEach { s -> runCatching { sendFrame(s.getOutputStream(), opcode, payload) } }
        }
    }

    private fun sendFrame(out: java.io.OutputStream, opcode: Int, payload: ByteArray) {
        val header = ByteArray(2 + 8)
        var n = 0
        header[n++] = (0x80 or (opcode and 0x0f)).toByte()
        val len = payload.size
        when {
            len < 126 -> header[n++] = len.toByte()
            len < 65536 -> {
                header[n++] = 126
                header[n++] = ((len ushr 8) and 0xff).toByte()
                header[n++] = (len and 0xff).toByte()
            }
            else -> {
                header[n++] = 127
                for (i in 7 downTo 0) header[n++] = ((len.toLong() ushr (i * 8)) and 0xff).toByte()
            }
        }
        out.write(header, 0, n)
        out.write(payload)
        out.flush()
    }

    fun nextMessage(timeoutMs: Long = 3000): String? = received.poll(timeoutMs, TimeUnit.MILLISECONDS)

    fun closeClients() {
        clients.toList().forEach { runCatching { it.close() } }
    }

    override fun close() {
        runCatching { server.close() }
        closeClients()
        pool.shutdownNow()
    }

    private fun readLine(input: InputStream): String? {
        val sb = StringBuilder()
        while (true) {
            val b = input.read()
            if (b < 0) return if (sb.isEmpty()) null else sb.toString()
            if (b == '\n'.code) {
                if (sb.isNotEmpty() && sb[sb.length - 1] == '\r') sb.setLength(sb.length - 1)
                return sb.toString()
            }
            sb.append(b.toChar())
        }
    }

    private fun readFully(input: InputStream, buf: ByteArray) {
        var off = 0
        while (off < buf.size) {
            val n = input.read(buf, off, buf.size - off)
            if (n < 0) throw java.io.EOFException()
            off += n
        }
    }
}

private class FakeAgentRepo(initial: List<Task> = emptyList()) : TaskRepository {
    private val state = MutableStateFlow(initial)
    override val allTasks: StateFlow<List<Task>> = state
    var createCount = 0
    override fun observeTasks(query: TaskQuery): Flow<List<Task>> = flowOf(state.value)
    override suspend fun create(task: Task) {
        createCount++
        state.value = state.value.filterNot { it.id == task.id } + task
    }
    override suspend fun complete(id: String) {
        state.value = state.value.map { if (it.id == id) it.copy(status = TaskStatus.COMPLETED) else it }
    }
    override suspend fun uncomplete(id: String) {
        state.value = state.value.map { if (it.id == id) it.copy(status = TaskStatus.ACTIVE) else it }
    }
    override suspend fun postpone(id: String) {}
    override suspend fun abandon(id: String) {}
    override suspend fun restore(id: String) {}
    override suspend fun archive(id: String) {}
    override suspend fun unarchive(id: String) {}
    override suspend fun delete(id: String) = error("delete must never be called")
    override suspend fun reorder(orderedIds: List<String>) {}
    override suspend fun getById(id: String): Task? = state.value.firstOrNull { it.id == id }
    override suspend fun statsOverview(): StatsOverview = StatsOverview()
    override suspend fun dailyTally(): List<DailyTaskTally> = emptyList()
    override suspend fun heatmap(year: Int): List<DayActivity> = emptyList()
    override suspend fun rollDaily() {}
    override fun refresh() {}
}

class AgentBridgeClientTest {

    @Test
    fun reconnectBackoffGrowsExponentiallyAndCapsWithSmallJitter() {
        // 短间隔精确：1s → 2s；超过 2 秒开始带 ±15% 抖动（4s → 3.4~4.6s）
        assertEquals(1000L, bridgeBackoffDelayMs(1, 1000L, 300_000L))
        assertEquals(2000L, bridgeBackoffDelayMs(2, 1000L, 300_000L))
        val third = bridgeBackoffDelayMs(3, 1000L, 300_000L)
        assertTrue("third=$third", third in 3_400L..4_600L)
        // 长间隔封顶 5 分钟，带 ±15% 抖动
        val capped = bridgeBackoffDelayMs(12, 1000L, 300_000L)
        assertTrue("capped=$capped", capped in 255_000L..345_000L)
        val capped2 = bridgeBackoffDelayMs(30, 1000L, 300_000L)
        assertTrue("capped2=$capped2", capped2 in 255_000L..345_000L)
        // 60 次失败（至少约 3.7 小时）远少于旧的 30 秒封顶轮询（60 次只覆盖约 28 分钟）
        var totalMs = 0L
        for (i in 1..60) totalMs += bridgeBackoffDelayMs(i, 1000L, 300_000L)
        assertTrue("60 attempts should span > 3.5h, got ${totalMs / 3_600_000}h", totalMs > 3L * 3_600_000L + 1_800_000L)
    }

    @Test
    fun wsClientHandshakesEchoesTextAndRepliesPong() {
        FakeWsServer().use { srv ->
            srv.start()
            val conn = AgentWsConnection.open("127.0.0.1", srv.port, "tok-123", 2000, 2000)
            try {
                conn.sendText("hello-server")
                assertEquals("hello-server", srv.nextMessage())

                srv.sendText("hello-client")
                conn.setReadTimeout(1500)
                assertEquals("hello-client", conn.readText())

                // 服务端 ping → 客户端读循环自动回 pong（readText 对 ping 不上抛，继续等文本）
                conn.setReadTimeout(300)
                srv.sendPing()
                try {
                    conn.readText()
                    fail("readText should time out after handling ping")
                } catch (_: SocketTimeoutException) {
                    // expected
                }
                val deadline = System.currentTimeMillis() + 1500
                while (srv.pongCount.get() == 0 && System.currentTimeMillis() < deadline) Thread.sleep(20)
                assertTrue("client should reply pong", srv.pongCount.get() >= 1)

                conn.setReadTimeout(1500)
                srv.sendText("after-ping")
                assertEquals("after-ping", conn.readText())
            } finally {
                conn.close()
            }
        }
    }

    @Test
    fun wsClientRejectsWrongTokenWith401() {
        FakeWsServer(expectedToken = "right-token").use { srv ->
            srv.start()
            try {
                AgentWsConnection.open("127.0.0.1", srv.port, "wrong-token", 2000, 2000)
                fail("should fail with handshake exception")
            } catch (e: AgentWsHandshakeException) {
                assertEquals(401, e.status)
            }
        }
    }

    @Test
    fun bridgeClientConnectsServesRequestsSyncsPermissionsAndReconnects() {
        val json = Json { ignoreUnknownKeys = true }
        FakeWsServer().use { srv ->
            srv.start()
            val repo = FakeAgentRepo(listOf(Task(id = "t1", title = "练琴", planDate = "2026-12-20", createdAt = 1L)))
            val router = AgentPluginBridge(repo, AgentPluginAudit())
            val perms = AgentPluginPermissions(allowRead = true, allowComplete = true, allowWrite = false)
            router.updatePermissions(perms)
            val client = AgentBridgeClient(
                router = router,
                audit = AgentPluginAudit(),
                json = json,
                deviceName = "TestPhone",
                appVersion = "9.9.9",
                connectTimeoutMs = 2000,
                backoffBaseMs = 60,
                backoffMaxMs = 300,
            )
            try {
                client.sync(
                    AgentPluginConfig(
                        enabled = true,
                        permissions = perms,
                        pcHost = "127.0.0.1",
                        pcPort = srv.port,
                        pcToken = "tok-123",
                    ),
                )

                val hello = json.parseToJsonElement(srv.nextMessage(3000) ?: error("no hello")).jsonObject
                assertEquals("hello", hello["type"]!!.jsonPrimitive.content)
                assertEquals("dsh-agent-bridge", hello["protocol"]!!.jsonPrimitive.content)
                assertEquals("TestPhone", hello["device"]!!.jsonPrimitive.content)
                assertEquals("9.9.9", hello["appVersion"]!!.jsonPrimitive.content)
                assertEquals(2, hello["protocolVersion"]!!.jsonPrimitive.int)

                srv.sendText("""{"type":"hello_ack","protocol":"dsh-agent-bridge","protocolVersion":2}""")
                waitUntil(3000) { client.state.value.connected }
                assertTrue(client.state.value.connected)

                // GET /agent/v1/tasks 经 WS 下发 → dispatch(trusted) 返回任务列表
                srv.sendText("""{"type":"req","id":"r1","method":"GET","path":"/agent/v1/tasks?status=ACTIVE&limit=10","body":null}""")
                val res1 = json.parseToJsonElement(srv.nextMessage(3000) ?: error("no res1")).jsonObject
                assertEquals("res", res1["type"]!!.jsonPrimitive.content)
                assertEquals("r1", res1["id"]!!.jsonPrimitive.content)
                assertEquals(200, res1["status"]!!.jsonPrimitive.int)
                val items = res1["data"]!!.jsonObject["items"]!!.jsonArray
                assertEquals(1, items.size)
                assertEquals("练琴", items[0].jsonObject["title"]!!.jsonPrimitive.content)

                // 写入权限关闭时 POST 必须被拒（权限在手机端强制生效）
                srv.sendText("""{"type":"req","id":"r2","method":"POST","path":"/agent/v1/tasks","body":{"title":"新任务"}}""")
                val res2 = json.parseToJsonElement(srv.nextMessage(3000) ?: error("no res2")).jsonObject
                assertEquals(403, res2["status"]!!.jsonPrimitive.int)
                assertEquals("WRITE_DISABLED", res2["data"]!!.jsonObject["error"]!!.jsonObject["code"]!!.jsonPrimitive.content)
                assertEquals(0, repo.createCount)

                // 权限变化：同一连接上推送 permissions 消息
                val perms2 = AgentPluginPermissions(allowRead = true, allowComplete = true, allowWrite = true)
                router.updatePermissions(perms2)
                client.sync(
                    AgentPluginConfig(
                        enabled = true,
                        permissions = perms2,
                        pcHost = "127.0.0.1",
                        pcPort = srv.port,
                        pcToken = "tok-123",
                    ),
                )
                val permMsg = json.parseToJsonElement(srv.nextMessage(3000) ?: error("no permissions msg")).jsonObject
                assertEquals("permissions", permMsg["type"]!!.jsonPrimitive.content)
                assertTrue(permMsg["permissions"]!!.jsonObject["allowWrite"]!!.jsonPrimitive.boolean)

                srv.sendText("""{"type":"req","id":"r3","method":"POST","path":"/agent/v1/tasks","body":{"title":"新任务"}}""")
                val res3 = json.parseToJsonElement(srv.nextMessage(3000) ?: error("no res3")).jsonObject
                assertEquals(201, res3["status"]!!.jsonPrimitive.int)
                assertEquals(1, repo.createCount)

                // 服务端断开 → 客户端自动重连并发起第二次握手
                srv.closeClients()
                waitUntil(3000) { !client.state.value.connected }
                assertFalse(client.state.value.connected)
                val hello2 = srv.nextMessage(4000)
                assertNotNull("client should reconnect", hello2)
                assertEquals("hello", json.parseToJsonElement(hello2!!).jsonObject["type"]!!.jsonPrimitive.content)
                srv.sendText("""{"type":"hello_ack","protocol":"dsh-agent-bridge","protocolVersion":2}""")
                waitUntil(3000) { client.state.value.connected }
                assertTrue(client.state.value.connected)
                assertEquals(null, client.state.value.error)

                // 关闭开关 → 主动断开且不再重连
                client.sync(AgentPluginConfig(enabled = false, permissions = perms2))
                waitUntil(1500) { !client.state.value.connected }
                assertFalse(client.state.value.connected)
                assertEquals(null, srv.nextMessage(500))
            } finally {
                client.stop()
            }
        }
    }

    @Test
    fun screenOffQuietPauseStopsRetriesUntilScreenOn() {
        // 拿一个肯定没人监听的端口（先绑定再立刻关闭），模拟「晚上电脑已关机」
        val closedPort = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { it.localPort }
        val client = AgentBridgeClient(
            router = AgentPluginBridge(FakeAgentRepo(), AgentPluginAudit()),
            audit = AgentPluginAudit(),
            json = Json { ignoreUnknownKeys = true },
            deviceName = "TestPhone",
            connectTimeoutMs = 400,
            backoffBaseMs = 40,
            backoffMaxMs = 100,
        )
        try {
            client.setScreenInteractive(false)
            client.sync(
                AgentPluginConfig(
                    enabled = true,
                    pcHost = "127.0.0.1",
                    pcPort = closedPort,
                    pcToken = "tok-123",
                ),
            )
            // 息屏 + 连续失败 6 次（约 0.4 秒）后进入「等待唤醒」挂起态
            waitUntil(4000) { client.state.value.waitingForWake }
            assertTrue("should pause retries while screen off", client.state.value.waitingForWake)
            assertFalse(client.state.value.connected)
            val pausedAttempt = client.state.value.retryAttempt
            assertTrue("paused after >= 6 attempts, got $pausedAttempt", pausedAttempt >= 6)
            val pausedAt = client.state.value.connectedAt

            // 挂起期间不再发起任何重试：状态里的尝试次数不再增长
            Thread.sleep(600)
            assertTrue(client.state.value.waitingForWake)
            assertEquals(pausedAttempt, client.state.value.retryAttempt)
            assertEquals(pausedAt, client.state.value.connectedAt)

            // 亮屏/解锁 → 立即唤醒并重置退避重新尝试
            client.setScreenInteractive(true)
            waitUntil(1500) { !client.state.value.waitingForWake && client.state.value.retryAttempt >= 1 }
            assertFalse(client.state.value.waitingForWake)
            assertTrue("should retry again after screen on", client.state.value.retryAttempt >= 1)
        } finally {
            client.stop()
        }
    }

    private fun waitUntil(timeoutMs: Long, cond: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (cond()) return
            Thread.sleep(20)
        }
    }
}
