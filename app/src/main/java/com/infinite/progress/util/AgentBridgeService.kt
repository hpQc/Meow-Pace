package com.infinite.progress.util

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.infinite.progress.MainActivity
import com.infinite.progress.R
import com.infinite.progress.data.agent.AgentBridgeState
import com.infinite.progress.data.agent.AgentPluginConfig
import com.infinite.progress.di.ServiceLocator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * DSH 协同桥前台服务：让「手机主动连电脑端 WebSocket」的连接在息屏 / 切后台后仍保持。
 *
 * - 前台服务（specialUse）+ START_STICKY + 常驻通知显示连接状态；
 * - [onTaskRemoved] / 开机 / 覆盖安装后由 [AgentBridgeRestartReceiver] 与兜底闹钟重新拉起；
 * - 监听默认网络变化：切换到新网络（onAvailable）时立即唤醒重连并重置退避；
 * - 监听亮屏 / 息屏 / 解锁：息屏且电脑端连续离线约 30 秒后彻底暂停重试（夜间关电脑零网络活动），
 *   亮屏或解锁立即唤醒重连并重置退避；电脑仍开着时息屏不会断开现有连接；
 * - 不持有 Wi-Fi Lock：低流量长连接由前台服务 + 45s 服务端心跳维持，避免 Wi-Fi 长期高性能耗电；
 * - 通知只在状态文案变化时更新（不随每次心跳刷新通知）；
 * - 真正连接/重连逻辑在 [com.infinite.progress.data.agent.AgentBridgeClient]，本服务只负责保活与通知。
 */
