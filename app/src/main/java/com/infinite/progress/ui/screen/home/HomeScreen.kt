@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
)

package com.infinite.progress.ui.screen.home

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import com.infinite.progress.data.GitHubProfile
import com.infinite.progress.data.HiddenCheckinMarkerStyle
import com.infinite.progress.data.HomeModule
import com.infinite.progress.data.model.DayActivity
import com.infinite.progress.data.model.StatsOverview
import com.infinite.progress.data.model.Task
import com.infinite.progress.ui.component.CollapsibleSection
import com.infinite.progress.ui.component.CompletionEffectBox
import com.infinite.progress.ui.component.DailyBadge
import com.infinite.progress.ui.component.EmptyHint
import com.infinite.progress.ui.component.HeatmapSection
import com.infinite.progress.ui.component.LocalCompleteFx
import com.infinite.progress.ui.component.PriorityDot
import com.infinite.progress.ui.component.PullRefreshContainer
import com.infinite.progress.ui.component.RangeChips
import com.infinite.progress.ui.component.ScrollToTopEffect
import com.infinite.progress.ui.component.SectionScaffold
import com.infinite.progress.ui.component.TaskActionOverlayBus
import com.infinite.progress.ui.component.TaskWaterfallGrid
import com.infinite.progress.ui.component.buildTaskSemantics
import com.infinite.progress.ui.icons.AppIcons
import com.infinite.progress.ui.nav.Routes
import com.infinite.progress.ui.nav.rememberTabLazyState
import com.infinite.progress.ui.nav.rememberTabScrollState
import com.infinite.progress.ui.theme.LocalMotionEnabled
import com.infinite.progress.util.DateUtils
import com.infinite.progress.util.LunarCalendar
import com.infinite.progress.util.parseHexColorOrNull
import com.infinite.progress.di.ServiceLocator
import java.time.LocalDate
import kotlinx.coroutines.launch

/**
 * 主页 = 今日工作台（03），云端仪表盘风格。
 * 结构：Hero（问候 + 今日进度）→ 概览卡 → 年度热力图 → 今日待办 → 今日已完成 → 归档 / 已放弃。
 * 宽屏（平板/大屏）两栏：左=任务流，右=热力图；窄屏单栏滚动。所有数据只读 + 快捷打卡。
 */
