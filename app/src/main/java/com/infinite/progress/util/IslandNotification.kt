package com.infinite.progress.util

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.os.Build
import android.os.Bundle
import androidx.core.app.NotificationCompat
import com.infinite.progress.MainActivity
import com.infinite.progress.R
import com.infinite.progress.data.model.StatsOverview

/**
 * 澎湃OS 灵动岛（超级岛）通知 —— v2「真正的实时活动」。
 *
 * 三条互不混用的通道：
 * 1. [CHANNEL_LIVE_ID] 实时活动：只给用户主动开始、正在进行中的番茄钟 / 节拍器 / 运动打卡用。
 *    静默、无震动、常驻（setOngoing(true) + Android 16 原生 Live Updates 的
 *    android.requestPromotedOngoing extra），用系统 chronometer 自己走秒，不需要 App 每秒更新。
 * 2. [CHANNEL_BRIEF_ID] 短暂任务提醒：偶尔播报今日剩余任务，25 秒自动消失，绝不常驻霸占灵动岛。
 * 3. [CHANNEL_PROGRESS_ID] 常驻进度通知：只占普通通知栏的静默进度条（id 1001），不申请上岛。
 *
 * Android 16 原生 Live Updates 走通知 extra（compileSdk 35 不能直接引用 API 36 的 Builder 方法）；
 * 小米私有接口（miui.focus.*）继续作为兜底。系统不认时退化成普通通知，不影响功能。
 */
object IslandNotification {
    /** 实时活动渠道：IMPORTANCE_DEFAULT，静默、无震动。 */
    const val CHANNEL_LIVE_ID = "island_live_v1"

    /** 短暂任务提醒渠道：IMPORTANCE_HIGH，不常驻。 */
    const val CHANNEL_BRIEF_ID = "island_brief_v1"

    /** 常驻进度通知渠道：IMPORTANCE_DEFAULT，静默、无震动、不显示角标。 */
    const val CHANNEL_PROGRESS_ID = "island_progress_v2"

    /** 晚间任务提醒渠道：IMPORTANCE_HIGH，常驻 5 分钟、可划掉。 */
    const val CHANNEL_EVENING_ID = "island_evening_v1"

    // 各模块独立 notification id，互不覆盖。
    /** 常驻进度通知 id：独立于灵动岛实时活动 1002–1004。 */
    const val ID_PERSISTENT_PROGRESS = 1001
    const val ID_POMODORO = 1002
    const val ID_METRONOME = 1003
    const val ID_WORKOUT = 1004
    const val ID_BRIEF = 1005
    /** 晚间任务提醒（20:00–22:00 每天一次，常驻 5 分钟、可划掉）。 */
    const val ID_EVENING_BRIEF = 1006

    private val LIVE_IDS = intArrayOf(ID_POMODORO, ID_METRONOME, ID_WORKOUT)

    /** 短暂提醒 25 秒后自动消失。 */
    private const val BRIEF_TIMEOUT_MS = 25_000L

    /** 晚间任务提醒常驻 5 分钟。 */
    private const val EVENING_TIMEOUT_MS = 5 * 60_000L

    /** 三条实时活动通知展开态左侧的大图标：首次生成后缓存在内存。 */
    @Volatile
    private var cachedLargeIcon: Bitmap? = null

    private const val RC_OPEN_BRIEF = 7100
    private const val RC_OPEN_POMODORO = 7101
    private const val RC_OPEN_METRONOME = 7102
    private const val RC_OPEN_WORKOUT = 7103
    private const val RC_OPEN_PROGRESS = 7104
    private const val RC_OPEN_EVENING = 7105
    private const val RC_POMODORO_TOGGLE = 7201
    private const val RC_POMODORO_SKIP = 7202
    private const val RC_POMODORO_FINISH = 7203
    private const val RC_METRONOME_TOGGLE = 7204
    private const val RC_WORKOUT_STOP = 7205

    // ------------------------------------------------------------------ 渠道

