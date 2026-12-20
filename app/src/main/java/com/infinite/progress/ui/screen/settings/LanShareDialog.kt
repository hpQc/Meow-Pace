package com.infinite.progress.ui.screen.settings

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.infinite.progress.data.LanShareManager
import com.infinite.progress.di.ServiceLocator
import com.infinite.progress.ui.component.ContainerTransformOverlay
import com.infinite.progress.ui.icons.AppIcons
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** 纯 Kotlin 生成的二维码：直接按模块矩阵画到 Compose Canvas。 */
@Composable
private fun QrCodeCanvas(content: String, modifier: Modifier = Modifier) {
    val matrix = remember(content) { runCatching { QrCode.encode(content) }.getOrNull() }
    Canvas(modifier) {
        drawRect(Color.White)
        val m = matrix ?: return@Canvas
        val n = m.size
        val quiet = 4
        val total = n + quiet * 2
        val cell = minOf(size.width, size.height) / total
        val left = (size.width - total * cell) / 2f
        val top = (size.height - total * cell) / 2f
        for (y in 0 until n) for (x in 0 until n) {
            if (m[y][x]) {
                drawRect(
                    color = Color(0xFF111111),
                    topLeft = Offset(left + (x + quiet) * cell, top + (y + quiet) * cell),
                    size = Size(cell + 0.35f, cell + 0.35f),
                )
            }
        }
    }
}

/**
 * 局域网分享 / 接收浮层的全局请求总线。
 *
 * 与 [com.infinite.progress.ui.component.TaskDetailOverlayBus] 同构：设置页里点按钮时把
 * 「按钮在 root 中的 bounds」投进来，由 AppRoot 顶层的 [LanShareOverlayHost] 用
 * [ContainerTransformOverlay] 从按钮位置平滑展开成小卡片，关闭时反向收缩回原按钮。
 */
object LanShareOverlayBus {
    sealed interface Request {
        val origin: Rect

        /** 局域网分享（发送端）。 */
        data class Share(override val origin: Rect) : Request

        /** 局域网接收（接收端）。[onImported] 在导入成功后回调。 */
        data class Receive(
            override val origin: Rect,
            val onImported: () -> Unit,
        ) : Request
    }

    private val _request = MutableStateFlow<Request?>(null)
    val request: StateFlow<Request?> = _request.asStateFlow()

    fun openShare(origin: Rect) {
        _request.value = Request.Share(origin)
    }

    fun openReceive(origin: Rect, onImported: () -> Unit) {
        _request.value = Request.Receive(origin, onImported)
    }

    fun close() {
        _request.value = null
    }
}

/** 顶层宿主：订阅 [LanShareOverlayBus]，用容器变换浮层渲染「局域网分享 / 局域网接收」卡片。 */
@Composable
fun LanShareOverlayHost() {
    val request by LanShareOverlayBus.request.collectAsStateWithLifecycle()
    val req = request ?: return
    ContainerTransformOverlay(
        origin = req.origin,
        onDismiss = { LanShareOverlayBus.close() },
    ) { maxHeight, close ->
        when (req) {
            is LanShareOverlayBus.Request.Share ->
                LanShareOverlayContent(maxHeight = maxHeight, onClose = close)

            is LanShareOverlayBus.Request.Receive ->
                LanReceiveOverlayContent(
                    maxHeight = maxHeight,
                    onClose = close,
                    onImported = req.onImported,
                )
        }
    }
}

/** 浮层卡片通用标题栏：左侧标题 + 右上角关闭按钮。 */
@Composable
private fun LanShareOverlayHeader(title: String, onClose: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            title,
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = onClose, modifier = Modifier.size(40.dp)) {
            Icon(AppIcons.Close, contentDescription = "关闭")
        }
    }
}

/** 浮层卡片外壳：标题栏 + 可滚动的正文区，整体高度限制在 [maxHeight] 内。 */
@Composable
private fun LanShareOverlayCard(
    title: String,
    maxHeight: Dp,
    onClose: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .heightIn(max = maxHeight)
            .imePadding()
            .padding(20.dp),
    ) {
        LanShareOverlayHeader(title = title, onClose = onClose)
        Column(
            Modifier
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            content()
        }
    }
}

/**
 * 局域网分享（发送端）浮层内容：显示二维码 + 明文「内网地址（IP:端口）」与「6 位配对码」。
 * 关闭卡片时 DisposableEffect 自动停止 ServerSocket 并清理临时 zip。
 */
