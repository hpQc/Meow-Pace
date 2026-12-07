package com.infinite.progress.ui.screen.workout

import com.infinite.progress.data.model.Exercise
import com.infinite.progress.data.model.ExercisePlan
import org.junit.Assert.assertEquals
import org.junit.Test

class WorkoutPlanTest {

    private fun exercise(createdAt: Long) = Exercise(
        id = "plank",
        name = "平板支撑",
        reps = 1,
        sets = 3,
        createdAt = createdAt,
    )

    @Test
    fun weekAdvancesEverySevenDays() {
        val now = 1_800_000_000_000L
        assertEquals(1, currentWeek(now, now))
        assertEquals(1, currentWeek(now - 6 * 86_400_000L, now))
        assertEquals(2, currentWeek(now - 7 * 86_400_000L, now))
        assertEquals(3, currentWeek(now - 15 * 86_400_000L, now))
    }

    @Test
    fun planOverridesExerciseTargetFromItsWeekOn() {
        val now = 1_800_000_000_000L
        val ex = exercise(now - 10 * 86_400_000L) // 第 2 周
        val plans = listOf(
            ExercisePlan("plank", week = 1, sets = 1, reps = 1),
            ExercisePlan("plank", week = 2, sets = 3, reps = 1),
        )
        assertEquals(3 to 1, effectiveTarget(ex, plans, week = 2))
        // 第 1 周仍然按第 1 周的计划
        assertEquals(1 to 1, effectiveTarget(ex, plans, week = 1))
    }

    @Test
    fun noPlanFallsBackToExerciseDefaults() {
        val ex = exercise(0L)
        assertEquals(3 to 1, effectiveTarget(ex, emptyList(), week = 5))
    }
}
