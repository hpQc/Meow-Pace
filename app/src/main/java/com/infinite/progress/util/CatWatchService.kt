package com.infinite.progress.util

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.infinite.progress.R
import com.infinite.progress.data.Settings
import com.infinite.progress.di.ServiceLocator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 猫猫提醒后台守护：前台服务里非拦截态每 8 秒检查一次（拦截态 1 秒；息屏暂停轮询，亮屏立即恢复）
 * 「当前前台 App 是不是被监控的 App，且今天使用时长已超过上限」，
 * 超过就在它前面盖一层全屏猫猫视频通话拦截（[CatOverlayController]）。
 *
 * 需要系统权限：使用情况访问（UsageStats）+ 悬浮窗（SYSTEM_ALERT_WINDOW）。
 * 挂断后回桌面；再次打开该 App 会被再次拦截。
 *
 * 保活策略（2026-01 修「关掉 App 后就不再拦截」）：
 * - 前台服务 + [START_STICKY]，被杀后系统会尝试重建；
 * - [onTaskRemoved]（从最近任务滑掉 App）时立刻用 AlarmManager 定个几秒后的兜底闹钟把自己拉回来
 *   —— 不少 ROM 会把划过任务的前台服务一并清掉，光靠 START_STICKY 不够；
 * - [CatWatchRestartReceiver] 负责开机 / 应用更新 / 闹钟三种场景的重启，
 *   启动前统一用 [sync] 复核「开关 + 监控列表 + 两项权限」，不该跑就不跑。
 */
class CatWatchService : Service() {

    // 高频轮询（DataStore 读取 + UsageStats 查询）全部放到后台线程，避免占用主线程；
    // 仅 overlay 操作与共享状态读写切回 Main，见 tick()。
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private lateinit var overlay: CatOverlayController
    private var shownPkg: String? = null
    private var suppressUntil = 0L
    /** 事件游标：每次只查「上次到现在」的新事件，跨越长时间使用也能知道当前前台是谁。 */
    private var eventCursor = System.currentTimeMillis()
    private var currentFg: String? = null

    /** 屏幕是否点亮：初始值读 PowerManager.isInteractive；息屏时暂停 tick() 轮询。 */
    @Volatile
    private var screenOn = true

