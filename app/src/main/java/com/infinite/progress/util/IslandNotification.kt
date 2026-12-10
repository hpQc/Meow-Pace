package com.infinite.progress.util

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.core.app.NotificationCompat
import com.infinite.progress.MainActivity
import com.infinite.progress.R

/**
 * 澎湃OS 灵动岛（超级岛 / 焦点通知）常驻通知。
 *
 * 说明：这是小米的非公开接口，走通知 extras（`miui.focus.param` / `miui.focus.pic`）。
 * 第三方 App 能否真正上岛取决于系统版本与白名单，这里做尽力适配：
 * 系统不认时它会退化成一条普通的常驻通知，不影响功能。
 */
object IslandNotification {
    // v2：澎湃OS 4 会把「低重要性」通知过一段时间归进「更多通知」里看不见，
    // 因此改用默认重要性（仍然静默、常驻），让它在主通知区常显而不是被折叠。
    private const val CHANNEL_ID = "island_progress_v2"
    private const val NOTIFICATION_ID = 1001

    fun ensureChannel(ctx: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "灵动岛常驻", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "在灵动岛/通知栏常驻显示今日进度"
                setShowBadge(false)
                setSound(null, null)
                enableVibration(false)
            },
        )
    }

    fun show(ctx: Context, title: String, content: String, progress: Int) {
        ensureChannel(ctx)
        val intent = Intent(ctx, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            ctx, 0, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val focusParam = buildString {
            append("{\"business\":\"maobu_tongxing\",\"type\":\"progress\",")
            append("\"title\":\"").append(escape(title)).append("\",")
            append("\"content\":\"").append(escape(content)).append("\",")
            append("\"progress\":").append(progress).append(',')
            append("\"progressColor\":\"#4C7A4F\",")
            append("\"isShowHighlight\":true,\"enableFloat\":true,")
            append("\"isShowMiuiNotification\":true,")
            append("\"smallIslandArea\":{\"title\":\"").append(escape(title)).append("\"},")
            append("\"bigIslandArea\":{\"title\":\"").append(escape(title)).append("\",")
            append("\"content\":\"").append(escape(content)).append("\"}}")
        }
        val extras = Bundle().apply {
            // 官方文档：扩展焦点通知参数（miui.focus.param）通常只认 MiPush 下发。
            // 本地通知这里同时挂两套字段试探，系统不认就退化成普通常驻通知。
            putString("miui.focus.param", focusParam)
            putString("miui.focus.extra_param_v2", focusParam)
            putBoolean("miui.focus.show", true)
        }
        val n = NotificationCompat.Builder(ctx, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_maobu)
            .setContentTitle(title)
            .setContentText(content)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(pi)
            .addExtras(extras)
            .build()
        runCatching { ctx.getSystemService(NotificationManager::class.java)?.notify(NOTIFICATION_ID, n) }
    }

    fun cancel(ctx: Context) {
        runCatching { ctx.getSystemService(NotificationManager::class.java)?.cancel(NOTIFICATION_ID) }
    }

    private fun escape(s: String): String = s.replace("\\", "\\\\").replace("\"", "\\\"")
}
