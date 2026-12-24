package com.infinite.progress.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.infinite.progress.MainActivity
import com.infinite.progress.R
import com.infinite.progress.data.AppJson
import com.infinite.progress.data.DebugConfig
import com.infinite.progress.data.model.Page
import com.infinite.progress.data.model.StatsOverview
import com.infinite.progress.data.model.Task
import com.infinite.progress.data.model.TaskQuery
import com.infinite.progress.data.model.TaskStatus
import com.infinite.progress.rust.NativeBridge
import com.infinite.progress.util.DateUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 桌面/负一屏小组件：今日进度 + 下一件事。
 *
 * 负一屏说明：这是标准 AppWidget，能否放进澎湃OS 负一屏取决于系统（部分机型只允许
 * 小米自家「智能助理」卡片），装不上时桌面仍可正常添加。
 */
class TodayWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        // goAsync：把一次广播的存活期延长到后台渲染完成，避免 render 里的原生库/DB 查询
        // 卡在广播接收器主线程上。Widget 进程冷启动时 ServiceLocator 可能尚未 init，
        // 因此用轻量独立的 Dispatchers.IO 协程，而不是复用 appScope。
        val appContext = context.applicationContext
        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                // 与 refresh() 一致：render 内部已有 try/finally 兜底，这里再包一层 runCatching，
                // 避免 updateAppWidget 等极端异常从协程逃逸成未捕获异常导致进程崩溃。
                runCatching { ids.forEach { id -> render(appContext, manager, id) } }
            } finally {
                pendingResult.finish()
            }
        }
    }

    // 小组件被拉大/缩小：按新尺寸重新渲染，把更多任务填进空位
    override fun onAppWidgetOptionsChanged(
        context: Context,
        manager: AppWidgetManager,
        id: Int,
        newOptions: android.os.Bundle,
    ) {
        val appContext = context.applicationContext
        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                runCatching { render(appContext, manager, id) }
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        /** 数据变化后由 App 主动刷新（桌面组件不会自己读库）。 */
        fun refresh(context: Context) {
            runCatching {
                val manager = AppWidgetManager.getInstance(context) ?: return
                val ids = manager.getAppWidgetIds(ComponentName(context, TodayWidgetProvider::class.java))
                ids.forEach { id -> render(context, manager, id) }
            }
        }

        private fun ensureNative(context: Context) {
            DebugConfig.init(context)
            if (!NativeBridge.available) {
                NativeBridge.load()
                runCatching { NativeBridge.initDb(DebugConfig.dbPath(context.filesDir.absolutePath)) }
            }
        }

        private fun render(context: Context, manager: AppWidgetManager, id: Int) {
            // 先建一个带静态文字的 RemoteViews：即使下面取数据/原生库出错，
            // finally 里也一定会把它推上去，避免出现"透明占格 / 载入失败 / 卡桌面"。
            val views = RemoteViews(context.packageName, R.layout.widget_today)
            val taskIds = intArrayOf(
                R.id.widget_task1, R.id.widget_task2, R.id.widget_task3,
                R.id.widget_task4, R.id.widget_task5, R.id.widget_task6,
            )
            try {
                ensureNative(context)
                // 按小组件实际高度决定显示几条任务：拉大就多显示，把多出来的空位填满
                val opts = runCatching { manager.getAppWidgetOptions(id) }.getOrNull()
                val minH = opts?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 110) ?: 110
                val slots = when {
                    minH <= 120 -> 2
                    minH <= 180 -> 3
                    minH <= 240 -> 4
                    minH <= 300 -> 5
                    else -> 6
                }

                val overview = runCatching {
                    AppJson.decodeFromString(StatsOverview.serializer(), NativeBridge.statsOverview(System.currentTimeMillis()))
                }.getOrDefault(StatsOverview())

                // 待办列表：只列「今天还没做」的。
                // 关键修复：每日任务完成后仍是 ACTIVE（只靠 last_done_date 标记今天已做），
                // 若只按 status=ACTIVE + planDate=今天 查询，会把今天已完成的每日任务也列出来 → 小组件显示错误。
                // 这里改为取全部活跃任务后按"今天是否应做且未做"过滤；同时不依赖 plan_date 已被推进，
                // 所以次日即使 App 没打开（滚动尚未跑）也能正确显示今天该做的每日任务。
                val today = DateUtils.logicalToday()
                val pendingTitles = runCatching {
                    val q = TaskQuery(statuses = listOf(TaskStatus.ACTIVE), limit = 200)
                    val page = AppJson.decodeFromString(
                        Page.serializer(Task.serializer()),
                        NativeBridge.queryTasks(AppJson.encodeToString(TaskQuery.serializer(), q)),
                    )
                    page.items.filter { t ->
                        when {
                            t.daily -> t.lastDoneDate != today && t.planDate <= today
                            t.planEndDate != null -> t.planEndDate == today
                            else -> t.planDate == today
                        }
                    }.sortedWith(compareBy<Task> { it.sort }.thenByDescending { it.createdAt })
                        .map { it.title }
                }.getOrDefault(emptyList())

                val doneToday = overview.todayCompleted
                val planned = doneToday + pendingTitles.size
                val pct = if (planned > 0) doneToday * 100 / planned else 100
                val nextTitles = pendingTitles

                views.setTextViewText(R.id.widget_title, "喵步同行")
                views.setTextViewText(R.id.widget_pct, "$pct%")
                views.setTextViewText(
                    R.id.widget_progress,
                    if (planned > 0) "今天已完成 $doneToday / $planned 项" else "今天还没有任务喵",
                )
                if (nextTitles.isEmpty()) {
                    views.setTextViewText(
                        R.id.widget_task1,
                        if (doneToday > 0) "今天的任务都完成啦喵" else "点开加一件今天的任务喵",
                    )
                    views.setViewVisibility(R.id.widget_task1, android.view.View.VISIBLE)
                    for (i in 1 until taskIds.size) {
                        views.setViewVisibility(taskIds[i], android.view.View.GONE)
                    }
                } else {
                    taskIds.forEachIndexed { i, taskId ->
                        val title = if (i < slots) nextTitles.getOrNull(i) else null
                        if (title != null) {
                            views.setTextViewText(taskId, "· $title")
                            views.setViewVisibility(taskId, android.view.View.VISIBLE)
                        } else {
                            views.setViewVisibility(taskId, android.view.View.GONE)
                        }
                    }
                }
            } catch (_: Throwable) {
                views.setTextViewText(R.id.widget_title, "喵步同行")
                views.setTextViewText(R.id.widget_pct, "--")
                views.setTextViewText(R.id.widget_progress, "打开 App 看看今日任务喵")
                views.setViewVisibility(R.id.widget_task2, android.view.View.GONE)
                views.setViewVisibility(R.id.widget_task3, android.view.View.GONE)
                views.setViewVisibility(R.id.widget_task4, android.view.View.GONE)
                views.setViewVisibility(R.id.widget_task5, android.view.View.GONE)
                views.setViewVisibility(R.id.widget_task6, android.view.View.GONE)
            } finally {
                views.setOnClickPendingIntent(R.id.widget_root, openApp(context))
                manager.updateAppWidget(id, views)
            }
        }

        private fun openApp(context: Context): PendingIntent {
            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            return PendingIntent.getActivity(
                context,
                0,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }
    }
}