    /** 亮屏/息屏广播的唤醒信号：让轮询的等待立刻醒来，亮屏立即恢复。 */
    private val screenWake = Channel<Unit>(Channel.CONFLATED)

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> screenOn = false
                Intent.ACTION_SCREEN_ON -> screenOn = true
            }
            screenWake.trySend(Unit)
        }
    }

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
        screenOn = (getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isInteractive ?: true
        runCatching {
            registerReceiver(
                screenReceiver,
                IntentFilter().apply {
                    addAction(Intent.ACTION_SCREEN_OFF)
                    addAction(Intent.ACTION_SCREEN_ON)
                },
            )
        }
        overlay = CatOverlayController(this) { hangup() }
        startForegroundSafely()
        scope.launch {
            // 冷启动先补一次「现在前台是谁」：服务被杀过时事件游标是断的，
            // 不补的话要等用户下一次切 App 才知道该拦谁（重启后短时间不拦的原因之一）。
            runCatching {
                val fgNow = CatUsage.foregroundNow(this@CatWatchService)
                if (fgNow != null) currentFg = fgNow
            }
            while (isActive) {
                if (!screenOn) {
                    // 息屏：暂停 tick() 轮询 —— 不读 DataStore、不查 UsageStats，挂起等亮屏广播。
                    withTimeoutOrNull(10_000L) { screenWake.receive() }
                    continue
                }
                runCatching { tick() }
                // 拦截层显示中时 1s 巡查一次：用户用手势回桌面能尽快撤掉覆盖。
                // isShowing 反映 overlay 的 root 字段（主线程写），在主线程读取避免读到过期值。
                val showing = withContext(Dispatchers.Main.immediate) { overlay.isShowing }
                // 非拦截态放宽到 8s 一轮（省电）；拦截态保持 1s。等待期间广播会立刻唤醒。
                withTimeoutOrNull(if (showing) 1000L else 8000L) { screenWake.receive() }
            }
        }
    }

    private fun startForegroundSafely() {
        runCatching {
            ServiceCompat.startForeground(
                this,
                NOTIF_ID,
                buildNotification(),
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                } else {
                    0
                },
            )
        }.onFailure {
            // API 34+ 漏声明类型/权限会直接抛异常；兜住它，别让服务在 onCreate 里崩掉
            android.util.Log.w("CatWatch", "startForeground failed: ${it.message}")
            runCatching { startForeground(NOTIF_ID, buildNotification()) }
        }
    }

    private suspend fun tick() {
        // 设置快照与 UsageStats 查询都在后台协程（Dispatchers.Default）执行。
        val s = runCatching { ServiceLocator.settingsRepository.snapshot() }.getOrNull() ?: return
        if (!s.catEnabled) {
            // overlay / stopSelf / 共享状态切回主线程：与 hangup()（主线程 JS 回调）串行，避免竞态。
            withContext(Dispatchers.Main.immediate) {
                overlay.hide()
                shownPkg = null
                stopSelf()
            }
            return
        }
        val pkgs = s.catPackages.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        if (pkgs.isEmpty()) {
            withContext(Dispatchers.Main.immediate) {
                overlay.hide()
                shownPkg = null
            }
            return
        }
        // suppressUntil 由 hangup() 在主线程写入，这里同样在主线程读取以保持可见性与串行语义。
        if (withContext(Dispatchers.Main.immediate) { System.currentTimeMillis() < suppressUntil }) return
        if (!CatUsage.hasUsageAccess(this)) {
            android.util.Log.d("CatWatch", "no usage access")
            return
        }

        // 增量跟踪前台 App（关键修复：之前只在最近 3 分钟内找 resume 事件，
        // 连续使用超过 3 分钟就找不到事件 → 永远不拦。改成游标增量查询。）
        // eventCursor / currentFg 仅由本协程顺序访问，语义保持不变。
        val (pkg, _) = CatUsage.latestForegroundSince(this, eventCursor)
        eventCursor = System.currentTimeMillis()
        if (pkg != null) currentFg = pkg
        val fg = currentFg ?: return

        // 被监控的 App 刚回到前台：这时最可能马上要拦，提前把拦截页预热好，
        // 真正超时弹出时就不用再现场建 WebView / 解析页面（首次加载慢的主要来源）。
        // 空闲时不留这块内存，所以只在这里预热。
        if (fg in pkgs) overlay.preload()

        // shownPkg 跨主线程共享，读取放到主线程。
        val shown = withContext(Dispatchers.Main.immediate) { shownPkg }
        if (shown != null) {
            // 已经离开了被拦的应用（回桌面/切走）就撤掉，等他再打开再拦
            if (fg != shown) {
                withContext(Dispatchers.Main.immediate) {
                    overlay.hide()
                    shownPkg = null
                }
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
                withContext(Dispatchers.Main.immediate) {
                    // 复核：切主线程期间 hangup() 可能已经把 shownPkg 置空，避免重复显示。
                    if (shownPkg == null) {
                        overlay.show("$label 今天已用 ${used / 60000} 分钟（上限 ${s.catLimitMinutes} 分钟）")
                        shownPkg = fg
                        android.util.Log.d("CatWatch", "overlay shown for $fg, showing=${overlay.isShowing}")
                    }
                }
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

    /** 从最近任务里划掉 App：部分 ROM 会把前台服务一起清掉，这里定个闹钟把自己拉回来。 */
    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        android.util.Log.d("CatWatch", "task removed, arming restart")
        runCatching { armRestart(this, 1500L) }
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(screenReceiver) }
        runCatching { overlay.release() }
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
        private const val RESTART_REQUEST = 1201

        /** 是否满足「要跑守护」的全部条件（开关 + 至少一个 App + 两项权限）。 */
        fun shouldRun(context: Context, s: Settings): Boolean =
            s.catEnabled &&
                s.catPackages.split(',').any { it.isNotBlank() } &&
                CatUsage.hasUsageAccess(context) &&
                CatUsage.canDrawOverlay(context)

        /**
         * 统一入口：按当前设置决定「启动 / 停止」守护服务。
         * 之前这段判断在 InfiniteApp / MainActivity / 两个 ViewModel 里各写了一遍，
         * 条件一旦不同步就会出现「设置里开了但服务没起来」。现在只留这一份。
         */
        fun sync(context: Context, s: Settings) {
            if (shouldRun(context, s)) start(context) else stop(context)
        }

        fun start(context: Context) {
            runCatching {
                ContextCompat.startForegroundService(
                    context,
                    Intent(context, CatWatchService::class.java),
                )
            }.onFailure {
                android.util.Log.w("CatWatch", "startForegroundService failed: ${it.message}")
            }
        }

        fun stop(context: Context) {
            runCatching { context.stopService(Intent(context, CatWatchService::class.java)) }
            cancelRestart(context)
        }

        /** 兜底重启闹钟：进程被清掉/服务被杀后，几秒后由广播再拉起来。 */
        fun armRestart(context: Context, delayMs: Long = 1500L) {
            runCatching {
                val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
                val pi = restartPendingIntent(context) ?: return
                val at = System.currentTimeMillis() + delayMs
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && am.canScheduleExactAlarms()) {
                    am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
                } else {
                    am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
                }
            }
        }

        fun cancelRestart(context: Context) {
            runCatching {
                val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
                restartPendingIntent(context)?.let { am.cancel(it) }
            }
        }

        private fun restartPendingIntent(context: Context): PendingIntent? = runCatching {
            val intent = Intent(context, CatWatchRestartReceiver::class.java)
                .setAction(CatWatchRestartReceiver.ACTION_RESTART)
            PendingIntent.getBroadcast(
                context,
                RESTART_REQUEST,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }.getOrNull()
    }
}
