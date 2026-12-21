package com.infinite.progress.ui.screen.cat

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.infinite.progress.ui.component.CatPermissionRow
import com.infinite.progress.ui.component.ContainerTransformOverlay
import com.infinite.progress.ui.component.SettingSliderRow
import com.infinite.progress.ui.component.SettingSwitchRow
import com.infinite.progress.ui.icons.AppIcons
import com.infinite.progress.util.CatOverlayController
import com.infinite.progress.util.CatUsage
import com.infinite.progress.util.InstalledApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * 「更多 → 猫猫提醒」：在这里选 App、设时长；设置里只负责申请权限。
 *
 * 布局要点（这次重排的原因：原来所有控件挤在一张卡片里，按钮紧贴滑块和说明文字，
 * 点「选择 App」很容易误触到滑块）：
 * - 拆成「状态 / 每日上限 / 监控的 App / 权限 / 预览」几张独立卡片，卡片间距 18dp、卡内间距 14dp；
 * - 选择 App、预览拦截这两个动作各自是整行按钮，上下留 12dp 空白，不再和滑块贴在一起；
 * - 监控列表直接展示今日已用进度条和剩余时间，不用再进设置看数字。
 */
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
    var isIgnoringBattery by remember { mutableStateOf(CatUsage.isIgnoringBatteryOptimizations(context)) }
    var showPicker by remember { mutableStateOf(false) }
    var pickerOrigin by remember { mutableStateOf(Rect.Zero) }
    var selected by remember { mutableStateOf(setOf<String>()) }
    var refreshKey by remember { mutableIntStateOf(0) }
    val previewOverlay = remember { mutableStateOf<CatOverlayController?>(null) }

    val usageLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { hasUsage = CatUsage.hasUsageAccess(context) }
    val overlayLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { hasOverlay = CatUsage.canDrawOverlay(context) }
    val batteryLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { isIgnoringBattery = CatUsage.isIgnoringBatteryOptimizations(context) }
    // 后台自启动是厂商页、没有可查询的回调：返回后直接重采样（顺带刷新电池优化状态）
    val autoStartLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) {
        isIgnoringBattery = CatUsage.isIgnoringBatteryOptimizations(context)
    }

    // 从系统设置页返回时重新采样权限（否则授了权回来界面还写着「未授权」）
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasUsage = CatUsage.hasUsageAccess(context)
                hasOverlay = CatUsage.canDrawOverlay(context)
                isIgnoringBattery = CatUsage.isIgnoringBatteryOptimizations(context)
                refreshKey++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // 页面停留期间每 30s 刷一次今日用时：数字会走，不该只在进页面时算一次
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            refreshKey++
        }
    }

    // 应用列表 / 今日用量在后台线程加载，避免进入页面时卡住主线程导致导航动画没放完就「瞬移」。
    val appsState = produceState<List<InstalledApp>?>(initialValue = null) {
        value = withContext(Dispatchers.IO) { CatUsage.launchableApps(context) }
    }
    val usageState = produceState<Map<String, Long>>(initialValue = emptyMap(), hasUsage, refreshKey) {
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
    val pkgs = remember(s.catPackages) {
        s.catPackages.split(',').map { it.trim() }.filter { it.isNotEmpty() }
    }
    val labels = remember(s.catPackageLabels) { s.catPackageLabels.split(',') }
    LaunchedEffect(pkgs) { selected = pkgs.toSet() }

    /** 保存：开关 / 上限变化时都走这里，包名与顺序以「今日用时降序」为准。 */
    fun persist(enabled: Boolean, limit: Int) {
        val ordered = appsByUsage.filter { it.packageName in selected }
        if (ordered.isNotEmpty() || selected.isEmpty()) {
            vm.saveCat(enabled, limit, ordered.map { it.packageName }, ordered.map { it.label })
        } else {
            // 应用列表还没读出来（或读取失败）：保留原有包名，别把用户已选的清空
            vm.saveCat(enabled, limit, pkgs, pkgs.mapIndexed { i, p -> labels.getOrNull(i)?.ifBlank { p } ?: p })
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            // 预览用的控制器是临时的：离开页面要连 WebView 一起释放，别在后台留一个网页
            previewOverlay.value?.release()
            previewOverlay.value = null
        }
    }

    Box(Modifier.fillMaxSize()) {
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
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            item {
                CatStatusCard(
                    enabled = s.catEnabled,
                    hasUsage = hasUsage,
                    hasOverlay = hasOverlay,
                    isIgnoringBattery = isIgnoringBattery,
                    appCount = pkgs.size,
                )
            }
            item {
                CatCard("每日上限", "每个 App 各自计算，不是所有 App 共享总时长") {
                    SettingSwitchRow(
                        label = "启用猫猫提醒",
                        subtitle = "超过上限后在选定 App 前弹出猫猫视频通话",
                        checked = s.catEnabled,
                        onChange = { on -> persist(on, s.catLimitMinutes) },
                    )
                    CatLimitSlider(
                        limit = s.catLimitMinutes,
                        enabled = s.catEnabled,
                        onSave = { persist(s.catEnabled, it) },
                    )
                }
            }
            item {
                CatCard("监控的 App", if (pkgs.isEmpty()) null else "今日已用（04:00 起算）与剩余可用时长") {
                    if (pkgs.isEmpty()) {
                        Text(
                            "还没有选择 App。点下面「选择要监控的 App」，挑出想管控的那几个喵。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        pkgs.forEachIndexed { index, pkg ->
                            val label = labels.getOrNull(index)?.trim()?.takeIf { it.isNotEmpty() } ?: pkg
                            CatAppUsageRow(
                                label = label,
                                usedMs = usageMap[pkg] ?: 0L,
                                limitMinutes = s.catLimitMinutes,
                                hasUsage = hasUsage,
                            )
                        }
                    }
                    Spacer(Modifier.height(2.dp))
                    Button(
                        onClick = { if (appsState.value != null) showPicker = true },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .onGloballyPositioned { pickerOrigin = it.boundsInRoot() },
                    ) {
                        Text(
                            when {
                                appsState.value == null -> "正在读取应用列表…"
                                selected.isEmpty() -> "选择要监控的 App"
                                else -> "修改监控的 App（已选 ${selected.size} 个）"
                            },
                        )
                    }
                }
            }
            item {
                CatCard("预览与权限", "拦截画面与四项系统权限 / 后台限制都在这儿检查") {
                    Text(
                        "预览会用猫猫视频通话盖住屏幕，点页面里的「挂断退出」即可关闭。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedButton(
                        onClick = {
                            if (!CatUsage.canDrawOverlay(context)) {
                                Toast.makeText(context, "请先授予「悬浮窗」权限", Toast.LENGTH_SHORT).show()
                            } else {
                                previewOverlay.value?.release()
                                val ctrl = CatOverlayController(context) {
                                    previewOverlay.value?.release()
                                    previewOverlay.value = null
                                }
                                previewOverlay.value = ctrl
                                ctrl.show("预览：点下方「挂断并返回桌面」退出")
                            }
                        },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) { Text("预览拦截画面（猫猫视频通话）") }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    // 四项权限 + 后台限制缺一不可，用柔和提示卡说明原因
                    val allCoreGranted = hasUsage && hasOverlay && isIgnoringBattery
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = if (allCoreGranted) {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        } else {
                            MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f)
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            "稳定监控需同时开启「使用情况访问」「悬浮窗」「忽略电池优化」「后台自启动」4 项权限与限制，缺一项都可能在切出或划掉后台后失效。",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (allCoreGranted) {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            } else {
                                MaterialTheme.colorScheme.onErrorContainer
                            },
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        )
                    }

                    CatPermissionRow(
                        label = "使用情况访问",
                        hint = "统计各 App 今日用时",
                        granted = hasUsage,
                    ) { usageLauncher.launch(CatUsage.usageAccessIntent()) }
                    CatPermissionRow(
                        label = "悬浮窗",
                        hint = "在其他 App 上层弹出猫猫拦截页",
                        granted = hasOverlay,
                    ) { overlayLauncher.launch(CatUsage.overlayPermissionIntent(context)) }
                    CatPermissionRow(
                        label = "忽略电池优化",
                        hint = "防止切出或锁屏后被系统省电暂停",
                        granted = isIgnoringBattery,
                    ) { runCatching { batteryLauncher.launch(CatUsage.batteryOptimizationIntent(context)) } }
                    CatPermissionRow(
                        label = "后台自启动",
                        hint = "划掉后台后自动恢复守护（小米等机型必开）",
                        granted = true,
                        statusText = "去设置",
                    ) { runCatching { autoStartLauncher.launch(CatUsage.autoStartIntent(context)) } }
                }
            }
            item {
                TextButton(
                    onClick = onOpenSettings,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) { Text("打开系统设置（主题 / 调试 / 缓存）") }
            }
        }
    }

        if (showPicker) {
            CatAppPickerDialog(
                appsByUsage = appsByUsage,
                usageMap = usageMap,
                current = selected,
                origin = pickerOrigin,
                onDismiss = { showPicker = false },
            ) { newSelected ->
                selected = newSelected
                persist(s.catEnabled, s.catLimitMinutes)
                showPicker = false
            }
        }
    }
}

