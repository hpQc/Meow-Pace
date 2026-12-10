@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.infinite.progress.ui.screen.settings

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.foundation.lazy.items
import com.infinite.progress.util.CatOverlayController
import com.infinite.progress.util.CatUsage
import com.infinite.progress.util.InstalledApp
import androidx.compose.material3.FilterChip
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
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.infinite.progress.data.GiscusConfig
import com.infinite.progress.data.DebugConfig
import com.infinite.progress.data.HomeModule
import com.infinite.progress.data.CompleteEffect
import com.infinite.progress.data.NightMode
import com.infinite.progress.data.Settings
import com.infinite.progress.data.ThemeMode
import com.infinite.progress.data.parseModuleOrder
import com.infinite.progress.ui.component.SettingSliderRow
import com.infinite.progress.ui.component.SettingSwitchRow
import com.infinite.progress.ui.component.SettingsGroup
import com.infinite.progress.ui.icons.AppIcons
import com.infinite.progress.util.AppRestart
import com.infinite.progress.util.DebugReport
import java.io.File
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(onBack: () -> Unit, vm: SettingsViewModel = viewModel()) {
    val s by vm.settings.collectAsStateWithLifecycle()
    val giscus by vm.giscus.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(message) {
        message?.let { snackbar.showSnackbar(it); vm.consumeMessage() }
    }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip"),
    ) { uri -> uri?.let { vm.export(it) } }
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri -> uri?.let { vm.import(it) } }
    // 通知权限（Android 13+）：开灵动岛前要拿到，否则通知发不出去
    val notifPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted -> if (granted) vm.setIsland(true) }
    val ctx = LocalContext.current
    val notifGranted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    var showClearConfirm by remember { mutableStateOf(false) }
    var showGiscus by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("设置") },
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
            Modifier.padding(pad),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            item { AppearanceGroup(s, vm) }
            item {
                SettingsGroup("动效") {
                    SettingSwitchRow("动效", "开启 Q 弹动画与转场（受系统减少动画影响）", s.motionEnabled, vm::setMotion)
                }
            }
            item { CompleteFxGroup(s, vm) }
            item {
                SettingsGroup("系统") {
                    SettingSwitchRow(
                        label = "灵动岛常驻",
                        subtitle = "尽力适配澎湃OS 焦点通知/超级岛；但第三方应用需系统白名单授权，未授权时只会是普通常驻通知（不会上岛）",
                        checked = s.islandEnabled,
                        onChange = { on ->
                            if (!on) {
                                vm.setIsland(false)
                            } else if (notifGranted) {
                                vm.setIsland(true)
                            } else {
                                notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        },
                    )
                    SettingSwitchRow(
                        label = "摇一摇抽签",
                        subtitle = "在「每日抽签」页摇一摇手机即可抽签（注意别甩飞手机）",
                        checked = s.shakeToDraw,
                        onChange = vm::setShakeToDraw,
                    )
                }
            }
            item { GitHubAccountGroup(s, vm) }
            item { CatGroup() }
            item { HomeModuleGroup(s, vm) }
            item {
                SettingsGroup("数据") {
                    Text(
                        "导出/导入含 app.db 与 settings.json，导入前校验 schema 与校验和",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 8.dp),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = {
                            exportLauncher.launch("interstellar-backup-${System.currentTimeMillis()}.zip")
                        }) { Text("导出数据") }
                        OutlinedButton(onClick = {
                            importLauncher.launch(arrayOf("application/zip", "application/octet-stream", "*/*"))
                        }) { Text("导入数据") }
                        TextButton(onClick = { showClearConfirm = true }) {
                            Text("清空数据", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
            item { CacheGroup(s, vm) }
            item { DebugGroup(vm) }
            item { AboutGroup(vm.versionName) { showGiscus = true } }
        }
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text("清空业务数据？") },
            text = { Text("会删掉全部任务、打卡记录与历史日志（保留设置与 schema），不可撤销哦") },
            confirmButton = {
                TextButton(onClick = { vm.clearAll(); showClearConfirm = false }) {
                    Text("清空", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { showClearConfirm = false }) { Text("取消") } },
        )
    }

    if (showGiscus) {
        GiscusConfigDialog(
            current = giscus ?: GiscusConfig(),
            onDismiss = { showGiscus = false },
            onSave = { cfg -> vm.saveGiscus(cfg); showGiscus = false },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AppearanceGroup(s: Settings, vm: SettingsViewModel) {
    val canMonet = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    SettingsGroup("外观") {
        Text(
            "主题",
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.padding(top = 8.dp),
        )
        val followSystem = s.themeMode == ThemeMode.FOLLOW_SYSTEM
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                ThemeMode.WHITE to "日间白",
                ThemeMode.DARK_GRAY to "夜间深灰",
                ThemeMode.DARK_BLACK to "纯黑",
            ).forEach { (mode, label) ->
                FilterChip(
                    selected = s.themeMode == mode,
                    onClick = { vm.setThemeMode(mode) },
                    enabled = !followSystem,
                    label = { Text(label) },
                )
            }
        }
        SettingSwitchRow(
            label = "跟随手机主题",
            subtitle = "跟随手机日间/夜间模式；开启后不可选其他主题",
            checked = followSystem,
            onChange = { on -> vm.setThemeMode(if (on) ThemeMode.FOLLOW_SYSTEM else ThemeMode.WHITE) },
        )
        SettingSwitchRow(
            label = "莫奈动态取色",
            subtitle = "Android 12+ 用日间白/夜间深灰时从壁纸取色",
            checked = s.monetEnabled,
            onChange = vm::setMonet,
            disabledStateDesc = when {
                !canMonet -> "Android 12 以下用不了喵"
                s.themeMode == ThemeMode.DARK_BLACK -> "纯黑主题不支持壁纸取色"
                else -> null
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CompleteFxGroup(s: Settings, vm: SettingsViewModel) {
    SettingsGroup("完成反馈") {
        Text(
            "完成任务时的反馈效果（动效受系统「减少动画」影响）",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(vertical = 8.dp),
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CompleteEffect.entries.forEach { fx ->
                FilterChip(
                    selected = s.completeEffect == fx,
                    onClick = { vm.setCompleteEffect(fx) },
                    label = { Text(fx.label) },
                )
            }
        }
        SettingSwitchRow(
            label = "完成音效",
            subtitle = "程序化合成的短音（不是系统提示音）",
            checked = s.completeSound,
            onChange = vm::setCompleteSound,
        )
        SettingSwitchRow(
            label = "完成烟花",
            subtitle = "今日任务全部完成时放一场烟花",
            checked = s.fireworks,
            onChange = vm::setFireworks,
        )
        SettingSwitchRow(
            label = "烟花音效",
            subtitle = "放烟花时配一段程序化音效",
            checked = s.fireworksSound,
            onChange = vm::setFireworksSound,
        )
    }
}

@Composable
private fun HomeModuleGroup(s: Settings, vm: SettingsViewModel) {
    // 拖拽期间只改本地顺序，松手才落库，避免异步回写把正在进行的拖拽打断
    var order by remember(s.homeModuleOrder) {
        mutableStateOf(parseModuleOrder(s.homeModuleOrder))
    }
    var draggingModule by remember { mutableStateOf<HomeModule?>(null) }
    var dragOffset by remember { mutableFloatStateOf(0f) }
    var rowHeight by remember { mutableFloatStateOf(0f) }

    SettingsGroup("首页模块") {
        Text(
            "「今日工作台」固定最上；下面三项长按拖动排序，取消勾选可隐藏（不删数据），至少留 1 个喵",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(vertical = 8.dp),
        )
        order.forEachIndexed { index, m ->
            key(m) {
                val currentIndex by rememberUpdatedState(index)
                val checked = m.on(s)
                val enabled = m.canToggleOff(s)
                val isDragging = draggingModule == m
                Row(
                    Modifier
                        .fillMaxWidth()
                        .zIndex(if (isDragging) 1f else 0f)
                        .graphicsLayer { translationY = if (isDragging) dragOffset else 0f }
                        .onSizeChanged { if (rowHeight == 0f) rowHeight = it.height.toFloat() }
                        .pointerInput(m) {
                            detectDragGesturesAfterLongPress(
                                onDragStart = {
                                    draggingModule = m
                                    dragOffset = 0f
                                },
                                onDrag = { change, amount ->
                                    change.consume()
                                    dragOffset += amount.y
                                    if (rowHeight <= 0f) return@detectDragGesturesAfterLongPress
                                    val target = (currentIndex + (dragOffset / rowHeight).roundToInt())
                                        .coerceIn(0, order.lastIndex)
                                    if (target != currentIndex) {
                                        order = order.toMutableList().apply {
                                            removeAt(currentIndex)
                                            add(target, m)
                                        }
                                        dragOffset -= (target - currentIndex) * rowHeight
                                    }
                                },
                                onDragEnd = {
                                    draggingModule = null
                                    dragOffset = 0f
                                    vm.setModuleOrder(order)
                                },
                                onDragCancel = {
                                    draggingModule = null
                                    dragOffset = 0f
                                },
                            )
                        }
                        .clickable(enabled = enabled, role = Role.Switch) { vm.setModule(m, !checked) }
                        .padding(vertical = 10.dp)
                        .semantics(mergeDescendants = true) {
                            contentDescription = "${m.label}，长按可拖动排序"
                            stateDescription = if (!enabled) "至少保留一个模块" else if (checked) "已显示" else "已隐藏"
                        },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        AppIcons.More,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(end = 12.dp).size(18.dp),
                    )
                    Text(m.label, Modifier.weight(1f))
                    Switch(checked = checked, onCheckedChange = null, enabled = enabled)
                }
            }
        }
    }
}

@Composable
private fun GitHubAccountGroup(s: Settings, vm: SettingsViewModel) {
    SettingsGroup("GitHub 账号") {
        if (s.githubLogin.isNullOrBlank()) {
            Text(
                "还没关联喵，在首页点「关联 GitHub」填登录名就能显示头像",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 8.dp),
            )
        } else {
            Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (s.githubName.isNullOrBlank()) "@${s.githubLogin}" else "${s.githubName}（@${s.githubLogin}）",
                    Modifier.weight(1f),
                )
                TextButton(onClick = { vm.unlinkGitHub() }) {
                    Text("退出", color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

@Composable
private fun CacheGroup(s: Settings, vm: SettingsViewModel) {
    val context = LocalContext.current
    SettingsGroup("图片缓存") {
        SettingSliderRow(
            label = "缓存大小",
            value = s.imageCacheMaxMb.toFloat(),
            range = 32f..512f,
            enabled = true,
            onChange = { vm.setCacheMb(it.roundToInt()) },
            valueDesc = "缓存上限 ${s.imageCacheMaxMb}MB",
        )
        SettingSliderRow(
            label = "过期天数",
            value = s.imageCacheDays.toFloat(),
            range = 1f..30f,
            enabled = true,
            onChange = { vm.setCacheDays(it.roundToInt()) },
            valueDesc = "缓存 ${s.imageCacheDays} 天后过期",
        )
        TextButton(onClick = {
            runCatching { File(context.cacheDir, "image_cache").deleteRecursively() }
            // 顺手清 WebView 缓存与更新/调试缓存，避免长期累积占空间
            runCatching { File(context.cacheDir, "WebView").deleteRecursively() }
            runCatching { File(context.cacheDir, "update").deleteRecursively() }
            vm.clearImageCache {}
        }) { Text("清除缓存") }
    }
}

@Composable
private fun CatGroup() {
    val context = LocalContext.current
    var hasUsage by remember { mutableStateOf(CatUsage.hasUsageAccess(context)) }
    var hasOverlay by remember { mutableStateOf(CatUsage.canDrawOverlay(context)) }
    val usageLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { hasUsage = CatUsage.hasUsageAccess(context) }
    val overlayLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { hasOverlay = CatUsage.canDrawOverlay(context) }

    SettingsGroup("猫猫提醒权限") {
        Text(
            "这里只负责申请系统权限。选择要监控的 App、设置每日时长，请到「更多 → 猫猫提醒」里配置。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(vertical = 8.dp),
        )
        PermissionRow("使用情况访问权限", hasUsage) { usageLauncher.launch(CatUsage.usageAccessIntent()) }
        PermissionRow("悬浮窗权限", hasOverlay) { overlayLauncher.launch(CatUsage.overlayPermissionIntent(context)) }
    }
}

@Composable
private fun PermissionRow(label: String, granted: Boolean, onGrant: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Text(
            if (granted) "已授权" else "未授权",
            style = MaterialTheme.typography.bodySmall,
            color = if (granted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
        )
        if (!granted) {
            TextButton(onClick = onGrant) { Text("去授权") }
        }
    }
}

@Composable
private fun DebugGroup(vm: SettingsViewModel) {
    val dbg by DebugConfig.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showRestart by remember { mutableStateOf(false) }

    SettingsGroup("开发者 / Debug") {
        Text(
            "调试模式：开启后顶部常驻 DEBUG 提示；下方的测试数据库、模拟新版本、导出日志等调试功能都需要先打开这个开关才能使用。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(vertical = 8.dp),
        )
        SettingSwitchRow(
            label = "调试模式",
            subtitle = "顶部显示 DEBUG 标识；下方可切换测试数据库",
            checked = dbg.enabled,
            onChange = { on ->
                val before = DebugConfig.onTestDb
                DebugConfig.setEnabled(on)
                // 只要"实际用哪个库"发生变化就提示重启（例如关掉 debug 会从测试库回到真实库）
                if (DebugConfig.onTestDb != before) showRestart = true
            },
        )
        SettingSwitchRow(
            label = "使用测试数据库",
            subtitle = "全新空库 app_test.db，与真实库完全隔离；切换后需要重启 App 生效",
            checked = dbg.useTestDb,
            onChange = { on ->
                val before = DebugConfig.onTestDb
                DebugConfig.setUseTestDb(on)
                if (DebugConfig.onTestDb != before) showRestart = true
            },
            disabledStateDesc = if (!dbg.enabled) "先开启「调试模式」" else null,
        )
        TextButton(enabled = dbg.enabled, onClick = { vm.simulateNewVersion() }) {
            Text("模拟发现新版本（测试 NEW 提示 / 关于页自动显示）")
        }
        TextButton(enabled = dbg.enabled, onClick = {
            scope.launch {
                val text = DebugReport.build(context)
                DebugReport.share(context, text)
            }
        }) {
            Text("导出调试日志（日志+命令，分享给 DSH / Agent 排查）")
        }
        Text(
            if (DebugConfig.onTestDb) "当前：测试数据库（app_test.db）" else "当前：真实数据库（app.db）",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 8.dp),
        )
    }

    if (showRestart) {
        AlertDialog(
            onDismissRequest = { showRestart = false },
            title = { Text("需要重启生效") },
            text = {
                Text(
                    "切换数据库要重新打开 SQLite，无法在运行中热切换（避免两个库互相干扰、损坏数据）。" +
                        "现在重启 App，重启后就会使用新的数据库。",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showRestart = false
                    AppRestart.restart(context)
                }) { Text("立即重启") }
            },
            dismissButton = {
                TextButton(onClick = { showRestart = false }) { Text("稍后") }
            },
        )
    }
}

@Composable
private fun AboutGroup(versionName: String, onOpenGiscus: () -> Unit) {
    SettingsGroup("关于") {
        Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("版本", Modifier.weight(1f))
            Text(versionName)
        }
        TextButton(onClick = onOpenGiscus) { Text("Giscus 评论配置") }
        Text(
            "开发进度与开源许可见「更多 → 关于」喵",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(vertical = 8.dp),
        )
    }
}

@Composable
private fun GiscusConfigDialog(
    current: GiscusConfig,
    onDismiss: () -> Unit,
    onSave: (GiscusConfig) -> Unit,
) {
    var repo by remember { mutableStateOf(current.repo) }
    var repoId by remember { mutableStateOf(current.repoId) }
    var category by remember { mutableStateOf(current.category) }
    var categoryId by remember { mutableStateOf(current.categoryId) }
    var mapping by remember { mutableStateOf(current.mapping) }
    var term by remember { mutableStateOf(current.term) }
    var lang by remember { mutableStateOf(current.lang) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Giscus 配置") },
        text = {
            Column(
                Modifier.height(360.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(repo, { repo = it }, label = { Text("repo（owner/name）") }, singleLine = true)
                OutlinedTextField(repoId, { repoId = it }, label = { Text("repoId（R_…）") }, singleLine = true)
                OutlinedTextField(category, { category = it }, label = { Text("category") }, singleLine = true)
                OutlinedTextField(categoryId, { categoryId = it }, label = { Text("categoryId（DIC_…）") }, singleLine = true)
                // 评论"GitHub 有但 App 里没看到喵"通常是 mapping 对不上：
                // pathname 模式取的是 WebView 当前路径（固定为 /），与 GitHub 上的 discussion 标题不一致。
                Text(
                    "pathname 按页面路径匹配（App 内固定为 /）" +
                        "对不上就选 specific，把 term 填成 GitHub Discussions 标题喵",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("pathname", "specific", "url", "number").forEach { m ->
                        FilterChip(
                            selected = mapping == m,
                            onClick = { mapping = m },
                            label = { Text(m) },
                        )
                    }
                }
                OutlinedTextField(term, { term = it }, label = { Text("term（specific 时填 discussion 标题）") }, singleLine = true)
                OutlinedTextField(lang, { lang = it }, label = { Text("lang") }, singleLine = true)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSave(
                    current.copy(
                        repo = repo.trim(), repoId = repoId.trim(), category = category.trim(),
                        categoryId = categoryId.trim(), mapping = mapping.trim(), term = term.trim(),
                        lang = lang.trim(),
                    ),
                )
            }) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}
