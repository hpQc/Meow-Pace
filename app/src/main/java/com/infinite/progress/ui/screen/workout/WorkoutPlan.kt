package com.infinite.progress.ui.screen.workout

import com.infinite.progress.data.model.Exercise
import com.infinite.progress.data.model.ExercisePlan

/**
 * 训练计划的周次：从动作创建那天算起，每 7 天进一周（第 1 周 = 创建后第一周）。
 */
fun currentWeek(createdAt: Long, now: Long = System.currentTimeMillis()): Int {
    if (createdAt <= 0L) return 1
    val days = ((now - createdAt) / 86_400_000L).toInt().coerceAtLeast(0)
    return days / 7 + 1
}

/**
 * 本周该做多少：取「week <= 当前周」里最大的那条计划；
 * 没有计划就退回动作自身的组数/个数。
 */
fun effectiveTarget(
    exercise: Exercise,
    plans: List<ExercisePlan>,
    week: Int = currentWeek(exercise.createdAt),
): Pair<Int, Int> {
    val applicable = plans.filter { it.week <= week }.maxByOrNull { it.week }
    return (applicable?.sets ?: exercise.sets) to (applicable?.reps ?: exercise.reps)
}
