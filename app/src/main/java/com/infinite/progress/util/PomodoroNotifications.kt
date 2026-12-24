package com.infinite.progress.util

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.infinite.progress.MainActivity
import com.infinite.progress.R
import com.infinite.progress.ui.screen.pomodoro.PomodoroPhase
import com.infinite.progress.ui.screen.pomodoro.PomodoroRecord
import com.infinite.progress.ui.screen.pomodoro.PomodoroResult

/**
 * 番茄钟阶段结束提醒。
 *
 * 只是"喊一声"，不参与计时：记录永远按时间戳结算，所以即使通知被系统延迟/丢弃、
 * 或者用户关了通知权限，专注记录也不会错（第一版 7 节的硬要求）。
 */
object PomodoroNotifications {
    private const val CHANNEL_ID = "pomodoro_phase"
    private const val NOTIFICATION_ID = 1101

    const val EXTRA_OPEN_POMODORO = "open_pomodoro"

    private fun phaseLabel(phase: PomodoroPhase): String = when (phase) {
        PomodoroPhase.FOCUS -> "专注"
        PomodoroPhase.SHORT_BREAK -> "短休息"
        PomodoroPhase.LONG_BREAK -> "长休息"
    }

    fun ensureChannel(ctx: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "番茄钟提醒", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "专注/休息阶段结束时提醒你"
            },
        )
    }

    /**
     * 阶段结束。sound/vibrate 都关时仍然发通知（静默），避免"什么都没发生"的错觉。
     */
    fun phaseEnded(
        ctx: Context,
        record: PomodoroRecord,
        nextPhase: PomodoroPhase,
        sound: Boolean,
        vibrate: Boolean,
    ) {
        runCatching {
            ensureChannel(ctx)
            val minutes = (record.effectiveMs / 60_000L).toInt()
            val head = when (record.result) {
                PomodoroResult.COMPLETED ->
                    if (record.phase == PomodoroPhase.FOCUS) "专注完成 · $minutes 分钟" else "${phaseLabel(record.phase)}结束"
                PomodoroResult.STOPPED -> "已结束 · 记录 $minutes 分钟"
                PomodoroResult.SKIPPED -> "已跳过 ${phaseLabel(record.phase)}"
            }
            val body = "下一步：${phaseLabel(nextPhase)}" + (record.taskTitle?.let { " · $it" } ?: "")

            val intent = Intent(ctx, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_OPEN_POMODORO, true)
            }
            val pi = PendingIntent.getActivity(
                ctx, 0, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

            val builder = NotificationCompat.Builder(ctx, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_maobu)
                .setContentTitle(head)
                .setContentText(body)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(pi)

            if (sound) builder.setDefaults(NotificationCompat.DEFAULT_SOUND) else builder.setSilent(true)
            if (vibrate) builder.setVibrate(longArrayOf(0, 120, 90, 120))

            ctx.getSystemService(NotificationManager::class.java)?.notify(NOTIFICATION_ID, builder.build())
        }
    }
}
