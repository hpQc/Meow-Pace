@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
)

package com.infinite.progress.ui.screen.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.infinite.progress.data.HiddenCheckinMarkerStyle
import com.infinite.progress.data.model.DayActivity
import com.infinite.progress.data.model.HiddenCheckinItem
import com.infinite.progress.data.model.HiddenCheckinLog
import com.infinite.progress.di.ServiceLocator
import com.infinite.progress.ui.component.ContainerTransformOverlay
import com.infinite.progress.ui.component.HeatmapColorSettingBlock
import com.infinite.progress.ui.component.HeatmapGrid
import com.infinite.progress.ui.component.heatmapColors
import com.infinite.progress.ui.icons.AppIcons
import com.infinite.progress.util.DateUtils
import com.infinite.progress.util.DEFAULT_HIDDEN_HEATMAP_COLOR_HEX
import com.infinite.progress.util.DEFAULT_HIDDEN_MARKER_COLOR_HEX
import com.infinite.progress.util.hiddenCheckinLastCheckinText
import com.infinite.progress.util.hiddenCheckinTimestampText
import com.infinite.progress.util.parseHexColorOrNull
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID
import kotlinx.coroutines.launch

/** 隐藏打卡历史记录展开后的默认渲染条数；「显示更多」每次多渲染 20 条（按项目维度限流）。 */
private const val HIDDEN_LOG_INITIAL = 10
private const val HIDDEN_LOG_STEP = 20

/**
 * 隐藏打卡面板：私密习惯记录（仅本机 SQLite hidden_checkin_* 表，不混入任务流/首页待办）。
 *
 * 注意：本面板会被 [HomeFrameworksPanel] 放在 `verticalScroll` 滚动容器里渲染，
 * 而 [ContainerTransformOverlay] 绝不能嵌在滚动容器内部（否则无法铺满视口、点击「新建项目」浮层被裁切）。
 * 所以新建 / 编辑项目与删除确认这两个浮层的状态由 [HomeFrameworksPanel] 外层 Box 持有并渲染，
 * 本面板只通过 [onEditorRequest] / [onDeleteRequest] 回调把「触发控件的 boundsInRoot + 目标项目」抛上去。
 */
