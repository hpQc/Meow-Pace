package com.infinite.progress.ui.screen.cat

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.infinite.progress.ui.component.SettingSliderRow
import com.infinite.progress.ui.component.SettingSwitchRow
import com.infinite.progress.ui.component.SettingsGroup
import com.infinite.progress.ui.icons.AppIcons
import com.infinite.progress.util.CatOverlayController
import com.infinite.progress.util.CatUsage
import com.infinite.progress.util.InstalledApp
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 「更多 → 猫猫提醒」：在这里选 App、设时长；设置里只负责申请权限。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CatReminderScreen(
    onBack: () -> Unit,
    onOpenSettings: () -> Unit,
    vm: CatReminderViewModel = viewModel(),
) {
    val context = LocalContext.current
    val s by vm.settings.collectAsStateWithLifecycle()
    var hasUsage by remember { mutableStateOf(CatUsage.hasUsageAccess(context)) }
    var hasOverlay by remember { mutableStateOf(CatUsage.canDrawOverlay(context)) }
    var showPicker by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf(setOf<String>()) }
    val previewOverlay = remember { mutableStateOf<CatOverlayController?>(null) }

    val usageLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { hasUsage = CatUsage.hasUsageAccess(context) }
    val overlayLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { hasOverlay = CatUsage.canDrawOverlay(context) }

    // 应用列表 / 今日用量在后台线程加载，避免进入页面时卡住主线程导致导航动画没放完就「瞬移」。
    val appsState = produceState<List<InstalledApp>?>(initialValue = null) {
        value = withContext(Dispatchers.IO) { CatUsage.launchableApps(context) }
    }
    val usageState = produceState<Map<String, Long>>(initialValue = emptyMap(), hasUsage) {
        value = withContext(Dispatchers.IO) {
            if (hasUsage) CatUsage.usageMapToday(context) else emptyMap()
        }
    }
    val apps = appsState.value ?: emptyList()
    val usageMap = usageState.value
    // 按今日屏幕使用时间降序（像系统"屏幕使用时间"列表），没用的排后面
    val appsByUsage = remember(appsState.value, usageMap) {
        appsState.value?.sortedWith(
            compareByDescending<InstalledApp> { usageMap[it.packageName] ?: 0L }
                .thenBy { it.label.lowercase() },
        ) ?: emptyList()
    }
    val pkgs = remember(s.catPackages) { s.catPackages.split(',').map { it.trim() }.filter { it.isNotEmpty() } }
    val labels = remember(s.catPackageLabels) { s.catPackageLabels.split(',') }
    LaunchedEffect(pkgs) { selected = pkgs.toSet() }

    fun saveAll(enabled: Boolean, limit: Int) {
        val chosen = apps.filter { it.packageName in selected }
        // 保序：按今日用量降序
        val orderedChosen = appsByUsage.filter { it.packageName in selected }
        vm.saveCat(enabled, limit, orderedChosen.map { it.packageName }, orderedChosen.map { it.label })
        // 兜底（若 apps 读不到标签时仍保存包名）
        if (chosen.isEmpty() && selected.isNotEmpty()) {
            vm.saveCat(enabled, limit, selected.toList(), selected.toList())
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("猫猫提醒") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(AppIcons.ArrowBack, contentDescription = "返回") }
                },
            )
        },
    ) { pad ->
        LazyColumn(
            Modifier.fillMaxSize().padding(pad),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                SettingsGroup("权限") {
                    Text(
                        "需要系统权限：使用情况访问（统计各 App 用时）与悬浮窗（在其他 App 前拦截）。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 6.dp),
                    )
                    PermissionLine("使用情况访问", hasUsage) { usageLauncher.launch(CatUsage.usageAccessIntent()) }
                    PermissionLine("悬浮窗", hasOverlay) { overlayLauncher.launch(CatUsage.overlayPermissionIntent(context)) }
                }
            }
            item {
                SettingsGroup("配置") {
                    SettingSwitchRow(
                        label = "启用猫猫提醒",
                        subtitle = "超过上限后在选定 App 前弹出猫猫视频通话",
                        checked = s.catEnabled,
                        onChange = { on -> saveAll(on, s.catLimitMinutes) },
                    )
                    SettingSliderRow(
                        label = "每个 App 每日上限",
                        value = s.catLimitMinutes.toFloat(),
                        range = 1f..240f,
                        enabled = true,
                        onChange = { saveAll(s.catEnabled, it.roundToInt()) },
                        valueDesc = "每个 App 每天最多 ${s.catLimitMinutes} 分钟",
                    )
                    Text(
                        "这是「每个 App 各自」的每日上限，不是所有 App 共享一个总时长。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 6.dp),
                    )
                    OutlinedButton(onClick = { if (appsState.value != null) showPicker = true }) {
                        Text(
                            when {
                                appsState.value == null -> "正在读取应用列表…"
                                selected.isEmpty() -> "选择要监控的 App"
                                else -> "已选 ${selected.size} 个 App，点击修改"
                            },
                        )
                    }
                    TextButton(onClick = {
                        if (!CatUsage.canDrawOverlay(context)) {
                            Toast.makeText(context, "请先授予「悬浮窗」权限", Toast.LENGTH_SHORT).show()
                        } else {
                            previewOverlay.value?.hide()
                            val ctrl = CatOverlayController(context) { previewOverlay.value?.hide() }
                            previewOverlay.value = ctrl
                            ctrl.show("预览：点下方「挂断并返回桌面」退出")
                        }
                    }) { Text("预览拦截画面（猫猫视频通话）") }
                }
            }
            if (selected.isNotEmpty()) {
                item {
                    SettingsGroup("监控中的 App（今日已用）") {
                        appsByUsage.filter { it.packageName in selected }.forEach { app ->
                            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(app.label, style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    "${(usageMap[app.packageName] ?: 0L) / 60000} / ${s.catLimitMinutes} 分钟",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
            item {
                TextButton(onClick = onOpenSettings) { Text("打开系统设置（权限/调试）") }
            }
        }
    }

    if (showPicker) {
        CatAppPickerDialog(
            appsByUsage = appsByUsage,
            usageMap = usageMap,
            current = selected,
            onDismiss = { showPicker = false },
        ) { newSelected ->
            selected = newSelected
            saveAll(s.catEnabled, s.catLimitMinutes)
            showPicker = false
        }
    }
}

@Composable
private fun PermissionLine(label: String, granted: Boolean, onGrant: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Text(
            if (granted) "已授权" else "未授权",
            style = MaterialTheme.typography.bodySmall,
            color = if (granted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
        )
        if (!granted) TextButton(onClick = onGrant) { Text("去授权") }
    }
}

@Composable
private fun CatAppPickerDialog(
    appsByUsage: List<InstalledApp>,
    usageMap: Map<String, Long>,
    current: Set<String>,
    onDismiss: () -> Unit,
    onSave: (Set<String>) -> Unit,
) {
    var selected by remember { mutableStateOf(current) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("选择要监控的 App（按今日用时排序）") },
        text = {
            if (appsByUsage.isEmpty()) {
                Text("没有找到可监控的应用（系统可能限制了应用列表读取）")
            } else {
                LazyColumn(Modifier.height(420.dp)) {
                    items(appsByUsage) { app ->
                        Row(
                            Modifier.fillMaxWidth()
                                .clickable {
                                    selected = if (app.packageName in selected) {
                                        selected - app.packageName
                                    } else {
                                        selected + app.packageName
                                    }
                                }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = app.packageName in selected,
                                onCheckedChange = {
                                    selected = if (app.packageName in selected) {
                                        selected - app.packageName
                                    } else {
                                        selected + app.packageName
                                    }
                                },
                            )
                            Column(Modifier.padding(start = 8.dp)) {
                                Text(app.label, style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    "今日 ${(usageMap[app.packageName] ?: 0L) / 60000} 分钟 · ${app.packageName}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(selected) }) { Text("保存") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}
