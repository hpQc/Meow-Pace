package com.infinite.progress.data

import android.util.Log
import com.infinite.progress.data.model.DayActivity
import com.infinite.progress.data.model.Exercise
import com.infinite.progress.data.model.ExercisePlan
import com.infinite.progress.data.model.WorkoutEntry
import com.infinite.progress.data.model.WorkoutSummary
import com.infinite.progress.rust.NativeBridge
import com.infinite.progress.util.DateUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString

private const val TAG = "RustWorkoutRepository"

/** 运动打卡：动作定义 + 每组的打卡记录（导出/导入随 app.db 一起走）。 */
interface WorkoutRepository {
    suspend fun exercises(): List<Exercise>
    suspend fun saveExercise(e: Exercise)
    suspend fun deleteExercise(id: String)
    suspend fun plans(exerciseId: String): List<ExercisePlan>
    suspend fun savePlan(p: ExercisePlan)
    suspend fun deletePlan(exerciseId: String, week: Int)
    suspend fun logSet(entry: WorkoutEntry)
    /** 休息日也算训练日（记一条标记，计入训练天数与热力图）。 */
    suspend fun markRest(exerciseId: String, date: String)
    suspend fun deleteSet(id: String)
    suspend fun todayEntries(): List<WorkoutEntry>
    /** 指定日期的打卡记录（「隔天」判断昨天是否已完成用）。 */
    suspend fun entriesOn(date: String): List<WorkoutEntry>
    suspend fun days(year: Int): List<DayActivity>
    suspend fun summary(): WorkoutSummary
}

class RustWorkoutRepository : WorkoutRepository {

    override suspend fun exercises(): List<Exercise> = withContext(Dispatchers.IO) {
        if (!NativeBridge.available) return@withContext emptyList()
        runCatching { AppJson.decodeFromString<List<Exercise>>(NativeBridge.listExercises()) }
            .onFailure { Log.w(TAG, "exercises failed", it) }
            .getOrDefault(emptyList())
    }

    override suspend fun saveExercise(e: Exercise) = withContext(Dispatchers.IO) {
        if (!NativeBridge.available) return@withContext
        runCatching { NativeBridge.upsertExercise(AppJson.encodeToString(Exercise.serializer(), e)) }
            .onFailure { Log.w(TAG, "saveExercise(${e.id}) failed", it) }
        Unit
    }

    override suspend fun deleteExercise(id: String) = withContext(Dispatchers.IO) {
        if (!NativeBridge.available) return@withContext
        runCatching { NativeBridge.deleteExercise(id) }
            .onFailure { Log.w(TAG, "deleteExercise($id) failed", it) }
        Unit
    }

    override suspend fun plans(exerciseId: String): List<ExercisePlan> = withContext(Dispatchers.IO) {
        if (!NativeBridge.available) return@withContext emptyList()
        runCatching { AppJson.decodeFromString<List<ExercisePlan>>(NativeBridge.listPlans(exerciseId)) }
            .onFailure { Log.w(TAG, "plans($exerciseId) failed", it) }
            .getOrDefault(emptyList())
    }

    override suspend fun savePlan(p: ExercisePlan) = withContext(Dispatchers.IO) {
        if (!NativeBridge.available) return@withContext
        runCatching { NativeBridge.savePlan(AppJson.encodeToString(ExercisePlan.serializer(), p)) }
            .onFailure { Log.w(TAG, "savePlan(${p.exerciseId}#${p.week}) failed", it) }
        Unit
    }

    override suspend fun deletePlan(exerciseId: String, week: Int) = withContext(Dispatchers.IO) {
        if (!NativeBridge.available) return@withContext
        runCatching { NativeBridge.deletePlan(exerciseId, week.toLong()) }
            .onFailure { Log.w(TAG, "deletePlan($exerciseId#$week) failed", it) }
        Unit
    }

    override suspend fun logSet(entry: WorkoutEntry) = withContext(Dispatchers.IO) {
        if (!NativeBridge.available) return@withContext
        runCatching {
            NativeBridge.logWorkout(entry.id, entry.exerciseId, DateUtils.today(), entry.reps.toLong(), entry.at)
        }.onFailure { Log.w(TAG, "logSet(${entry.id}) failed", it) }
        Unit
    }

    override suspend fun markRest(exerciseId: String, date: String) = withContext(Dispatchers.IO) {
        if (!NativeBridge.available) return@withContext
        runCatching { NativeBridge.logWorkoutRest(exerciseId, date, System.currentTimeMillis()) }
            .onFailure { Log.w(TAG, "markRest($exerciseId, $date) failed", it) }
        Unit
    }

    override suspend fun deleteSet(id: String) = withContext(Dispatchers.IO) {
        if (!NativeBridge.available) return@withContext
        runCatching { NativeBridge.deleteWorkoutLog(id) }
            .onFailure { Log.w(TAG, "deleteSet($id) failed", it) }
        Unit
    }

    override suspend fun todayEntries(): List<WorkoutEntry> = withContext(Dispatchers.IO) {
        if (!NativeBridge.available) return@withContext emptyList()
        runCatching { AppJson.decodeFromString<List<WorkoutEntry>>(NativeBridge.workoutLogs(DateUtils.today())) }
            .onFailure { Log.w(TAG, "todayEntries failed", it) }
            .getOrDefault(emptyList())
    }

    override suspend fun entriesOn(date: String): List<WorkoutEntry> = withContext(Dispatchers.IO) {
        if (!NativeBridge.available) return@withContext emptyList()
        runCatching { AppJson.decodeFromString<List<WorkoutEntry>>(NativeBridge.workoutLogs(date)) }
            .onFailure { Log.w(TAG, "entriesOn($date) failed", it) }
            .getOrDefault(emptyList())
    }

    override suspend fun days(year: Int): List<DayActivity> = withContext(Dispatchers.IO) {
        if (!NativeBridge.available) return@withContext emptyList()
        runCatching { AppJson.decodeFromString<List<DayActivity>>(NativeBridge.workoutDays(year)) }
            .onFailure { Log.w(TAG, "days($year) failed", it) }
            .getOrDefault(emptyList())
    }

    override suspend fun summary(): WorkoutSummary = withContext(Dispatchers.IO) {
        if (!NativeBridge.available) return@withContext WorkoutSummary()
        runCatching { AppJson.decodeFromString<WorkoutSummary>(NativeBridge.workoutSummary(DateUtils.today())) }
            .onFailure { Log.w(TAG, "summary failed", it) }
            .getOrDefault(WorkoutSummary())
    }
}
