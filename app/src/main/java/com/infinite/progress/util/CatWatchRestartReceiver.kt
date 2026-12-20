package com.infinite.progress.util

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.infinite.progress.di.ServiceLocator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 猫猫提醒守护的「把自己拉回来」入口：
 * - [ACTION_RESTART]：AlarmManager 兜底闹钟（用户从最近任务里划掉 App、服务被 ROM 清掉）；
 * - [Intent.ACTION_BOOT_COMPLETED]：开机自启；
 * - [Intent.ACTION_MY_PACKAGE_REPLACED]：App 被更新覆盖安装后。
 *
 * 三者都只做一件事：读一次设置，按 [CatWatchService.sync] 的判定决定启动/停止，
 * 不满足条件（开关关了 / 没选 App / 缺权限）就什么都不做。
 */
class CatWatchRestartReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != ACTION_RESTART &&
            action != Intent.ACTION_BOOT_COMPLETED &&
            action != Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            return
        }
        // 读 DataStore 是挂起操作：用 goAsync 撑住广播，别在主线程 block
        val pending = goAsync()
        val appContext = context.applicationContext
        // 冷启动时 ServiceLocator 已由 InfiniteApp.onCreate 初始化过，这里可以安全取用
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            try {
                val s = runCatching { ServiceLocator.settingsRepository.snapshot() }.getOrNull()
                if (s != null) CatWatchService.sync(appContext, s)
            } catch (t: Throwable) {
                android.util.Log.w("CatWatch", "restart receiver failed: ${t.message}")
            } finally {
                runCatching { pending.finish() }
            }
        }
    }

    companion object {
        const val ACTION_RESTART = "com.infinite.progress.action.CAT_WATCH_RESTART"
    }
}