/** 顶部状态卡：一眼看出「现在到底会不会拦」。 */
@Composable
private fun CatStatusCard(
    enabled: Boolean,
    hasUsage: Boolean,
    hasOverlay: Boolean,
    isIgnoringBattery: Boolean,
    appCount: Int,
) {
    val ready = enabled && hasUsage && hasOverlay && isIgnoringBattery && appCount > 0
    val (title, detail) = when {
        !enabled -> "猫猫在打盹" to "打开「启用猫猫提醒」后才会开始计时与拦截"
        !hasUsage -> "缺少「使用情况访问」权限" to "没有它读不到各 App 的今日用时，不会触发拦截"
        !hasOverlay -> "缺少「悬浮窗」权限" to "没有它无法盖住别的 App，到点也不会弹出来"
        !isIgnoringBattery -> "建议开启「忽略电池优化」" to "未忽略时切出或划掉后台可能被系统省电策略暂停"
        appCount == 0 -> "还没选要监控的 App" to "选好之后猫猫才知道该拦谁"
        else -> "猫猫守护中" to "已监控 $appCount 个 App，超过今日上限就会弹出视频通话"
    }
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = if (ready) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(40.dp)
                    .background(
                        color = if (ready) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.surfaceVariant,
                        shape = CircleShape,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (ready) AppIcons.CheckCircle else AppIcons.Info,
                    contentDescription = null,
                    tint = if (ready) MaterialTheme.colorScheme.onPrimary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                Text(
                    detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun CatLimitSlider(limit: Int, enabled: Boolean, onSave: (Int) -> Unit) {
    // 拖动时只改本地值，松手才落库 + 同步后台服务（否则每一帧都写 DataStore、重启服务）
    var local by remember(limit) { mutableStateOf(limit.toFloat()) }
    SettingSliderRow(
        label = "每个 App 每日上限",
        value = local,
        range = 1f..240f,
        enabled = enabled,
        onChange = { local = it },
        valueDesc = if (enabled) "每天最多 ${local.roundToInt()} 分钟" else "先开启猫猫提醒",
        onChangeFinished = { onSave(local.roundToInt()) },
    )
}

/** 监控列表里的一行：名称 + 今日已用 + 进度条 + 余量。 */
@Composable
private fun CatAppUsageRow(label: String, usedMs: Long, limitMinutes: Int, hasUsage: Boolean) {
    val limitMs = limitMinutes * 60_000L
    val ratio = CatUsage.usageRatio(usedMs, limitMinutes)
    val over = usedMs >= limitMs
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                label,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.weight(1f),
            )
            Text(
                if (hasUsage) CatUsage.formatDuration(usedMs) else "未授权",
                style = MaterialTheme.typography.bodyMedium,
                color = if (over) MaterialTheme.colorScheme.error
                else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(6.dp))
        LinearProgressIndicator(
            progress = { ratio },
            modifier = Modifier.fillMaxWidth().height(6.dp),
            color = if (over) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            if (!hasUsage) "授予「使用情况访问」后才统计"
            else if (over) "已超过每日上限 ${limitMinutes} 分钟，打开时会被拦住"
            else "上限 ${limitMinutes} 分钟，还可再用 ${CatUsage.formatDuration(limitMs - usedMs)}",
            style = MaterialTheme.typography.bodySmall,
            color = if (over) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun CatCard(title: String, subtitle: String? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Text(
            title,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(bottom = 8.dp),
        )
        if (subtitle != null) {
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 8.dp),
            )
        }
        Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
            Column(
                Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                content = content,
            )
        }
    }
}

