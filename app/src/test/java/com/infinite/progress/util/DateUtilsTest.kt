package com.infinite.progress.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class DateUtilsTest {

    @Test
    fun today_isIsoDate_and_matches_logical_today() {
        val t = DateUtils.today()
        assertTrue(t, t.matches(Regex("\\d{4}-\\d{2}-\\d{2}")))
        assertEquals(DateUtils.logicalToday(), t)
    }

    @Test
    fun logicalDay_boundary_is_4am() {
        // 03:59 仍算前一天，04:00 起进入新的一天
        assertEquals(LocalDate.of(2026, 12, 19), DateUtils.logicalDateOf(LocalDateTime.of(2026, 12, 20, 3, 59)))
        assertEquals(LocalDate.of(2026, 12, 20), DateUtils.logicalDateOf(LocalDateTime.of(2026, 12, 20, 4, 0)))
        assertEquals(LocalDate.of(2026, 12, 20), DateUtils.logicalDateOf(LocalDateTime.of(2026, 12, 20, 23, 59)))
    }

    @Test
    fun isPast_true_only_for_strictly_earlier() {
        val past = DateUtils.logicalTodayDate().minusDays(1).toString()
        assertTrue(DateUtils.isPast(past))
        assertFalse(DateUtils.isPast(DateUtils.today()))
    }

    @Test
    fun isToday_matches_only_today() {
        assertTrue(DateUtils.isToday(DateUtils.today()))
        assertFalse(DateUtils.isToday(DateUtils.logicalTodayDate().plusDays(1).toString()))
    }

    @Test
    fun malformed_date_is_not_past() {
        assertFalse(DateUtils.isPast("not-a-date"))
    }
}