@Composable
fun HiddenCheckinPanel(
    onEditorRequest: (HiddenItemEditorTarget) -> Unit = {},
    onDeleteRequest: (HiddenDeleteTarget) -> Unit = {},
    onDeleteLogRequest: (HiddenLogDeleteTarget) -> Unit = {},
) {
    val repo = remember { ServiceLocator.hiddenCheckinRepository }
    val settingsRepo = remember { ServiceLocator.settingsRepository }
    val items by repo.items.collectAsStateWithLifecycle()
    val logs by repo.logs.collectAsStateWithLifecycle()
    // 预测返回的 A1 预览层把 LocalLifecycleOwner 换成处于 CREATED 的 a1Entry，Flow 不会开始收集；
    // 用同步缓存 cached 做初值，预览首帧也能读到最新真实配置。
    val settings by settingsRepo.settings.collectAsStateWithLifecycle(initialValue = settingsRepo.cached)
    val scope = rememberCoroutineScope()
    val today = DateUtils.logicalToday()

    LaunchedEffect(Unit) { runCatching { repo.refresh() } }

    var year by remember { mutableIntStateOf(DateUtils.logicalTodayDate().year) }
    var dayData by remember { mutableStateOf<List<DayActivity>>(emptyList()) }
    LaunchedEffect(year, logs) { dayData = repo.days(year) }

    var selectedDay by remember { mutableStateOf<String?>(null) }
    var newItemBounds by remember { mutableStateOf(Rect.Zero) }
    var backfillTarget by remember { mutableStateOf<HiddenCheckinItem?>(null) }
    var expandedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    // 「年度热力图」折叠条：默认收起（对齐 SOP 的「日历统计」折叠条），打开页面第一眼就能看到打卡项目。
    var heatmapExpanded by rememberSaveable { mutableStateOf(false) }

    val titleById = remember(items) { items.associate { it.id to it.title } }
    val nextSort = (items.maxOfOrNull { it.sort } ?: -1) + 1

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        // 顶部：标题 + 新建项目（按钮独占一行，大字体下也不挤成竖排、清晰易点）
        HiddenCard {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("隐藏打卡", style = MaterialTheme.typography.titleLarge)
                Text(
                    "私密习惯记录 · 仅本机保存，不影响任务与首页待办",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(
                    onClick = { onEditorRequest(HiddenItemEditorTarget(null, newItemBounds, nextSort)) },
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.fillMaxWidth().onGloballyPositioned { newItemBounds = it.boundsInRoot() },
                ) {
                    Icon(AppIcons.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("新建项目", maxLines = 1, softWrap = false)
                }
            }
        }

        // 主热力图标记设置（紧凑版）：关闭时只占一行，打开才展开外观三胶囊与颜色选择。
        HiddenMainHeatmapMarkerCard(
            checked = settings?.hiddenCheckinShowOnMainHeatmap == true,
            style = settings?.hiddenCheckinMarkerStyle ?: HiddenCheckinMarkerStyle.OUTLINE,
            markerUseCustomColor = settings?.hiddenCheckinMarkerUseCustomColor == true,
            markerCustomColorHex = settings?.hiddenCheckinMarkerCustomColorHex ?: DEFAULT_HIDDEN_MARKER_COLOR_HEX,
            onCheckedChange = { on -> scope.launch { settingsRepo.setHiddenCheckinShowOnMainHeatmap(on) } },
            onStyleChange = { st -> scope.launch { settingsRepo.setHiddenCheckinMarkerStyle(st) } },
            onMarkerUseCustomColorChange = { on -> scope.launch { settingsRepo.setHiddenCheckinMarkerUseCustomColor(on) } },
            onMarkerCustomColorHexChange = { hex -> scope.launch { settingsRepo.setHiddenCheckinMarkerCustomColorHex(hex) } },
        )

        // 独立年度热力图：折叠条（默认收起），点击展开后才显示年份切换 + HeatmapGrid + 点击日期详情
        Surface(
            onClick = { heatmapExpanded = !heatmapExpanded },
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier
                .fillMaxWidth()
                .semantics(mergeDescendants = true) {
                    contentDescription = if (heatmapExpanded) "年度热力图，点击收起" else "年度热力图，点击展开"
                },
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    AppIcons.Calendar,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    "年度热力图",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    modifier = Modifier.weight(1f),
                )
                Text(
                    if (heatmapExpanded) "收起" else "展开",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Icon(
                    if (heatmapExpanded) AppIcons.ExpandLess else AppIcons.ExpandMore,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (heatmapExpanded) {
            HiddenCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("$year 年", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    TextButton(onClick = { year -= 1 }) { Text("‹ 上一年") }
                    TextButton(onClick = { year += 1 }) { Text("下一年 ›") }
                }
                if (dayData.isEmpty()) {
                    Text(
                        "今年还没有隐藏打卡记录，打一次卡试试～",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                val dayMap = remember(dayData) { dayData.associateBy { it.date } }
                val hiddenBaseColor = if (settings?.hiddenCheckinHeatmapUseCustomColor == true) {
                    parseHexColorOrNull(settings?.hiddenCheckinHeatmapCustomColorHex)
                } else null
                HeatmapGrid(
                    year = year,
                    data = dayMap,
                    levels = heatmapColors(hiddenBaseColor),
                    onCellTap = { day -> selectedDay = day.date },
                )
                HeatmapColorSettingBlock(
                    title = "隐藏打卡热力图颜色",
                    useCustom = settings?.hiddenCheckinHeatmapUseCustomColor == true,
                    hexValue = settings?.hiddenCheckinHeatmapCustomColorHex ?: DEFAULT_HIDDEN_HEATMAP_COLOR_HEX,
                    themePreviewColor = MaterialTheme.colorScheme.primary,
                    onUseCustomChange = { on -> scope.launch { settingsRepo.setHiddenCheckinHeatmapUseCustomColor(on) } },
                    onHexChange = { hex -> scope.launch { settingsRepo.setHiddenCheckinHeatmapCustomColorHex(hex) } },
                )
                val sd = selectedDay
                if (sd != null) {
                    val dayLogs = logs.filter { it.date == sd }.sortedBy { it.timestamp }
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("$sd · 共 ${dayLogs.size} 次", style = MaterialTheme.typography.titleSmall)
                            if (dayLogs.isEmpty()) {
                                Text("这一天没有打卡记录", style = MaterialTheme.typography.bodySmall)
                            } else {
                                dayLogs.forEach { log ->
                                    Text(
                                        "· ${titleById[log.itemId] ?: "（已删除项目）"}  ${hiddenCheckinTimestampText(log.timestamp)}",
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        if (items.isEmpty()) {
            Text(
                "还没有隐藏打卡项目，点上方「新建项目」开始吧",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 16.dp),
            )
        }
        items.forEach { item ->
            key(item.id) {
                HiddenItemCard(
                    item = item,
                    logs = logs,
                    today = today,
                    expanded = item.id in expandedIds,
                    onToggleExpand = {
                        expandedIds = if (item.id in expandedIds) expandedIds - item.id else expandedIds + item.id
                    },
                    onCheckin = {
                        scope.launch {
                            repo.saveLog(
                                HiddenCheckinLog(
                                    id = UUID.randomUUID().toString(),
                                    itemId = item.id,
                                    date = today,
                                    timestamp = System.currentTimeMillis(),
                                    note = "",
                                ),
                            )
                        }
                    },
                    onBackfill = { backfillTarget = item },
                    onEdit = { origin -> onEditorRequest(HiddenItemEditorTarget(item, origin, nextSort)) },
                    onDelete = { origin -> onDeleteRequest(HiddenDeleteTarget(item, origin)) },
                    onDeleteLogRequest = onDeleteLogRequest,
                )
            }
        }
    }

    // 补打卡：日期选择（默认当前时刻作为补签时间戳）
    backfillTarget?.let { item ->
        HiddenBackfillDialog(
            item = item,
            onDismiss = { backfillTarget = null },
            onPick = { date ->
                val ts = LocalDate.parse(date).atTime(LocalTime.now())
                    .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                scope.launch {
                    repo.saveLog(
                        HiddenCheckinLog(
                            id = UUID.randomUUID().toString(),
                            itemId = item.id,
                            date = date,
                            timestamp = ts,
                            note = "补打卡",
                        ),
                    )
                }
                backfillTarget = null
            },
        )
    }
}

/** 「标记到主热力图」紧凑设置条：开关关闭只占一行；打开后才展开外观三胶囊。 */
@Composable
private fun HiddenMainHeatmapMarkerCard(
    checked: Boolean,
    style: HiddenCheckinMarkerStyle,
    markerUseCustomColor: Boolean,
    markerCustomColorHex: String,
    onCheckedChange: (Boolean) -> Unit,
    onStyleChange: (HiddenCheckinMarkerStyle) -> Unit,
    onMarkerUseCustomColorChange: (Boolean) -> Unit,
    onMarkerCustomColorHexChange: (String) -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
    ) {
        Column(
            Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "标记到主热力图",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        softWrap = false,
                    )
                    if (checked) {
                        Text(
                            "在首页热力图上叠加显示",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Switch(checked = checked, onCheckedChange = onCheckedChange)
            }
            if (checked) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    HiddenCheckinMarkerStyle.entries.forEach { st ->
                        val selected = style == st
                        Surface(
                            onClick = { onStyleChange(st) },
                            shape = RoundedCornerShape(50),
                            color = if (selected) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                            },
                            border = BorderStroke(
                                1.dp,
                                if (selected) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.outlineVariant,
                            ),
                            modifier = Modifier.weight(1f),
                        ) {
                            Box(Modifier.padding(vertical = 5.dp), contentAlignment = Alignment.Center) {
                                Text(
                                    st.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1,
                                    softWrap = false,
                                    color = if (selected) {
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                )
                            }
                        }
                    }
                }
                HeatmapColorSettingBlock(
                    title = "标记主热力图颜色",
                    useCustom = markerUseCustomColor,
                    hexValue = markerCustomColorHex,
                    themePreviewColor = MaterialTheme.colorScheme.secondary,
                    onUseCustomChange = onMarkerUseCustomColorChange,
                    onHexChange = onMarkerCustomColorHexChange,
                )
            }
        }
    }
}

@Composable
private fun HiddenCard(content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        shadowElevation = 1.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
    }
}

data class HiddenItemEditorTarget(
    val item: HiddenCheckinItem?,
    val origin: Rect,
    val nextSort: Int = 0,
)
data class HiddenDeleteTarget(val item: HiddenCheckinItem, val origin: Rect)
data class HiddenLogDeleteTarget(val item: HiddenCheckinItem, val log: HiddenCheckinLog, val origin: Rect)

@Composable
internal fun HiddenItemEditorOverlay(
    target: HiddenItemEditorTarget,
    onDismiss: () -> Unit,
    onSave: (HiddenCheckinItem) -> Unit,
    nextSort: Int,
) {
    val init = target.item
    var title by remember(target) { mutableStateOf(init?.title.orEmpty()) }
    var note by remember(target) { mutableStateOf(init?.note.orEmpty()) }
    ContainerTransformOverlay(origin = target.origin, onDismiss = onDismiss) { maxHeight: Dp, close ->
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = maxHeight)
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(if (init == null) "新建隐藏打卡项目" else "编辑隐藏打卡项目", style = MaterialTheme.typography.titleLarge)
            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("项目名称（必填）") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = note,
                onValueChange = { note = it },
                label = { Text("备注（可选）") },
                modifier = Modifier.fillMaxWidth(),
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = close, modifier = Modifier.weight(1f)) { Text("取消") }
                Button(
                    enabled = title.isNotBlank(),
                    onClick = {
                        val now = System.currentTimeMillis()
                        val item = if (init == null) {
                            HiddenCheckinItem(
                                id = UUID.randomUUID().toString(),
                                title = title.trim(),
                                note = note.trim(),
                                sort = nextSort,
                                createdAt = now,
                                archived = false,
                            )
                        } else {
                            init.copy(title = title.trim(), note = note.trim())
                        }
                        onSave(item)
                    },
                    modifier = Modifier.weight(1f),
                ) { Text("保存") }
            }
        }
    }
}

