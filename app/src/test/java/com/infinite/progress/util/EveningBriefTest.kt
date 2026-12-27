package com.infinite.progress.util

import com.infinite.progress.data.model.Task
import com.infinite.progress.data.model.TaskStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EveningBriefTest {
    private fun task(
        id: String,
        planDate: String,
        end: String? = null,
        status: TaskStatus = TaskStatus.ACTIVE,
        daily: Boolean = false,
    ) = Task(
        id = id,
        title = id,
        planDate = planDate,
        createdAt = 0L,
        status = status,
        planEndDate = end,
        daily = daily,
    )

    @Test
    fun todayUndoneStrictlyExcludesDailyTasks() {
        val tasks = listOf(
            task("normal", planDate = "2026-12-10"),
            task("daily", planDate = "2026-12-10", daily = true),
        )
        val s = eveningBriefStats(tasks, today = "2026-12-10", tomorrow = "2026-12-11")
        assertEquals(listOf("normal"), s.todayUndone.map { it.id })
        assertTrue("每日必做不得进入今日未做", s.todayUndone.none { it.daily })
    }

    @Test
    fun completedTasksAreNotCounted() {
        val tasks = listOf(
            task("done", planDate = "2026-12-10", status = TaskStatus.COMPLETED),
            task("archived", planDate = "2026-12-10", status = TaskStatus.ARCHIVED),
        )
        val s = eveningBriefStats(tasks, today = "2026-12-10", tomorrow = "2026-12-11")
        assertTrue(s.todayUndone.isEmpty())
        assertTrue(s.tomorrowTodo.isEmpty())
    }

    @Test
    fun tomorrowTodoAndNoDuplicateAcrossBuckets() {
        val tasks = listOf(
            task("today1", planDate = "2026-12-10"),
            task("tomorrow1", planDate = "2026-12-11"),
            task("span", planDate = "2026-12-09", end = "2026-12-12"), // 覆盖今天和明天
            task("spanTomorrow", planDate = "2026-12-11", end = "2026-12-15"),
            task("past", planDate = "2026-12-09"),
        )
        val s = eveningBriefStats(tasks, today = "2026-12-10", tomorrow = "2026-12-11")
        assertEquals(setOf("today1", "span"), s.todayUndone.map { it.id }.toSet())
        assertEquals(setOf("tomorrow1", "spanTomorrow"), s.tomorrowTodo.map { it.id }.toSet())
        // 同一任务不能同时算在今日未做和明日待办里（避免重复计数）
        assertTrue(s.todayUndone.map { it.id }.toSet().intersect(s.tomorrowTodo.map { it.id }.toSet()).isEmpty())
        assertEquals("未做 2 项 · 明日 2 项", s.summary)
    }

    @Test
    fun briefLinesTruncateWithSuffix() {
        val lines = eveningBriefLines((1..6).map { "任务$it" }, max = 4)
        assertEquals(5, lines.size)
        assertEquals("…等共 6 项", lines.last())
        assertEquals(listOf("（无）"), eveningBriefLines(emptyList()))
    }
}
