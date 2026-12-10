package com.infinite.progress

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.lifecycleScope
import com.infinite.progress.di.ServiceLocator
import com.infinite.progress.ui.AppRoot
import com.infinite.progress.util.IslandNotification
import com.infinite.progress.util.PomodoroNotifications
import com.infinite.progress.util.PomodoroOpenRequest
import com.infinite.progress.widget.TodayWidgetProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        // 段一：Rust 初始化 + 设置读取完成前保持系统启动窗体。
        // 等设置也读到再放行，否则会先按默认（白色）主题渲染一帧再切深色 → 闪屏。
        splash.setKeepOnScreenCondition {
            !AppBootstrap.ready.value || !ServiceLocator.settingsRepository.loaded.value
        }
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { AppRoot() }
        handlePomodoroIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handlePomodoroIntent(intent)
    }

    /** 阶段结束通知点进来时，把"打开番茄钟"的请求投给导航宿主。 */
    private fun handlePomodoroIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(PomodoroNotifications.EXTRA_OPEN_POMODORO, false) == true) {
            PomodoroOpenRequest.request()
            intent.removeExtra(PomodoroNotifications.EXTRA_OPEN_POMODORO)
        }
    }

    override fun onResume() {
        super.onResume()
        // 数据每次回到前台都会变：顺手刷一下小组件与灵动岛常驻通知
        lifecycleScope.launch(Dispatchers.IO) {
            runCatching { TodayWidgetProvider.refresh(this@MainActivity) }
            // 猫猫提醒：应用回到前台（Activity RESUMED，允许启动前台服务）时确保守护服务在跑，
            // 避免冷启动时在 Application 里被系统的「后台启动前台服务」限制拦掉。
            runCatching {
                val sc = ServiceLocator.settingsRepository.snapshot()
                if (sc.catEnabled &&
                    com.infinite.progress.util.CatUsage.hasUsageAccess(this@MainActivity) &&
                    com.infinite.progress.util.CatUsage.canDrawOverlay(this@MainActivity) &&
                    sc.catPackages.isNotBlank()
                ) {
                    com.infinite.progress.util.CatWatchService.start(this@MainActivity)
                }
            }
            runCatching {
                val s = ServiceLocator.settingsRepository.snapshot()
                if (!s.islandEnabled) return@runCatching
                val o = ServiceLocator.taskRepository.statsOverview()
                val planned = o.todayCompleted + o.plannedToday
                val pct = if (planned > 0) o.todayCompleted * 100 / planned else 100
                IslandNotification.show(
                    this@MainActivity,
                    "喵步同行",
                    if (planned > 0) "今天已完成 ${o.todayCompleted} / $planned 项" else "今天还没有任务喵",
                    pct,
                )
            }
        }
    }
}
