package com.infinite.progress.ui.screen.tasks

import com.infinite.progress.data.model.Task
import com.infinite.progress.data.model.TaskStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskGroupingTest {
    private fun task(
        id: String,
        planDate: String,
        end: String? = null,
        status: TaskStatus = TaskStatus.ACTIVE,
    ) = Task(
        id = id,
        title = id,
        planDate = planDate,
        createdAt = 0L,
        status = status,
        planEndDate = end,
    )

    @Test
    fun rangeTaskGoesToLongTermNotCheckin() {
        val groups = groupActiveTasks(
            listOf(
                task("goal", planDate = "2026-12-05", end = "2027-01-15"),
                task("todayTask", planDate = "2026-12-03"),
            ),
            today = "2026-12-03",
        )
        assertEquals(listOf("goal"), groups.longTerm.map { it.id })
        assertEquals(listOf("todayTask"), groups.today.map { it.id })
        assertTrue(groups.overdue.isEmpty())
        assertTrue(groups.future.isEmpty())
    }

    @Test
    fun singleDayTasksBucketByToday() {
        val groups = groupActiveTasks(
            listOf(
                task("past", planDate = "2026-12-01"),
                task("now", planDate = "2026-12-03"),
                task("later", planDate = "2026-12-09"),
            ),
            today = "2026-12-03",
        )
        assertEquals(listOf("past"), groups.overdue.map { it.id })
        assertEquals(listOf("now"), groups.today.map { it.id })
        assertEquals(listOf("later"), groups.future.map { it.id })
    }

    @Test
    fun nonActiveRangeTaskIsNotLongTerm() {
        val groups = groupActiveTasks(
            listOf(task("done", planDate = "2026-12-05", end = "2027-01-15", status = TaskStatus.COMPLETED)),
            today = "2026-12-03",
        )
        assertTrue(groups.longTerm.isEmpty())
    }

    @Test
    fun resolveTimeRangeSingleVsRange() {
        assertEquals("2026-12-10" to null, resolveTimeRange("2026-12-10", "2026-12-10"))
        assertEquals("2026-12-05" to "2027-01-15", resolveTimeRange("2026-12-05", "2027-01-15"))
        val (_, end) = resolveTimeRange("2026-12-05", "2026-12-05")
        assertNull(end)
    }

    @Test
    fun dailyTaskGoesToTodayAndRosterButDoneGoesToCompleted() {
        val groups = groupActiveTasks(
            listOf(
                Task(id = "doneDaily", title = "doneDaily", planDate = "2026-12-03", createdAt = 0, daily = true, lastDoneDate = "2026-12-03"),
                Task(id = "pendingDaily", title = "pendingDaily", planDate = "2026-12-03", createdAt = 0, daily = true, lastDoneDate = null),
                Task(id = "normal", title = "normal", planDate = "2026-12-03", createdAt = 0),
            ),
            today = "2026-12-03",
        )
        // 今天待做的每日必做进入「今天打卡」主区（和单日任务一起打卡）；已完成的不再进今天打卡
        assertEquals(listOf("normal", "pendingDaily"), groups.today.map { it.id }.sorted())
        // 「每日任务」分类是全部每日必做的总览（含今天已完成的）
        assertEquals(listOf("doneDaily", "pendingDaily"), groups.daily.map { it.id }.sorted())
        // 今天已完成的每日必做并入「已完成」，避免完成动效后残留空白行
        assertEquals(listOf("doneDaily"), groups.dailyDone.map { it.id })
    }

    @Test
    fun futureDailyDoesNotLeakIntoToday() {
        val groups = groupActiveTasks(
            listOf(
                Task(id = "tomorrowDaily", title = "tomorrowDaily", planDate = "2026-12-04", createdAt = 0, daily = true),
            ),
            today = "2026-12-03",
        )
        // 开始日设成明天的每日任务不该出现在今天打卡 / 每日总览里，应进「未来」
        assertTrue(groups.today.isEmpty())
        assertTrue(groups.daily.isEmpty())
        assertEquals(listOf("tomorrowDaily"), groups.future.map { it.id })
    }

    @Test
    fun groupTasksByDate_groupsByPlanDate_descending() {
        val groups = groupTasksByDate(
            listOf(
                task("a", "2026-12-01"),
                task("b", "2026-12-03"),
                task("c", "2026-12-01"),
            ),
        )
        assertEquals(listOf("2026-12-03", "2026-12-01"), groups.map { it.date })
        assertEquals(listOf("b"), groups[0].tasks.map { it.id })
        assertEquals(listOf("a", "c"), groups[1].tasks.map { it.id })
    }

    @Test
    fun dateQuickRanges_covers_today_yesterday_week_month_year_lastYear() {
        val quick = dateQuickRanges("2026-12-20")
        assertEquals(listOf("今天", "昨天", "近 7 天", "本月", "今年", "去年"), quick.map { it.first })
        assertEquals(Triple("今天", "2026-12-20", "2026-12-20"), quick[0])
        assertEquals(Triple("昨天", "2026-12-19", "2026-12-19"), quick[1])
        assertEquals(Triple("近 7 天", "2026-12-14", "2026-12-20"), quick[2])
        assertEquals(Triple("本月", "2026-12-01", "2026-12-31"), quick[3])
        assertEquals(Triple("今年", "2026-01-01", "2026-12-31"), quick[4])
        assertEquals(Triple("去年", "2025-01-01", "2025-12-31"), quick[5])
    }
}
