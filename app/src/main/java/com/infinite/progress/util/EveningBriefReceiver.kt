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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/**
 * 晚间任务提醒（零常驻轮询，只靠 AlarmManager 的一次性省电闹钟）。
 *
 * - 每天 20:00–22:00 之间触发一次（默认 21:00，可在设置里开关并选 20:00 / 20:30 / 21:00 /
 *   21:30 / 22:00；用 SharedPreferences `last_evening_brief_date = DateUtils.logicalToday()`
 *   保证同一逻辑日只弹一次）。
 * - 到点用 `AlarmManager.setAndAllowWhileIdle`（非精确省电闹钟，无需额外权限）：
 *   统计「今日未做（严格排除 daily == true）」与「明日待办」，发一条常驻 5 分钟、可划掉的
 *   灵动岛通知（[IslandNotification.ID_EVENING_BRIEF] = 1006）。
 * - 触发后自动排下一天；设置里关闭开关时取消闹钟（InfiniteApp 的 settings 收集处同步调度）。
 */
class EveningBriefReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        runCatching {
            val action = intent?.action ?: return
            if (action != ACTION_EVENING_BRIEF) return
            val appContext = context.applicationContext
            val pending = goAsync()
            CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
                try {
                    runCatching { handle(appContext) }
                } finally {
                    runCatching { pending.finish() }
                }
            }
        }
    }

    private suspend fun handle(ctx: Context) {
        val s = runCatching { ServiceLocator.settingsRepository.snapshot() }.getOrNull() ?: return
        if (!s.eveningBriefEnabled) {
            runCatching { cancel(ctx) }
            return
        }
        // 无论本次是否展示，都排下一天的下一次（同一天只弹一次由 last_evening_brief_date 保证）。
        runCatching { scheduleNext(ctx, s.eveningBriefTime) }
        if (inEveningWindow()) runCatching { maybeShowEveningBrief(ctx) }
    }

    private suspend fun maybeShowEveningBrief(ctx: Context) {
        val prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val today = DateUtils.logicalToday()
        if (prefs.getString(KEY_LAST_EVENING_BRIEF_DATE, null) == today) return

        if (!AppBootstrap.ready.value) {
            withTimeoutOrNull(BOOTSTRAP_WAIT_MS) { AppBootstrap.ready.first { it } }
        }
        if (!AppBootstrap.ready.value) return

        val tasks = runCatching { ServiceLocator.taskRepository.allTasksNow() }.getOrNull() ?: return
        val tomorrow = DateUtils.logicalTodayDate().plusDays(1).toString()
        val stats = eveningBriefStats(tasks, today, tomorrow)
        IslandNotification.showEveningBrief(ctx, stats)
        prefs.edit().putString(KEY_LAST_EVENING_BRIEF_DATE, today).apply()
    }

    private fun inEveningWindow(now: LocalTime = LocalTime.now()): Boolean {
        val minutes = now.hour * 60 + now.minute
        // 20:00 起、到 22:59 止（给 setAndAllowWhileIdle 的非精确延迟留一点余量）
        return minutes in WINDOW_START_MINUTES..WINDOW_END_MINUTES
    }

    companion object {
        const val ACTION_EVENING_BRIEF = "com.infinite.progress.action.EVENING_BRIEF"
        const val PREFS_NAME = "island_evening_brief"
        const val KEY_LAST_EVENING_BRIEF_DATE = "last_evening_brief_date"
        /** 点击晚间提醒通知：打开 App 的任务页。 */
        const val EXTRA_OPEN_TASKS = "extra_open_tasks"

        private const val ALARM_REQUEST_CODE = 8101
        private const val WINDOW_START_MINUTES = 20 * 60
        private const val WINDOW_END_MINUTES = 22 * 60 + 59
        private const val BOOTSTRAP_WAIT_MS = 8_000L

        /** "HH:mm" → (hour, minute)；非法/超出 20:00–22:00 窗口的回退到默认 21:00。 */
        fun parseTime(time: String): Pair<Int, Int> {
            val parts = time.split(':')
            val h = parts.getOrNull(0)?.toIntOrNull()
            val m = parts.getOrNull(1)?.toIntOrNull()
            if (h == null || m == null || h !in 20..22 || m !in 0..59) return 21 to 0
            if (h == 22 && m > 0) return 21 to 0
            return h to m
        }

        /** 排下一次晚间提醒的省电闹钟（非精确 setAndAllowWhileIdle，无需 SCHEDULE_EXACT_ALARM）。 */
        fun scheduleNext(ctx: Context, time: String = "21:00") {
            runCatching {
                val am = ctx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nextEveningAt(time), pendingIntent(ctx))
            }
        }

        /** 关闭晚间提醒时取消闹钟（不残留、不耗电）。 */
        fun cancel(ctx: Context) {
            runCatching {
                val am = ctx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
                am.cancel(pendingIntent(ctx))
            }
        }

        private fun nextEveningAt(time: String): Long {
            val (h, m) = parseTime(time)
            val now = LocalDateTime.now()
            var at = now.toLocalDate().atTime(h, m)
            if (!at.isAfter(now)) at = at.plusDays(1)
            return at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        }

        private fun pendingIntent(ctx: Context): PendingIntent = PendingIntent.getBroadcast(
            ctx,
            ALARM_REQUEST_CODE,
            Intent(ctx, EveningBriefReceiver::class.java).setAction(ACTION_EVENING_BRIEF),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}

/** 点击晚间提醒通知 → 切到「打卡与待办」任务页的跨层信号（与 PomodoroOpenRequest 同构）。 */
object EveningBriefOpenRequest {
    val pending = MutableStateFlow(false)

    fun request() {
        pending.value = true
    }

    fun consume() {
        pending.value = false
    }
}
