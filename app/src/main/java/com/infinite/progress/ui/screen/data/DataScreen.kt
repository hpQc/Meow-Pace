package com.infinite.progress.ui.screen.data

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.infinite.progress.data.PracticeSummary
import com.infinite.progress.data.AppJson
import com.infinite.progress.data.model.DailyTaskEditInfo
import com.infinite.progress.data.model.PomodoroAgg
import com.infinite.progress.di.ServiceLocator
import com.infinite.progress.util.CatUsage
import com.infinite.progress.util.DateUtils
import com.infinite.progress.rust.NativeBridge
import com.infinite.progress.ui.component.RangeChips
import com.infinite.progress.ui.icons.AppIcons
import com.infinite.progress.util.span
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** 「数据」页：统计总览 + 每日任务补签编辑（其余数据请去各自功能页）。 */
class DataViewModel : ViewModel() {
    private val statsRepo = ServiceLocator.statsRepository
    private val practiceRepo = ServiceLocator.practiceRepository

    /** 猫猫提醒：选定 App 今天已用 / 上限。 */
    data class CatAppUsage(val label: String, val pkg: String, val usedMs: Long, val limitMs: Long)

    var catEnabled by mutableStateOf(false)
        private set
    var catHasUsage by mutableStateOf(false)
        private set
    var catApps by mutableStateOf<List<CatAppUsage>>(emptyList())
        private set
    /** 节拍器（练习）累计汇总，给数据页的「节拍器汇总」卡用。 */
    var practice by mutableStateOf(PracticeSummary())
        private set
    var dbBytes by mutableStateOf(0L)
        private set
    var cacheBytes by mutableStateOf(0L)
        private set
    var schema by mutableStateOf(0)
        private set
    var loading by mutableStateOf(true)
        private set

    var range by mutableStateOf(com.infinite.progress.util.StatsRange.MONTH)
        private set
    private var customSpan: com.infinite.progress.util.DateSpan? = null
    var rangeStats by mutableStateOf(com.infinite.progress.data.model.RangeStats())
        private set
    /** 番茄钟区间聚合（按天表，长期统计；记录裁剪后仍保留）。 */
    var pomodoro by mutableStateOf(PomodoroAgg())
        private set
    /** 数据页「每日任务 · 补签/编辑」：每个每日任务已结算日期内的逐日打卡状态。 */
    var dailyEdit by mutableStateOf<List<DailyTaskEditInfo>>(emptyList())
        private set

    fun load() = viewModelScope.launch {
        practice = practiceRepo.summary()
        schema = runCatching { NativeBridge.schemaVersion() }.getOrDefault(0)
        dbBytes = runCatching {
            // 跟随 debug 模式：测试库时显示 app_test.db 的大小
            com.infinite.progress.data.DebugConfig.dbFile(java.io.File(ServiceLocator.filesDir)).length()
        }.getOrDefault(0L)
        cacheBytes = runCatching {
            java.io.File(ServiceLocator.appContext.cacheDir.toString())
                .walkTopDown().filter { it.isFile }.sumOf { it.length() }
        }.getOrDefault(0L)
        loadRange()
        loadCat()
        loadDailyEdit()
        loading = false
    }

    /** 每日任务补签：拿到每个每日任务已结算窗口内每天的打卡状态。 */
    private suspend fun loadDailyEdit() {
        dailyEdit = withContext(Dispatchers.IO) {
            runCatching {
                AppJson.decodeFromString<List<DailyTaskEditInfo>>(
                    NativeBridge.dailyTaskEditList(DateUtils.logicalToday()),
                )
            }.getOrDefault(emptyList())
        }
    }

    /** 把某个每日任务某一天改为已打卡 / 未打卡，Rust 侧同步重算 daily_task_tally。 */
    fun setDailyDay(taskId: String, date: String, done: Boolean) = viewModelScope.launch {
        withContext(Dispatchers.IO) {
            runCatching { NativeBridge.setDailyDayDone(taskId, date, done) }
        }
        loadDailyEdit()
        loadRange()
    }

