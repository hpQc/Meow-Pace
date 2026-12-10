package com.infinite.progress.util

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Process
import android.provider.Settings
import java.time.LocalDate
import java.time.ZoneId

/** 已安装的可启动应用（供"选择要监控的 App"）。 */
data class InstalledApp(val packageName: String, val label: String)

/** 猫猫提醒用到的系统能力：使用时长统计（UsageStatsManager）与悬浮窗权限。 */
object CatUsage {

    /** 是否已授予"使用情况访问权限"（PACKAGE_USAGE_STATS）。 */
    fun hasUsageAccess(context: Context): Boolean {
        return try {
            val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
            val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                appOps.unsafeCheckOpNoThrow(
                    AppOpsManager.OPSTR_GET_USAGE_STATS,
                    Process.myUid(),
                    context.packageName,
                )
            } else {
                @Suppress("DEPRECATION")
                appOps.checkOpNoThrow(
                    AppOpsManager.OPSTR_GET_USAGE_STATS,
                    Process.myUid(),
                    context.packageName,
                )
            }
            mode == AppOpsManager.MODE_ALLOWED
        } catch (_: Throwable) {
            false
        }
    }

    fun usageAccessIntent(): Intent = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)

    /** 是否已授予悬浮窗权限（用于在别的 App 前面盖一层猫猫拦截）。 */
    fun canDrawOverlay(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(context)

    fun overlayPermissionIntent(context: Context): Intent =
        Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))

    private fun usageStatsManager(context: Context): UsageStatsManager? =
        context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager

    private fun startOfTodayMillis(): Long =
        LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

    /** 今天所有应用的累计前台时长 Map<包名, 毫秒>。没权限返回空。 */
    fun usageMapToday(context: Context): Map<String, Long> {
        val usm = usageStatsManager(context) ?: return emptyMap()
        return try {
            val map = usm.queryAndAggregateUsageStats(startOfTodayMillis(), System.currentTimeMillis())
                ?: return emptyMap()
            map.mapValues { (_, st) -> st.totalTimeInForeground }
        } catch (_: Throwable) {
            try {
                val stats = usm.queryUsageStats(
                    UsageStatsManager.INTERVAL_DAILY,
                    startOfTodayMillis(),
                    System.currentTimeMillis(),
                ) ?: return emptyMap()
                stats.associate { it.packageName to it.totalTimeInForeground }
            } catch (_: Throwable) {
                emptyMap()
            }
        }
    }

    /** 某应用今天在前台的累计时长（毫秒）。没权限时返回 0。 */
    fun todayUsageMs(context: Context, packageName: String): Long =
        usageMapToday(context)[packageName] ?: 0L

    /**
     * 从 [sinceMs] 到现在，最后一条「回到前台」事件（包名 + 时间戳）。
     * 服务里维护一个游标反复调用，就能跨越很久的持续使用仍知道当前前台是谁。
     */
    fun latestForegroundSince(context: Context, sinceMs: Long): Pair<String?, Long> {
        val usm = usageStatsManager(context) ?: return null to 0L
        val now = System.currentTimeMillis()
        if (now <= sinceMs) return null to 0L
        return try {
            val events: UsageEvents = usm.queryEvents(sinceMs, now)
            val e = UsageEvents.Event()
            var pkg: String? = null
            var ts = 0L
            while (events.hasNextEvent()) {
                events.getNextEvent(e)
                val resumed = e.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND ||
                    (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                        e.eventType == UsageEvents.Event.ACTIVITY_RESUMED)
                if (resumed && e.timeStamp >= ts) {
                    ts = e.timeStamp
                    pkg = e.packageName
                }
            }
            pkg to ts
        } catch (_: Throwable) {
            null to 0L
        }
    }

    /**
     * 当前处于前台的应用包名（用最近事件推断）。
     * 近 [windowMs] 内最后一条「回到前台」事件所在的包。取不到返回 null。
     */
    fun foregroundPackage(context: Context, windowMs: Long = 3 * 60_000L): String? {
        val now = System.currentTimeMillis()
        return latestForegroundSince(context, now - windowMs).first
    }

    /** 已安装且可启动的应用（按名称排序）。 */
    fun launchableApps(context: Context): List<InstalledApp> {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        @Suppress("DEPRECATION")
        val resolved = pm.queryIntentActivities(intent, 0)
        val out = LinkedHashMap<String, InstalledApp>()
        for (ri in resolved) {
            val pkg = ri.activityInfo.packageName
            if (pkg == context.packageName) continue
            val label = ri.loadLabel(pm).toString()
            out[pkg] = InstalledApp(pkg, label)
        }
        return out.values.sortedBy { it.label.lowercase() }
    }
}
