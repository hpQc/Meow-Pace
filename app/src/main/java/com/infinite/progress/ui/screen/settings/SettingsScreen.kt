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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.background
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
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
import com.infinite.progress.data.CompleteSound
import com.infinite.progress.data.HeatmapSkin
import com.infinite.progress.data.HiddenCheckinMarkerStyle
import com.infinite.progress.data.EVENING_BRIEF_TIME_OPTIONS
import com.infinite.progress.data.NightMode
import com.infinite.progress.data.Settings
import com.infinite.progress.data.ThemeColorPreset
import com.infinite.progress.data.ThemeMode
import com.infinite.progress.data.parseModuleOrder
import com.infinite.progress.ui.component.CatPermissionRow
import com.infinite.progress.ui.component.FxSound
import com.infinite.progress.ui.component.HeatmapColorSettingBlock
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
fun SettingsScreen(
    onBack: () -> Unit,
    onOpenAchievements: () -> Unit = {},
    vm: SettingsViewModel = viewModel(),
) {
    val s by vm.settings.collectAsStateWithLifecycle()
    val giscusUseCustom by vm.giscusUseCustom.collectAsStateWithLifecycle()
    val giscusCustom by vm.giscusCustomConfig.collectAsStateWithLifecycle()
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
    var giscusOrigin by remember { mutableStateOf(Rect.Zero) }
    var shareBounds by remember { mutableStateOf(Rect.Zero) }
    var receiveBounds by remember { mutableStateOf(Rect.Zero) }

    Box(Modifier.fillMaxSize()) {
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
                        label = "灵动岛实时活动与任务播报",
                        subtitle = "番茄钟、节拍器、运动进行中上岛控制；早间解锁或约 08:30 短暂播报今日任务（25 秒自动消失，不常驻）。",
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
                        label = "常驻进度通知",
                        subtitle = "在通知栏静默显示今日任务完成进度条（不占灵动岛）。不启用后台强行保活以省电，滑掉后下次打开 App 或解锁时恢复。",
                        checked = s.persistentProgressEnabled,
                        onChange = vm::setPersistentProgress,
                    )
                    SettingSwitchRow(
                        label = "摇一摇抽签",
                        subtitle = "在「每日抽签」页摇一摇抽签",
                        checked = s.shakeToDraw,
                        onChange = vm::setShakeToDraw,
                    )
                }
            }
            item { EveningBriefGroup(s, vm) }
            item { PermissionsAndLimitsGroup() }
            item { GitHubAccountGroup(s, vm) }
            item { HomeModuleGroup(s, vm) }
            item { HiddenCheckinGroup(s, vm) }
            item {
                SettingsGroup("数据") {
                    Text(
                        "导出/导入含 app.db 与 settings.json，导入前校验 schema 与校验和",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 8.dp),
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                exportLauncher.launch("interstellar-backup-${System.currentTimeMillis()}.zip")
                            },
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
                        ) { Text("导出数据", maxLines = 1, softWrap = false) }
                        OutlinedButton(
                            onClick = {
                                importLauncher.launch(arrayOf("application/zip", "application/octet-stream", "*/*"))
                            },
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
                        ) { Text("导入数据", maxLines = 1, softWrap = false) }
                        TextButton(
                            onClick = { showClearConfirm = true },
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
                        ) {
                            Text("清空数据", color = MaterialTheme.colorScheme.error, maxLines = 1, softWrap = false)
                        }
                    }
                    Row(
                        Modifier.fillMaxWidth().padding(top = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(
                            onClick = { LanShareOverlayBus.openShare(shareBounds) },
                            modifier = Modifier.weight(1f).onGloballyPositioned { shareBounds = it.boundsInRoot() },
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
                        ) { Text("局域网分享", maxLines = 1, softWrap = false) }
                        OutlinedButton(
                            onClick = {
                                LanShareOverlayBus.openReceive(receiveBounds) {
                                    vm.afterLanImport()
                                    vm.showMessage("局域网导入成功，数据已刷新")
                                }
                            },
                            modifier = Modifier.weight(1f).onGloballyPositioned { receiveBounds = it.boundsInRoot() },
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
                        ) { Text("局域网接收", maxLines = 1, softWrap = false) }
                    }
                    Text(
                        "同一 Wi-Fi 下两台手机互传备份：分享方出示二维码，接收方扫码或输入 IP:端口 + 6 位配对码",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 8.dp),
                    )
                }
            }
            item { CacheGroup(s, vm) }
            item { DebugGroup(s, vm) }
            item {
                AboutGroup(
                    versionName = vm.versionName,
                    onOpenGiscus = { rect -> giscusOrigin = rect; showGiscus = true },
                    onResetOnboarding = vm::resetOnboarding,
                    onOpenAchievements = onOpenAchievements,
                )
            }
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
            useCustom = giscusUseCustom,
            custom = giscusCustom,
            clientId = s.githubOAuthClientId.orEmpty(),
            origin = giscusOrigin,
            onDismiss = { showGiscus = false },
            onSelectSlot = vm::setGiscusUseCustom,
            onSaveCustom = vm::saveGiscusCustom,
            onSaveClientId = { vm.setGithubOAuthClientId(it.ifBlank { null }) },
        )
    }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AppearanceGroup(s: Settings, vm: SettingsViewModel) {
    val canMonet = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val monetActive = canMonet && s.monetEnabled && s.themeMode != ThemeMode.DARK_BLACK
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
        SettingSwitchRow(
            label = "任务瀑布流",
            subtitle = "首页今日待办、已完成与打卡待办使用两列紧凑卡片",
            checked = s.taskWaterfall,
            onChange = vm::setTaskWaterfall,
        )
        SettingSwitchRow(
            label = "锁定方向",
            subtitle = "开启时锁定竖屏，避免误旋转；关闭后不限制方向，需要转动时可在 GMI 左下角点击安卓旋转按钮",
            checked = s.orientationLockEnabled,
            onChange = vm::setOrientationLockEnabled,
        )
        Text(
            "主题配色",
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.padding(top = 12.dp),
        )
        Text(
            if (monetActive) "已启用莫奈取色，主题配色暂不生效"
            else "未启用莫奈取色时，用所选配色生成日间 / 夜间主题",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 6.dp),
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ThemeColorPreset.entries.forEach { preset ->
                FilterChip(
                    selected = s.themeColorPreset == preset,
                    onClick = { vm.setThemeColorPreset(preset) },
                    enabled = !monetActive,
                    leadingIcon = {
                        Box(Modifier.size(10.dp).clip(CircleShape).background(Color(preset.seed)))
                    },
                    label = { Text(preset.label) },
                )
            }
        }
        Text(
            "热力图皮肤",
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.padding(top = 12.dp),
        )
        Text(
            "默认按整年格子；可可萝签到纸为月历样式，完成当天会盖一枚小印章",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 6.dp),
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            HeatmapSkin.entries.forEach { skin ->
                FilterChip(
                    selected = s.heatmapSkin == skin,
                    onClick = { vm.setHeatmapSkin(skin) },
                    label = { Text(skin.label) },
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        HeatmapColorSettingBlock(
            title = "平常打卡热力图颜色",
            useCustom = s.heatmapUseCustomColor,
            hexValue = s.heatmapCustomColorHex,
            themePreviewColor = MaterialTheme.colorScheme.primary,
            onUseCustomChange = vm::setHeatmapUseCustomColor,
            onHexChange = vm::setHeatmapCustomColorHex,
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
            checked = s.completeSoundMode != CompleteSound.MUTE,
            onChange = { on -> vm.setCompleteSoundMode(if (on) CompleteSound.DEFAULT else CompleteSound.MUTE) },
        )
        Text(
            "音效风格（与热力图皮肤独立）",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 8.dp),
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CompleteSound.entries.forEach { mode ->
                FilterChip(
                    selected = s.completeSoundMode == mode,
                    onClick = {
                        vm.setCompleteSoundMode(mode)
                        FxSound.preview(mode)
                    },
                    label = { Text(mode.label) },
                )
            }
        }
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
            "今日工作台固定置顶；长按拖动排序，取消勾选可隐藏",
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
                        AppIcons.DragHandle,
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EveningBriefGroup(s: Settings, vm: SettingsViewModel) {
    SettingsGroup("晚间任务提醒") {
        SettingSwitchRow(
            label = "晚间任务提醒",
            subtitle = "每天 20:00–22:00 之间提醒一次：今日未做（不含每日必做）与明日待办；灵动岛通知常驻 5 分钟，可直接划掉。",
            checked = s.eveningBriefEnabled,
            onChange = vm::setEveningBriefEnabled,
        )
        if (s.eveningBriefEnabled) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                EVENING_BRIEF_TIME_OPTIONS.forEach { t ->
                    FilterChip(
                        selected = s.eveningBriefTime == t,
                        onClick = { vm.setEveningBriefTime(t) },
                        label = { Text(t) },
                    )
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "到点由省电闹钟触发（非精确，无需额外权限），同一天只弹一次",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { vm.previewEveningBrief() }) { Text("立即预览测试") }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HiddenCheckinGroup(s: Settings, vm: SettingsViewModel) {
    SettingsGroup("隐藏打卡") {
        SettingSwitchRow(
            label = "隐藏打卡",
            subtitle = "开启后首页视图切换里出现「隐藏打卡」。关闭仅隐藏入口，已有记录不受影响。",
            checked = s.hiddenCheckinEnabled,
            onChange = vm::setHiddenCheckinEnabled,
        )
        if (s.hiddenCheckinEnabled) {
            HeatmapColorSettingBlock(
                title = "隐藏打卡热力图颜色",
                useCustom = s.hiddenCheckinHeatmapUseCustomColor,
                hexValue = s.hiddenCheckinHeatmapCustomColorHex,
                themePreviewColor = MaterialTheme.colorScheme.primary,
                onUseCustomChange = vm::setHiddenCheckinHeatmapUseCustomColor,
                onHexChange = vm::setHiddenCheckinHeatmapCustomColorHex,
            )
            SettingSwitchRow(
                label = "标记到主热力图",
                subtitle = "把隐藏打卡记录叠加标记到首页的打卡热力图上（关闭「隐藏打卡」时自动不显示）。",
                checked = s.hiddenCheckinShowOnMainHeatmap,
                onChange = vm::setHiddenCheckinShowOnMainHeatmap,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HiddenCheckinMarkerStyle.entries.forEach { st ->
                    FilterChip(
                        selected = s.hiddenCheckinMarkerStyle == st,
                        onClick = { vm.setHiddenCheckinMarkerStyle(st) },
                        label = { Text(st.label) },
                    )
                }
            }
            if (s.hiddenCheckinShowOnMainHeatmap) {
                HeatmapColorSettingBlock(
                    title = "标记主热力图颜色",
                    useCustom = s.hiddenCheckinMarkerUseCustomColor,
                    hexValue = s.hiddenCheckinMarkerCustomColorHex,
                    themePreviewColor = MaterialTheme.colorScheme.secondary,
                    onUseCustomChange = vm::setHiddenCheckinMarkerUseCustomColor,
                    onHexChange = vm::setHiddenCheckinMarkerCustomColorHex,
                )
            }
        }
    }
}

@Composable
private fun GitHubAccountGroup(s: Settings, vm: SettingsViewModel) {
    SettingsGroup("GitHub 账号") {
        if (s.githubLogin.isNullOrBlank()) {
            Text(
                "未关联，可在首页点「关联 GitHub」绑定",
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
    SettingsGroup("缓存") {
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
private fun PermissionsAndLimitsGroup() {
    val context = LocalContext.current
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    var hasNotif by remember { mutableStateOf(CatUsage.hasNotificationPermission(context)) }
    var hasUsage by remember { mutableStateOf(CatUsage.hasUsageAccess(context)) }
    var hasOverlay by remember { mutableStateOf(CatUsage.canDrawOverlay(context)) }
    var ignoreBattery by remember { mutableStateOf(CatUsage.isIgnoringBatteryOptimizations(context)) }

    androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                hasNotif = CatUsage.hasNotificationPermission(context)
                hasUsage = CatUsage.hasUsageAccess(context)
                hasOverlay = CatUsage.canDrawOverlay(context)
                ignoreBattery = CatUsage.isIgnoringBatteryOptimizations(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val notifSettingsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { hasNotif = CatUsage.hasNotificationPermission(context) }
    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasNotif = granted || CatUsage.hasNotificationPermission(context)
        if (!hasNotif) {
            runCatching { notifSettingsLauncher.launch(CatUsage.notificationSettingsIntent(context)) }
        }
    }
    val usageLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { hasUsage = CatUsage.hasUsageAccess(context) }
    val overlayLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { hasOverlay = CatUsage.canDrawOverlay(context) }
    val batteryLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { ignoreBattery = CatUsage.isIgnoringBatteryOptimizations(context) }
    val autoStartLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { }

    SettingsGroup("权限与系统限制") {
        Text(
            "集中管理系统权限与后台限制，保障通知与猫猫提醒稳定运行。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(vertical = 8.dp),
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            CatPermissionRow(
                label = "通知权限",
                hint = "灵动岛与守护服务常驻通知",
                granted = hasNotif,
            ) { notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }
        }
        CatPermissionRow(
            label = "使用情况访问",
            hint = "统计各 App 今日用时",
            granted = hasUsage,
        ) { runCatching { usageLauncher.launch(CatUsage.usageAccessIntent()) } }
        CatPermissionRow(
            label = "悬浮窗权限",
            hint = "显示全屏猫猫拦截页",
            granted = hasOverlay,
        ) { runCatching { overlayLauncher.launch(CatUsage.overlayPermissionIntent(context)) } }
        CatPermissionRow(
            label = "忽略电池优化",
            hint = "避免后台守护被系统省电挂起",
            granted = ignoreBattery,
        ) { runCatching { batteryLauncher.launch(CatUsage.batteryOptimizationIntent(context)) } }
        CatPermissionRow(
            label = "后台自启动",
            hint = "划掉任务后自动拉起守护（小米等机型建议开启）",
            granted = true,
            statusText = "去设置",
        ) { runCatching { autoStartLauncher.launch(CatUsage.autoStartIntent(context)) } }
    }
}

@Composable
private fun DebugGroup(s: Settings, vm: SettingsViewModel) {
    val dbg by DebugConfig.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showRestart by remember { mutableStateOf(false) }
    val simulating = s.newVersionAvailable == "9.9.9"

    SettingsGroup("开发者 / Debug") {
        Text(
            "开启后顶部常驻 DEBUG 提示，并解锁下方调试工具。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(vertical = 8.dp),
        )
        SettingSwitchRow(
            label = "调试模式",
            subtitle = "顶部显示 DEBUG 标识，解锁测试数据库",
            checked = dbg.enabled,
            onChange = { on ->
                val before = DebugConfig.onTestDb
                DebugConfig.setEnabled(on)
                // 关闭调试模式时，把「模拟新版本 9.9.9」的假状态一并清掉
                if (!on && s.newVersionAvailable == "9.9.9") vm.clearSimulatedNewVersion()
                // 只要"实际用哪个库"发生变化就提示重启（例如关掉 debug 会从测试库回到真实库）
                if (DebugConfig.onTestDb != before) showRestart = true
            },
        )
        SettingSwitchRow(
            label = "使用测试数据库",
            subtitle = "独立空库 app_test.db，切换后需重启生效",
            checked = dbg.useTestDb,
            onChange = { on ->
                val before = DebugConfig.onTestDb
                DebugConfig.setUseTestDb(on)
                if (DebugConfig.onTestDb != before) showRestart = true
            },
            disabledStateDesc = if (!dbg.enabled) "先开启「调试模式」" else null,
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                enabled = dbg.enabled,
                onClick = { vm.simulateNewVersion() },
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
            ) {
                Text(if (simulating) "清除模拟" else "模拟新版本", maxLines = 1, softWrap = false)
            }
            OutlinedButton(
                enabled = dbg.enabled,
                onClick = {
                    scope.launch {
                        val text = DebugReport.build(context)
                        DebugReport.share(context, text)
                    }
                },
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
            ) {
                Text("导出调试日志", maxLines = 1, softWrap = false)
            }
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
private fun AboutGroup(
    versionName: String,
    onOpenGiscus: (Rect) -> Unit,
    onResetOnboarding: () -> Unit,
    onOpenAchievements: () -> Unit,
) {
    var giscusBounds by remember { mutableStateOf(Rect.Zero) }
    SettingsGroup("关于") {
        Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("版本", Modifier.weight(1f))
            Text(versionName)
        }
        TextButton(onClick = onOpenAchievements) { Text("成就徽章（短 / 中 / 长期）") }
        TextButton(onClick = onResetOnboarding) { Text("重新查看新手引导") }
        TextButton(
            onClick = { onOpenGiscus(giscusBounds) },
            modifier = Modifier.onGloballyPositioned { giscusBounds = it.boundsInRoot() },
        ) { Text("GitHub 留言板 / Giscus 配置") }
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
    useCustom: Boolean,
    custom: GiscusConfig,
    clientId: String,
    origin: Rect = Rect.Zero,
    onDismiss: () -> Unit,
    onSelectSlot: (Boolean) -> Unit,
    onSaveCustom: (GiscusConfig) -> Unit,
    onSaveClientId: (String) -> Unit,
) {
    val builtIn = remember { GiscusConfig() }
    var slotCustom by remember { mutableStateOf(useCustom) }
    // 与留言板页顶栏切换按钮双向同步：外部切槽位时同步当前选中的槽位。
    LaunchedEffect(useCustom) { slotCustom = useCustom }

    val editing = if (slotCustom) custom else builtIn
    var repo by remember(slotCustom, editing.repo) { mutableStateOf(editing.repo) }
    var repoId by remember(slotCustom, editing.repoId) { mutableStateOf(editing.repoId) }
    var category by remember(slotCustom, editing.category) { mutableStateOf(editing.category) }
    var categoryId by remember(slotCustom, editing.categoryId) { mutableStateOf(editing.categoryId) }
    var mapping by remember(slotCustom, editing.mapping) { mutableStateOf(editing.mapping) }
    var term by remember(slotCustom, editing.term) { mutableStateOf(editing.term) }
    var lang by remember(slotCustom, editing.lang) { mutableStateOf(editing.lang) }
    val defaultClientId = com.infinite.progress.data.DEFAULT_GITHUB_OAUTH_CLIENT_ID
    var oauthClientId by remember(clientId) {
        mutableStateOf(if (clientId == defaultClientId) "" else clientId)
    }

    com.infinite.progress.ui.component.ContainerTransformOverlay(
        origin = origin,
        onDismiss = onDismiss,
    ) { maxHeight, close ->
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = maxHeight)
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("GitHub 留言板配置", style = MaterialTheme.typography.titleLarge)
            Column(
                Modifier
                    .weight(1f, fill = false)
                    .heightIn(max = maxHeight - 130.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    "OAuth Client ID（可选）",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                OutlinedTextField(
                    oauthClientId,
                    { oauthClientId = it },
                    label = { Text("自定义 OAuth Client ID（可选）") },
                    placeholder = { Text("留空用默认，填写后覆盖") },
                    singleLine = true,
                )
                Text(
                    "只读浏览无需填写；仅在 App 内登录评论时填自备 GitHub OAuth Client ID。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    "Giscus 讨论区配置 · 槽位",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 6.dp),
                )
                androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = !slotCustom,
                        onClick = {
                            slotCustom = false
                            onSelectSlot(false)
                        },
                        label = { Text("槽位 1：内置默认") },
                    )
                    FilterChip(
                        selected = slotCustom,
                        onClick = {
                            slotCustom = true
                            onSelectSlot(true)
                        },
                        label = { Text("槽位 2：自定义槽位") },
                    )
                }
                Text(
                    if (slotCustom) {
                        "自定义槽位" + (if (useCustom) "（使用中）" else "") + "，编辑后点保存生效。"
                    } else {
                        "内置默认 hpQc/discuss" + (if (!useCustom) "（使用中）" else "") + "，切到槽位 2 可自定义。"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    repo,
                    { repo = it },
                    label = { Text("repo（owner/name）") },
                    singleLine = true,
                    enabled = slotCustom,
                )
                OutlinedTextField(
                    repoId,
                    { repoId = it },
                    label = { Text("repoId（R_…）") },
                    singleLine = true,
                    enabled = slotCustom,
                )
                OutlinedTextField(
                    category,
                    { category = it },
                    label = { Text("category") },
                    singleLine = true,
                    enabled = slotCustom,
                )
                OutlinedTextField(
                    categoryId,
                    { categoryId = it },
                    label = { Text("categoryId（DIC_…）") },
                    singleLine = true,
                    enabled = slotCustom,
                )
                Text(
                    "对不上讨论时选 specific，把 term 填成 Discussions 标题。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("pathname", "specific", "url", "number").forEach { m ->
                        FilterChip(
                            selected = mapping == m,
                            onClick = { mapping = m },
                            enabled = slotCustom,
                            label = { Text(m) },
                        )
                    }
                }
                OutlinedTextField(
                    term,
                    { term = it },
                    label = { Text("term（specific 时填 discussion 标题）") },
                    singleLine = true,
                    enabled = slotCustom,
                )
                OutlinedTextField(
                    lang,
                    { lang = it },
                    label = { Text("lang") },
                    singleLine = true,
                    enabled = slotCustom,
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = close) { Text("取消") }
                Spacer(Modifier.width(8.dp))
                TextButton(onClick = {
                    onSaveClientId(oauthClientId.trim())
                    if (slotCustom) {
                        onSaveCustom(
                            custom.copy(
                                repo = repo.trim(),
                                repoId = repoId.trim(),
                                category = category.trim(),
                                categoryId = categoryId.trim(),
                                mapping = mapping.trim().ifBlank { "pathname" },
                                term = term.trim(),
                                lang = lang.trim().ifBlank { "zh-CN" },
                            ),
                        )
                    } else {
                        // 槽位 1 为内置默认只读配置，保存时确保当前生效槽位为槽位 1。
                        onSelectSlot(false)
                    }
                    close()
                }) { Text(if (slotCustom) "保存槽位 2" else "保存") }
            }
        }
    }
}
