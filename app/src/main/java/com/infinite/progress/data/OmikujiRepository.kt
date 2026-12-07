package com.infinite.progress.data

import com.infinite.progress.data.model.DataStats
import com.infinite.progress.data.model.OmikujiDraw
import com.infinite.progress.rust.NativeBridge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.builtins.ListSerializer

@Serializable
private data class DrawResult(val draws: List<OmikujiDraw> = emptyList(), val pity: Int = 0)

/** 每日抽签历史（最多 100 条，Rust 侧写入时裁剪）。 */
class RustOmikujiRepository {
    suspend fun save(draw: OmikujiDraw) = withContext(Dispatchers.IO) {
        if (!NativeBridge.available) return@withContext
        runCatching { NativeBridge.saveOmikuji(AppJson.encodeToString(OmikujiDraw.serializer(), draw)) }
        Unit
    }

    /** 抽签（逻辑在 Rust）：返回本次结果与抽完后的保底计数。 */
    suspend fun draw(count: Int, pity: Int, threshold: Int): Pair<List<OmikujiDraw>, Int> =
        withContext(Dispatchers.IO) {
            if (!NativeBridge.available) return@withContext emptyList<OmikujiDraw>() to pity
            runCatching {
                val args = """{"count":$count,"pity":$pity,"threshold":$threshold,"now":${System.currentTimeMillis()}}"""
                val r = AppJson.decodeFromString(DrawResult.serializer(), NativeBridge.drawOmikuji(args))
                r.draws to r.pity
            }.getOrDefault(emptyList<OmikujiDraw>() to pity)
        }

    suspend fun list(limit: Int = 100): List<OmikujiDraw> = withContext(Dispatchers.IO) {
        if (!NativeBridge.available) return@withContext emptyList()
        runCatching {
            AppJson.decodeFromString(ListSerializer(OmikujiDraw.serializer()), NativeBridge.listOmikuji(limit.toLong()))
        }.getOrDefault(emptyList())
    }

    suspend fun clear() = withContext(Dispatchers.IO) {
        if (!NativeBridge.available) return@withContext
        runCatching { NativeBridge.clearOmikuji() }
        Unit
    }

    suspend fun stats(): DataStats = withContext(Dispatchers.IO) {
        if (!NativeBridge.available) return@withContext DataStats()
        runCatching { AppJson.decodeFromString(DataStats.serializer(), NativeBridge.dataStats()) }
            .getOrDefault(DataStats())
    }
}
