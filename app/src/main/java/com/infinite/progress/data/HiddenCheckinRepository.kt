package com.infinite.progress.data

import android.util.Log
import com.infinite.progress.data.model.DayActivity
import com.infinite.progress.data.model.HiddenCheckinItem
import com.infinite.progress.data.model.HiddenCheckinLog
import com.infinite.progress.rust.NativeBridge
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.encodeToString

private const val TAG = "HiddenCheckinRepository"
private const val ALL_DATES_FROM = "0000-01-01"
private const val ALL_DATES_TO = "9999-12-31"

/**
 * 隐藏打卡仓库（schema v19 / hidden_checkin_item + hidden_checkin_log）。
 *
 * 维护两份内存快照：项目列表 [items] 与全部打卡记录 [logs]（按 timestamp 倒序）。
 * 「上次打卡」= 该 item 的 logs 里 timestamp 最大的一条；也提供 Rust 侧 last_log 查询兜底。
 */
class HiddenCheckinRepository(private val scope: CoroutineScope) {

    private val _items = MutableStateFlow<List<HiddenCheckinItem>>(emptyList())
    val items: StateFlow<List<HiddenCheckinItem>> = _items.asStateFlow()

    private val _logs = MutableStateFlow<List<HiddenCheckinLog>>(emptyList())
    val logs: StateFlow<List<HiddenCheckinLog>> = _logs.asStateFlow()

    private val itemSerializer = ListSerializer(HiddenCheckinItem.serializer())
    private val logSerializer = ListSerializer(HiddenCheckinLog.serializer())

    init {
        scope.launch { reload() }
    }

    private suspend fun reload() = withContext(Dispatchers.IO) {
        if (!NativeBridge.available) return@withContext
        runCatching { AppJson.decodeFromString(itemSerializer, NativeBridge.hiddenCheckinList()) }
            .onFailure { Log.w(TAG, "reload items failed", it) }
            .onSuccess { _items.value = it }
        runCatching {
            AppJson.decodeFromString(
                logSerializer,
                NativeBridge.hiddenCheckinLogs("", ALL_DATES_FROM, ALL_DATES_TO),
            )
        }
            .onFailure { Log.w(TAG, "reload logs failed", it) }
            .onSuccess { _logs.value = it }
    }

    suspend fun refresh() = reload()

    suspend fun upsertItem(item: HiddenCheckinItem) {
        withContext(Dispatchers.IO) {
            if (!NativeBridge.available) return@withContext
            runCatching { NativeBridge.hiddenCheckinUpsert(AppJson.encodeToString(item)) }
                .onFailure { Log.w(TAG, "upsertItem(${item.id}) failed", it) }
        }
        reload()
    }

    suspend fun deleteItem(id: String) {
        withContext(Dispatchers.IO) {
            if (!NativeBridge.available) return@withContext
            runCatching { NativeBridge.hiddenCheckinDelete(id) }
                .onFailure { Log.w(TAG, "deleteItem($id) failed", it) }
        }
        reload()
    }

    /** 打卡 / 补打卡共用：date 为逻辑日，timestamp 为实际时间或补签时间。 */
    suspend fun saveLog(log: HiddenCheckinLog) {
        withContext(Dispatchers.IO) {
            if (!NativeBridge.available) return@withContext
            runCatching { NativeBridge.hiddenCheckinSaveLog(AppJson.encodeToString(log)) }
                .onFailure { Log.w(TAG, "saveLog(${log.id}) failed", it) }
        }
        reload()
    }

    suspend fun deleteLog(id: String) {
        withContext(Dispatchers.IO) {
            if (!NativeBridge.available) return@withContext
            runCatching { NativeBridge.hiddenCheckinDeleteLog(id) }
                .onFailure { Log.w(TAG, "deleteLog($id) failed", it) }
        }
        reload()
    }

    /** 某项目最后一次打卡记录（Rust 按 timestamp 倒序取一条）；无记录返回 null。 */
    suspend fun lastLog(itemId: String): HiddenCheckinLog? = withContext(Dispatchers.IO) {
        if (!NativeBridge.available) return@withContext null
        runCatching {
            val raw = NativeBridge.hiddenCheckinLastLog(itemId)
            if (raw.isBlank()) null else AppJson.decodeFromString(HiddenCheckinLog.serializer(), raw)
        }.onFailure { Log.w(TAG, "lastLog($itemId) failed", it) }.getOrNull()
    }

    /** 某年每日隐藏打卡次数汇总（含 level，独立热力图 / 主热力图标记用）。 */
    suspend fun days(year: Int): List<DayActivity> = withContext(Dispatchers.IO) {
        if (!NativeBridge.available) return@withContext emptyList()
        runCatching {
            AppJson.decodeFromString(ListSerializer(DayActivity.serializer()), NativeBridge.hiddenCheckinDays(year))
        }.onFailure { Log.w(TAG, "days($year) failed", it) }.getOrDefault(emptyList())
    }
}