@Composable
fun HomeScreen(
    onOpenTasks: (TaskFilterArg) -> Unit,
    onOpenAbout: () -> Unit = {},
    onOpenTask: (String, Rect) -> Unit = { _, _ -> },
    /** 点击主页逾期提醒：切到任务页并自动滚到「逾期」分组。 */
    onOpenOverdue: () -> Unit = {},
    vm: HomeViewModel = viewModel(),
) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val profile by vm.profile.collectAsStateWithLifecycle()
    var linking by remember { mutableStateOf(false) }
    var linkOrigin by remember { mutableStateOf(Rect.Zero) }
    // 热力图当前选中的类别（0 打卡 / 1 练习 / 2 运动），提升到这里让「贴片卡片」跟着联动
    var heatTab by rememberSaveable { mutableIntStateOf(0) }

    val context = LocalContext.current
    val appSettings by ServiceLocator.settingsRepository.settings
        .collectAsStateWithLifecycle(initialValue = ServiceLocator.settingsRepository.cached)
    val frameworkStore = remember { HomeFrameworksStore.get(context.applicationContext) }
    val scope = rememberCoroutineScope()
    var homeView by remember { mutableStateOf(frameworkStore.cachedView) }
    var viewMenuOpen by remember { mutableStateOf(false) }
    var viewFabBounds by remember { mutableStateOf(Rect.Zero) }
    LaunchedEffect(frameworkStore) {
        frameworkStore.view.collect { homeView = it }
    }
    // 隐藏打卡总开关关闭时：若正停留在隐藏打卡视图，自动平滑回退到今日工作台（不报错、不删数据）。
    LaunchedEffect(appSettings?.hiddenCheckinEnabled) {
        if (appSettings?.hiddenCheckinEnabled == false && homeView == HomeView.HIDDEN_CHECKIN) {
            runCatching { frameworkStore.setView(HomeView.WORKBENCH) }
        }
    }
    // 主热力图标记要读隐藏打卡日志快照：进首页时刷新一次（无开启也只是一次本地全表查询）。
    LaunchedEffect(Unit) {
        runCatching { ServiceLocator.hiddenCheckinRepository.refresh() }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 840.dp
        val homeListState = rememberTabLazyState(Routes.HOME)
        val wideScroll = rememberTabScrollState(Routes.HOME)
        val currentView = if (homeView == HomeView.HIDDEN_CHECKIN && appSettings?.hiddenCheckinEnabled == false) {
            HomeView.WORKBENCH
        } else {
            homeView
        }
        when (currentView) {
            null -> Unit
            HomeView.WORKBENCH -> {
                if (wide) {
                    ScrollToTopEffect(wideScroll)
                    PullRefreshContainer(
                        refreshing = ui.refreshing,
                        onRefresh = { vm.refresh() },
                        modifier = Modifier.fillMaxSize(),
                    ) {
                    Row(
                        Modifier
                            .fillMaxSize()
                            .verticalScroll(wideScroll)
                            .padding(start = 20.dp, top = 20.dp, end = 20.dp, bottom = 96.dp),
                        horizontalArrangement = Arrangement.spacedBy(20.dp),
                    ) {
                        Column(Modifier.weight(1.5f), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                            // 今日工作台固定在最上面，不参与排序
                            DashboardHero(overview = ui.overview, profile = profile, newVersion = ui.newVersionAvailable, overdueCount = ui.overdueCount, onOpenOverdue = onOpenOverdue, onLinkGitHub = { rect -> linkOrigin = rect; linking = true }, onUnlinkGitHub = { vm.unlinkGitHub() }, onOpenTasks = { onOpenTasks(TaskFilterArg.Today) }, onOpenAbout = onOpenAbout)
                            // 其余模块顺序由设置决定（默认：今日待办 → 贴片卡片 → 热力图）
                            ui.modules.order.filter { it != HomeModule.HEATMAP }.forEach { m ->
                                when (m) {
                                    HomeModule.TODAY -> if (ui.modules.today) {
                                        DashboardCard {
                                            TodayTasksSection(
                                                ui.todayTasks,
                                                vm::complete,
                                                onQuickAdd = { rect -> TaskActionOverlayBus.openQuickAdd(rect) },
                                                onOpenTask = onOpenTask,
                                                waterfall = ui.modules.waterfall,
                                            ) {
                                                onOpenTasks(TaskFilterArg.Today)
                                            }
                                        }
                                        if (ui.doneToday.isNotEmpty()) {
                                            DashboardCard { DoneTasksSection(ui.doneToday, vm::uncomplete, onOpenTask = onOpenTask, waterfall = ui.modules.waterfall) }
                                        }
                                    }
                                    HomeModule.OVERVIEW -> if (ui.modules.overview) {
                                        StatStack(
                                            ui = ui,
                                            tab = heatTab,
                                            onTab = { heatTab = it },
                                            onRange = { r, span -> vm.setRange(r, span) },
                                        )
                                    }
                                    HomeModule.HEATMAP -> Unit
                                }
                            }
                            DashboardCard { ArchiveSection(ui.archivedPreview) { onOpenTasks(TaskFilterArg.Archived) } }
                            AbandonedSection(ui.abandoned, vm::restore)
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                            if (ui.modules.heatmap) {
                                HeatmapStack(ui, heatTab) { heatTab = it }
                            }
                        }
                    }
                    }
                } else {
                    ScrollToTopEffect(homeListState)
                    PullRefreshContainer(
                        refreshing = ui.refreshing,
                        onRefresh = { vm.refresh() },
                        modifier = Modifier.fillMaxSize(),
                    ) {
                    Box(Modifier.fillMaxSize()) {
                    LazyColumn(
                        state = homeListState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        // 今日工作台固定第一，下面的模块按设置顺序排（默认：今日待办 → 贴片卡片 → 热力图）
                        item(key = "hero") {
                            DashboardHero(overview = ui.overview, profile = profile, newVersion = ui.newVersionAvailable, overdueCount = ui.overdueCount, onOpenOverdue = onOpenOverdue, onLinkGitHub = { rect -> linkOrigin = rect; linking = true }, onUnlinkGitHub = { vm.unlinkGitHub() }, onOpenTasks = { onOpenTasks(TaskFilterArg.Today) }, onOpenAbout = onOpenAbout)
                        }
                        ui.modules.order.forEach { m ->
                            when (m) {
                                HomeModule.TODAY -> if (ui.modules.today) {
                                    item(key = "today") {
                                        DashboardCard {
                                            TodayTasksSection(
                                                ui.todayTasks,
                                                vm::complete,
                                                onQuickAdd = { rect -> TaskActionOverlayBus.openQuickAdd(rect) },
                                                onOpenTask = onOpenTask,
                                                waterfall = ui.modules.waterfall,
                                            ) {
                                                onOpenTasks(TaskFilterArg.Today)
                                            }
                                        }
                                    }
                                    if (ui.doneToday.isNotEmpty()) {
                                        item(key = "done") { DashboardCard { DoneTasksSection(ui.doneToday, vm::uncomplete, onOpenTask = onOpenTask, waterfall = ui.modules.waterfall) } }
                                    }
                                }
                                HomeModule.OVERVIEW -> if (ui.modules.overview) {
                                    item(key = "stats") {
                                        StatStack(
                                            ui = ui,
                                            tab = heatTab,
                                            onTab = { heatTab = it },
                                            onRange = { r, span -> vm.setRange(r, span) },
                                        )
                                    }
                                }
                                HomeModule.HEATMAP -> if (ui.modules.heatmap) {
                                    item(key = "heatmap") { HeatmapStack(ui, heatTab) { heatTab = it } }
                                }
                            }
                        }
                        item(key = "archive") {
                            DashboardCard { ArchiveSection(ui.archivedPreview) { onOpenTasks(TaskFilterArg.Archived) } }
                        }
                        if (ui.abandoned.isNotEmpty()) {
                            item(key = "abandoned") { AbandonedSection(ui.abandoned, vm::restore) }
                        }
                    }
                    }
                    }
                }
            }
            HomeView.SOP, HomeView.PEST_SWOT, HomeView.FOUR_P, HomeView.HIDDEN_CHECKIN -> {
                HomeFrameworksPanel(
                    view = currentView,
                    store = frameworkStore,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }

        // 右下角视图切换 FAB：与 TasksScreen「新建任务」同款 56dp FloatingActionButton，位于底栏上方
        Box(
            Modifier
                .align(Alignment.BottomEnd)
                .padding(16.dp),
        ) {
            FloatingActionButton(
                onClick = { viewMenuOpen = true },
                modifier = Modifier.onGloballyPositioned { viewFabBounds = it.boundsInRoot() },
            ) {
                Icon(AppIcons.Checklist, contentDescription = "切换首页视图")
            }
        }

        if (viewMenuOpen) {
            HomeViewSwitchOverlay(
                origin = viewFabBounds,
                current = homeView ?: HomeView.WORKBENCH,
                onSelect = { selected -> scope.launch { frameworkStore.setView(selected) } },
                onDismiss = { viewMenuOpen = false },
                hiddenCheckinEnabled = appSettings?.hiddenCheckinEnabled == true,
            )
        }

        if (linking) {
            LinkGitHubDialog(
                origin = linkOrigin,
                onDismiss = { linking = false },
                onConfirm = { login ->
                    vm.linkGitHub(login)
                    linking = false
                },
            )
        }
    }

}

/** 首页跳打卡页携带的预置筛选（03 §1）。 */
enum class TaskFilterArg { Today, Future, Archived, Abandoned }

/** 云端仪表盘的统一卡片底座：大圆角 + 极轻阴影，随主题着色。 */
@Composable
private fun DashboardCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        shadowElevation = 1.dp,
    ) {
        Column(Modifier.padding(16.dp), content = content)
    }
}

