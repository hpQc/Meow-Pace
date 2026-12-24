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
import com.infinite.progress.util.DateUtils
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
        // 数据每次回到前台都会变：顺手刷一下小组件；灵动岛只做「每日最多一次」的今日待办短暂提醒。
        lifecycleScope.launch(Dispatchers.IO) {
            runCatching { TodayWidgetProvider.refresh(this@MainActivity) }
            // 猫猫提醒：应用回到前台（Activity RESUMED，允许启动前台服务）时确保守护服务在跑，
            // 避免冷启动时在 Application 里被系统的「后台启动前台服务」限制拦掉。
            runCatching {
                val sc = ServiceLocator.settingsRepository.snapshot()
                com.infinite.progress.util.CatWatchService.sync(this@MainActivity, sc)
            }
            runCatching {
                val s = ServiceLocator.settingsRepository.snapshot()
                if (!s.islandEnabled) return@runCatching
                val o = ServiceLocator.taskRepository.statsOverview()
                // 当天还有未完成任务才提醒；每天最多一次（SharedPreferences 记 last_brief_date）。
                if (o.plannedToday <= 0) return@runCatching
                val prefs = getSharedPreferences(ISLAND_BRIEF_PREFS, MODE_PRIVATE)
                val today = DateUtils.logicalToday()
                if (prefs.getString(ISLAND_BRIEF_DATE_KEY, null) == today) return@runCatching
                prefs.edit().putString(ISLAND_BRIEF_DATE_KEY, today).apply()
                IslandNotification.showDailyBrief(
                    this@MainActivity,
                    "今日任务还没做完",
                    "今天还剩 ${o.plannedToday} 项待办，去完成一件吧",
                )
            }
            // 常驻进度通知 1001：开启时回到前台轻量刷新一次（不保活，滑掉后下次打开 App 或解锁恢复）。
            runCatching {
                val s = ServiceLocator.settingsRepository.snapshot()
                if (!s.persistentProgressEnabled) return@runCatching
                val o = ServiceLocator.taskRepository.statsOverview()
                IslandNotification.showPersistentProgress(
                    this@MainActivity,
                    "喵步同行",
                    IslandNotification.persistentProgressContent(o),
                    IslandNotification.persistentProgressPercent(o),
                )
            }
        }
    }

    private companion object {
        const val ISLAND_BRIEF_PREFS = "island_brief"
        const val ISLAND_BRIEF_DATE_KEY = "last_brief_date"
    }
}
