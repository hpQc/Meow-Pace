package com.infinite.progress.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import android.window.BackEvent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.shrinkVertically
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
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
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
import com.infinite.progress.ui.icons.AppIcons
import com.infinite.progress.ui.nav.FloatingCapsuleBar
import com.infinite.progress.ui.nav.LocalScrollPreview
import com.infinite.progress.ui.nav.LocalWindowWidthClass
import com.infinite.progress.ui.nav.NavItem
import com.infinite.progress.ui.nav.Routes
import com.infinite.progress.ui.nav.WidthClass
import com.infinite.progress.ui.screen.about.AboutScreen
import com.infinite.progress.ui.screen.cat.CatReminderScreen
import com.infinite.progress.ui.screen.data.DataScreen
import com.infinite.progress.ui.screen.giscus.GiscusScreen
import com.infinite.progress.ui.screen.home.HomeScreen
import com.infinite.progress.ui.screen.more.ComingSoonScreen
import com.infinite.progress.ui.screen.more.MoreScreen
import com.infinite.progress.ui.screen.omikuji.OmikujiScreen
import com.infinite.progress.ui.screen.pomodoro.PomodoroScreen
import com.infinite.progress.ui.screen.practice.PracticeScreen
import com.infinite.progress.ui.screen.settings.SettingsScreen
import com.infinite.progress.ui.screen.tasks.TasksScreen
import com.infinite.progress.ui.theme.LocalMotionEnabled
import com.infinite.progress.util.PomodoroOpenRequest

