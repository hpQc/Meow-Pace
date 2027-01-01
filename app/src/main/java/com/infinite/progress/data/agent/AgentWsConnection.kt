package com.infinite.progress.data.agent

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/**
 * 零依赖的最小 RFC6455 WebSocket 客户端（文本帧 + 分片 + ping/pong/close）。
 *
 * 手机作为客户端主动连电脑端 DSH 插件的 `/agent/ws`，因此手机不需要对外监听端口，
 * 也不受电脑端能否访问手机 IP 的影响；握手用插件端配对 Token（`?token=`）鉴权。
 */
class AgentWsHandshakeException(val status: Int, message: String) : IOException(message)

class AgentWsConnection private constructor(
    private val socket: Socket,
    private val input: InputStream,
    private val output: OutputStream,
) {
    private val writeLock = Any()
    private val random = SecureRandom()
    private val maskBytes = ByteArray(4)

    @Volatile
    var closed: Boolean = false
        private set

    @Volatile
    var lastPongAt: Long = System.currentTimeMillis()
        private set

    /** 最近一次收到任何完整帧（数据/pong/close）的时间戳，用于静默超时判断。 */
    @Volatile
    var lastFrameAt: Long = System.currentTimeMillis()
        private set

    val isOpen: Boolean get() = !closed && !socket.isClosed

    fun setReadTimeout(ms: Int) {
        runCatching { socket.soTimeout = ms }
    }

    fun sendText(text: String) {
        if (closed) throw IOException("WebSocket 已关闭")
        writeFrame(0x1, text.toByteArray(StandardCharsets.UTF_8))
    }

    fun sendPing() {
        if (closed) return
        writeFrame(0x9, ByteArray(0))
    }

    fun sendPong(payload: ByteArray) {
        if (closed) return
        writeFrame(0xA, payload)
    }

    private fun writeFrame(opcode: Int, payload: ByteArray) {
        val header = ByteArrayOutputStream(14)
        header.write(0x80 or (opcode and 0x0f))
        val len = payload.size
        if (len < 126) {
            header.write(0x80 or len)
        } else if (len < 65536) {
            header.write(0x80 or 126)
            header.write((len ushr 8) and 0xff)
            header.write(len and 0xff)
        } else {
            header.write(0x80 or 127)
            for (i in 7 downTo 0) {
                header.write(((len.toLong() ushr (i * 8)) and 0xff).toInt())
            }
        }
        random.nextBytes(maskBytes)
        header.write(maskBytes)
        val masked = ByteArray(len)
        for (i in 0 until len) {
            masked[i] = (payload[i].toInt() xor maskBytes[i and 3].toInt()).toByte()
        }
        synchronized(writeLock) {
            output.write(header.toByteArray())
            output.write(masked)
            output.flush()
        }
    }

    /**
     * 读取一个完整的文本消息（内部自动回复 ping、忽略 pong/二进制帧、处理分片）。
     * 读超时抛 [java.net.SocketTimeoutException]；对端关闭返回 null；其它异常按 IOException 抛出。
     */
    fun readText(): String? {
        val fragmented = ByteArrayOutputStream()
        var fragOpcode = 0
        while (!closed) {
            val b0 = readByteOrThrow()
            val b1 = readByteOrThrow()
            val fin = (b0 and 0x80) != 0
            val opcode = b0 and 0x0f
            val masked = (b1 and 0x80) != 0
            var len = (b1 and 0x7f).toLong()
            if (len == 126L) {
                len = ((readByteOrThrow() shl 8) or readByteOrThrow()).toLong()
            } else if (len == 127L) {
                var v = 0L
                repeat(8) { v = (v shl 8) or readByteOrThrow().toLong() }
                len = v
            }
            if (len < 0 || len > MAX_MESSAGE_BYTES) throw IOException("WebSocket 消息过大")
            val mask = if (masked) ByteArray(4).also { readFully(it) } else null
            val payload = ByteArray(len.toInt())
            readFully(payload)
            if (mask != null) {
                for (i in payload.indices) {
                    payload[i] = (payload[i].toInt() xor mask[i and 3].toInt()).toByte()
                }
            }
            lastFrameAt = System.currentTimeMillis()
            when (opcode) {
                0x9 -> sendPong(payload)
                0xA -> lastPongAt = System.currentTimeMillis()
                0x8 -> {
                    close(1000, "")
                    return null
                }
                0x1, 0x2 -> {
                    if (fin) {
                        if (opcode == 0x1) return String(payload, StandardCharsets.UTF_8)
                        // 忽略二进制消息
                    } else {
                        fragOpcode = opcode
                        fragmented.reset()
                        fragmented.write(payload)
                    }
                }
                0x0 -> {
                    if (fragOpcode == 0) continue
                    fragmented.write(payload)
                    if (fin) {
                        val all = fragmented.toByteArray()
                        val op = fragOpcode
                        fragOpcode = 0
                        fragmented.reset()
                        if (op == 0x1) return String(all, StandardCharsets.UTF_8)
                    }
                }
            }
        }
        return null
    }

    private fun readByteOrThrow(): Int {
        val b = input.read()
        if (b < 0) throw EOFException("连接已关闭")
        return b
    }

    private fun readFully(buf: ByteArray) {
        var off = 0
        while (off < buf.size) {
            val n = input.read(buf, off, buf.size - off)
            if (n < 0) throw EOFException("连接已关闭")
            off += n
        }
    }

    fun close(code: Int = 1000, reason: String = "") {
        if (closed) return
        val reasonBytes = reason.toByteArray(StandardCharsets.UTF_8)
        val payload = ByteArray(2 + reasonBytes.size)
        payload[0] = ((code ushr 8) and 0xff).toByte()
        payload[1] = (code and 0xff).toByte()
        System.arraycopy(reasonBytes, 0, payload, 2, reasonBytes.size)
        runCatching { writeFrame(0x8, payload) }
        closed = true
        runCatching { socket.close() }
    }

    companion object {
        private const val WS_GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11"
        private const val MAX_MESSAGE_BYTES = 4L * 1024L * 1024L

        /**
         * 连接 `ws://host:port/agent/ws?token=<token>` 并完成 HTTP Upgrade 握手校验。
         * 失败抛 [AgentWsHandshakeException]（HTTP 状态码）或网络异常。
         */
        fun open(
            host: String,
            port: Int,
            token: String,
            connectTimeoutMs: Int = 5000,
            handshakeTimeoutMs: Int = 5000,
        ): AgentWsConnection {
            val socket = Socket()
            try {
                socket.tcpNoDelay = true
                socket.connect(InetSocketAddress(host, port), connectTimeoutMs)
                socket.soTimeout = handshakeTimeoutMs
                val input = BufferedInputStream(socket.getInputStream())
                val output = BufferedOutputStream(socket.getOutputStream())
                val keyBytes = ByteArray(16)
                SecureRandom().nextBytes(keyBytes)
                val key = Base64.getEncoder().encodeToString(keyBytes)
                val encodedToken = URLEncoder.encode(token, "UTF-8")
                val path = "/agent/ws?token=$encodedToken"
                val req = buildString {
                    append("GET ").append(path).append(" HTTP/1.1\r\n")
                    append("Host: ").append(host).append(':').append(port).append("\r\n")
                    append("Upgrade: websocket\r\n")
                    append("Connection: Upgrade\r\n")
                    append("Sec-WebSocket-Key: ").append(key).append("\r\n")
                    append("Sec-WebSocket-Version: 13\r\n")
                    append("\r\n")
                }
                output.write(req.toByteArray(StandardCharsets.ISO_8859_1))
                output.flush()

                val statusLine = readHttpLine(input) ?: throw IOException("电脑端没有返回握手响应")
                val status = statusLine.split(' ').getOrNull(1)?.toIntOrNull() ?: 0
                val headers = HashMap<String, String>()
                while (true) {
                    val line = readHttpLine(input) ?: break
                    if (line.isEmpty()) break
                    val idx = line.indexOf(':')
                    if (idx > 0) {
                        headers[line.substring(0, idx).trim().lowercase()] = line.substring(idx + 1).trim()
                    }
                }
                if (status != 101) {
                    throw AgentWsHandshakeException(status, "电脑端拒绝连接（HTTP $status）")
                }
                val expectedAccept = Base64.getEncoder().encodeToString(
                    MessageDigest.getInstance("SHA-1")
                        .digest((key + WS_GUID).toByteArray(StandardCharsets.ISO_8859_1)),
                )
                val gotAccept = headers["sec-websocket-accept"]
                if (gotAccept != expectedAccept) {
                    throw IOException("电脑端握手校验失败（Sec-WebSocket-Accept 不匹配）")
                }
                socket.soTimeout = 0
                return AgentWsConnection(socket, input, output)
            } catch (t: Throwable) {
                runCatching { socket.close() }
                throw t
            }
        }

        private fun readHttpLine(input: InputStream): String? {
            val sb = StringBuilder()
            while (true) {
                val b = input.read()
                if (b < 0) return if (sb.isEmpty()) null else sb.toString()
                if (b == '\n'.code) {
                    if (sb.isNotEmpty() && sb[sb.length - 1] == '\r') sb.setLength(sb.length - 1)
                    return sb.toString()
                }
                sb.append(b.toChar())
                if (sb.length > 8192) throw IOException("握手响应头过长")
            }
        }
    }
}