/** Hero：问候 + 日期 + 今日进度。柔和渐变底，作为仪表盘视觉焦点。 */
@Composable
private fun DashboardHero(
    overview: StatsOverview,
    profile: GitHubProfile?,
    newVersion: String?,
    overdueCount: Int,
    onOpenOverdue: () -> Unit,
    onLinkGitHub: (Rect) -> Unit,
    onUnlinkGitHub: () -> Unit,
    onOpenTasks: () -> Unit,
    onOpenAbout: () -> Unit,
) {
    val doneToday = overview.todayCompleted
    val planned = doneToday + overview.plannedToday
    // 没有任务时视为"全部完成"（100%），而不是 0%：空的一天不该被判成失败。
    val ratePct = if (planned > 0) doneToday * 100 / planned else 100
    val hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
    val greeting = when {
        hour < 6 -> "夜深了喵，早点休息哦"
        hour < 12 -> "早上好"
        hour < 18 -> "下午好"
        else -> "晚上好"
    }
    val today = DateUtils.logicalTodayDate()
    // 年份 + 公历月日 + 周几 + 农历（节日优先，如「腊八」「春节」；平日常见「冬月廿四」「腊月初六」）
    val dateStr = LunarCalendar.homeDateLine(today)
    val motionOn = LocalMotionEnabled.current

    // 整数步进：animateIntAsState 逐格跳到目标值，看起来是 0→…→100 在涨
    val animatedPct by animateIntAsState(
        targetValue = ratePct,
        animationSpec = tween(durationMillis = if (motionOn) 800 else 0),
        label = "heroPct",
    )
    var pctBump by remember { mutableStateOf(false) }
    LaunchedEffect(ratePct) {
        if (ratePct > 0 && motionOn) {
            pctBump = true
            kotlinx.coroutines.delay(180)
            pctBump = false
        }
    }
    val pctScale by animateFloatAsState(
        targetValue = if (pctBump) 1.28f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessLow),
        label = "heroPctScale",
    )
    val grad = Brush.linearGradient(
        colors = listOf(
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.surfaceContainer,
        ),
    )

    Surface(
        onClick = onOpenTasks,
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier
            .fillMaxWidth()
            .semantics { contentDescription = "喵步同行工作台，$greeting，今天已完成 $doneToday 项，点击展开任务列表" },
    ) {
        Box(Modifier.background(grad)) {
            Column(Modifier.padding(20.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "喵步同行 · 今日工作台",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    // 关联/已登录 GitHub：补上右上角空白，也让留言板身份一眼可见
                    if (profile != null) ProfileChip(profile, onUnlinkGitHub) else LinkGitHubChip(onLinkGitHub)
                }
                Spacer(Modifier.height(6.dp))
                // 问候语 + 日期放在左侧同一个容器里（靠左），右侧是独立的提醒列；
                // 标签有无/多少都不影响左列位置，Row 高度由左列决定，不会被标签顶开。
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            if (profile != null) "$greeting，${profile.displayName}" else greeting,
                            style = MaterialTheme.typography.headlineSmall,
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            dateStr,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    // 右侧提醒列：逾期与 NEW 同款胶囊样式、彼此独立渲染（NEW 不显示时逾期照常显示）；
                    // 两者同在时纵向排列：逾期在上、NEW 在下，间距 8dp；右对齐使位置固定。
                    Column(
                        horizontalAlignment = Alignment.End,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (overdueCount > 0) {
                            OverdueBadge(overdueCount, onOpenOverdue)
                        }
                        if (newVersion != null) {
                            NewVersionBadge(newVersion, onOpenAbout)
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            if (planned > 0) "今天已完成 $doneToday / $planned 项" else "今天的任务栏还是空空的喵，要加点计划吗？",
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        Text(
                            if (planned > 0 && doneToday >= planned) "今天的任务全清啦！好耶，给自己放个假吧~"
                            else if (planned == 0) "今天还没有任务喵，加一件想做的吧"
                            else "挑一件最想完成的事，慢慢推进吧",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    // 百分比：整数跳动（0→100 一格一格走）+ 变化时放大回弹，别做太平滑
                    // 固定宽度区域：数字位数变化时不再挤压旁边文字，避免文字"抽搐"。
                    Text(
                        "$animatedPct%",
                        style = MaterialTheme.typography.displaySmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        textAlign = androidx.compose.ui.text.style.TextAlign.End,
                        modifier = Modifier
                            .width(104.dp)
                            .graphicsLayer {
                                scaleX = pctScale
                                scaleY = pctScale
                            },
                    )
                }
            }
        }
    }
}

/**
 * 主页卡片上的提醒胶囊统一容器：NEW 与逾期都用它，视觉完全一致
 * （圆角胶囊 + error/onError：深色主题为浅粉底深红字，不刺眼；浅色主题为红底白字）。
 * 每个提醒各自独立调用，不依赖另一个是否显示。
 *
 * 注意：这里刻意不用 `Surface(onClick=...)`——Material3 的点击版 Surface 会套一层 48dp 最小触控槽，
 * 两个胶囊叠放时视觉间距会被撑到约 28dp，与效果图不符；改用普通 Surface + Modifier.clickable，
 * 间距由外层 Column 的 spacedBy(8.dp) 精确控制。
 */
@Composable
private fun HeroReminderBadge(text: String, description: String, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    Surface(
        shape = shape,
        color = MaterialTheme.colorScheme.error,
        contentColor = MaterialTheme.colorScheme.onError,
        modifier = Modifier
            .clip(shape)
            .clickable(onClick = onClick)
            .semantics { contentDescription = description },
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun NewVersionBadge(version: String, onClick: () -> Unit) {
    HeroReminderBadge(
        text = "NEW v$version",
        description = "有新版本 $version，点击查看关于页",
        onClick = onClick,
    )
}

/** 主页逾期提醒：与 NEW 徽标同款胶囊样式，独立调用；点击跳任务页并滚到「逾期」分组。 */
@Composable
private fun OverdueBadge(count: Int, onClick: () -> Unit) {
    HeroReminderBadge(
        text = "逾期 $count 项",
        description = "有 $count 项逾期任务，点击查看逾期任务",
        onClick = onClick,
    )
}

@Composable
private fun LinkGitHubChip(onClick: (Rect) -> Unit) {
    var bounds by remember { mutableStateOf(Rect.Zero) }
    TextButton(
        onClick = { onClick(bounds) },
        modifier = Modifier.onGloballyPositioned { bounds = it.boundsInRoot() },
    ) {
        Icon(AppIcons.Message, contentDescription = null, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(4.dp))
        Text("关联 GitHub", style = MaterialTheme.typography.labelMedium, maxLines = 1)
    }
}

@Composable
private fun LinkGitHubDialog(
    origin: Rect = Rect.Zero,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var login by remember { mutableStateOf("") }
    com.infinite.progress.ui.component.ContainerTransformOverlay(
        origin = origin,
        onDismiss = onDismiss,
    ) { maxHeight, close ->
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = maxHeight)
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("关联 GitHub", style = MaterialTheme.typography.titleLarge)
            Text(
                "填好 GitHub 用户名，右上角就会亮出头像喵",
                style = MaterialTheme.typography.bodyMedium,
            )
            OutlinedTextField(
                value = login,
                onValueChange = { login = it },
                label = { Text("GitHub 用户名") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = close) { Text("取消") }
                Spacer(Modifier.width(8.dp))
                TextButton(enabled = login.isNotBlank(), onClick = { onConfirm(login) }) { Text("保存") }
            }
        }
    }
}

/**
 * 叠层热力图：打卡 / 练习 / 运动 三张热力图叠在一起（后两张只露出下沿），
 * 点上面的 chip 切换，切换时淡入 + 轻微横移。
 */
@Composable
private fun HeatmapStack(ui: HomeUiState, tab: Int, onTabChange: (Int) -> Unit) {
    val motion = LocalMotionEnabled.current
    val hmSettings by ServiceLocator.settingsRepository.settings
        .collectAsStateWithLifecycle(initialValue = ServiceLocator.settingsRepository.cached)
    val hiddenLogs by ServiceLocator.hiddenCheckinRepository.logs.collectAsStateWithLifecycle()
    // 主热力图隐藏打卡标记：仅在 hiddenCheckinEnabled && hiddenCheckinShowOnMainHeatmap 时绘制（隐藏语义一致）。
    val hs = hmSettings
    val hiddenMarkerOn = hs?.hiddenCheckinEnabled == true && hs.hiddenCheckinShowOnMainHeatmap
    val hiddenMarkerDates: Set<String> = if (hiddenMarkerOn) hiddenLogs.map { it.date }.toSet() else emptySet()
    val hiddenMarkerStyle = hs?.hiddenCheckinMarkerStyle ?: HiddenCheckinMarkerStyle.OUTLINE
    val checkinBaseColor = if (hs?.heatmapUseCustomColor == true) {
        parseHexColorOrNull(hs.heatmapCustomColorHex)
    } else null
    val hiddenMarkerColor = if (hs?.hiddenCheckinMarkerUseCustomColor == true) {
        parseHexColorOrNull(hs.hiddenCheckinMarkerCustomColorHex)
    } else null
    val tabs = listOf(
        Triple("打卡", ui.heatmap, "已完成" to "项"),
        Triple("练习", ui.practiceDays, "已练习" to "分钟"),
        Triple("运动", ui.workoutDays, "已练" to "组"),
    )

    Column(Modifier.fillMaxWidth()) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                "热力图",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.align(Alignment.CenterVertically),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                tabs.forEachIndexed { i, t ->
                    FilterChip(
                        selected = tab == i,
                        onClick = { onTabChange(i) },
                        label = { Text(t.first, maxLines = 1, softWrap = false) },
                    )
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
            AnimatedContent(
                targetState = tab,
                transitionSpec = {
                    // 「叠层」观感：新卡从下方顶上来，旧卡缩回层里，而不是左右平移
                    if (motion) {
                        (
                            fadeIn(tween(260)) +
                                scaleIn(tween(320), initialScale = 0.86f, transformOrigin = TransformOrigin(0.5f, 1f)) +
                                slideInVertically(tween(320)) { it / 8 }
                            ) togetherWith (
                            fadeOut(tween(160)) +
                                scaleOut(tween(240), targetScale = 0.94f, transformOrigin = TransformOrigin(0.5f, 1f))
                            )
                    } else {
                        fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                    }
                },
                label = "heatmapTab",
            ) { idx ->
                val t = tabs[idx]
                Column(Modifier.padding(16.dp)) {
                    HeatmapSection(
                        year = ui.heatmapYear,
                        days = t.second,
                        todayPrefix = t.third.first,
                        todayUnit = t.third.second,
                        markerDates = if (idx == 0) hiddenMarkerDates else emptySet(),
                        markerStyle = hiddenMarkerStyle,
                        showMarkerLegend = false,
                        customBaseColor = if (idx == 0) checkinBaseColor else null,
                        markerColorOverride = if (idx == 0) hiddenMarkerColor else null,
                    )
                }
            }
        }
        // 下面两张"叠片"，只露出边缘，暗示还有别的热力图
        Box(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .height(8.dp)
                .background(
                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    RoundedCornerShape(bottomStart = 16.dp, bottomEnd = 16.dp),
                ),
        )
        Box(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 48.dp)
                .height(8.dp)
                .background(
                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f),
                    RoundedCornerShape(bottomStart = 16.dp, bottomEnd = 16.dp),
                ),
        )
    }
}