/** 一级 Tab 切换不压返回栈（02 §1）。 */
fun NavHostController.switchTab(route: String) {
    navigate(route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

private fun navItemOf(route: String?): NavItem? =
    NavItem.entries.firstOrNull { it.route == route }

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
    val secMs = if (motion) 240 else 120
    val backStack by nav.currentBackStackEntryAsState()
    val route = backStack?.destination?.route
    val tabRoute = navItemOf(route)

    // 从阶段结束通知点进来：直接落到番茄钟页（不影响返回栈，返回回主 Tab）
    val wantPomodoro by PomodoroOpenRequest.pending.collectAsStateWithLifecycle()
    LaunchedEffect(wantPomodoro) {
        if (wantPomodoro) {
            PomodoroOpenRequest.consume()
            nav.navigate(Routes.POMODORO) { launchSingleTop = true }
        }
    }

    var pbActive by remember { mutableStateOf(false) }
    var pbProgress by remember { mutableFloatStateOf(0f) }
    var pbRoute by remember { mutableStateOf<String?>(null) }
    var pbEntry by remember { mutableStateOf<NavBackStackEntry?>(null) }
    var widthPx by remember { mutableFloatStateOf(0f) }
    // 预置一个近似底栏高度（约 100dp），避免首帧测量到 0 时主内容不留白、把底栏整个盖住；
    // 底栏真实高度测量出来后（onSizeChanged）会覆盖它。
    val density = LocalDensity.current
    var barHeightPx by remember { mutableFloatStateOf(with(density) { 100.dp.toPx() }) }
    var pendingPop by remember { mutableStateOf(false) }
    var pendingCancel by remember { mutableStateOf(false) }

    // 最近所在的主 Tab：进入二级页、底栏做收缩退场的那一小段里，用它保持正确的选中项。
    var lastMainTab by remember { mutableStateOf(NavItem.HOME) }
    // 上一帧底栏是否可见：用来判断"是不是从主 Tab 进入二级页"。
    var wasBarVisible by remember { mutableStateOf(true) }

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

    // 用 AndroidX 的预测返回回调（OnBackPressedCallback 的 handleOnBackStarted/Progressed/Cancelled/Pressed），
    // 而不是裸的 OnBackAnimationCallback——后者松手时系统会先露出原二级页再切目标页（闪帧）。
    val backDispatcherOwner = androidx.activity.compose.LocalOnBackPressedDispatcherOwner.current
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(route, tabRoute, backDispatcherOwner) {
        if (backDispatcherOwner != null && tabRoute == null) {
            val cb = object : androidx.activity.OnBackPressedCallback(true) {
                override fun handleOnBackStarted(backEvent: androidx.activity.BackEventCompat) {
                    val prev = nav.previousBackStackEntry
                    if (prev != null && navItemOf(prev.destination.route) != null) {
                        pendingPop = false
                        pendingCancel = false
                        pbEntry = prev
                        pbRoute = prev.destination.route
                        pbProgress = 0f
                        pbActive = true
                    }
                }

                override fun handleOnBackProgressed(backEvent: androidx.activity.BackEventCompat) {
                    if (pbActive) pbProgress = backEvent.progress.coerceIn(0f, 1f)
                }

                override fun handleOnBackCancelled() {
                    // 先不立刻撤，延迟极短；若紧接着是"提交"(handleOnBackPressed) 会清掉，避免闪回二级页
                    pendingCancel = true
                }

                override fun handleOnBackPressed() {
                    pendingCancel = false
                    if (pbActive) {
                        // 预测手势松手：先按最短时长把进度补到 1（避免“快速返回像没动画”），再真正 pop
                        pendingPop = true
                    } else {
                        // 没有手势的普通返回（如系统返回键）：交给 NavHost 的 pop 过渡（整页推回）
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

    // 提交：先把进度用最短时长补到 1（快速松手也会有个 200ms 的收尾动画，不会像瞬间跳），
    // 再等目标页渲染一帧后真正 pop。
    LaunchedEffect(pendingPop) {
        if (pendingPop) {
            androidx.compose.animation.core.animate(
                initialValue = pbProgress,
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = 200,
                    easing = androidx.compose.animation.core.FastOutSlowInEasing,
                ),
            ) { value, _ -> pbProgress = value }
            // 动画期间若已被取消/又导航走了，不再 pop，避免“开了又没了/卡住”
            if (!pbActive) {
                pendingPop = false
                return@LaunchedEffect
            }
            withFrameNanos { }
            if (pbActive && nav.currentBackStackEntry?.destination?.route == route) nav.popBackStack()
            pendingPop = false
        }
    }

    // 取消：延迟极短再撤；若紧接着是提交(handleOnBackPressed 会清 pendingCancel)，就不会闪回二级页。
    LaunchedEffect(pendingCancel) {
        if (pendingCancel) {
            delay(40)
            if (pendingCancel) { pbActive = false; pbProgress = 0f; pendingCancel = false }
        }
    }

    // 落回主 Tab 后，A1 预览先整页盖住用满一小段（~200ms）再撤，确保 NavHost 已组合好目标页，绝不露出二级页。
    // 若手势态还没结束就又导航到了别的页面（快速反复进出），立刻清空预览态，避免卡死/二级页开了又没了。
    LaunchedEffect(route) {
        if (!pbActive) return@LaunchedEffect
        if (navItemOf(route) != null) {
            delay(200)
            pbActive = false; pbProgress = 0f; pbEntry = null; pbRoute = null; pendingPop = false
        } else {
            pbActive = false; pbProgress = 0f; pbEntry = null; pbRoute = null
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
    // 目标页生命周期：RESUMED = 滑入动画结束、二级页已完全显示（不是按时间猜）。
    val entry = backStack
    var entryResumed by remember(entry) {
        mutableStateOf(entry?.lifecycle?.currentState?.isAtLeast(Lifecycle.State.RESUMED) ?: true)
    }
    DisposableEffect(entry) {
        val e = entry
        if (e == null) {
            entryResumed = true
            onDispose { }
        } else {
            val obs = androidx.lifecycle.LifecycleEventObserver { _, _ ->
                entryResumed = e.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
            }
            e.lifecycle.addObserver(obs)
            entryResumed = e.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
            onDispose { e.lifecycle.removeObserver(obs) }
        }
    }
    // 主 Tab 底栏：进入二级页时等二级页动画结束再显示逻辑不变；预测返回过程中真实底栏先隐藏，只留带阴影的预览底栏，
    // 提交后预览层撤掉的同一帧再瞬时显示真实底栏（无高度动画），做到阴影连续、不割裂。
    val barFullVisible = !pbActive && (onMainTab || (tabRoute == null && !entryResumed && wasBarVisible))
    SideEffect { wasBarVisible = barFullVisible }
    // 宽屏 NavigationRail 仍按主 Tab / 预测返回决定是否显示
    val barVisible = onMainTab || pbActive
    val barSelected = navItemOf(pbRoute) ?: tabRoute ?: lastMainTab
    val barHeightDp = with(LocalDensity.current) { barHeightPx.toDp() }
    // 进入二级页时底栏跟着主页面一起向左推走（0→1 屏），返回时一起滑回；预测返回时由预览底栏接管，
    // 真实底栏用 alpha 隐藏（见下方 graphicsLayer）。
    val barShiftTarget = if (tabRoute == null) -1f else 0f
    // 用 Animatable 以便预测返回提交时能 snapTo 归位（不用补滑），避免“返回完成”抖一下
    val barShift = remember { androidx.compose.animation.core.Animatable(barShiftTarget) }
    LaunchedEffect(tabRoute, pbActive) {
        val target = if (tabRoute == null) -1f else 0f
        if (pbActive) barShift.snapTo(target) else barShift.animateTo(target, tween(secMs))
    }

    if (LocalWindowWidthClass.current == WidthClass.Compact) {
        Box(Modifier.fillMaxSize()) {
            // 底栏画在内容「下面」：二级页滑入时会直接盖住它；主 Tab 靠底部留白露出底栏。
            // 关键：底栏始终组合、不做高度/显隐动画，预测返回时只用 alpha 隐藏真实底栏（预览底栏代替），
            // 松手后同一帧 alpha=1 接上，避免任何“重新长出/补阴影”的割裂或闪帧。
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
                    onSelect = { nav.switchTab(it.route) },
                    onAdd = { nav.navigate(Routes.GISCUS) },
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
                        onSelect = { nav.switchTab(it.route) },
                        onAdd = { nav.navigate(Routes.GISCUS) },
                        motionEnabled = motion,
                        onReselect = onReselect,
                    )
                }
            }
            // 内容在上层：二级页铺满整屏，把底栏盖住；主 Tab 由各自内容底部留白露出底栏。
            Box(Modifier.fillMaxSize().statusBarsPadding().onSizeChanged { widthPx = it.width.toFloat() }) {
                // A2：当前页（先画，垫底）
                Box(Modifier.fillMaxSize().graphicsLayer { translationX = a2 }) {
                    AppNavGraph(nav, motion, instantPop = pbActive, barHeight = barHeightDp)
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
                        ) { TabContent(a1Route, nav) }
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
                            onClick = { nav.navigate(Routes.GISCUS) },
                            modifier = Modifier.padding(bottom = 12.dp),
                        ) { Icon(AppIcons.Message, contentDescription = "GitHub 留言板") }
                    },
                ) {
                    Spacer(Modifier.weight(1f))
                    NavItem.entries.forEach { item ->
                        val sel = item == barSelected
                        NavigationRailItem(
                            selected = sel,
                            onClick = { if (item == barSelected) onReselect(item) else nav.switchTab(item.route) },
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
                Box(Modifier.fillMaxSize().graphicsLayer { translationX = a2 }) { AppNavGraph(nav, motion, instantPop = pbActive, barHeight = 0.dp) }
                val a1Route = pbRoute
                val a1Entry = pbEntry
                if (pbActive && a1Route != null && a1Entry != null) {
                    Box(Modifier.fillMaxSize().graphicsLayer { translationX = a1 }) {
                        CompositionLocalProvider(
                            LocalViewModelStoreOwner provides a1Entry,
                            LocalLifecycleOwner provides a1Entry,
                            LocalScrollPreview provides true,
                        ) { TabContent(a1Route, nav) }
                    }
                }
            }
        }
    }
}

/** 主 Tab 的内容（不含底栏，供正常渲染与预测返回预览共用）。 */
@Composable
private fun TabContent(route: String, nav: NavHostController) {
    when (route) {
        Routes.HOME -> HomeScreen(onOpenTasks = { nav.switchTab(Routes.TASKS) }, onOpenAbout = { nav.navigate(Routes.ABOUT) })
        Routes.TASKS -> TasksScreen()
        Routes.FEATURE3 -> PracticeScreen()
        Routes.MORE -> MoreScreen(onOpen = { nav.navigate(it) })
    }
}

@Composable
private fun AppNavGraph(nav: NavHostController, motion: Boolean, instantPop: Boolean, barHeight: Dp) {
    // 二级页与主页面「整页推入」：两页各移动一屏，中途屏幕正好一半 A、一半 B。
    // 进入与返回用同一时长，保证观感一致、不闪。
    val secMs = if (motion) 240 else 120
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
                HomeScreen(onOpenTasks = { nav.switchTab(Routes.TASKS) }, onOpenAbout = { nav.navigate(Routes.ABOUT) })
            }
        }
        composable(Routes.TASKS) {
            Box(Modifier.fillMaxSize().padding(bottom = barHeight)) { TasksScreen() }
        }
        composable(Routes.FEATURE3) {
            Box(Modifier.fillMaxSize().padding(bottom = barHeight)) { PracticeScreen() }
        }
        composable(Routes.MORE) {
            Box(Modifier.fillMaxSize().padding(bottom = barHeight)) { MoreScreen(onOpen = { nav.navigate(it) }) }
        }
        composable(Routes.SETTINGS) { SettingsScreen(onBack = { nav.popBackStack() }) }
        composable(Routes.GISCUS) { GiscusScreen(onBack = { nav.popBackStack() }) }
        composable(Routes.ABOUT) { AboutScreen(versionName = BuildConfig.VERSION_NAME, onBack = { nav.popBackStack() }) }
        composable(Routes.DATA) { DataScreen(onBack = { nav.popBackStack() }) }
        composable(Routes.OMIKUJI) { OmikujiScreen(onBack = { nav.popBackStack() }) }
        composable(Routes.POMODORO) {
            PomodoroScreen(onBack = { nav.popBackStack() })
        }
        composable(Routes.CAT_REMIND) {
            CatReminderScreen(
                onBack = { nav.popBackStack() },
                onOpenSettings = { nav.navigate(Routes.SETTINGS) },
            )
        }
    }
}

private fun Context.findActivity(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return c as? Activity
}
