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
import com.infinite.progress.data.model.Page
import com.infinite.progress.data.model.StatsOverview
import com.infinite.progress.data.model.Task
import com.infinite.progress.data.model.TaskQuery
import com.infinite.progress.data.model.TaskStatus
import com.infinite.progress.rust.NativeBridge
import java.io.File

/**
 * 桌面/负一屏小组件：今日进度 + 下一件事。
 *
 * 负一屏说明：这是标准 AppWidget，能否放进澎湃OS 负一屏取决于系统（部分机型只允许
 * 小米自家「智能助理」卡片），装不上时桌面仍可正常添加。
 */
class TodayWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        ids.forEach { id -> render(context, manager, id) }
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
            if (!NativeBridge.available) {
                NativeBridge.load()
                runCatching { NativeBridge.initDb(File(context.filesDir, "app.db").absolutePath) }
            }
        }

        private fun render(context: Context, manager: AppWidgetManager, id: Int) {
            // 先建一个带静态文字的 RemoteViews：即使下面取数据/原生库出错，
            // finally 里也一定会把它推上去，避免出现"透明占格 / 载入失败 / 卡桌面"。
            val views = RemoteViews(context.packageName, R.layout.widget_today)
            try {
                ensureNative(context)
                val overview = runCatching {
                    AppJson.decodeFromString(StatsOverview.serializer(), NativeBridge.statsOverview(System.currentTimeMillis()))
                }.getOrDefault(StatsOverview())
                val planned = overview.todayCompleted + overview.plannedToday
                val pct = if (planned > 0) overview.todayCompleted * 100 / planned else 100

                val nextTitles = runCatching {
                    val q = TaskQuery(
                        statuses = listOf(TaskStatus.ACTIVE),
                        planDateEq = java.time.LocalDate.now().toString(),
                        limit = 3,
                    )
                    val page = AppJson.decodeFromString(Page.serializer(Task.serializer()), NativeBridge.queryTasks(AppJson.encodeToString(TaskQuery.serializer(), q)))
                    page.items.map { it.title }
                }.getOrDefault(emptyList())

                views.setTextViewText(R.id.widget_pct, "$pct%")
                views.setTextViewText(
                    R.id.widget_progress,
                    if (planned > 0) "今天已完成 ${overview.todayCompleted} / $planned 项" else "今天还没有任务喵",
                )
                val taskIds = intArrayOf(R.id.widget_task1, R.id.widget_task2, R.id.widget_task3)
                if (nextTitles.isEmpty()) {
                    views.setTextViewText(R.id.widget_task1, "点开加一件今天的任务喵")
                    views.setViewVisibility(R.id.widget_task1, android.view.View.VISIBLE)
                    views.setViewVisibility(R.id.widget_task2, android.view.View.GONE)
                    views.setViewVisibility(R.id.widget_task3, android.view.View.GONE)
                } else {
                    taskIds.forEachIndexed { i, taskId ->
                        val title = nextTitles.getOrNull(i)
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
            } finally {
                views.setOnClickPendingIntent(R.id.widget_root, openApp(context))
                manager.updateAppWidget(id, views)
            }
        }

        private fun openApp(context: Context): PendingIntent {
            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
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