@Composable
private fun ProfileChip(profile: GitHubProfile, onUnlink: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Box {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .clickable { menu = true }
                .padding(4.dp)
                .semantics(mergeDescendants = true) {
                    contentDescription = "已关联 GitHub：${profile.displayName}，点击可退出"
                },
        ) {
        // 头像加载失败（离线/限流）时退回用户名首字母，右上角不会空着
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                profile.login.take(1).uppercase(),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
            AsyncImage(
                model = profile.avatarUrl,
                contentDescription = null,
                onState = { state ->
                    if (state is coil3.compose.AsyncImagePainter.State.Error) {
                        android.util.Log.w("GHAvatar", "load failed: ${state.result.throwable.message}")
                    }
                },
                modifier = Modifier.fillMaxSize().clip(CircleShape),
            )
        }
        Spacer(Modifier.width(8.dp))
        Text(
            profile.displayName,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(
                text = { Text("退出 @${profile.login}") },
                leadingIcon = { Icon(AppIcons.Cancel, null) },
                onClick = { menu = false; onUnlink() },
            )
        }
        }
    }
}

private data class StatTile(
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
    val label: String,
    val value: String,
    val unit: String,
)

/**
 * 贴片卡片：打卡 / 练习 / 运动三组统计叠成一层，可左右切，
 * 与热力图共用同一个选中项（切这里，热力图跟着切，反之亦然）。
 */
