package com.infinite.progress.util

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.infinite.progress.R
import com.infinite.progress.di.ServiceLocator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * 猫猫提醒后台守护：前台服务里每 5 秒检查一次
 * 「当前前台 App 是不是被监控的 App，且今天使用时长已超过上限」，
 * 超过就在它前面盖一层全屏猫猫视频通话拦截（[CatOverlayController]）。
 *
 * 需要系统权限：使用情况访问（UsageStats）+ 悬浮窗（SYSTEM_ALERT_WINDOW）。
 * 挂断后回桌面；再次打开该 App 会被再次拦截。
 */
class CatWatchService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var overlay: CatOverlayController
    private var shownPkg: String? = null
    private var suppressUntil = 0L
    /** 事件游标：每次只查「上次到现在」的新事件，跨越长时间使用也能知道当前前台是谁。 */
    private var eventCursor = System.currentTimeMillis()
    private var currentFg: String? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
        overlay = CatOverlayController(this) { hangup() }
        startForeground(NOTIF_ID, buildNotification())
        scope.launch {
            while (isActive) {
                runCatching { tick() }
                // 拦截层显示中时 1s 巡查一次：用户用手势回桌面能尽快撤掉覆盖
                delay(if (overlay.isShowing) 1000 else 5000)
            }
        }
    }

    private suspend fun tick() {
        val s = runCatching { ServiceLocator.settingsRepository.snapshot() }.getOrNull() ?: return
        if (!s.catEnabled) {
            overlay.hide(); shownPkg = null
            stopSelf()
            return
        }
        val pkgs = s.catPackages.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        if (pkgs.isEmpty()) {
            overlay.hide(); shownPkg = null
            return
        }
        if (System.currentTimeMillis() < suppressUntil) return
        if (!CatUsage.hasUsageAccess(this)) {
            android.util.Log.d("CatWatch", "no usage access")
            return
        }

        // 增量跟踪前台 App（关键修复：之前只在最近 3 分钟内找 resume 事件，
        // 连续使用超过 3 分钟就找不到事件 → 永远不拦。改成游标增量查询。）
        val (pkg, _) = CatUsage.latestForegroundSince(this, eventCursor)
        eventCursor = System.currentTimeMillis()
        if (pkg != null) currentFg = pkg
        val fg = currentFg ?: return

        val shown = shownPkg
        if (shown != null) {
            // 已经离开了被拦的应用（回桌面/切走）就撤掉，等他再打开再拦
            if (fg != shown) {
                overlay.hide(); shownPkg = null
            }
            return
        }
        val used = if (fg in pkgs) CatUsage.todayUsageMs(this, fg) else 0L
        android.util.Log.d(
            "CatWatch",
            "tick enabled=${s.catEnabled} pkgs=$pkgs fg=$fg used=${used / 60000}min limit=${s.catLimitMinutes} canOverlay=${CatUsage.canDrawOverlay(this)}",
        )
        if (fg in pkgs) {
            val limitMs = s.catLimitMinutes * 60_000L
            if (used >= limitMs) {
                if (!CatUsage.canDrawOverlay(this)) return
                val labels = s.catPackageLabels.split(',')
                val label = labels.getOrNull(pkgs.indexOf(fg))?.trim()?.takeIf { it.isNotEmpty() } ?: fg
                overlay.show("$label 今天已用 ${used / 60000} 分钟（上限 ${s.catLimitMinutes} 分钟）")
                shownPkg = fg
                android.util.Log.d("CatWatch", "overlay shown for $fg, showing=${overlay.isShowing}")
            }
        }
    }

    private fun hangup() {
        overlay.hide()
        shownPkg = null
        // 挂断后短暂不拦，避免回桌面的这一两秒又被立刻盖住
        suppressUntil = System.currentTimeMillis() + 8000
        val home = Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_HOME)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { startActivity(home) }
    }

    override fun onDestroy() {
        runCatching { overlay.hide() }
        scope.cancel()
        super.onDestroy()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onBind(intent: Intent?): IBinder? = null

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "猫猫提醒守护", NotificationManager.IMPORTANCE_LOW).apply {
                description = "在后台统计使用时长，超时用猫猫视频通话拦住你"
                setShowBadge(false)
            },
        )
    }

    private fun buildNotification() = NotificationCompat.Builder(this, CHANNEL_ID)
        .setSmallIcon(R.drawable.ic_stat_maobu)
        .setContentTitle("猫猫提醒运行中")
        .setContentText("超过设定时长会在 App 前拦住你喵")
        .setOngoing(true)
        .setSilent(true)
        .setPriority(NotificationCompat.PRIORITY_LOW)
        .build()

    companion object {
        private const val CHANNEL_ID = "cat_watch"
        private const val NOTIF_ID = 1201

        fun start(context: Context) {
            runCatching {
                ContextCompat.startForegroundService(
                    context,
                    Intent(context, CatWatchService::class.java),
                )
            }
        }

        fun stop(context: Context) {
            runCatching { context.stopService(Intent(context, CatWatchService::class.java)) }
        }
    }
}
