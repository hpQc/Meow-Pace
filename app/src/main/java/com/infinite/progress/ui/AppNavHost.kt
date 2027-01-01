package com.infinite.progress.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import com.infinite.progress.BuildConfig
import com.infinite.progress.ui.component.ScrollToTopBus
import com.infinite.progress.ui.component.TaskDetailOverlayBus
import com.infinite.progress.ui.icons.AppIcons
import com.infinite.progress.ui.nav.FloatingCapsuleBar
import com.infinite.progress.ui.nav.LocalScrollPreview
import com.infinite.progress.ui.nav.LocalWindowWidthClass
import com.infinite.progress.ui.nav.NavItem
import com.infinite.progress.ui.nav.Routes
import com.infinite.progress.ui.nav.WidthClass
import com.infinite.progress.ui.screen.about.AboutScreen
import com.infinite.progress.ui.screen.achievements.AchievementsScreen
import com.infinite.progress.ui.screen.agent.AgentPluginMarketScreen
import com.infinite.progress.ui.screen.agent.AgentPluginPanelScreen
import com.infinite.progress.ui.screen.cat.CatReminderScreen
import com.infinite.progress.ui.screen.data.DataScreen
import com.infinite.progress.ui.screen.diary.DiaryScreen
import com.infinite.progress.ui.screen.giscus.GiscusScreen
import com.infinite.progress.ui.screen.home.HomeScreen
import com.infinite.progress.ui.screen.more.MoreScreen
import com.infinite.progress.ui.screen.omikuji.OmikujiScreen
import com.infinite.progress.ui.screen.pomodoro.PomodoroScreen
import com.infinite.progress.ui.screen.practice.PracticeScreen
import com.infinite.progress.ui.screen.settings.SettingsScreen
import com.infinite.progress.ui.screen.tasks.TasksOverdueJumpRequest
import com.infinite.progress.ui.screen.tasks.TasksScreen
import com.infinite.progress.ui.theme.LocalMotionEnabled
import com.infinite.progress.util.PomodoroOpenRequest
import com.infinite.progress.util.EveningBriefOpenRequest
import kotlinx.coroutines.delay

private fun navItemOf(route: String?): NavItem? =
    NavItem.entries.firstOrNull { it.route == route }

/** 当前所在的最近一级主 Tab（当前就是主 Tab 时返回它自己）。 */
private fun NavHostController.mainTabRoute(fallback: String? = null): String? {
    val cur = currentBackStackEntry?.destination?.route
    if (cur != null && navItemOf(cur) != null) return cur
    val prev = previousBackStackEntry?.destination?.route
    if (prev != null && navItemOf(prev) != null) return prev
    return fallback
}

/**
 * 连击/并发点击去抖闸门。
 *
 * 返回手势提交、整页推入动画都有一小段「逻辑上已经返回 / 视觉上还在过渡」的窗口，
 * 这段时间里如果又点了二级页入口或底栏，NavController 会按顺序执行两次导航
 * → 新页面被上一次的 pop 吞掉，表现就是「点设置打不开、卡在更多页」。
 * 这里按动作类型各自留一个最小间隔，只放行第一个动作。
 */
private class NavGate {
    private var lastOpenAt = 0L
    private var lastOpenRoute: String? = null
    private var lastTabAt = 0L
    private var lastPopAt = 0L

    private fun now(): Long = android.os.SystemClock.uptimeMillis()

    /**
     * 打开二级页：仅对「同一路由」在 250ms 内的连击去抖；
     * 从设置返回后立刻点数据页等不同页面，直接放行，不卡手。
     */
    fun canOpen(target: String): Boolean {
        val n = now()
        if (target == lastOpenRoute && n - lastOpenAt < 250L) return false
        lastOpenAt = n
        lastOpenRoute = target
        return true
    }

    /** 切主 Tab：200ms 内只放行一次；正在推入二级页时（200ms）忽略。 */
    fun canSwitchTab(): Boolean {
        val n = now()
        if (n - lastTabAt < 200L || n - lastOpenAt < 200L) return false
        lastTabAt = n
        return true
    }

    /** 返回：200ms 内只放行一次，避免连点返回把两级页面一起 pop 掉。 */
    fun canPop(): Boolean {
        val n = now()
        if (n - lastPopAt < 200L) return false
        lastPopAt = n
        return true
    }
}

