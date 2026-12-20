package com.infinite.progress.data

import android.util.Log
import com.infinite.progress.data.model.DayActivity
import com.infinite.progress.rust.NativeBridge
import com.infinite.progress.util.DateUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

private const val TAG = "RustPracticeRepository"

@Serializable
data class PracticeSummary(
    val totalDays: Int = 0,
    val totalSeconds: Long = 0,
    val firstDate: String? = null,
)

/** 节拍器练习记录（陪伴日期 / 热力图 / 概况）。 */
interface PracticeRepository {
    suspend fun log(seconds: Int)
    suspend fun summary(): PracticeSummary
    suspend fun days(year: Int): List<DayActivity>
}

class RustPracticeRepository : PracticeRepository {
    override suspend fun log(seconds: Int) = withContext(Dispatchers.IO) {
        if (!NativeBridge.available || seconds <= 0) return@withContext
        runCatching { NativeBridge.logPractice(DateUtils.today(), seconds.toLong()) }
            .onFailure { Log.w(TAG, "log($seconds s) failed", it) }
        Unit
    }

    override suspend fun summary(): PracticeSummary = withContext(Dispatchers.IO) {
        if (!NativeBridge.available) return@withContext PracticeSummary()
        runCatching { AppJson.decodeFromString<PracticeSummary>(NativeBridge.practiceSummary()) }
            .onFailure { Log.w(TAG, "summary failed", it) }
            .getOrDefault(PracticeSummary())
    }

    override suspend fun days(year: Int): List<DayActivity> = withContext(Dispatchers.IO) {
        if (!NativeBridge.available) return@withContext emptyList()
        runCatching { AppJson.decodeFromString<List<DayActivity>>(NativeBridge.practiceDays(year)) }
            .onFailure { Log.w(TAG, "days($year) failed", it) }
            .getOrDefault(emptyList())
    }
}