@Composable
private fun StatStack(
    ui: HomeUiState,
    tab: Int,
    onTab: (Int) -> Unit,
    onRange: (com.infinite.progress.util.StatsRange, com.infinite.progress.util.DateSpan?) -> Unit,
) {
    val motionOn = LocalMotionEnabled.current
    val s = ui.rangeStats
    val titles = listOf("打卡", "练习", "运动")

    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("统计", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            Text(
                titles.getOrElse(tab) { "" },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            IconButton(onClick = { onTab((tab + 2) % 3) }, modifier = Modifier.size(36.dp)) {
                Icon(
                    AppIcons.ChevronRight,
                    contentDescription = "上一组统计",
                    modifier = Modifier.graphicsLayer { rotationZ = 180f },
                )
            }
            IconButton(onClick = { onTab((tab + 1) % 3) }, modifier = Modifier.size(36.dp)) {
                Icon(AppIcons.ChevronRight, contentDescription = "下一组统计")
            }
        }
        Spacer(Modifier.height(6.dp))
        RangeChips(selected = ui.range, onPick = onRange)
        Spacer(Modifier.height(10.dp))

        // 三张统计卡各自独立成卡、直接铺在页面上；每张卡下面各自叠 2 条薄片露出下沿，
        // 观感与上面的热力图一致，但不再套一层"超大矩形"。
        AnimatedContent(
            targetState = tab,
            transitionSpec = {
                if (motionOn) {
                    (fadeIn(tween(220)) + slideInVertically(tween(260)) { it / 10 }) togetherWith
                        (fadeOut(tween(120)) + slideOutVertically(tween(160)) { -it / 14 })
                } else {
                    fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                }
            },
            label = "statTiles",
        ) { currentTab ->
            val current = when (currentTab) {
                1 -> tilesPracticeOf(s)
                2 -> tilesWorkoutOf(s)
                else -> tilesCheckinOf(s)
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                current.forEach { t ->
                    StackedStatCard(t, Modifier.weight(1f))
                }
            }
        }
    }
}

