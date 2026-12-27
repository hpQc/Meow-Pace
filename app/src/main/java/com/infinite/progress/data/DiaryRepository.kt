package com.infinite.progress.data

import android.util.Log
import com.infinite.progress.data.model.DiaryEntry
import com.infinite.progress.rust.NativeBridge
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.encodeToString

private const val TAG = "DiaryRepository"

/**
 * 日记仓库（schema v19 / diary_entry）：维护一份全量内存快照 [all]。
 * 写操作只重查一次全表（跨 JNI 只传 JSON），避免多处重复全表查询。
 */
class DiaryRepository(private val scope: CoroutineScope) {

    private val _all = MutableStateFlow<List<DiaryEntry>>(emptyList())
    val all: StateFlow<List<DiaryEntry>> = _all.asStateFlow()
    private val writeMutex = Mutex()

    private val listSerializer = ListSerializer(DiaryEntry.serializer())

    init {
        scope.launch { reload() }
    }

    private suspend fun reload() = withContext(Dispatchers.IO) {
        if (!NativeBridge.available) return@withContext
        runCatching { AppJson.decodeFromString(listSerializer, NativeBridge.diaryList()) }
            .onFailure { Log.w(TAG, "reload failed", it) }
            .onSuccess { _all.value = it }
    }

    suspend fun refresh() = reload()

    /** 按逻辑日查某天的日记（Rust list_diary_entries_on）。 */
    suspend fun listOnDate(date: String): List<DiaryEntry> = withContext(Dispatchers.IO) {
        if (!NativeBridge.available) return@withContext emptyList()
        runCatching { AppJson.decodeFromString(listSerializer, NativeBridge.diaryListByDate(date)) }
            .onFailure { Log.w(TAG, "listOnDate($date) failed", it) }
            .getOrDefault(emptyList())
    }

    suspend fun upsert(entry: DiaryEntry) = writeMutex.withLock {
        withContext(Dispatchers.IO) {
            if (!NativeBridge.available) return@withContext
            runCatching { NativeBridge.diaryUpsert(AppJson.encodeToString(entry)) }
                .onFailure { Log.w(TAG, "upsert(${entry.id}) failed", it) }
        }
        reload()
    }

    suspend fun delete(id: String) = writeMutex.withLock {
        withContext(Dispatchers.IO) {
            if (!NativeBridge.available) return@withContext
            runCatching { NativeBridge.diaryDelete(id) }
                .onFailure { Log.w(TAG, "delete($id) failed", it) }
        }
        reload()
    }

    /**
     * 供 onDispose 这类「宿主即将销毁、无法挂起」的自动保存补存使用：
     * 用仓库自带的 app 级 [scope] 排队写库，不会随浮层销毁被 cancel。
     */
    fun upsertAsync(entry: DiaryEntry) {
        scope.launch { upsert(entry) }
    }

    fun deleteAsync(id: String) {
        scope.launch { delete(id) }
    }
}
