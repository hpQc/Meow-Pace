package com.infinite.progress.data.pomodoro

import com.infinite.progress.data.AppJson
import com.infinite.progress.ui.screen.pomodoro.PomodoroRecord
import java.io.File

/**
 * 番茄钟落盘：单个 JSON 文件，原子写（先写 .tmp 再 rename）。
 * 写失败返回 false，由上层决定提示，不静默丢数据。
 * 记录主键 = 会话 id，[appendRecord] 去重 → 同一阶段重复结算只会留一条。
 */
class PomodoroStore(private val file: File) {

    private val maxRecords = 2000

    fun load(): PomodoroState {
        if (!file.exists()) return PomodoroState()
        return runCatching {
            AppJson.decodeFromString(PomodoroState.serializer(), file.readText())
        }.getOrElse { PomodoroState() }
    }

    fun save(state: PomodoroState): Boolean = runCatching {
        val tmp = File(file.absoluteFile.parentFile, "${file.name}.tmp")
        tmp.writeText(AppJson.encodeToString(PomodoroState.serializer(), state))
        if (file.exists() && !file.delete()) {
            // 删不掉就直接覆盖，仍比丢掉这次写入好
            file.writeText(tmp.readText())
            tmp.delete()
            return@runCatching true
        }
        tmp.renameTo(file)
    }.getOrDefault(false)

    /** 追加一条记录：id 已存在则原样返回（幂等）；超过上限按时间淘汰最旧的。 */
    fun appendRecord(state: PomodoroState, record: PomodoroRecord): PomodoroState {
        if (state.records.any { it.id == record.id }) return state
        val merged = (state.records + record.toStored())
            .sortedBy { it.startedAt }
            .takeLast(maxRecords)
        return state.copy(records = merged)
    }
}
