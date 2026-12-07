package com.infinite.progress.data

import com.infinite.progress.data.model.DayActivity
import com.infinite.progress.data.model.Task
import com.infinite.progress.data.model.TaskQuery
import com.infinite.progress.data.model.TaskStatus
import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 校验 Kotlin↔Rust 的 JSON 契约：camelCase 字段名、encodeDefaults 保证 required 字段不被省略、
 * 枚举以名称大写序列化。这些是跨 JNI 正确性的关键不变量。
 */
class AppJsonTest {

    private fun sample() = Task(
        id = "x",
        title = "t",
        planDate = "2026-12-02",
        createdAt = 1L,
    )

    @Test
    fun task_json_uses_camel_case_and_keeps_required_fields() {
        val s = AppJson.encodeToString(Task.serializer(), sample())
        assertTrue(s, s.contains("\"planDate\""))
        assertTrue(s, s.contains("\"createdAt\""))
        assertTrue(s, s.contains("\"linkedPrevId\":null"))
        // encodeDefaults=true：priority 有默认值也必须出现，否则 Rust required 字段反序列化失败
        assertTrue(s, s.contains("\"priority\":\"MEDIUM\""))
        assertTrue(s, s.contains("\"status\":\"ACTIVE\""))
    }

    @Test
    fun task_query_encodes_filters_and_enums() {
        val q = TaskQuery(statuses = listOf(TaskStatus.ACTIVE), limit = 10)
        val s = AppJson.encodeToString(TaskQuery.serializer(), q)
        assertTrue(s, s.contains("\"statuses\":[\"ACTIVE\"]"))
        assertTrue(s, s.contains("\"limit\":10"))
    }

    @Test
    fun day_activity_roundtrips() {
        val d = DayActivity("2026-12-02", 3, 3)
        val s = AppJson.encodeToString(DayActivity.serializer(), d)
        assertEquals(d, AppJson.decodeFromString(DayActivity.serializer(), s))
    }
}