@Composable
private fun CatAppPickerDialog(
    appsByUsage: List<InstalledApp>,
    usageMap: Map<String, Long>,
    current: Set<String>,
    origin: Rect,
    onDismiss: () -> Unit,
    onSave: (Set<String>) -> Unit,
) {
    var selected by remember { mutableStateOf(current) }
    ContainerTransformOverlay(origin = origin, onDismiss = onDismiss) { maxHeight, close ->
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = maxHeight)
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("选择要监控的 App（按今日用时排序）", style = MaterialTheme.typography.titleLarge)
            if (appsByUsage.isEmpty()) {
                Text(
                    "没有找到可监控的应用（系统可能限制了应用列表读取）",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                LazyColumn(Modifier.weight(1f, fill = false).heightIn(max = maxHeight - 130.dp)) {
                    items(appsByUsage, key = { it.packageName }) { app ->
                        val checked = app.packageName in selected
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable {
                                    selected = if (checked) selected - app.packageName else selected + app.packageName
                                }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = {
                                    selected = if (checked) selected - app.packageName else selected + app.packageName
                                },
                            )
                            Column(Modifier.padding(start = 8.dp, top = 8.dp, bottom = 8.dp)) {
                                Text(app.label, style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    "今日 ${CatUsage.formatDuration(usageMap[app.packageName] ?: 0L)} · ${app.packageName}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = close) { Text("取消") }
                Spacer(Modifier.width(8.dp))
                TextButton(onClick = { onSave(selected) }) { Text("保存") }
            }
        }
    }
}
