package com.infinite.progress.util

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.infinite.progress.di.ServiceLocator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * 协同桥「把自己拉回来」入口：
 * - [ACTION_RESTART]：AlarmManager 兜底闹钟（用户划过最近任务 / 服务被 ROM 清掉）；
 * - [Intent.ACTION_BOOT_COMPLETED]：手机重启后；
 * - [Intent.ACTION_MY_PACKAGE_REPLACED]：App 覆盖安装 / 更新后。
 *
 * 只在开关开启且已配对电脑端时启动前台服务；否则什么都不做。
 */
class AgentBridgeRestartReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != ACTION_RESTART &&
            action != Intent.ACTION_BOOT_COMPLETED &&
            action != Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            return
        }
        val pending = goAsync()
        val appContext = context.applicationContext
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            try {
                val cfg = runCatching { ServiceLocator.agentPluginStore.config.first() }.getOrNull()
                if (cfg != null && AgentBridgeService.shouldRun(cfg)) {
                    AgentBridgeService.start(appContext)
                }
            } catch (t: Throwable) {
                Log.w("AgentBridge", "restart receiver failed: ${t.message}")
            } finally {
                runCatching { pending.finish() }
            }
        }
    }

    companion object {
        const val ACTION_RESTART = "com.infinite.progress.action.AGENT_BRIDGE_RESTART"
    }
}