@Composable
private fun LanShareOverlayContent(maxHeight: Dp, onClose: () -> Unit) {
    val context = LocalContext.current
    var starting by remember { mutableStateOf(true) }
    var session by remember { mutableStateOf<LanShareManager.Session?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val latest = rememberUpdatedState(session)

    LaunchedEffect(Unit) {
        val mgr = LanShareManager(context, ServiceLocator.exportImportManager)
        mgr.start().fold(
            onSuccess = { session = it },
            onFailure = { error = it.message ?: it.javaClass.simpleName },
        )
        starting = false
    }
    DisposableEffect(Unit) {
        onDispose { latest.value?.stop() }
    }

    LanShareOverlayCard(title = "局域网分享", maxHeight = maxHeight, onClose = onClose) {
        when {
            starting -> Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                CircularProgressIndicator(Modifier.size(22.dp))
                Text("正在生成备份并启动局域网服务…")
            }

            error != null -> Text("启动失败：$error", color = MaterialTheme.colorScheme.error)

            session != null -> {
                val s = session!!
                Text("同一 Wi-Fi 下的另一台手机扫码，或在「局域网接收」里输入下面的地址与配对码：")
                QrCodeCanvas(
                    content = s.url,
                    modifier = Modifier.align(Alignment.CenterHorizontally).size(220.dp),
                )
                Text("内网地址（IP:端口）", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("${s.host}:${s.port}", style = MaterialTheme.typography.titleMedium, fontFamily = FontFamily.Monospace)
                Text("6 位配对码", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    s.token,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 4.sp,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    "分享链接：${s.url}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    "等待连接中… 关闭本弹窗会自动停止服务",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * 局域网接收（接收端）浮层内容：可手动输入 IP:端口 + 6 位配对码，也可点「扫码识别」调系统扫码器。
 * 下载 zip 到缓存后直接走 ExportImportManager.importFrom（schema / 校验和校验）。
 */
@Composable
private fun LanReceiveOverlayContent(
    maxHeight: Dp,
    onClose: () -> Unit,
    onImported: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val manager = remember(context) { LanShareManager(context, ServiceLocator.exportImportManager) }
    var address by remember { mutableStateOf("") }
    var token by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var scanHint by remember { mutableStateOf<String?>(null) }

    val submit: (String, String) -> Unit = { a, t ->
        val addr = a.trim()
        val code = t.trim()
        when {
            busy -> Unit
            addr.isEmpty() -> error = "请先输入对方的 IP:端口 或分享链接"
            code.length != 6 || code.any { !it.isDigit() } ->
                if (!addr.contains("token=")) error = "请输入 6 位数字配对码"
                else Unit
            else -> {
                busy = true
                error = null
                scanHint = null
                scope.launch {
                    val result = manager.receive(addr, code)
                    busy = false
                    result.fold(
                        onSuccess = {
                            onImported()
                            onClose()
                        },
                        onFailure = { error = it.message ?: "导入失败" },
                    )
                }
            }
        }
    }

    val scanLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            val text = res.data?.getStringExtra("SCAN_RESULT")
            if (!text.isNullOrBlank()) {
                address = text
                val fromLink = runCatching { android.net.Uri.parse(text).getQueryParameter("token") }.getOrNull()
                if (!fromLink.isNullOrBlank()) token = fromLink
                submit(text, fromLink ?: token)
            } else {
                scanHint = "没有识别到二维码内容，请重试或直接手动输入 IP:端口"
            }
        }
    }

    val launchScanner: () -> Unit = {
        try {
            val intent = Intent("com.google.zxing.client.android.SCAN").apply {
                putExtra("SCAN_MODE", "QR_CODE_MODE")
                putExtra("SAVE_HISTORY", false)
            }
            scanLauncher.launch(intent)
            scanHint = null
        } catch (e: ActivityNotFoundException) {
            scanHint = "这台手机没有系统扫码器，请直接手动输入对方的 IP:端口 与 6 位配对码"
        } catch (e: Exception) {
            scanHint = "扫码不可用：${e.message}；请直接手动输入 IP:端口 与 6 位配对码"
        }
    }

    LanShareOverlayCard(title = "局域网接收", maxHeight = maxHeight, onClose = onClose) {
        Text("在「局域网分享」那台手机上可以看到地址与 6 位配对码，也可以直接扫它屏幕上的二维码。")
        OutlinedTextField(
            value = address,
            onValueChange = { address = it },
            label = { Text("对方内网地址（IP:端口 或完整 URL）") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = token,
            onValueChange = { token = it.filter { ch -> ch.isDigit() }.take(6) },
            label = { Text("6 位配对码") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Button(
                onClick = { submit(address, token) },
                enabled = !busy,
                modifier = Modifier.weight(1f),
            ) { Text(if (busy) "正在连接…" else "连接并导入") }
            OutlinedButton(
                onClick = launchScanner,
                enabled = !busy,
                modifier = Modifier.weight(1f),
            ) { Text("扫码识别") }
        }
        if (busy) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CircularProgressIndicator(Modifier.size(20.dp))
                Text("正在下载并校验备份…")
            }
        }
        error?.let { Text("导入失败：$it", color = MaterialTheme.colorScheme.error) }
        scanHint?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    }
}
