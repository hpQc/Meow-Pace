package com.infinite.progress.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class DateUtilsTest {

    @Test
    fun today_isIsoDate_and_matches_system() {
        val t = DateUtils.today()
        assertTrue(t, t.matches(Regex("\\d{4}-\\d{2}-\\d{2}")))
        assertEquals(LocalDate.now().toString(), t)
    }

    @Test
    fun isPast_true_only_for_strictly_earlier() {
        val past = LocalDate.now().minusDays(1).toString()
        assertTrue(DateUtils.isPast(past))
        assertFalse(DateUtils.isPast(DateUtils.today()))
    }

    @Test
    fun isToday_matches_only_today() {
        assertTrue(DateUtils.isToday(DateUtils.today()))
        assertFalse(DateUtils.isToday(LocalDate.now().plusDays(1).toString()))
    }

    @Test
    fun malformed_date_is_not_past() {
        assertFalse(DateUtils.isPast("not-a-date"))
    }
}
