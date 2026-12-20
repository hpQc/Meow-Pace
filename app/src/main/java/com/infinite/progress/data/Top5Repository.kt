package com.infinite.progress.data

import android.util.Log
import com.infinite.progress.data.model.Top5Event
import com.infinite.progress.rust.NativeBridge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString

private const val TAG = "RustTop5Repository"

/**
 * 明日 TOP5 事件：今天先定下明天最重要的 5 件事，到期自动变成普通任务。
 */
interface Top5Repository {
    suspend fun list(date: String): List<Top5Event>
    suspend fun save(date: String, items: List<Top5Event>)
    /** 把到期（日期 <= today）的事件转成普通任务，返回新建数量。 */
    suspend fun convertDue(today: String): Int
}

class RustTop5Repository : Top5Repository {
    override suspend fun list(date: String): List<Top5Event> = withContext(Dispatchers.IO) {
        if (!NativeBridge.available) return@withContext emptyList()
        runCatching { AppJson.decodeFromString<List<Top5Event>>(NativeBridge.listTop5(date)) }
            .onFailure { Log.w(TAG, "list($date) failed", it) }
            .getOrDefault(emptyList())
    }

    override suspend fun save(date: String, items: List<Top5Event>) = withContext(Dispatchers.IO) {
        if (!NativeBridge.available) return@withContext
        runCatching {
            NativeBridge.saveTop5(date, AppJson.encodeToString(ListSerializer, items))
        }.onFailure { Log.w(TAG, "save($date) failed", it) }
        Unit
    }

    override suspend fun convertDue(today: String): Int = withContext(Dispatchers.IO) {
        if (!NativeBridge.available) return@withContext 0
        runCatching { NativeBridge.convertTop5(today).toInt() }
            .onFailure { Log.w(TAG, "convertDue($today) failed", it) }
            .getOrDefault(0)
    }

    private companion object {
        val ListSerializer = kotlinx.serialization.builtins.ListSerializer(Top5Event.serializer())
    }
}