    private suspend fun loadCat() {
        val ctx = ServiceLocator.appContext
        val s = runCatching { ServiceLocator.settingsRepository.snapshot() }.getOrNull() ?: return
        catEnabled = s.catEnabled
        catHasUsage = CatUsage.hasUsageAccess(ctx)
        val pkgs = s.catPackages.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        val labels = s.catPackageLabels.split(',')
        val limitMs = s.catLimitMinutes * 60_000L
        // 一次查询拿全表（todayUsageMs 逐个查在首次调用时会把一整天的事件扫 N 遍）
        val usage = if (catHasUsage) {
            withContext(Dispatchers.IO) { CatUsage.usageMapToday(ctx) }
        } else {
            emptyMap()
        }
        catApps = pkgs.mapIndexed { i, p ->
            val label = labels.getOrNull(i)?.trim()?.takeIf { it.isNotEmpty() } ?: p
            CatAppUsage(label, p, usage[p] ?: 0L, limitMs)
        }
    }

    fun setRange(r: com.infinite.progress.util.StatsRange, span: com.infinite.progress.util.DateSpan? = null) {
        range = r
        if (span != null) customSpan = span
        viewModelScope.launch { loadRange() }
    }

    private suspend fun loadRange() {
        val span = range.span(customSpan)
        rangeStats = statsRepo.range(span.from, span.to)
        pomodoro = runCatching {
            AppJson.decodeFromString(
                PomodoroAgg.serializer(),
                NativeBridge.pomodoroAggSummary(span.from, span.to),
            )
        }.getOrDefault(PomodoroAgg())
    }
}