    fun ensureLiveChannel(ctx: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL_LIVE_ID) != null) return
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_LIVE_ID, "灵动岛实时活动", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "正在进行的番茄钟 / 节拍器 / 运动打卡（静默常驻）"
                setShowBadge(false)
                setSound(null, null)
                enableVibration(false)
            },
        )
    }

    fun ensureBriefChannel(ctx: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL_BRIEF_ID) != null) return
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_BRIEF_ID, "灵动岛今日提醒", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "偶尔播报今日剩余任务，25 秒后自动消失"
                setShowBadge(false)
                setSound(null, null)
                enableVibration(false)
            },
        )
    }

    fun ensureProgressChannel(ctx: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL_PROGRESS_ID) != null) return
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_PROGRESS_ID, "常驻进度通知", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "在通知栏静默显示今日任务完成进度条（不占灵动岛）"
                setShowBadge(false)
                setSound(null, null)
                enableVibration(false)
            },
        )
    }

    fun ensureEveningChannel(ctx: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL_EVENING_ID) != null) return
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_EVENING_ID, "晚间任务提醒", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "每天晚上提醒一次今日未做与明日待办（常驻 5 分钟，可直接划掉）"
                setShowBadge(false)
                setSound(null, null)
                enableVibration(false)
            },
        )
    }

    // ------------------------------------------------------------------ 实时活动

    /**
     * 番茄钟实时活动。
     * 运行态：setWhen(endTimeMs) + chronometer 倒计时由系统原生胶囊自己走秒（不要每次 tick 调 notify）。
     * 暂停态：关闭 chronometer，显示静态 mm:ss。
     * 附带「暂停 / 继续」「跳过」「结束」三个 Action 按钮。
     */
    fun showPomodoro(
        ctx: Context,
        phaseLabel: String,
        endTimeMs: Long,
        remainingSeconds: Int,
        running: Boolean,
    ) {
        ensureLiveChannel(ctx)
        val mmss = formatMmSs(remainingSeconds)
        val title = "番茄钟 · $phaseLabel"
        val text = if (running) "剩余 $mmss" else "已暂停 · 剩余 $mmss"
        val b = NotificationCompat.Builder(ctx, CHANNEL_LIVE_ID)
            .setSmallIcon(R.drawable.ic_stat_maobu)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_STOPWATCH)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setLargeIcon(liveLargeIcon(ctx))
            .setContentIntent(contentIntent(ctx, RC_OPEN_POMODORO, openPomodoro = true))
            .addExtras(liveExtras(title, text, phaseLabel))
            .addAction(
                R.drawable.ic_stat_maobu,
                if (running) "暂停" else "继续",
                actionIntent(ctx, IslandActionReceiver.ACTION_POMODORO_TOGGLE, RC_POMODORO_TOGGLE),
            )
            .addAction(
                R.drawable.ic_stat_maobu,
                "跳过",
                actionIntent(ctx, IslandActionReceiver.ACTION_POMODORO_SKIP, RC_POMODORO_SKIP),
            )
            .addAction(
                R.drawable.ic_stat_maobu,
                "结束",
                actionIntent(ctx, IslandActionReceiver.ACTION_POMODORO_FINISH, RC_POMODORO_FINISH),
            )
        if (running) {
            b.setWhen(endTimeMs)
                .setShowWhen(true)
                .setUsesChronometer(true)
                .setChronometerCountDown(true)
        } else {
            b.setShowWhen(false).setUsesChronometer(false).setChronometerCountDown(false)
        }
        notify(ctx, ID_POMODORO, b.build())
    }

    /**
     * 运动打卡实时活动。
     * 运行态：setWhen(startedAtMs) + setUsesChronometer(true) 正向计时；暂停态显示静态即可。
     * 附带「结束」「打开」Action 按钮（没有进行中会话时调用方会 [cancelLive] 1004）。
     */
    fun showWorkout(
        ctx: Context,
        title: String,
        startedAtMs: Long,
        elapsedSeconds: Int,
        running: Boolean,
        detail: String,
    ) {
        ensureLiveChannel(ctx)
        val mmss = formatMmSs(elapsedSeconds)
        val text = detail.ifBlank { if (running) "已运动 $mmss" else "已暂停 · $mmss" }
        val b = NotificationCompat.Builder(ctx, CHANNEL_LIVE_ID)
            .setSmallIcon(R.drawable.ic_stat_maobu)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_WORKOUT)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setLargeIcon(liveLargeIcon(ctx))
            .setContentIntent(contentIntent(ctx, RC_OPEN_WORKOUT))
            .addExtras(liveExtras(title, text, "运动"))
            .addAction(
                R.drawable.ic_stat_maobu,
                "结束",
                actionIntent(ctx, IslandActionReceiver.ACTION_WORKOUT_STOP, RC_WORKOUT_STOP),
            )
            .addAction(R.drawable.ic_stat_maobu, "打开", contentIntent(ctx, RC_OPEN_WORKOUT))
        if (running) {
            b.setWhen(startedAtMs)
                .setShowWhen(true)
                .setUsesChronometer(true)
                .setChronometerCountDown(false)
        } else {
            b.setShowWhen(false).setUsesChronometer(false).setChronometerCountDown(false)
        }
        notify(ctx, ID_WORKOUT, b.build())
    }

    /**
     * 节拍器实时活动：显示 BPM · 拍号 +「播放」/「暂停」Action 按钮。
     * **严禁每拍刷新**：只在开始 / 暂停 / 改 BPM / 改拍号时调用（由 MetronomeViewModel 控制）。
     */
    fun showMetronome(ctx: Context, bpm: Int, signatureLabel: String, playing: Boolean) {
        ensureLiveChannel(ctx)
        val text = "$bpm BPM · $signatureLabel"
        val b = NotificationCompat.Builder(ctx, CHANNEL_LIVE_ID)
            .setSmallIcon(R.drawable.ic_stat_maobu)
            .setContentTitle("节拍器")
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(contentIntent(ctx, RC_OPEN_METRONOME))
            .setLargeIcon(liveLargeIcon(ctx))
            .addExtras(liveExtras("节拍器", text, "$bpm"))
            // 节拍器不是进度条：不 setProgress（避免被当成 0% 归零），也关掉默认的 when=当前时间，
            // 每次 notify 不会重置时间戳/进度；只保留 BPM · 拍号 + 播放/暂停状态与按钮。
            .setWhen(0L)
            .setShowWhen(false)
            .setUsesChronometer(false)
            .setSubText(if (playing) "播放中" else "已暂停")
            .addAction(
                R.drawable.ic_stat_maobu,
                if (playing) "暂停" else "播放",
                actionIntent(ctx, IslandActionReceiver.ACTION_METRONOME_TOGGLE, RC_METRONOME_TOGGLE),
            )
        notify(ctx, ID_METRONOME, b.build())
    }

    // ------------------------------------------------------------------ 短暂提醒

    /**
     * 今日任务 / 待办短暂提醒：普通提醒通知，25 秒后自动消失，**不常驻**、不申请上岛。
     */
    fun showDailyBrief(ctx: Context, title: String, content: String) {
        ensureBriefChannel(ctx)
        val b = NotificationCompat.Builder(ctx, CHANNEL_BRIEF_ID)
            .setSmallIcon(R.drawable.ic_stat_maobu)
            .setContentTitle(title)
            .setContentText(content)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setTimeoutAfter(BRIEF_TIMEOUT_MS)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(contentIntent(ctx, RC_OPEN_BRIEF))
        notify(ctx, ID_BRIEF, b.build())
    }

    /**
     * 晚间任务提醒（id 1006）：常驻 5 分钟、用户可直接划掉。
     * 折叠态显示数量摘要「未做 X 项 · 明日 Y 项」；展开态用 InboxStyle 列出具体任务标题
     * （今日未做严格不含 daily == true；条目过多截断并提示「…等共 N 项」）。
     * 同时附 Android 16 Live Updates 的短文本与小米 miui.focus.* extras 兼容。
     */
    fun showEveningBrief(ctx: Context, stats: EveningBriefStats) {
        ensureEveningChannel(ctx)
        val title = "晚间任务提醒"
        val summary = stats.summary

        val inbox = NotificationCompat.InboxStyle()
            .setBigContentTitle(title)
            .setSummaryText(summary)
            .addLine("今日未做 ${stats.todayUndone.size} 项（不含每日必做）")
        eveningBriefLines(stats.todayUndone.map { it.title }).forEach { inbox.addLine("· $it") }
        inbox.addLine("明日待办 ${stats.tomorrowTodo.size} 项")
        eveningBriefLines(stats.tomorrowTodo.map { it.title }).forEach { inbox.addLine("· $it") }

        val b = NotificationCompat.Builder(ctx, CHANNEL_EVENING_ID)
            .setSmallIcon(R.drawable.ic_stat_maobu)
            .setContentTitle(title)
            .setContentText(summary)
            .setStyle(inbox)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            // 常驻 5 分钟；不是 ongoing，用户可以直接划掉。
            .setTimeoutAfter(EVENING_TIMEOUT_MS)
            .setOngoing(false)
            .setAutoCancel(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(eveningContentIntent(ctx))
            .addExtras(eveningExtras(title, summary))
        notify(ctx, ID_EVENING_BRIEF, b.build())
    }

    /**
     * 旧签名兼容：不再把「今日完成多少」永久常驻霸占灵动岛，改为短暂的今日提醒。
     */
    @Suppress("UNUSED_PARAMETER")
    fun show(ctx: Context, title: String, content: String, progress: Int) {
        showDailyBrief(ctx, title, content)
    }

    // ------------------------------------------------------------------ 常驻进度

    /**
     * 常驻进度通知（id 1001）：在通知栏静默显示今日任务完成进度条。
     * 只走普通通知渠道，**不申请上岛、不带任何灵动岛 extras** —— 灵动岛留给真正的实时活动。
     */
    fun showPersistentProgress(ctx: Context, title: String, content: String, progress: Int) {
        ensureProgressChannel(ctx)
        val safeProgress = progress.coerceIn(0, 100)
        val b = NotificationCompat.Builder(ctx, CHANNEL_PROGRESS_ID)
            .setSmallIcon(R.drawable.ic_stat_maobu)
            .setContentTitle(title)
            .setContentText(content)
            .setOngoing(true)
            .setProgress(100, safeProgress, false)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(contentIntent(ctx, RC_OPEN_PROGRESS))
            .setWhen(0L)
            .setShowWhen(false)
        notify(ctx, ID_PERSISTENT_PROGRESS, b.build())
    }

    /** 只取消常驻进度通知 1001，不影响灵动岛实时活动 1002–1004。 */
    fun cancelPersistentProgress(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        runCatching { nm.cancel(ID_PERSISTENT_PROGRESS) }
    }

    /** 按 StatsOverview 的今日已完成 / 今日待办算常驻进度通知的正文。 */
    fun persistentProgressContent(o: StatsOverview): String {
        val total = o.todayCompleted + o.plannedToday
        return if (total > 0) "今天已完成 ${o.todayCompleted} / $total 项" else "今天还没有任务喵"
    }

    /** 按 StatsOverview 的今日已完成 / 今日待办算常驻进度通知的百分比（0..100）。 */
    fun persistentProgressPercent(o: StatsOverview): Int {
        val total = o.todayCompleted + o.plannedToday
        return if (total > 0) (o.todayCompleted * 100 / total).coerceIn(0, 100) else 100
    }

    /** 用 StatsOverview 直接刷新常驻进度通知 1001（标题固定「喵步同行」）。 */
    fun showPersistentProgressFromStats(ctx: Context, o: StatsOverview) {
        showPersistentProgress(ctx, "喵步同行", persistentProgressContent(o), persistentProgressPercent(o))
    }

    /**
     * 轻量刷新常驻进度通知：只有 persistentProgressEnabled 为 true 才读 statsOverview 并 notify。
     * 供 onResume / 任务完成状态刷新 / 解锁广播调用 —— 没有轮询、没有常驻服务。
     */
    suspend fun refreshPersistentProgressIfEnabled(ctx: Context) {
        val s = runCatching { com.infinite.progress.di.ServiceLocator.settingsRepository.snapshot() }.getOrNull() ?: return
        if (!s.persistentProgressEnabled) return
        val o = runCatching { com.infinite.progress.di.ServiceLocator.taskRepository.statsOverview() }.getOrNull() ?: return
        showPersistentProgressFromStats(ctx, o)
    }

    // ------------------------------------------------------------------ 取消

    /** 取消实时活动通知：不传 [id] 时取消全部三条（1002/1003/1004）。 */
    fun cancelLive(ctx: Context, id: Int? = null) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        if (id != null) {
            runCatching { nm.cancel(id) }
        } else {
            LIVE_IDS.forEach { runCatching { nm.cancel(it) } }
        }
    }

    /** 兼容旧签名：取消全部 island 通知（live + brief + 旧版残留）。 */
    fun cancel(ctx: Context) = cancelAll(ctx)

    /** 取消所有 island 通知：常驻进度 1001 + 实时活动三条 1002–1004 + 短暂提醒 1005。 */
    fun cancelAll(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        (listOf(ID_PERSISTENT_PROGRESS) + LIVE_IDS.toList() + ID_BRIEF + ID_EVENING_BRIEF)
            .forEach { runCatching { nm.cancel(it) } }
    }

    // ------------------------------------------------------------------ 内部工具

    private fun contentIntent(ctx: Context, requestCode: Int, openPomodoro: Boolean = false): PendingIntent {
        val intent = Intent(ctx, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            if (openPomodoro) putExtra(PomodoroNotifications.EXTRA_OPEN_POMODORO, true)
        }
        return PendingIntent.getActivity(
            ctx,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    /** 点击晚间提醒通知 → 打开 App 任务页（打 EXTRA_OPEN_TASKS 由 MainActivity 转成导航信号）。 */
    private fun eveningContentIntent(ctx: Context): PendingIntent {
        val intent = Intent(ctx, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EveningBriefReceiver.EXTRA_OPEN_TASKS, true)
        }
        return PendingIntent.getActivity(
            ctx,
            RC_OPEN_EVENING,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun actionIntent(ctx: Context, action: String, requestCode: Int): PendingIntent {
        val intent = Intent(ctx, IslandActionReceiver::class.java).setAction(action)
        return PendingIntent.getBroadcast(
            ctx,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    /**
     * 实时活动的 extras：Android 16 原生 Live Updates（requestPromotedOngoing + shortCriticalText）
     * 与小米 miui.focus.* 兜底字段。
     */
    private fun liveExtras(title: String, content: String, shortText: String): Bundle {
        // 系统短文本严格 ≤ 5 个字符（不要和 chronometer 的倒/正计时重复）
        val short = shortText.take(5)
        val focusParam = buildString {
            append("{\"business\":\"maobu_tongxing\",\"type\":\"live\",")
            append("\"title\":\"").append(escape(title)).append("\",")
            append("\"content\":\"").append(escape(content)).append("\",")
            append("\"isShowHighlight\":true,\"enableFloat\":true,")
            append("\"isShowMiuiNotification\":true,")
            append("\"smallIslandArea\":{\"title\":\"").append(escape(short)).append("\"},")
            append("\"bigIslandArea\":{\"title\":\"").append(escape(title)).append("\",")
            append("\"content\":\"").append(escape(content)).append("\"}}")
        }
        return Bundle().apply {
            putString("miui.focus.param", focusParam)
            putString("miui.focus.extra_param_v2", focusParam)
            putBoolean("miui.focus.show", true)
            putBoolean("android.requestPromotedOngoing", true)
            putString("android.shortCriticalText", short)
        }
    }

    /** 晚间提醒（非 ongoing）的 extras：小米 miui.focus.* 兜底 + Android 16 shortCriticalText。 */
    private fun eveningExtras(title: String, content: String): Bundle {
        val short = "晚间提醒"
        val focusParam = buildString {
            append("{\"business\":\"maobu_tongxing\",\"type\":\"brief\",")
            append("\"title\":\"").append(escape(title)).append("\",")
            append("\"content\":\"").append(escape(content)).append("\",")
            append("\"isShowHighlight\":true,\"enableFloat\":true,")
            append("\"isShowMiuiNotification\":true,")
            append("\"smallIslandArea\":{\"title\":\"").append(escape(short)).append("\"},")
            append("\"bigIslandArea\":{\"title\":\"").append(escape(title)).append("\",")
            append("\"content\":\"").append(escape(content)).append("\"}}")
        }
        return Bundle().apply {
            putString("miui.focus.param", focusParam)
            putString("miui.focus.extra_param_v2", focusParam)
            putBoolean("miui.focus.show", true)
            putString("android.shortCriticalText", short)
        }
    }

    /**
     * 展开态左侧的大图标：从应用图标安全转成适中尺寸 Bitmap，并缓存在内存（只生成一次）。
     * 取不到应用图标时退回 R.mipmap.ic_launcher；全部失败返回 null，不影响通知。
     */
    private fun liveLargeIcon(ctx: Context): Bitmap? {
        cachedLargeIcon?.let { return it }
        val size = (ctx.resources.displayMetrics.density * 48f).toInt().coerceAtLeast(96)
        val bmp = runCatching {
            val icon = ctx.packageManager.getApplicationIcon(ctx.applicationInfo)
            val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            icon.setBounds(0, 0, size, size)
            icon.draw(canvas)
            out
        }.getOrNull() ?: runCatching {
            BitmapFactory.decodeResource(ctx.resources, R.mipmap.ic_launcher)
                ?.let { Bitmap.createScaledBitmap(it, size, size, true) }
        }.getOrNull()
        if (bmp != null) cachedLargeIcon = bmp
        return bmp
    }

    private fun notify(ctx: Context, id: Int, n: android.app.Notification) {
        runCatching { ctx.getSystemService(NotificationManager::class.java)?.notify(id, n) }
    }

    private fun formatMmSs(totalSeconds: Int): String {
        val s = totalSeconds.coerceAtLeast(0)
        val m = s / 60
        val sec = s % 60
        return (if (m < 10) "0$m" else "$m") + ":" + (if (sec < 10) "0$sec" else "$sec")
    }

    private fun escape(s: String): String = s.replace("\\", "\\\\").replace("\"", "\\\"")
}