/** 删除隐藏打卡项目的确认浮层：由 HomeFrameworksPanel 外层 Box 渲染（不嵌在滚动容器里）。 */
@Composable
internal fun HiddenDeleteConfirmOverlay(
    target: HiddenDeleteTarget,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    ContainerTransformOverlay(origin = target.origin, onDismiss = onDismiss) { maxHeight, close ->
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = maxHeight)
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("删除隐藏打卡项目？", style = MaterialTheme.typography.titleLarge)
            Text("「${target.item.title}」的全部打卡记录也会一起删掉，不可恢复。", style = MaterialTheme.typography.bodyMedium)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = close) { Text("取消") }
                Spacer(Modifier.width(8.dp))
                TextButton(onClick = onConfirm) { Text("删除", color = MaterialTheme.colorScheme.error) }
            }
        }
    }
}

/** 删除隐藏打卡单条记录的确认浮层：由 HomeFrameworksPanel 外层 Box 渲染（不嵌在滚动容器里）。 */
@Composable
internal fun HiddenLogDeleteConfirmOverlay(
    target: HiddenLogDeleteTarget,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    ContainerTransformOverlay(origin = target.origin, onDismiss = onDismiss) { maxHeight, close ->
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = maxHeight)
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("删除这条打卡记录？", style = MaterialTheme.typography.titleLarge)
            Text(
                buildString {
                    append("「${target.item.title}」")
                    append(" · ${target.log.date} ${hiddenCheckinTimestampText(target.log.timestamp)}")
                    if (target.log.note.isNotBlank()) append(" · ${target.log.note}")
                    append("\n删除后不可恢复。")
                },
                style = MaterialTheme.typography.bodyMedium,
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = close) { Text("取消") }
                Spacer(Modifier.width(8.dp))
                TextButton(onClick = onConfirm) { Text("删除", color = MaterialTheme.colorScheme.error) }
            }
        }
    }
}