class AgentBridgeService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var lastNetwork: Network? = null
    private var lastNotificationText: String? = null
    private var screenRegistered: Boolean = false

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> ServiceLocator.agentBridgeClient.setScreenInteractive(false)
                Intent.ACTION_SCREEN_ON, Intent.ACTION_USER_PRESENT ->
                    ServiceLocator.agentBridgeClient.setScreenInteractive(true)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
        // 先同步当前屏幕状态再收集配置，避免息屏时服务重建后先按亮屏策略白试一轮。
        val interactive = (getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isInteractive ?: true
        ServiceLocator.agentBridgeClient.setScreenInteractive(interactive)
        registerScreenReceiver()
        registerNetworkCallback()
        val initial = ServiceLocator.agentBridgeClient.state.value
        lastNotificationText = notificationText(initial)
        startForegroundSafely(buildNotification(initial))

        // 以 DataStore 为单一事实来源：开关 / 配对信息 / 权限变化都会触发 sync。
        scope.launch {
            ServiceLocator.agentPluginStore.config.collect { cfg ->
                ServiceLocator.agentBridgeClient.sync(cfg)
            }
        }
        scope.launch {
            ServiceLocator.agentBridgeClient.state.collect { st -> updateNotification(st) }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        // 部分 ROM 会连同前台服务一起清掉，定个 1.5s 后的兜底闹钟把自己拉回来（与猫猫守护同思路）。
        runCatching { armRestart(this, 1500L) }
    }

    override fun onDestroy() {
        runCatching {
            networkCallback?.let { cb ->
                (applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager)
                    ?.unregisterNetworkCallback(cb)
            }
        }
        networkCallback = null
        lastNetwork = null
        if (screenRegistered) {
            runCatching { unregisterReceiver(screenReceiver) }
            screenRegistered = false
        }
        // 服务被销毁时断开连接；开关/配对信息仍保留在 DataStore，服务重建后按配置恢复。
        runCatching { ServiceLocator.agentBridgeClient.stop() }
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun registerScreenReceiver() {
        runCatching {
            ContextCompat.registerReceiver(
                this,
                screenReceiver,
                IntentFilter().apply {
                    addAction(Intent.ACTION_SCREEN_ON)
                    addAction(Intent.ACTION_SCREEN_OFF)
                    addAction(Intent.ACTION_USER_PRESENT)
                },
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            screenRegistered = true
        }.onFailure { Log.w(TAG, "register screen receiver failed: ${it.message}") }
    }

    private fun registerNetworkCallback() {
        runCatching {
            val cm = applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
            val cb = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    // 换到新网络（如 Wi-Fi 重连/切换）才重置退避；同网络回调只轻唤醒、不重置退避等级。
                    val previous = lastNetwork
                    lastNetwork = network
                    ServiceLocator.agentBridgeClient.wake(resetBackoff = previous != null && previous != network)
                }
            }
            networkCallback = cb
            cm.registerDefaultNetworkCallback(cb)
        }.onFailure { Log.w(TAG, "registerNetworkCallback failed: ${it.message}") }
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "DSH 协同桥", NotificationManager.IMPORTANCE_LOW).apply {
                description = "保持手机与电脑 DSH 的局域网连接，息屏后仍可联动任务"
                setShowBadge(false)
            },
        )
    }

    private fun notificationText(st: AgentBridgeState): String = buildString {
        append(st.statusText)
        val err = st.error
        if (!st.connected && !err.isNullOrBlank()) append(" · ").append(err)
    }

    private fun buildNotification(st: AgentBridgeState): Notification {
        val open = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        val pi = PendingIntent.getActivity(
            this,
            0,
            open,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val text = notificationText(st)
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_maobu)
            .setContentTitle("DSH 协同桥")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(pi)
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private fun startForegroundSafely(notification: Notification) {
        runCatching {
            ServiceCompat.startForeground(
                this,
                NOTIF_ID,
                notification,
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                } else {
                    0
                },
            )
        }.onFailure {
            Log.w(TAG, "startForeground failed: ${it.message}")
            runCatching { startForeground(NOTIF_ID, notification) }
        }
    }

    private fun updateNotification(st: AgentBridgeState) {
        // 心跳/同状态重 emit 不重复 notify，只有连接状态或错误文案变化才刷新通知。
        val text = notificationText(st)
        if (text == lastNotificationText) return
        lastNotificationText = text
        runCatching {
            val nm = androidx.core.app.NotificationManagerCompat.from(this)
            if (nm.areNotificationsEnabled()) nm.notify(NOTIF_ID, buildNotification(st))
        }
    }

    companion object {
        private const val TAG = "AgentBridge"
        private const val CHANNEL_ID = "agent_bridge"
        private const val NOTIF_ID = 1202
        private const val RESTART_REQUEST = 1202

        /** 是否应当保持协同桥运行：开关开启且已配对电脑端。 */
        fun shouldRun(cfg: AgentPluginConfig): Boolean = cfg.enabled && cfg.paired

        fun start(context: Context) {
            runCatching {
                ContextCompat.startForegroundService(
                    context.applicationContext,
                    Intent(context.applicationContext, AgentBridgeService::class.java),
                )
            }.onFailure {
                Log.w(TAG, "startForegroundService failed: ${it.message}")
            }
        }

        fun stop(context: Context) {
            val app = context.applicationContext
            runCatching { app.stopService(Intent(app, AgentBridgeService::class.java)) }
            cancelRestart(app)
        }

        /** 按持久化配置决定启动 / 停止（App 回到前台、配对完成、开关切换后调用）。 */
        fun sync(context: Context, cfg: AgentPluginConfig) {
            if (shouldRun(cfg)) start(context) else stop(context)
        }

        /** 兜底重启闹钟：进程/服务被 ROM 清掉后，几秒后由广播再拉起来。 */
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
            val intent = Intent(context, AgentBridgeRestartReceiver::class.java)
                .setAction(AgentBridgeRestartReceiver.ACTION_RESTART)
            PendingIntent.getBroadcast(
                context,
                RESTART_REQUEST,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }.getOrNull()

        /** 仅在配置允许时拉起服务（供广播/Activity 复用）。 */
        fun syncFromStore(context: Context) {
            val app = context.applicationContext
            CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                val cfg = runCatching { ServiceLocator.agentPluginStore.config.first() }.getOrNull() ?: return@launch
                sync(app, cfg)
            }
        }
    }
}
