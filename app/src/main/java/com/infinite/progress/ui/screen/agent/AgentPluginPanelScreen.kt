@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.infinite.progress.ui.screen.agent

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.infinite.progress.data.agent.PermissionPreset
import com.infinite.progress.ui.icons.AppIcons
import com.infinite.progress.util.DateUtils
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * DSH 协同面板（v2：手机主动连电脑端 WebSocket）：
 * 扫码配对电脑端 → 前台服务保持连接（息屏/切后台自动重连）→ 权限切换 → 今日任务联动 → 审计记录。
 */
@Composable
fun AgentPluginPanelScreen(
    onBack: () -> Unit,
    vm: AgentPluginViewModel = viewModel(),
) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current
    var newTaskTitle by remember { mutableStateOf("") }
    val timeFmt = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }
    var pairCode by remember { mutableStateOf("") }
    var scanHint by remember { mutableStateOf<String?>(null) }
    val scanLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            val text = res.data?.getStringExtra("SCAN_RESULT")
            if (!text.isNullOrBlank()) {
                pairCode = text
                scanHint = null
                vm.pairWithPlugin(text)
            } else {
                scanHint = "没有识别到二维码内容，请重试或直接粘贴插件配对码"
            }
        }
    }
    val openScannerIntent: () -> Unit = {
        try {
            val intent = Intent("com.google.zxing.client.android.SCAN").apply {
                putExtra("SCAN_MODE", "QR_CODE_MODE")
                putExtra("SAVE_HISTORY", false)
            }
            scanLauncher.launch(intent)
            scanHint = null
        } catch (e: ActivityNotFoundException) {
            scanHint = "这台手机没有兼容的系统扫码器（ZXing Intent），请直接复制电脑端插件配对码粘贴到下方"
        } catch (e: Exception) {
            scanHint = "扫码不可用：${e.message}；请直接粘贴插件配对码"
        }
    }
    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            openScannerIntent()
        } else {
            scanHint = "未授予摄像机权限，无法扫码；可去系统设置开启权限，或直接粘贴插件配对码"
        }
    }
    val launchScanner: () -> Unit = {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA,
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            openScannerIntent()
        } else {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    LaunchedEffect(ui.message) {
        val msg = ui.message ?: return@LaunchedEffect
        snackbar.showSnackbar(msg)
        vm.consumeMessage()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("DSH 协同面板") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(AppIcons.ArrowBack, contentDescription = "返回")
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { pad ->
        LazyColumn(
            modifier = Modifier.padding(pad).fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 0) 配对入口：电脑端 DSH 面板展示二维码 → 手机扫码 / 粘贴配对码
            item {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("扫码配对电脑端", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "手机主动连接电脑端（WebSocket），电脑无需访问手机。在电脑 DSH 的「喵步同行」面板点「配对二维码」，扫码或粘贴配对码即可；配对一次后会自动重连。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedButton(
                                onClick = launchScanner,
                                enabled = !ui.pairingBusy,
                                modifier = Modifier.weight(1f),
                            ) { Text("扫描插件二维码") }
                            Button(
                                onClick = { vm.pairWithPlugin(pairCode) },
                                enabled = pairCode.isNotBlank() && !ui.pairingBusy,
                                modifier = Modifier.weight(1f),
                            ) { Text(if (ui.pairingBusy) "配对中…" else "粘贴并配对") }
                        }
                        OutlinedTextField(
                            value = pairCode,
                            onValueChange = { pairCode = it },
                            label = { Text("粘贴插件配对码（meowpace://pair?...）") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        scanHint?.let {
                            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                        }
                        val pcLabel = ui.bridge.pcLabel ?: ui.config.pcHost.takeIf { it.isNotBlank() }?.let {
                            "$it:${ui.config.pcPort}"
                        }
                        if (pcLabel != null) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    "已配对电脑端：$pcLabel",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(onClick = { vm.unpair() }, enabled = !ui.pairingBusy) {
                                    Text("解除配对")
                                }
                            }
                        }
                    }
                }
            }

            // 1) 协同桥开关与连接状态
            item {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            val bridgeEnabled = ui.config.enabled && ui.config.paired
                            Column(Modifier.weight(1f)) {
                                Text(
                                    if (bridgeEnabled) "协同桥已开启" else "协同桥未开启",
                                    style = MaterialTheme.typography.titleMedium,
                                )
                                Text(
                                    ui.bridge.statusText,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (ui.bridge.connected) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(checked = bridgeEnabled, onCheckedChange = { vm.setEnabled(it) })
                        }

                        if (!ui.bridge.error.isNullOrBlank()) {
                            Text(
                                "最近错误：${ui.bridge.error}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }

                        if (ui.bridge.connected && ui.bridge.connectedAt > 0L) {
                            HorizontalDivider()
                            Text(
                                "已连接 ${ui.bridge.pcLabel ?: ""} · ${timeFmt.format(Date(ui.bridge.connectedAt))} 起 · 断线自动重连",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }

                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            OutlinedButton(onClick = { requestIgnoreBattery(context) }) {
                                Text("忽略电池优化")
                            }
                            TextButton(onClick = { openAppDetails(context) }) {
                                Text("应用详情（自启动/省电）")
                            }
                        }
                        Text(
                            "前台服务保持连接，不持有 Wi-Fi 锁、不轮询；断线按 1 秒→最长 5 分钟退避重连，网络恢复或回到 App 立即重试。息屏且电脑端离线约 30 秒后暂停重试（夜间关电脑零网络活动），亮屏、解锁或切网后自动重连。澎湃 OS / MIUI 还需在「应用详情」里允许自启动，并把省电策略设为「无限制」，否则后台仍可能被系统清理。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            // 2) 权限切换卡片（默认读 + 完成；写入需手动开启）
            item {
                val perms = ui.config.permissions
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("权限范围", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "禁止删除任务或清空数据库；权限变更会实时同步到电脑端。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            listOf(
                                PermissionPreset.READ_ONLY,
                                PermissionPreset.READ_COMPLETE,
                                PermissionPreset.READ_COMPLETE_WRITE,
                            ).forEach { preset ->
                                FilterChip(
                                    selected = perms.preset == preset,
                                    onClick = { vm.applyPreset(preset) },
                                    label = { Text(preset.label) },
                                )
                            }
                        }
                        HorizontalDivider()
                        PermSwitchRow("读取任务与统计", "查看待办、已完成与每日统计", perms.allowRead) {
                            vm.setPermissions(read = it)
                        }
                        PermSwitchRow("完成 / 撤回任务", "远程打卡或撤回完成", perms.allowComplete) {
                            vm.setPermissions(complete = it)
                        }
                        PermSwitchRow("新建 / 修改任务", "默认关闭，需手动开启", perms.allowWrite) {
                            vm.setPermissions(write = it)
                        }
                    }
                }
            }

            // 3) 面板内联动任务区（快捷新建 + 今日任务一键完成）
            item {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("今日任务联动（${ui.todayTasks.size}）", style = MaterialTheme.typography.titleMedium)
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            OutlinedTextField(
                                value = newTaskTitle,
                                onValueChange = { newTaskTitle = it },
                                modifier = Modifier.weight(1f),
                                singleLine = true,
                                shape = RoundedCornerShape(14.dp),
                                placeholder = { Text("快捷写入一条今日任务…") },
                            )
                            Button(
                                enabled = newTaskTitle.isNotBlank(),
                                onClick = {
                                    vm.quickCreate(newTaskTitle)
                                    newTaskTitle = ""
                                },
                            ) {
                                Icon(AppIcons.Add, contentDescription = "添加", modifier = Modifier.size(18.dp))
                            }
                        }
                        if (ui.todayTasks.isEmpty()) {
                            Text(
                                "今天没有待打卡任务",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            val today = DateUtils.today()
                            ui.todayTasks.take(12).forEach { task ->
                                val doneToday = task.daily && task.lastDoneDate == today
                                Row(
                                    Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    IconButton(onClick = { vm.toggleComplete(task) }) {
                                        Icon(
                                            if (doneToday) AppIcons.CheckCircle else AppIcons.Check,
                                            contentDescription = if (doneToday) "撤回完成" else "标记完成",
                                            tint = if (doneToday) MaterialTheme.colorScheme.primary
                                            else MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            task.title,
                                            style = MaterialTheme.typography.bodyMedium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        if (task.daily) {
                                            Text(
                                                if (doneToday) "每日必做 · 今日已打卡" else "每日必做",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 4) 最近联动审计记录
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "最近联动记录（${ui.auditEntries.size}）",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f),
                    )
                    if (ui.auditEntries.isNotEmpty()) {
                        TextButton(onClick = { vm.clearAudit() }) { Text("清空") }
                    }
                }
            }
            if (ui.auditEntries.isEmpty()) {
                item {
                    Text(
                        "暂无记录",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                items(ui.auditEntries.take(20), key = { it.id }) { e ->
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    "${e.action} · ${e.detail}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (e.ok) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    "${timeFmt.format(Date(e.timeMillis))} · 来源 ${e.source}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun requestIgnoreBattery(context: Context) {
    try {
        val intent = Intent(
            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
            Uri.parse("package:${context.packageName}"),
        )
        context.startActivity(intent)
    } catch (_: Exception) {
        runCatching { context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
    }
}

private fun openAppDetails(context: Context) {
    runCatching {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:${context.packageName}"),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }
}

@Composable
private fun PermSwitchRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