/** 单张统计卡 + 卡下两层薄片（各自独立叠），替代原来整块共享的叠层。 */
@Composable
private fun StackedStatCard(tile: StatTile, modifier: Modifier = Modifier) {
    Column(modifier) {
        StatCard(
            icon = tile.icon,
            label = tile.label,
            value = tile.value,
            unit = tile.unit,
            modifier = Modifier.fillMaxWidth(),
        )
        Box(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp)
                .height(6.dp)
                .background(
                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    RoundedCornerShape(bottomStart = 16.dp, bottomEnd = 16.dp),
                ),
        )
        Box(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .height(6.dp)
                .background(
                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f),
                    RoundedCornerShape(bottomStart = 16.dp, bottomEnd = 16.dp),
                ),
        )
    }
}

private fun tilesCheckinOf(s: com.infinite.progress.data.model.RangeStats) = listOf(
    StatTile(AppIcons.Bolt, "打卡天数", "${s.checkin.days}", "天"),
    StatTile(AppIcons.CheckCircle, "最长连续", "${s.checkin.longestStreak}", "天"),
    StatTile(AppIcons.Check, "打卡次数", "${s.checkin.count}", "次"),
)

private fun tilesPracticeOf(s: com.infinite.progress.data.model.RangeStats) = listOf(
    StatTile(AppIcons.Bolt, "练习天数", "${s.practice.days}", "天"),
    StatTile(AppIcons.CheckCircle, "练习时长", "${s.practice.total / 60}", "分"),
    StatTile(AppIcons.Check, "练习次数", "${s.practice.count}", "次"),
)

