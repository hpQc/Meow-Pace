package com.infinite.progress.data

import android.util.Log
import com.infinite.progress.data.model.RangeStats
import com.infinite.progress.rust.NativeBridge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val TAG = "StatsRepository"

/** 区间统计仓库：贴片卡片 / 数据页 / 练习汇总共用。 */
class StatsRepository {
    suspend fun range(from: String, to: String): RangeStats = withContext(Dispatchers.IO) {
        if (!NativeBridge.available) return@withContext RangeStats(from, to)
        runCatching { AppJson.decodeFromString(RangeStats.serializer(), NativeBridge.rangeStats(from, to)) }
            .onFailure { Log.w(TAG, "range($from..$to) failed", it) }
            .getOrDefault(RangeStats(from, to))
    }
}