private fun humanBytes(b: Long): String = when {
    b >= 1024 * 1024 -> "%.1f MB".format(b / 1024f / 1024f)
    b >= 1024 -> "%.0f KB".format(b / 1024f)
    else -> "$b B"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DataScreen(
    onBack: () -> Unit,
    vm: DataViewModel = androidx.lifecycle.viewmodel.compose.viewModel(),
) {
    LaunchedEffect(Unit) { vm.load() }
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("数据") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(AppIcons.ArrowBack, contentDescription = "返回") }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { pad ->
        LazyColumn(
            Modifier.fillMaxSize().padding(pad),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Text(
                    "数据总览；每日任务可在下方「每日任务 · 补签」里修正，其他数据请去对应功能页改喵",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("区间汇总", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.weight(1f))
                    val rs0 = vm.rangeStats
                    if (vm.range == com.infinite.progress.util.StatsRange.ALL) {
                        Text(
                            "全部记录",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else if (rs0.from.isNotBlank() && rs0.to.isNotBlank()) {
                        Text(
                            "${rs0.from} ~ ${rs0.to}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                RangeChips(selected = vm.range, onPick = { r, span -> vm.setRange(r, span) })
            }
            item {
                val rs = vm.rangeStats
                DataGroup("打卡") {
                    DataRow("活跃天数", "${rs.checkin.days} 天")
                    DataRow("打卡次数", "${rs.checkin.count} 次")
                    DataRow("最长连续", "${rs.checkin.longestStreak} 天")
                    DataRow("最好一天", "${rs.checkin.bestDay} 次")
                    DataRow("完成任务", "${rs.tasksCompleted} 个")
                }
            }
            item {
                val rs = vm.rangeStats
                val p = vm.practice
                val companion = p.firstDate?.let {
                    runCatching { ChronoUnit.DAYS.between(LocalDate.parse(it), DateUtils.logicalTodayDate()) + 1 }.getOrNull()
                } ?: 0L
                DataGroup("音乐练习") {
                    DataRow("练习天数", "${rs.practice.days} 天")
                    DataRow("累计时长", "${rs.practice.total / 60} 分钟")
                    DataRow("练习次数", "${rs.practice.count} 次")
                    DataRow("平均每天", "${(rs.practice.avgPerDay / 60.0).toInt()} 分钟")
                    DataRow("最长连续", "${rs.practice.longestStreak} 天")
                    DataRow("陪伴天数（累计）", "$companion 天")
                }
            }
            item {
                val rs = vm.rangeStats
                DataGroup("运动训练") {
                    DataRow("训练天数", "${rs.workout.days} 天")
                    DataRow("训练组数", "${rs.workout.count} 组")
                    DataRow("训练次数", "${rs.workout.total} 次")
                    DataRow("平均每天", "%.1f 组".format(rs.workout.avgPerDay))
                    DataRow("最长连续", "${rs.workout.longestStreak} 天")
                    DataRow("最好一天", "${rs.workout.bestDay} 组")
                }
            }
            item {
                val p = vm.pomodoro
                DataGroup("番茄钟") {
                    DataRow("番茄数", "${p.focusCount} 个")
                    DataRow("专注时长", "${p.focusMs / 60000} 分钟")
                    DataRow("完成率", "${(p.completionRate * 100).toInt()}%")
                    DataRow("有记录天数", "${p.days} 天")
                    DataRow("打断次数", "${p.interruptionCount} 次")
                    p.tasks.firstOrNull()?.let { top ->
                        DataRow("最多投入", "${top.label} · ${top.focusMs / 60000} 分钟")
                    }
                }
            }
            item { DailyTaskEditSection(vm, snackbarHostState, scope) }
            item {
                if (!vm.catEnabled) {
                    DataGroup("猫猫提醒") { DataRow("状态", "未启用（设置 → 猫猫提醒）") }
                } else if (!vm.catHasUsage) {
                    DataGroup("猫猫提醒") { DataRow("状态", "未授权「使用情况访问」") }
                } else if (vm.catApps.isEmpty()) {
                    DataGroup("猫猫提醒") { DataRow("状态", "未选择监控的 App") }
                } else {
                    DataGroup("猫猫提醒") {
                        vm.catApps.forEach { a ->
                            // 今日（00:00 至今）已用 / 上限，秒级精度更直观
                            DataRow(a.label, "${CatUsage.formatDuration(a.usedMs)} / 上限 ${a.limitMs / 60000} 分钟")
                        }
                    }
                }
            }
            item {
                DataGroup("存储") {
                    DataRow("数据库大小", humanBytes(vm.dbBytes))
                    DataRow("缓存大小", humanBytes(vm.cacheBytes))
                    DataRow("数据库版本", "v${vm.schema}")
                }
            }
        }
    }
}

@Composable
private fun SummaryCard(title: String, subtitle: String?, rows: List<Pair<String, String>>) {
    Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                if (subtitle != null) {
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                rows.forEach { (label, value) ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(label, style = MaterialTheme.typography.bodyMedium)
                        Text(
                            value,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

/** 「每日任务 · 补签」的快捷日期范围：逻辑日（DateUtils.logicalToday()）为终点往前推。 */
internal enum class DailyEditRange(val label: String, val days: Long) {
    TODAY("今日", 1),
    WEEK("近 7 天", 7),
    BIWEEK("近 14 天", 14),
}

/** 给定逻辑日与范围，算出筛选的起始日期（含当日，例如 近 7 天 = 今天及前 6 天）。 */
internal fun dailyEditRangeFrom(today: String, range: DailyEditRange): String =
    LocalDate.parse(today).minusDays(range.days - 1).toString()

/** 一次待确认的补签/改未完成操作；wasDone 是点击前的原状态（撤回时恢复它）。 */
private data class DailyEditConfirm(
    val taskId: String,
    val title: String,
    val date: String,
    val wasDone: Boolean,
)

/**
 * 数据页「每日任务 · 补签 / 编辑」：防误触版。
 * 先选日期范围（默认近 7 天），任务默认折叠，点开后才展开范围内的未签到日期；
 * 点日期芯片不会直接落库：先 AlertDialog 二次确认，确认落库后用 Snackbar 提供短时「撤回」。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DailyTaskEditSection(
    vm: DataViewModel,
    snackbarHostState: SnackbarHostState,
    scope: CoroutineScope,
) {
    val list = vm.dailyEdit
    val today = DateUtils.logicalToday()
    var range by remember { mutableStateOf(DailyEditRange.WEEK) }
    var expandedId by remember { mutableStateOf<String?>(null) }
    var showAllDates by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<DailyEditConfirm?>(null) }
    val fromDate = remember(today, range) { dailyEditRangeFrom(today, range) }
    val settled = list.firstOrNull()?.settledThrough.orEmpty()

    Column(Modifier.fillMaxWidth()) {
        Text(
            "每日任务 · 补签",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(bottom = 6.dp),
        )
        Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "先选日期范围，再点任务展开未签到的日期；点日期会先弹确认，落库后可在提示条里短时「撤回」。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    DailyEditRange.entries.forEach { r ->
                        FilterChip(
                            selected = range == r,
                            onClick = { range = r },
                            label = { Text(r.label) },
                        )
                    }
                }
                Text(
                    "当前范围：$fromDate ~ $today（凌晨 04:00 逻辑日）",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (range == DailyEditRange.TODAY) {
                    Text(
                        if (settled.isNotEmpty() && settled < today)
                            "今日未结算（已结算到 $settled）：可到打卡页直接打卡，这里只能补签已结算的日期。"
                        else "今日尚未结算，可到打卡页直接打卡。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.tertiary,
                    )
                }
                if (list.isEmpty()) {
                    Text(
                        "还没有每日任务（先去打卡页建一个每日必做吧）",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                list.forEach { info ->
                    val rangeDays = info.days.filter { it.date >= fromDate && it.date <= today }
                    val undoneDays = rangeDays.filter { !it.done }
                    val expanded = expandedId == info.taskId
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            Modifier.fillMaxWidth().clickable {
                                if (expanded) {
                                    expandedId = null
                                } else {
                                    expandedId = info.taskId
                                    showAllDates = false
                                }
                            }.padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                info.title,
                                style = MaterialTheme.typography.titleSmall,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                "已完成 ${info.completed} · 逾期 ${info.overdue}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                "未签 ${undoneDays.size} 天",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (undoneDays.isEmpty()) MaterialTheme.colorScheme.onSurfaceVariant
                                else MaterialTheme.colorScheme.error,
                            )
                            Icon(
                                if (expanded) AppIcons.ExpandLess else AppIcons.ExpandMore,
                                contentDescription = if (expanded) "收起 ${info.title}" else "展开 ${info.title}",
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        if (expanded) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    if (showAllDates) "显示全部日期" else "仅看未签到",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Spacer(Modifier.weight(1f))
                                Switch(checked = showAllDates, onCheckedChange = { showAllDates = it })
                            }
                            val visibleDays = if (showAllDates) rangeDays else undoneDays
                            if (visibleDays.isEmpty()) {
                                Text(
                                    when {
                                        range == DailyEditRange.TODAY -> "今日未结算，可到打卡页直接打卡"
                                        !showAllDates -> "该范围内没有未签到的日期"
                                        else -> "该范围内没有可补签的日期"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            } else {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    visibleDays.forEach { d ->
                                        FilterChip(
                                            selected = d.done,
                                            onClick = {
                                                pending = DailyEditConfirm(info.taskId, info.title, d.date, d.done)
                                            },
                                            label = { Text(d.date.takeLast(5)) },
                                        )
                                    }
                                }
                                Text(
                                    "选中=已打卡 · 点空白日期会先确认",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                }
            }
        }
    }

    pending?.let { c ->
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text(if (c.wasDone) "改为未完成？" else "确认补签？") },
            text = {
                Text(
                    if (c.wasDone)
                        "「${c.title}」的 ${c.date} 已是已签到。改为未完成会撤回这一天打卡，并重算 已完成 / 逾期。"
                    else
                        "「${c.title}」的 ${c.date} 未签到。确认把这一天补签为已完成？",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    pending = null
                    val newDone = !c.wasDone
                    vm.setDailyDay(c.taskId, c.date, newDone)
                    scope.launch {
                        val result = snackbarHostState.showSnackbar(
                            message = if (newDone) "已补签「${c.title}」${c.date}"
                            else "已把「${c.title}」${c.date} 改为未完成",
                            actionLabel = "撤回",
                            withDismissAction = true,
                            duration = SnackbarDuration.Short,
                        )
                        if (result == SnackbarResult.ActionPerformed) {
                            vm.setDailyDay(c.taskId, c.date, c.wasDone)
                        }
                    }
                }) { Text(if (c.wasDone) "改为未完成" else "确认补签为已完成") }
            },
            dismissButton = { TextButton(onClick = { pending = null }) { Text("取消") } },
        )
    }
}

@Composable
private fun DataGroup(title: String, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Text(
            title,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(bottom = 6.dp),
        )
        Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) { content() }
        }
    }
}

@Composable
private fun DataRow(label: String, value: String) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
