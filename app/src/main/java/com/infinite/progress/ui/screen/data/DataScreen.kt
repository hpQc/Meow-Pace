package com.infinite.progress.ui.screen.data

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.infinite.progress.data.PracticeSummary
import com.infinite.progress.data.AppJson
import com.infinite.progress.data.model.PomodoroAgg
import com.infinite.progress.di.ServiceLocator
import com.infinite.progress.util.CatUsage
import com.infinite.progress.rust.NativeBridge
import com.infinite.progress.ui.component.RangeChips
import com.infinite.progress.ui.icons.AppIcons
import com.infinite.progress.util.span
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** 「数据」页：只读展示当前存了什么，不给编辑入口（编辑都在各自功能页）。 */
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
        loading = false
    }

    private suspend fun loadCat() {
        val ctx = ServiceLocator.appContext
        val s = runCatching { ServiceLocator.settingsRepository.snapshot() }.getOrNull() ?: return
        catEnabled = s.catEnabled
        catHasUsage = CatUsage.hasUsageAccess(ctx)
        val pkgs = s.catPackages.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        val labels = s.catPackageLabels.split(',')
        val limitMs = s.catLimitMinutes * 60_000L
        catApps = pkgs.mapIndexed { i, p ->
            val label = labels.getOrNull(i)?.trim()?.takeIf { it.isNotEmpty() } ?: p
            CatAppUsage(label, p, if (catHasUsage) CatUsage.todayUsageMs(ctx, p) else 0L, limitMs)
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
fun DataScreen(onBack: () -> Unit, vm: DataViewModel = androidx.lifecycle.viewmodel.compose.viewModel()) {
    LaunchedEffect(Unit) { vm.load() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("数据") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(AppIcons.ArrowBack, contentDescription = "返回") }
                },
            )
        },
    ) { pad ->
        LazyColumn(
            Modifier.fillMaxSize().padding(pad),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Text(
                    "只读展示，改数据请去对应功能页喵",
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
                    runCatching { ChronoUnit.DAYS.between(LocalDate.parse(it), LocalDate.now()) + 1 }.getOrNull()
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
                            DataRow(a.label, "${a.usedMs / 60000} / ${a.limitMs / 60000} 分钟")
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
