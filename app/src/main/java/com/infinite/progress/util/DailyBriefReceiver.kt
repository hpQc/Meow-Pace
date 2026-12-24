package com.infinite.progress.util

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.infinite.progress.AppBootstrap
import com.infinite.progress.di.ServiceLocator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/**
 * 早间首次解锁 / 定时短暂任务播报（零常驻保活、不耗电）。
 *
 * 两个入口：
 * - [Intent.ACTION_USER_PRESENT]：系统解锁屏幕（Android 8+ 静态注册收不到，InfiniteApp 另做轻量动态注册）；
 * - [ACTION_MORNING_BRIEF]：AlarmManager 约 08:30 的非精确省电闹钟（setAndAllowWhileIdle）。
 *
 * 只有早间窗口（06:30–11:30）内、[Settings.islandEnabled] 打开且当天还没播报过
 * （SharedPreferences("island_brief").last_brief_date != DateUtils.logicalToday()），
 * 才异步等 AppBootstrap.ready 后查 taskRepo.statsOverview() 发一条 25 秒自动消失的
 * IslandNotification.showDailyBrief —— 不常驻、不轮询。
 * 若 persistentProgressEnabled 也打开，顺手静默刷新一次常驻进度通知 1001。
 */
class DailyBriefReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        runCatching {
            val action = intent?.action ?: return
            if (action != Intent.ACTION_USER_PRESENT && action != ACTION_MORNING_BRIEF) return
            val appContext = context.applicationContext
            val pending = goAsync()
            CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
                try {
                    runCatching { handle(appContext, action) }
                } finally {
                    runCatching { pending.finish() }
                }
            }
        }
    }

    private suspend fun handle(ctx: Context, action: String) {
        val s = runCatching { ServiceLocator.settingsRepository.snapshot() }.getOrNull() ?: return

        // 定时闹钟到点后先排下一次 08:30（开关关了则清掉），保证第二天还响。
        if (action == ACTION_MORNING_BRIEF) {
            runCatching { if (s.islandEnabled) scheduleNext(ctx) else cancel(ctx) }
        }

        // USER_PRESENT 还要看早间窗口；MORNING_BRIEF 本身约 08:30，只看 islandEnabled 与当天未播报。
        if (s.islandEnabled && (action == ACTION_MORNING_BRIEF || inMorningWindow())) {
            runCatching { maybeShowBrief(ctx) }
        }

        // 用户偶发滑掉 1001 后：下次解锁时顺手静默刷新，自然恢复（零保活、不耗电）。
        if (s.persistentProgressEnabled) {
            runCatching { IslandNotification.refreshPersistentProgressIfEnabled(ctx) }
        }
    }

    private suspend fun maybeShowBrief(ctx: Context) {
        val prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val today = DateUtils.logicalToday()
        if (prefs.getString(KEY_LAST_BRIEF_DATE, null) == today) return

        if (!AppBootstrap.ready.value) {
            withTimeoutOrNull(BOOTSTRAP_WAIT_MS) { AppBootstrap.ready.first { it } }
        }
        if (!AppBootstrap.ready.value) return

        val o = runCatching { ServiceLocator.taskRepository.statsOverview() }.getOrNull() ?: return
        IslandNotification.showDailyBrief(
            ctx,
            "今日任务提醒",
            if (o.plannedToday > 0) "今天还剩 ${o.plannedToday} 项待办没完成" else "今天的任务都完成啦，休息一下吧",
        )
        prefs.edit().putString(KEY_LAST_BRIEF_DATE, today).apply()
    }

    private fun inMorningWindow(now: LocalTime = LocalTime.now()): Boolean =
        (now.hour * 60 + now.minute) in WINDOW_START_MINUTES..WINDOW_END_MINUTES

    companion object {
        const val ACTION_MORNING_BRIEF = "com.infinite.progress.action.MORNING_BRIEF"
        const val PREFS_NAME = "island_brief"
        const val KEY_LAST_BRIEF_DATE = "last_brief_date"

        private const val ALARM_REQUEST_CODE = 8100
        private const val WINDOW_START_MINUTES = 6 * 60 + 30
        private const val WINDOW_END_MINUTES = 11 * 60 + 30
        private const val BRIEF_HOUR = 8
        private const val BRIEF_MINUTE = 30
        private const val BOOTSTRAP_WAIT_MS = 8_000L

        /** 排下一次早间 08:30 的省电闹钟（非精确 setAndAllowWhileIdle，无需 SCHEDULE_EXACT_ALARM 权限）。 */
        fun scheduleNext(ctx: Context) {
            runCatching {
                val am = ctx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nextMorningAt(), morningPendingIntent(ctx))
            }
        }

        /** 关闭 islandEnabled 时取消早间闹钟（不残留、不耗电）。 */
        fun cancel(ctx: Context) {
            runCatching {
                val am = ctx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
                am.cancel(morningPendingIntent(ctx))
            }
        }

        private fun nextMorningAt(): Long {
            val now = LocalDateTime.now()
            var at = now.toLocalDate().atTime(BRIEF_HOUR, BRIEF_MINUTE)
            if (!at.isAfter(now)) at = at.plusDays(1)
            return at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        }

        private fun morningPendingIntent(ctx: Context): PendingIntent = PendingIntent.getBroadcast(
            ctx,
            ALARM_REQUEST_CODE,
            Intent(ctx, DailyBriefReceiver::class.java).setAction(ACTION_MORNING_BRIEF),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