/**
 * 一级 Tab 切换不压返回栈（02 §1）。
 *
 * 关键：切 Tab 前先把「二级页」合上。否则 `popUpTo(saveState = true)` 会把二级页
 * 一起存进该 Tab 的保存状态，下次 `restoreState = true` 切回来时又被恢复出来
 * ——表现就是「回到更多页还要连按好几次返回」。
 */
fun NavHostController.switchTab(route: String, mainRoute: String? = null) {
    val cur = currentBackStackEntry?.destination?.route
    val main = mainRoute ?: mainTabRoute()
    if (cur != null && navItemOf(cur) == null && main != null) {
        popBackStack(main, inclusive = false)
    }
    navigate(route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

/**
 * 打开二级页（设置 / 猫猫提醒 / 番茄钟 …），全 App 统一走这里：
 * 1) 二级页**永远只有一层**——先把当前主 Tab 之上的二级页全部出栈（不保存状态），再压入目标页；
 * 2) `launchSingleTop`：同一路由重复点击不会再压一份；
 * 3) `restoreState = false`：二级页不恢复旧状态，避免叠出一串历史页面。
 */
fun NavHostController.openSecondary(route: String, mainRoute: String? = null) {
    if (currentBackStackEntry?.destination?.route == route) return
    val main = mainRoute ?: mainTabRoute()
    navigate(route) {
        if (main != null) {
            popUpTo(main) {
                inclusive = false
                saveState = false
            }
        }
        launchSingleTop = true
        restoreState = false
    }
}

/**
 * 导航宿主：**全局唯一底栏（浮层，不占布局）+ 预测返回双层过渡（自绘 A1 + 进度驱动）**。
 *
 * - 底栏是浮在主内容底部的一层，**不参与 Scaffold 布局**，所以二级页没有底栏留白（内容不再被挡）。
 * - 二级页返回主 Tab：系统返回进度同时位移 A2（当前二级页向右滑出）与 A1（上一级主 Tab 从左侧滑入），
 *   底栏复用 A1 的位移一起滑入。
 * - 提交时先保持 进度=1 再 pop（视觉已经在"已返回"的样子），落回主 Tab 后才清过渡态，避免松手瞬间闪回二级页。
 */
@Composable
fun AppNavHost(nav: NavHostController) {
    val motion = LocalMotionEnabled.current
    val secMs = if (motion) 240 else 0
    val backStack by nav.currentBackStackEntryAsState()
    val route = backStack?.destination?.route
    val tabRoute = navItemOf(route)

    // 所有导航动作共用一个去抖闸门（见 NavGate）。
    val gate = remember { NavGate() }

    // 从阶段结束通知点进来：直接落到番茄钟页（不影响返回栈，返回回主 Tab）
    val wantPomodoro by PomodoroOpenRequest.pending.collectAsStateWithLifecycle()
    LaunchedEffect(wantPomodoro) {
        if (wantPomodoro) {
            PomodoroOpenRequest.consume()
            nav.openSecondary(Routes.POMODORO, nav.mainTabRoute())
        }
    }

    // 从晚间任务提醒通知点进来：直接切到「打卡与待办」任务页查看。
    val wantTasksByEvening by EveningBriefOpenRequest.pending.collectAsStateWithLifecycle()
    LaunchedEffect(wantTasksByEvening) {
        if (wantTasksByEvening) {
            EveningBriefOpenRequest.consume()
            nav.switchTab(Routes.TASKS)
        }
    }

    var pbActive by remember { mutableStateOf(false) }
    var pbProgress by remember { mutableFloatStateOf(0f) }
    var pbRoute by remember { mutableStateOf<String?>(null) }
    var pbEntry by remember { mutableStateOf<NavBackStackEntry?>(null) }
    // 手势开始时的「被返回的那个二级页」，提交 pop 时用它核对栈顶，防止误 pop 掉新打开的页面。
    var pbFromEntry by remember { mutableStateOf<NavBackStackEntry?>(null) }
    var widthPx by remember { mutableFloatStateOf(0f) }
    // 预置一个近似底栏高度（约 100dp），避免首帧测量到 0 时主内容不留白、把底栏整个盖住；
    // 底栏真实高度测量出来后（onSizeChanged）会覆盖它。
    val density = LocalDensity.current
    var barHeightPx by remember { mutableFloatStateOf(with(density) { 100.dp.toPx() }) }
    var pendingPop by remember { mutableStateOf(false) }
    var pendingCancel by remember { mutableStateOf(false) }

    // 最近所在的主 Tab：进入二级页、底栏做收缩退场的那一小段里，用它保持正确的选中项。
    var lastMainTab by remember { mutableStateOf(NavItem.HOME) }

    // 双击「当前选中 Tab」→ 通知当前页平滑回顶。两次点击间隔 ≤350ms 才算双击。
    var lastReselectItem by remember { mutableStateOf<NavItem?>(null) }
    var lastReselectAt by remember { mutableLongStateOf(0L) }
    val onReselect: (NavItem) -> Unit = { item ->
        val now = android.os.SystemClock.uptimeMillis()
        if (item == lastReselectItem && now - lastReselectAt <= 350L) {
            ScrollToTopBus.trigger()
            lastReselectItem = null
        } else {
            lastReselectItem = item
            lastReselectAt = now
        }
    }

    /** 立刻清掉预测返回的一切过渡态（手势/提交/回弹）。用于「过渡中又发生了别的导航」。 */
    fun clearPreview() {
        pbActive = false
        pbProgress = 0f
        pbEntry = null
        pbRoute = null
        pbFromEntry = null
        pendingPop = false
        pendingCancel = false
    }

    /** 打开二级页（唯一的入口）：手势正在二级页上滑动时忽略；已落回主 Tab 的收尾帧允许直接打断并打开。 */
    val openSecondaryAction: (String) -> Unit = { target ->
        val midGestureOnSecondary = pbActive && tabRoute == null
        if (!midGestureOnSecondary && !pendingPop && gate.canOpen(target)) {
            if (pbActive || pendingCancel) clearPreview()
            nav.openSecondary(target)
        }
    }

    /**
     * 切主 Tab（底栏 / 首页跳转）。
     *
     * 预测返回手势进行中（pbActive）直接忽略底栏点击：此刻系统正在接管返回手势，
     * 换页会让松手时的 pop 落到新页面上（栈错乱）。松手提交后的收尾窗口
     * （pendingPop / pendingCancel）里则允许切换，先清过渡态再切，避免和 pop 抢栈。
     */
    val openTab: (String) -> Unit = { target ->
        if (!pbActive) {
            if (pendingPop || pendingCancel) clearPreview()
            if (gate.canSwitchTab()) nav.switchTab(target)
        }
    }

    /** 二级页返回（顶栏返回键 / 普通返回键）：连点只响应一次。 */
    val popOnce: () -> Unit = {
        if (!pbActive && !pendingPop && gate.canPop()) {
            nav.popBackStack()
        }
    }

    // 用 AndroidX 的预测返回回调（OnBackPressedCallback 的 handleOnBackStarted/Progressed/Cancelled/Pressed），
    // 而不是裸的 OnBackAnimationCallback——后者松手时系统会先露出原二级页再切目标页（闪帧）。
    // 仅当上一级是主 Tab 时接管自定义双层预览；二级页跳二级页交还给 NavHost 处理，避免吞手势又不预览。
    val backDispatcherOwner = androidx.activity.compose.LocalOnBackPressedDispatcherOwner.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val prevIsMainTab = backStack != null && nav.previousBackStackEntry?.let { navItemOf(it.destination.route) != null } == true
    DisposableEffect(route, tabRoute, prevIsMainTab, backDispatcherOwner) {
        if (backDispatcherOwner != null && tabRoute == null && prevIsMainTab) {
            val cb = object : androidx.activity.OnBackPressedCallback(true) {
                override fun handleOnBackStarted(backEvent: androidx.activity.BackEventCompat) {
                    // 上一次提交（pop）还没落地时不再开第二次手势，避免两个 pop 抢同一个栈顶。
                    if (pendingPop) return
                    val prev = nav.previousBackStackEntry
                    if (prev != null && navItemOf(prev.destination.route) != null) {
                        pendingPop = false
                        pendingCancel = false
                        pbEntry = prev
                        pbRoute = prev.destination.route
                        pbFromEntry = nav.currentBackStackEntry
                        pbProgress = 0f
                        pbActive = true
                    }
                }

                override fun handleOnBackProgressed(backEvent: androidx.activity.BackEventCompat) {
                    if (pbActive && !pendingPop) pbProgress = backEvent.progress.coerceIn(0f, 1f)
                }

                override fun handleOnBackCancelled() {
                    // 先不立刻撤，延迟极短；若紧接着是"提交"(handleOnBackPressed) 会清掉，避免闪回二级页
                    pendingCancel = true
                }

                override fun handleOnBackPressed() {
                    pendingCancel = false
                    if (pbActive) {
                        // 预测手势松手：先按最短时长把进度补到 1（避免"快速返回像没动画"），再真正 pop
                        pendingPop = true
                    } else if (navItemOf(nav.currentBackStackEntry?.destination?.route) == null && gate.canPop()) {
                        // 没有手势的普通返回（如系统返回键）：交给 NavHost 的 pop 过渡（整页推回）。
                        // 若此刻栈顶已经不是二级页（比如手势期间点了别的入口），就不要再 pop，否则会误伤新页面。
                        nav.popBackStack()
                    }
                }
            }
            backDispatcherOwner.onBackPressedDispatcher.addCallback(lifecycleOwner, cb)
            onDispose {
                cb.remove()
            }
        } else {
            onDispose { }
        }
    }

    // 提交：先把进度用最短时长补到 1（快速松手也会有个收尾动画，不会像瞬间跳），
    // 再等目标页渲染一帧后真正 pop。
    LaunchedEffect(pendingPop) {
        if (!pendingPop) return@LaunchedEffect
        val fromId = pbFromEntry?.id
        animate(
            initialValue = pbProgress,
            targetValue = 1f,
            animationSpec = tween(
                durationMillis = if (motion) 200 else 100,
                easing = FastOutSlowInEasing,
            ),
        ) { value, _ -> pbProgress = value }
        // 动画期间若已被取消/又导航走了，不再 pop，避免"开了又没了/卡住"
        if (!pbActive) {
            pendingPop = false
            return@LaunchedEffect
        }
        withFrameNanos { }
        // 只在「栈顶还是被返回的那一页」时才 pop：
        // 否则（松手瞬间又点了别的入口/切了 Tab）会把刚压进来的页面 pop 掉 —— 正是
        // 「设置返回到一半又点设置，结果卡在更多页打不开」的根因。
        val top = nav.currentBackStackEntry
        if (pbActive && top != null && (fromId == null || top.id == fromId)) {
            nav.popBackStack()
        }
        pendingPop = false
    }

    // 取消：延迟极短再平滑回弹到 0 并彻底清掉预览态（包括 pbRoute/pbEntry，避免底栏选中项残留）。
    LaunchedEffect(pendingCancel) {
        if (pendingCancel) {
            delay(40)
            if (!pendingCancel) return@LaunchedEffect
            animate(
                initialValue = pbProgress,
                targetValue = 0f,
                animationSpec = tween(
                    durationMillis = if (motion) 160 else 80,
                    easing = FastOutSlowInEasing,
                ),
            ) { value, _ -> pbProgress = value }
            if (pendingCancel) {
                pbActive = false
                pbProgress = 0f
                pbEntry = null
                pbRoute = null
                pbFromEntry = null
                pendingCancel = false
            }
        }
    }

    // 落回主 Tab 后，A1 预览先整页盖住用满一小段（~200ms）再撤，确保 NavHost 已组合好目标页，绝不露出二级页。
    // 若手势态还没结束就又导航到了别的页面（快速反复进出），立刻清空预览态，避免卡死/二级页开了又没了。
    LaunchedEffect(route) {
        if (!pbActive) {
            pbEntry = null
            pbRoute = null
            pbFromEntry = null
            return@LaunchedEffect
        }
        if (navItemOf(route) != null) {
            withFrameNanos { }
            pbActive = false; pbProgress = 0f; pbEntry = null; pbRoute = null; pbFromEntry = null; pendingPop = false
        } else {
            pbActive = false; pbProgress = 0f; pbEntry = null; pbRoute = null; pbFromEntry = null
            pendingPop = false; pendingCancel = false
        }
    }

    // 记住最近所在的主 Tab（二级页期间底栏短暂停留时用它做选中项）
    LaunchedEffect(tabRoute) {
        if (tabRoute != null) lastMainTab = tabRoute
    }

    val a1 = if (pbActive) -widthPx * (1f - pbProgress) else 0f
    val a2 = if (pbActive) widthPx * pbProgress else 0f
    val onMainTab = tabRoute != null
    // 宽屏 NavigationRail 仅在主 Tab 显示，避免预测返回中途突然插入 Rail 抢占宽度导致 widthPx 跳变
    val barVisible = onMainTab
    val barSelected = navItemOf(pbRoute) ?: tabRoute ?: lastMainTab
    val barHeightDp = with(LocalDensity.current) { barHeightPx.toDp() }
    // 进入二级页时底栏跟着主页面一起向左推走（0→1 屏），返回时一起滑回；预测返回时由预览底栏接管，
    // 真实底栏用 alpha 隐藏（见下方 graphicsLayer）。
    val barShiftTarget = if (tabRoute == null) -1f else 0f
    // 用 Animatable 以便预测返回提交时能 snapTo 归位（不用补滑），避免"返回完成"抖一下
    val barShift = remember { androidx.compose.animation.core.Animatable(barShiftTarget) }
    LaunchedEffect(tabRoute, pbActive) {
        val target = if (tabRoute == null) -1f else 0f
        if (pbActive) barShift.snapTo(target) else barShift.animateTo(target, tween(secMs))
    }

    if (LocalWindowWidthClass.current == WidthClass.Compact) {
        Box(Modifier.fillMaxSize()) {
            // 底栏画在内容「下面」：二级页滑入时会直接盖住它；主 Tab 靠底部留白露出底栏。
            // 关键：底栏始终组合、不做高度/显隐动画，预测返回时只用 alpha 隐藏真实底栏（预览底栏代替），
            // 松手后同一帧 alpha=1 接上，避免任何「重新长出/补阴影」的割裂或闪帧。
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .graphicsLayer {
                        alpha = if (pbActive) 0f else 1f
                        translationX = barShift.value * widthPx
                    }
                    .onSizeChanged { if (it.height > 0) barHeightPx = it.height.toFloat() },
            ) {
                FloatingCapsuleBar(
                    selected = barSelected,
                    onSelect = { openTab(it.route) },
                    onAdd = { openSecondaryAction(Routes.GISCUS) },
                    motionEnabled = motion,
                    onReselect = onReselect,
                )
            }
            // 预测返回的镜像底栏（二级页返回主 Tab 的手势预览）：瞬时渲染、只按进度水平滑动，
            // 不做高度动画——这样"往回滑一半又取消"时不会出现底栏闪一下再消失。
            if (pbActive) {
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .graphicsLayer { translationX = a1 }
                        .onSizeChanged { if (it.height > 0) barHeightPx = it.height.toFloat() },
                ) {
                    FloatingCapsuleBar(
                        selected = lastMainTab,
                        onSelect = { openTab(it.route) },
                        onAdd = { openSecondaryAction(Routes.GISCUS) },
                        motionEnabled = motion,
                        onReselect = onReselect,
                    )
                }
            }
            // 内容在上层：二级页铺满整屏，把底栏盖住；主 Tab 由各自内容底部留白露出底栏。
            Box(Modifier.fillMaxSize().statusBarsPadding().onSizeChanged { widthPx = it.width.toFloat() }) {
                // A2：当前页（先画，垫底）
                Box(Modifier.fillMaxSize().graphicsLayer { translationX = a2 }) {
                    AppNavGraph(
                        nav = nav,
                        motion = motion,
                        instantPop = pbActive,
                        barHeight = barHeightDp,
                        onOpenSecondary = openSecondaryAction,
                        onOpenTab = openTab,
                        onBack = popOnce,
                    )
                }
                // A1：上一级主 Tab（后画、盖在上层；提交后靠它整页遮住下方，直到 NavHost 组合出目标页再撤）
                val a1Route = pbRoute
                val a1Entry = pbEntry
                if (pbActive && a1Route != null && a1Entry != null) {
                    Box(Modifier.fillMaxSize().graphicsLayer { translationX = a1 }.padding(bottom = barHeightDp)) {
                        CompositionLocalProvider(
                            LocalViewModelStoreOwner provides a1Entry,
                            LocalLifecycleOwner provides a1Entry,
                            LocalScrollPreview provides true,
                        ) { TabContent(a1Route) }
                    }
                }
            }
        }
    } else {
        Row(Modifier.fillMaxSize()) {
            if (barVisible) {
                NavigationRail(
                    header = {
                        FilledIconButton(
                            onClick = { openSecondaryAction(Routes.GISCUS) },
                            modifier = Modifier.padding(bottom = 12.dp),
                        ) { Icon(AppIcons.Message, contentDescription = "GitHub 留言板") }
                    },
                ) {
                    Spacer(Modifier.weight(1f))
                    NavItem.entries.forEach { item ->
                        val sel = item == barSelected
                        NavigationRailItem(
                            selected = sel,
                            onClick = { if (item == barSelected) onReselect(item) else openTab(item.route) },
                            icon = {
                                Icon(
                                    item.icon,
                                    contentDescription = item.label,
                                    tint = if (sel) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            },
                            label = { Text(item.label) },
                            alwaysShowLabel = false,
                        )
                    }
                    Spacer(Modifier.weight(1f))
                }
            }
            Box(Modifier.weight(1f).statusBarsPadding().onSizeChanged { widthPx = it.width.toFloat() }) {
                Box(Modifier.fillMaxSize().graphicsLayer { translationX = a2 }) {
                    AppNavGraph(
                        nav = nav,
                        motion = motion,
                        instantPop = pbActive,
                        barHeight = 0.dp,
                        onOpenSecondary = openSecondaryAction,
                        onOpenTab = openTab,
                        onBack = popOnce,
                    )
                }
                val a1Route = pbRoute
                val a1Entry = pbEntry
                if (pbActive && a1Route != null && a1Entry != null) {
                    Box(Modifier.fillMaxSize().graphicsLayer { translationX = a1 }) {
                        CompositionLocalProvider(
                            LocalViewModelStoreOwner provides a1Entry,
                            LocalLifecycleOwner provides a1Entry,
                            LocalScrollPreview provides true,
                        ) { TabContent(a1Route) }
                    }
                }
            }
        }
    }
}

/**
 * 主 Tab 的内容（仅用于预测返回的 A1 预览）。
 *
 * 注意：这里**不接任何导航回调**——预览层只是「上一页的截图」，它能盖在内容上层 200ms，
 * 若还带着真实的 onOpen 回调，用户松手瞬间点到它就会真的压一层新页面，
 * 随后被上一次的 pop 吃掉，表现正是「点设置打不开、卡在更多页」。
 */
@Composable
private fun TabContent(route: String) {
    when (route) {
        Routes.HOME -> HomeScreen(onOpenTasks = {}, onOpenAbout = {})
        Routes.TASKS -> TasksScreen()
        Routes.FEATURE3 -> PracticeScreen()
        Routes.MORE -> MoreScreen(onOpen = {})
    }
}

@Composable
private fun AppNavGraph(
    nav: NavHostController,
    motion: Boolean,
    instantPop: Boolean,
    barHeight: Dp,
    onOpenSecondary: (String) -> Unit,
    onOpenTab: (String) -> Unit,
    onBack: () -> Unit,
) {
    // 二级页与主页面「整页推入」：两页各移动一屏，中途屏幕正好一半 A、一半 B。
    // 进入与返回用同一时长，保证观感一致、不闪。
    val secMs = if (motion) 240 else 0
    NavHost(
        navController = nav,
        startDestination = Routes.HOME,
        // 一级 Tab 之间保持轻缩放淡入；进入二级页改为「整页推入」：A 向左滑出，B 从右侧滑入。
        enterTransition = {
            val targetSecondary = navItemOf(targetState.destination.route) == null
            if (targetSecondary) {
                slideInHorizontally(tween(secMs)) { it }
            } else {
                if (motion) fadeIn(tween(180)) + scaleIn(tween(220), initialScale = 0.97f) else fadeIn(tween(0))
            }
        },
        exitTransition = {
            val targetSecondary = navItemOf(targetState.destination.route) == null
            if (targetSecondary) {
                // 主页面整页向左滑出，形成「A 退、B 进」的推入；中途一人一半
                slideOutHorizontally(tween(secMs)) { -it }
            } else if (motion) {
                fadeOut(tween(110))
            } else {
                fadeOut(tween(0))
            }
        },
        // 返回：从二级页回主 Tab 用「整页推入」反向；主 Tab 之间（如 更多→首页，会 pop 回起始页）用和进入一致的轻缩放淡入。
        // 预测返回提交(instantPop)由手势驱动，仍用 0，避免与自绘双层叠加。
        popEnterTransition = {
            val fromSecondary = navItemOf(initialState.destination.route) == null
            if (instantPop) fadeIn(tween(0))
            else if (fromSecondary) slideInHorizontally(tween(secMs)) { -it }
            else if (motion) fadeIn(tween(180)) + scaleIn(tween(220), initialScale = 0.97f)
            else fadeIn(tween(0))
        },
        popExitTransition = {
            val fromSecondary = navItemOf(initialState.destination.route) == null
            if (instantPop) fadeOut(tween(0))
            else if (fromSecondary) slideOutHorizontally(tween(secMs)) { it }
            else if (motion) fadeOut(tween(110))
            else fadeOut(tween(0))
        },
    ) {
        // 主 Tab 内容底部留出底栏高度（底栏浮在这块留白里）；二级页不加留白、铺满整屏，滑入时直接盖住底栏。
        composable(Routes.HOME) {
            Box(Modifier.fillMaxSize().padding(bottom = barHeight)) {
                HomeScreen(
                    onOpenTasks = { onOpenTab(Routes.TASKS) },
                    onOpenAbout = { onOpenSecondary(Routes.ABOUT) },
                    onOpenTask = { id, rect -> TaskDetailOverlayBus.open(id, rect) },
                    onOpenOverdue = {
                        // 先登记「滚到逾期」请求再切 Tab：任务页组合后会消费它并滚到「逾期」分组。
                        TasksOverdueJumpRequest.request()
                        onOpenTab(Routes.TASKS)
                    },
                )
            }
        }
        composable(Routes.TASKS) {
            Box(Modifier.fillMaxSize().padding(bottom = barHeight)) {
                TasksScreen(onOpenTask = { id, rect -> TaskDetailOverlayBus.open(id, rect) })
            }
        }
        composable(Routes.FEATURE3) {
            Box(Modifier.fillMaxSize().padding(bottom = barHeight)) { PracticeScreen() }
        }
        composable(Routes.MORE) {
            Box(Modifier.fillMaxSize().padding(bottom = barHeight)) { MoreScreen(onOpen = onOpenSecondary) }
        }
        composable(Routes.SETTINGS) {
            SettingsScreen(
                onBack = onBack,
                onOpenAchievements = { onOpenSecondary(Routes.ACHIEVEMENTS) },
            )
        }
        composable(Routes.GISCUS) { GiscusScreen(onBack = onBack) }
        composable(Routes.ABOUT) { AboutScreen(versionName = BuildConfig.VERSION_NAME, onBack = onBack) }
        composable(Routes.DATA) { DataScreen(onBack = onBack) }
        composable(Routes.OMIKUJI) { OmikujiScreen(onBack = onBack) }
        composable(Routes.DIARY) { DiaryScreen(onBack = onBack) }
        composable(Routes.POMODORO) {
            PomodoroScreen(onBack = onBack)
        }
        composable(Routes.CAT_REMIND) {
            CatReminderScreen(
                onBack = onBack,
                onOpenSettings = { onOpenSecondary(Routes.SETTINGS) },
            )
        }
        composable(Routes.AGENT_PLUGINS) {
            AgentPluginMarketScreen(
                onBack = onBack,
                onOpenPanel = { onOpenSecondary(Routes.AGENT_PLUGIN_PANEL) },
            )
        }
        composable(Routes.AGENT_PLUGIN_PANEL) {
            AgentPluginPanelScreen(onBack = onBack)
        }
        composable(Routes.ACHIEVEMENTS) {
            val settings by com.infinite.progress.di.ServiceLocator.settingsRepository.settings
                .collectAsStateWithLifecycle(initialValue = com.infinite.progress.data.Settings())
            val pomoRecords by com.infinite.progress.di.ServiceLocator.pomodoroController.records
                .collectAsStateWithLifecycle()
            var metrics by remember { mutableStateOf(com.infinite.progress.data.AchievementMetrics()) }
            val unlockedIds = remember(settings.unlockedAchievements) {
                com.infinite.progress.data.parseUnlocked(settings.unlockedAchievements)
            }
            LaunchedEffect(pomoRecords) {
                metrics = com.infinite.progress.ui.component.AchievementUnlockBus.checkNow()
            }
            AchievementsScreen(
                metrics = metrics,
                unlockedIds = unlockedIds,
                onBack = onBack,
            )
        }
    }
}
