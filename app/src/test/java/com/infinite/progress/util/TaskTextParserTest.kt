package com.infinite.progress.util

import com.infinite.progress.data.model.Priority
import org.junit.Assert.assertEquals
import org.junit.Test

class TaskTextParserTest {

    @Test
    fun parsesMarkdownChecklistWithDates() {
        val text = """
            ## 明天
            - [ ] 写周报 2026-12-05
            - 跑步 明天 高优先级
            1. 读书 12月6日
            ---
        """.trimIndent()
        val list = TaskTextParser.parse(text, today = "2026-12-04")
        assertEquals(3, list.size)
        assertEquals("写周报", list[0].title)
        assertEquals("2026-12-05", list[0].planDate)
        assertEquals("跑步", list[1].title)
        assertEquals("2026-12-05", list[1].planDate)
        assertEquals(Priority.HIGH, list[1].priority)
        assertEquals("读书", list[2].title)
        assertEquals("2026-12-06", list[2].planDate)
    }

    @Test
    fun parsesPlainSpokenSentence() {
        val list = TaskTextParser.parse("明天上午写周报，后天交材料", today = "2026-12-04")
        assertEquals(1, list.size)
        assertEquals("2026-12-05", list[0].planDate)
    }

    @Test
    fun defaultDateIsTodayAndDuplicatesCollapse() {
        val list = TaskTextParser.parse("买菜\n- 买菜\n\n", today = "2026-12-04")
        assertEquals(1, list.size)
        assertEquals("2026-12-04", list[0].planDate)
    }

    @Test
    fun urgentMarkerSetsPriority() {
        val list = TaskTextParser.parse("- 交房租 紧急", today = "2026-12-04")
        assertEquals(Priority.URGENT, list.single().priority)
        assertEquals("交房租", list.single().title)
    }
}
