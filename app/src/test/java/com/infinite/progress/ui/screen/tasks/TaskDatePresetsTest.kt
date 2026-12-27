package com.infinite.progress.ui.screen.tasks

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class TaskDatePresetsTest {
    @Test
    fun presetsUseLogicalTodayWithMonthDay() {
        val today = LocalDate.of(2026, 12, 10)
        val p = taskDatePresets(today)
        assertEquals(3, p.size)
        assertEquals("今天（12/10）", p[0].label)
        assertEquals("2026-12-10", p[0].date)
        assertEquals("明天（12/11）", p[1].label)
        assertEquals("2026-12-11", p[1].date)
        assertEquals("后天（12/12）", p[2].label)
        assertEquals("2026-12-12", p[2].date)
    }

    @Test
    fun lateNightHintShownOnlyBeforeFourAm() {
        // 02:30 还属于逻辑上的前一天（04:00 日切）
        assertEquals(
            "当前按 04:00 日切，逻辑今天为 12/10",
            taskDateLogicalHint(LocalDateTime.of(2026, 12, 11, 2, 30)),
        )
        assertNull(taskDateLogicalHint(LocalDateTime.of(2026, 12, 11, 4, 0)))
        assertNull(taskDateLogicalHint(LocalDateTime.of(2026, 12, 11, 23, 0)))
    }
}