@Composable
private fun HiddenBackfillDialog(
    item: HiddenCheckinItem,
    onDismiss: () -> Unit,
    onPick: (String) -> Unit,
) {
    val todayUtc = DateUtils.logicalTodayDate().atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    val state = rememberDatePickerState(
        initialSelectedDateMillis = todayUtc,
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long): Boolean = utcTimeMillis <= todayUtc
        },
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                val millis = state.selectedDateMillis
                if (millis != null) {
                    onPick(Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate().toString())
                } else onDismiss()
            }) { Text("确定") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    ) {
        Column(Modifier.padding(top = 16.dp)) {
            Text(
                "补打卡 · ${item.title}（时间用当前时刻）",
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.padding(horizontal = 24.dp),
            )
            DatePicker(state = state)
        }
    }
}

@Composable
private fun HiddenItemCard(
    item: HiddenCheckinItem,
    logs: List<HiddenCheckinLog>,
    today: String,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    onCheckin: () -> Unit,
    onBackfill: () -> Unit,
    onEdit: (Rect) -> Unit,
    onDelete: (Rect) -> Unit,
    onDeleteLogRequest: (HiddenLogDeleteTarget) -> Unit,
) {
    val itemLogs = remember(logs, item.id) {
        logs.filter { it.itemId == item.id }.sortedByDescending { it.timestamp }
    }
    val doneToday = itemLogs.count { it.date == today }
    val last = itemLogs.maxByOrNull { it.timestamp }
    var editBounds by remember { mutableStateOf(Rect.Zero) }
    var deleteBounds by remember { mutableStateOf(Rect.Zero) }
    // 展开后默认只渲染最新 10 条；「显示更多」每次 +20 条，避免上百条记录把页面拖卡。
    var visibleCount by remember(item.id) { mutableIntStateOf(HIDDEN_LOG_INITIAL) }
    LaunchedEffect(expanded) { if (!expanded) visibleCount = HIDDEN_LOG_INITIAL }

    HiddenCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(item.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                if (item.note.isNotBlank()) {
                    Text(
                        item.note,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            TextButton(
                onClick = { onEdit(editBounds) },
                modifier = Modifier.onGloballyPositioned { editBounds = it.boundsInRoot() },
            ) { Text("编辑") }
            TextButton(
                onClick = { onDelete(deleteBounds) },
                modifier = Modifier.onGloballyPositioned { deleteBounds = it.boundsInRoot() },
            ) { Text("删除", color = MaterialTheme.colorScheme.error) }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (doneToday > 0) "今日已打卡 · $doneToday 次" else "今日未打卡",
                style = MaterialTheme.typography.titleSmall,
                color = if (doneToday > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            Button(onClick = onCheckin) { Text("打卡") }
        }
        Text(
            "上次打卡：${hiddenCheckinLastCheckinText(last, today)}",
            style = MaterialTheme.typography.bodyMedium,
            color = if (last == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.secondary,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBackfill) { Text("补打卡") }
            TextButton(onClick = onToggleExpand) {
                Text(if (expanded) "收起历史" else "历史记录（${itemLogs.size}）")
            }
        }
        if (expanded) {
            if (itemLogs.isEmpty()) {
                Text("还没有打卡记录", style = MaterialTheme.typography.bodySmall)
            } else {
                val shownCount = visibleCount.coerceIn(0, itemLogs.size)
                itemLogs.take(shownCount).forEach { log ->
                    var logDeleteBounds by remember(log.id) { mutableStateOf(Rect.Zero) }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "${log.date} · ${hiddenCheckinTimestampText(log.timestamp)}" +
                                if (log.note.isNotBlank()) " · ${log.note}" else "",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            onClick = {
                                onDeleteLogRequest(HiddenLogDeleteTarget(item, log, logDeleteBounds))
                            },
                            modifier = Modifier.onGloballyPositioned { logDeleteBounds = it.boundsInRoot() },
                        ) {
                            Text("删除", color = MaterialTheme.colorScheme.error, maxLines = 1, softWrap = false)
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "显示 $shownCount / ${itemLogs.size} 条",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    if (shownCount < itemLogs.size) {
                        TextButton(
                            onClick = {
                                visibleCount = (shownCount + HIDDEN_LOG_STEP).coerceAtMost(itemLogs.size)
                            },
                        ) { Text("显示更多（剩余 ${itemLogs.size - shownCount} 条）") }
                    }
                    if (shownCount > HIDDEN_LOG_INITIAL) {
                        TextButton(onClick = { visibleCount = HIDDEN_LOG_INITIAL }) {
                            Text("收起至最新 $HIDDEN_LOG_INITIAL 条")
                        }
                    }
                }
            }
        }
    }
}