private fun tilesWorkoutOf(s: com.infinite.progress.data.model.RangeStats) = listOf(
    StatTile(AppIcons.Bolt, "训练天数", "${s.workout.days}", "天"),
    StatTile(AppIcons.CheckCircle, "训练组数", "${s.workout.count}", "组"),
    StatTile(AppIcons.Check, "训练次数", "${s.workout.total}", "次"),
)

@Composable
private fun StatCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    value: String,
    unit: String,
    modifier: Modifier = Modifier,
) {
    val desc = "$label $value $unit"
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        shadowElevation = 1.dp,
        modifier = modifier.semantics(mergeDescendants = true) { contentDescription = desc },
    ) {
        Column(Modifier.padding(14.dp)) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
            Spacer(Modifier.height(10.dp))
            Text(value, style = MaterialTheme.typography.headlineSmall)
            Text(
                "$label（$unit）",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun TodayTasksSection(
    tasks: List<Task>,
    onCheckIn: (String) -> Unit,
    onQuickAdd: (Rect) -> Unit,
    onOpenTask: (String, Rect) -> Unit,
    waterfall: Boolean = false,
    onSeeAll: () -> Unit,
) {
    var quickAddBounds by remember { mutableStateOf(Rect.Zero) }
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text(
                "今日待办（${tasks.size}）",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.weight(1f),
            )
            IconButton(
                onClick = { onQuickAdd(quickAddBounds) },
                modifier = Modifier.size(40.dp).onGloballyPositioned { quickAddBounds = it.boundsInRoot() },
            ) {
                Icon(AppIcons.Edit, contentDescription = "文本添加任务")
            }
            TextButton(onClick = onSeeAll) { Text("全部") }
        }
        // 最后一单完成时：先把空状态渲染在它下面，等动画播完再移除，避免列表高度“抽一下”
        val animating = remember { mutableStateListOf<String>() }
        // 任务离开列表（完成/删除）后清掉动画标记，避免未完成回来时误判
        LaunchedEffect(tasks.map { it.id }) {
            animating.retainAll(tasks.map { it.id }.toSet())
        }
        Column(Modifier.animateContentSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (waterfall && tasks.isNotEmpty()) {
                TaskWaterfallGrid(
                    tasks = tasks,
                    onPrimaryAction = { onCheckIn(it.id) },
                    onOpenTask = onOpenTask,
                    onAnimStart = { id -> if (!animating.contains(id)) animating.add(id) },
                )
            } else {
                tasks.forEach { task ->
                    key(task.id) {
                        TodayTaskRow(
                            task = task,
                            onAnimStart = { if (!animating.contains(task.id)) animating.add(task.id) },
                            onCheckIn = { onCheckIn(task.id) },
                            onOpenTask = onOpenTask,
                        )
                    }
                }
            }
            if (tasks.isEmpty() || tasks.all { animating.contains(it.id) }) {
                EmptyHint("今天还没任务喵，去「打卡待办」加一个吧")
            }
        }
    }
}

