package com.infinite.progress.util

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Process
import android.provider.Settings
import java.util.Locale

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

    /** Android 13+ 是否已授予通知权限（用于灵动岛与守护服务常驻通知）。 */
    fun hasNotificationPermission(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED

    fun notificationSettingsIntent(context: Context): Intent =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(
                Settings.EXTRA_APP_PACKAGE,
                context.packageName,
            )
        } else {
            appDetailsIntent(context)
        }

    /** 是否已加入系统「忽略电池优化」白名单（避免后台被省电策略挂起）。 */
    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return true
        val pm = context.getSystemService(Context.POWER_SERVICE) as? android.os.PowerManager ?: return true
        return runCatching { pm.isIgnoringBatteryOptimizations(context.packageName) }.getOrDefault(false)
    }

    fun batteryOptimizationIntent(context: Context): Intent {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val direct = Intent(
                Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                Uri.parse("package:${context.packageName}"),
            )
            if (direct.resolveActivity(context.packageManager) != null) return direct
            val list = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
            if (list.resolveActivity(context.packageManager) != null) return list
        }
        return appDetailsIntent(context)
    }

    /** 跳转到各厂商「自启动管理」（小米 / OPPO / vivo / 华为），找不到则跳应用详情页。 */
    fun autoStartIntent(context: Context): Intent {
        val candidates = listOf(
            Intent().setClassName(
                "com.miui.securitycenter",
                "com.miui.permcenter.autostart.AutoStartManagementActivity",
            ),
            Intent().setClassName(
                "com.coloros.safecenter",
                "com.coloros.safecenter.permission.startup.StartupAppListActivity",
            ),
            Intent().setClassName(
                "com.oplus.safecenter",
                "com.oplus.safecenter.permission.startup.StartupAppListActivity",
            ),
            Intent().setClassName(
                "com.iqoo.secure",
                "com.iqoo.secure.ui.phoneoptimize.AddWhiteListActivity",
            ),
            Intent().setClassName(
                "com.vivo.permissionmanager",
                "com.vivo.permissionmanager.activity.BgStartUpManagerActivity",
            ),
            Intent().setClassName(
                "com.huawei.systemmanager",
                "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity",
            ),
        )
        return candidates.firstOrNull { it.resolveActivity(context.packageManager) != null }
            ?: appDetailsIntent(context)
    }

    fun appDetailsIntent(context: Context): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))

    private fun usageStatsManager(context: Context): UsageStatsManager? =
        context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager

    /** 今天（逻辑日 04:00 日切）的起点时间戳（与系统时区一致）。 */
    fun startOfTodayMillis(): Long = DateUtils.startOfLogicalDayMillis()

    /**
     * 今天（逻辑日 04:00 → 现在）各应用的累计前台时长 `Map<包名, 毫秒>`。没权限返回空。
     *
     * 旧实现用 `queryAndAggregateUsageStats(今天起点, 现在)`：它按系统内部的「日桶」聚合，
     * 部分 ROM 会把查询起点之前（上一逻辑日）的时长一起算进来，或者把当天重叠的几个时段重复累计，
     * 于是屏幕上显示的并不是「逻辑日 04:00 起」的时长。
     *
     * 现在优先扫 [UsageEvents]：用 RESUMED/PAUSED 事件对累加区间，并把每段严格裁剪到
     * `[逻辑日04:00, 现在]`，所以无论跨零点、跨查询窗口、连续使用多久，结果都只算今日。
     * 个别机型事件表不可用时才退回聚合查询（做一次区间裁剪兜底）。
     *
     * 结果缓存 4 秒：后台服务每 5 秒巡检一次，没必要每次都把一整天的事件重新扫一遍。
     */
    fun usageMapToday(context: Context): Map<String, Long> {
        val now = System.currentTimeMillis()
        val cachedAt = usageCacheAt
        if (now - cachedAt in 0..CACHE_TTL_MS) return usageCache
        val start = startOfTodayMillis()
        if (now <= start) return emptyMap()
        val fromEvents = runCatching { usageFromEvents(context, start, now) }.getOrNull()
        val result = if (!fromEvents.isNullOrEmpty()) {
            fromEvents
        } else {
            runCatching { usageFromAggregate(context, start, now) }.getOrDefault(emptyMap())
        }
        usageCacheAt = now
        usageCache = result
        return result
    }

    /** 某应用今天在前台的累计时长（毫秒）。没权限时返回 0。 */
    fun todayUsageMs(context: Context, packageName: String): Long =
        usageMapToday(context)[packageName] ?: 0L

    /**
     * 用事件流精确累加 `[start, end]` 内每个包的前台时长。
     *
     * 事件表不可用（返回 null 或没有事件）时返回 null，交给聚合查询兜底。
     */
    private fun usageFromEvents(context: Context, start: Long, end: Long): Map<String, Long>? {
        val usm = usageStatsManager(context) ?: return null
        val events = usm.queryEvents(start, end) ?: return null
        val e = UsageEvents.Event()
        val totals = HashMap<String, Long>()
        // 包名 -> 当前仍处于 RESUMED 的 Activity（一个 App 可能同时有多个，比如对话框 Activity + 底下那个）
        val activeActivities = HashMap<String, MutableSet<String>>()
        // 包名 -> 当前这段连续前台区间的起点
        val startedAt = HashMap<String, Long>()

        fun flush(pkg: String, at: Long) {
            val since = startedAt.remove(pkg) ?: return
            if (at > since) totals[pkg] = (totals[pkg] ?: 0L) + (at - since)
        }

        fun flushAll(at: Long) {
            // 息屏 / 锁屏 / 关机：所有前台区间在此结束，避免把黑屏时段也算成使用时长
            activeActivities.clear()
            startedAt.keys.toList().forEach { flush(it, at) }
        }

        var sawAny = false
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            sawAny = true
            // 跨零点/跨查询窗口的事件裁剪到窗口内
            val ts = e.timeStamp.coerceIn(start, end)
            val pkg = e.packageName
            val cls = e.className ?: ""
            when (e.eventType) {
                // 1 = MOVE_TO_FOREGROUND（旧名）/ ACTIVITY_RESUMED（Q+），数值相同
                EVENT_RESUMED -> if (!pkg.isNullOrEmpty()) {
                    activeActivities.getOrPut(pkg) { mutableSetOf() }.add(cls)
                    // putIfAbsent：以集合里最早的 RESUMED 作为这段区间的起点
                    startedAt.putIfAbsent(pkg, ts)
                }

                // 2 = MOVE_TO_BACKGROUND（旧名）/ ACTIVITY_PAUSED（Q+）
                EVENT_PAUSED -> if (!pkg.isNullOrEmpty()) {
                    val set = activeActivities[pkg]
                    if (set == null || set.remove(cls) || set.isEmpty()) {
                        flush(pkg, ts)
                        activeActivities.remove(pkg)
                    }
                }

                // Q+：Activity 被压到后台（比 PAUSED 更彻底，双保险）
                ACTIVITY_STOPPED -> if (!pkg.isNullOrEmpty()) {
                    val set = activeActivities[pkg]
                    if (set == null || set.remove(cls) || set.isEmpty()) {
                        flush(pkg, ts)
                        activeActivities.remove(pkg)
                    }
                }

                UsageEvents.Event.SCREEN_NON_INTERACTIVE,
                UsageEvents.Event.KEYGUARD_SHOWN,
                DEVICE_SHUTDOWN,
                -> flushAll(ts)
            }
        }
        if (!sawAny) return null
        // 还在前台的那一段算到现在
        flushAll(end)
        return totals.filterValues { it > 0L }
    }

    /** 兜底：按日聚合 + 区间裁剪（事件表拿不到的机型）。 */
    private fun usageFromAggregate(context: Context, start: Long, end: Long): Map<String, Long> {
        val usm = usageStatsManager(context) ?: return emptyMap()
        val map = usm.queryAndAggregateUsageStats(start, end).orEmpty()
        if (map.isNotEmpty()) {
            return map.mapValues { (_, st) -> st.totalTimeInForeground.coerceAtLeast(0L) }
                .filterValues { it > 0L }
        }
        val stats = usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, start, end).orEmpty()
        return stats.filter { it.totalTimeInForeground > 0L }
            .associate { it.packageName to it.totalTimeInForeground.coerceAtLeast(0L) }
    }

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
                // 1 = MOVE_TO_FOREGROUND（旧）/ ACTIVITY_RESUMED（Q+），二者数值相同
                if (e.eventType == EVENT_RESUMED && e.timeStamp >= ts) {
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
     * 当前处于前台的 App（冷启动补状态用）。
     *
     * 扫近 [lookbackMs] 的事件，按 RESUMED/PAUSED 维护「仍处于前台」的包集合，
     * 取其中最后一次 RESUMED 的那个。服务被杀过、重启后事件游标是断的，
     * 用它补一次就能马上知道该拦谁，不必等用户再切一次 App。
     */
    fun foregroundNow(context: Context, lookbackMs: Long = 3 * 3600_000L): String? {
        val usm = usageStatsManager(context) ?: return null
        val now = System.currentTimeMillis()
        val events = runCatching { usm.queryEvents(now - lookbackMs, now) }.getOrNull() ?: return null
        val e = UsageEvents.Event()
        val active = HashMap<String, MutableSet<String>>()
        val lastResumeAt = HashMap<String, Long>()
        var sawAny = false
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            sawAny = true
            val pkg = e.packageName ?: continue
            val cls = e.className ?: ""
            when (e.eventType) {
                EVENT_RESUMED -> {
                    active.getOrPut(pkg) { mutableSetOf() }.add(cls)
                    lastResumeAt[pkg] = e.timeStamp
                }

                EVENT_PAUSED, ACTIVITY_STOPPED -> {
                    val set = active[pkg]
                    if (set == null || set.remove(cls) || set.isEmpty()) active.remove(pkg)
                }

                UsageEvents.Event.SCREEN_NON_INTERACTIVE,
                UsageEvents.Event.KEYGUARD_SHOWN,
                DEVICE_SHUTDOWN,
                -> active.clear()
            }
        }
        if (!sawAny) return null
        return active.keys.maxByOrNull { lastResumeAt[it] ?: 0L }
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

    /** 把毫秒时长格式化成「1 小时 23 分 / 5 分 12 秒」，列表里更好读。 */
    fun formatDuration(ms: Long): String {
        val totalSec = (ms.coerceAtLeast(0L) + 500L) / 1000L
        val h = totalSec / 3600
        val m = (totalSec % 3600) / 60
        val s = totalSec % 60
        return when {
            h > 0 -> String.format(Locale.US, "%d 小时 %02d 分", h, m)
            m > 0 -> String.format(Locale.US, "%d 分 %02d 秒", m, s)
            else -> "${s} 秒"
        }
    }

    /**
     * 用量百分比（0f..1f），用于监控列表的进度条。
     * 上限为 0 时按 0 处理，避免除零。
     */
    fun usageRatio(usedMs: Long, limitMinutes: Int): Float {
        val limitMs = limitMinutes.coerceAtLeast(1) * 60_000f
        return (usedMs / limitMs).coerceIn(0f, 1f)
    }

    // 事件常量：直接写数值，避免用 deprecated 的 MOVE_TO_* 名字触发告警。
    // UsageEvents.Event 里 MOVE_TO_FOREGROUND 与 ACTIVITY_RESUMED 同为 1，MOVE_TO_BACKGROUND 与 ACTIVITY_PAUSED 同为 2。
    private const val EVENT_RESUMED = 1
    private const val EVENT_PAUSED = 2
    private const val ACTIVITY_STOPPED = 23 // Q+：Activity 被压到后台
    private const val DEVICE_SHUTDOWN = 26 // Q+：关机/重启，所有前台区间结束

    /** 今日用量缓存：4 秒内复用（服务 5 秒一巡检，页面 30 秒一刷）。 */
    private const val CACHE_TTL_MS = 4_000L

    @Volatile
    private var usageCacheAt = 0L

    @Volatile
    private var usageCache: Map<String, Long> = emptyMap()
}
