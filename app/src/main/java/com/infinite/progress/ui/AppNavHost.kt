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
                    val prev = nav.previousBackStackEntry
                    val prevTab = prev?.let { navItemOf(it.destination.route) }
                    if (prevTab != null) {
                        pbEntry = prev
                        pbRoute = prev.destination.route
                        pbProgress = 1f
                        pbActive = true
                    } else if (pbActive) {
                        pbProgress = 1f
                    }
                    pendingPop = true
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

    // 提交：等"进度=1（目标页）"渲染出来一帧后再真正 pop。
    LaunchedEffect(pendingPop) {
        if (pendingPop) {
            withFrameNanos { }
            if (nav.currentBackStackEntry?.destination?.route == route) nav.popBackStack()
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
    LaunchedEffect(route) {
        if (pbActive && navItemOf(route) != null) {
            delay(200)
            pbActive = false; pbProgress = 0f; pbEntry = null; pbRoute = null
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
    // 主 Tab 底栏：进入二级页时先保持满高，等二级页滑入动画结束（RESUMED）后，再高度收缩下去。
    val barFullVisible = onMainTab || (tabRoute == null && !entryResumed && wasBarVisible)
    SideEffect { wasBarVisible = barFullVisible }
    // 宽屏 NavigationRail 仍按主 Tab / 预测返回决定是否显示
    val barVisible = onMainTab || pbActive
    val barSelected = navItemOf(pbRoute) ?: tabRoute ?: lastMainTab
    val barHeightDp = with(LocalDensity.current) { barHeightPx.toDp() }

    if (LocalWindowWidthClass.current == WidthClass.Compact) {
        Box(Modifier.fillMaxSize()) {
            // 底栏画在内容「下面」：二级页滑入时会直接盖住它（像正常推入）；主 Tab 靠底部留白露出底栏。
            AnimatedVisibility(
                visible = barFullVisible,
                enter = expandVertically(animationSpec = tween(if (motion) 240 else 0)),
                exit = shrinkVertically(animationSpec = tween(if (motion) 260 else 0)),
                modifier = Modifier.align(Alignment.BottomCenter),
            ) {
                Box(
                    Modifier.onSizeChanged { if (it.height > 0) barHeightPx = it.height.toFloat() },
                ) {
                    FloatingCapsuleBar(
                        selected = barSelected,
                        onSelect = { nav.switchTab(it.route) },
                        onAdd = { nav.navigate(Routes.GISCUS) },
                        motionEnabled = motion,
                        onReselect = onReselect,
                    )
                }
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
    NavHost(
        navController = nav,
        startDestination = Routes.HOME,
        // 一级 Tab 轻缩放淡入（只作用于内容）。进入二级页改为"从右往左滑入"，与预测返回
        // （把主界面从左往右拉回）方向搭配；同时旧页保持不动、被新页盖住，避免旧页/底色提前消失。
        enterTransition = {
            val targetSecondary = navItemOf(targetState.destination.route) == null
            if (targetSecondary) {
                if (motion) slideInHorizontally(tween(240)) { it } + fadeIn(tween(240)) else EnterTransition.None
            } else {
                if (motion) fadeIn(tween(180)) + scaleIn(tween(220), initialScale = 0.97f) else fadeIn(tween(0))
            }
        },
        exitTransition = {
            val targetSecondary = navItemOf(targetState.destination.route) == null
            if (targetSecondary) {
                // 推入二级页时旧页保持不动，让新页从右滑入盖住它（不淡出、不露出底层）
                ExitTransition.None
            } else if (motion) {
                fadeOut(tween(110))
            } else {
                fadeOut(tween(0))
            }
        },
        // 普通返回（主 Tab 之间、回到首页）保留淡入淡出；预测返回提交(instantPop)时用 0，避免与自绘双层叠加闪帧。
        popEnterTransition = {
            if (instantPop) fadeIn(tween(0)) else if (motion) fadeIn(tween(180)) else fadeIn(tween(0))
        },
        popExitTransition = {
            if (instantPop) fadeOut(tween(0)) else if (motion) fadeOut(tween(110)) else fadeOut(tween(0))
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
            ComingSoonScreen("猫猫提醒", "猫猫提醒功能稍后开放，敬请期待", onBack = { nav.popBackStack() })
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