@Composable
private fun TodayTaskRow(task: Task, onAnimStart: () -> Unit = {}, onCheckIn: () -> Unit, onOpenTask: (String, Rect) -> Unit) {
    var bounds by remember { mutableStateOf(Rect.Zero) }
    val fx = LocalCompleteFx.current
    CompletionEffectBox(
        effect = fx.effect,
        soundEnabled = fx.soundEnabled,
        onFinished = onCheckIn,
        onAnimStart = onAnimStart,
    ) { trigger ->
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .onGloballyPositioned { bounds = it.boundsInRoot() }
                    .clickable { onOpenTask(task.id, bounds) }
                    .padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 8.dp)
                    .semantics(mergeDescendants = true) { contentDescription = buildTaskSemantics(task) },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PriorityDot(task.priority)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (task.daily) {
                            DailyBadge()
                            Spacer(Modifier.width(6.dp))
                        }
                        Text(
                            task.title,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(
                        task.planDate,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                FilledTonalIconButton(onClick = trigger, modifier = Modifier.size(48.dp)) {
                    Icon(
                        AppIcons.CheckCircle,
                        contentDescription = "完成任务：${task.title}",
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
    }
}

/** 今日已完成：点一下即可改回未完成（防误触）。 */
@Composable
private fun DoneTasksSection(
    done: List<Task>,
    onUndo: (String) -> Unit,
    onOpenTask: (String, Rect) -> Unit = { _, _ -> },
    waterfall: Boolean = false,
) {
    if (done.isEmpty()) return
    SectionScaffold(title = "今日已完成", count = done.size) {
        if (waterfall) {
            TaskWaterfallGrid(
                tasks = done,
                onPrimaryAction = { onUndo(it.id) },
                onOpenTask = onOpenTask,
                isCompletedStyle = true,
            )
        } else {
        Column(Modifier.animateContentSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            done.forEach { task ->
                key(task.id) {
                    Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                ) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, top = 10.dp, bottom = 10.dp, end = 8.dp)
                            .semantics(mergeDescendants = true) {
                                contentDescription = "已完成：${task.title}，点击撤销完成"
                            },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            AppIcons.CheckCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(Modifier.width(12.dp))
                        Text(
                            task.title,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { onUndo(task.id) }) { Text("撤销") }
                    }
                }
                }
            }
        }
        }
    }
}

@Composable
private fun ArchiveSection(archived: List<Task>, onExpandAll: () -> Unit) {
    CollapsibleSection(
        title = "归档",
        subtitle = "归档任务不在今日待办里，这里可以翻看喵",
        initiallyExpanded = false,
    ) {
        if (archived.isEmpty()) {
            EmptyHint("还没有归档任务喵")
        } else {
            archived.forEach { t ->
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(t.title, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(t.planDate, style = MaterialTheme.typography.bodySmall)
                }
            }
            TextButton(onClick = onExpandAll, modifier = Modifier.fillMaxWidth()) {
                Text("查看全部归档")
            }
        }
    }
}

@Composable
private fun AbandonedSection(abandoned: List<Task>, onRestore: (String) -> Unit) {
    if (abandoned.isEmpty()) return
    DashboardCard {
        CollapsibleSection(title = "已放弃", subtitle = "可恢复到今日待办喵", initiallyExpanded = false) {
            abandoned.forEach { t ->
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(t.title, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    TextButton(onClick = { onRestore(t.id) }) { Text("恢复") }
                }
            }
        }
    }
}
