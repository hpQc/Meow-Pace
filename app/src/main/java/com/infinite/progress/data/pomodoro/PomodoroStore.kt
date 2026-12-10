package com.infinite.progress.data.pomodoro

import com.infinite.progress.data.AppJson
import com.infinite.progress.data.DebugConfig
import com.infinite.progress.rust.NativeBridge
import com.infinite.progress.ui.screen.pomodoro.PomodoroRecord
import java.io.File
import kotlinx.serialization.builtins.ListSerializer

/**
 * 番茄钟落盘：**SQLite（schema v15）**。
 *
 * 为什么从 pomodoro.json 换过来：
 *  - 原来整个状态写成一个大 JSON，记录越多每次保存都要整体重写（写放大），文件也越来越大；
 *  - 现在整体状态（session/cycle/split，很小）存 `pomodoro_state` 单行，记录一条一行存 `pomodoro_record`，
 *    追加是 O(1) 插入、按 started_at 索引取最近 N 条、超上限按时间淘汰最旧；不会指数增长。
 *  - 数据跟着 app.db 走：debug 切到测试库时番茄钟自动隔离，不用再单独维护 pomodoro_test.json。
 *
 * 兼容旧数据：首次加载若 SQLite 为空且存在旧 `pomodoro.json`，自动导入一次并改名备份。
 * 记录主键 = 会话 id，[appendRecord] 去重 → 同一阶段重复结算只会留一条。
 */
class PomodoroStore(private val file: File) {

    private val maxRecords = 2000

    fun load(): PomodoroState {
        if (NativeBridge.available) {
            val raw = runCatching { NativeBridge.pomodoroLoadState() }.getOrDefault("{}")
            val meta = runCatching {
                AppJson.decodeFromString(PomodoroState.serializer(), raw)
            }.getOrElse { PomodoroState() }
            val records: List<StoredRecord> = runCatching {
                AppJson.decodeFromString(
                    ListSerializer(StoredRecord.serializer()),
                    NativeBridge.pomodoroListRecords(maxRecords.toLong()),
                )
            }.getOrElse { emptyList() }
            var state = meta.copy(records = records.sortedBy { it.startedAt })
            // 一次性迁移旧 JSON：仅在「真实库」且 SQLite 完全空白、旧文件存在时。
            // 测试库模式绝不能动真实 pomodoro.json（否则会把真实番茄历史导进测试库并改名，真实库就丢了）。
            if (!DebugConfig.onTestDb && raw == "{}" && records.isEmpty() && file.exists()) {
                val migrated = runCatching {
                    val legacy = AppJson.decodeFromString(PomodoroState.serializer(), file.readText())
                    NativeBridge.pomodoroSaveState(
                        AppJson.encodeToString(PomodoroState.serializer(), legacy.copy(records = emptyList())),
                    )
                    legacy.records.forEach { r ->
                        NativeBridge.pomodoroAppendRecord(
                            AppJson.encodeToString(StoredRecord.serializer(), r),
                            maxRecords.toLong(),
                        )
                    }
                    file.renameTo(File(file.absoluteFile.parentFile, file.name + ".migrated"))
                    legacy
                }.getOrNull()
                if (migrated != null) state = migrated
            }
            return state
        }
        // 原生库不可用（极端降级）：退回旧 JSON 文件读取
        if (!file.exists()) return PomodoroState()
        return runCatching {
            AppJson.decodeFromString(PomodoroState.serializer(), file.readText())
        }.getOrElse { PomodoroState() }
    }

    fun save(state: PomodoroState): Boolean {
        if (!NativeBridge.available) {
            return runCatching {
                file.writeText(AppJson.encodeToString(PomodoroState.serializer(), state))
                true
            }.getOrDefault(false)
        }
        return runCatching {
            // records 单独按条存在表里，这里只存整体状态，避免每次整体重写记录
            NativeBridge.pomodoroSaveState(
                AppJson.encodeToString(PomodoroState.serializer(), state.copy(records = emptyList())),
            )
            true
        }.getOrDefault(false)
    }

    /** 追加一条记录：id 已存在则原样返回（幂等）；超过上限按时间淘汰最旧的。 */
    fun appendRecord(state: PomodoroState, record: PomodoroRecord): PomodoroState {
        if (state.records.any { it.id == record.id }) return state
        val stored = record.toStored()
        if (NativeBridge.available) {
            runCatching {
                NativeBridge.pomodoroAppendRecord(
                    AppJson.encodeToString(StoredRecord.serializer(), stored),
                    maxRecords.toLong(),
                )
            }
        }
        val merged = (state.records + stored)
            .sortedBy { it.startedAt }
            .takeLast(maxRecords)
        return state.copy(records = merged)
    }
}
