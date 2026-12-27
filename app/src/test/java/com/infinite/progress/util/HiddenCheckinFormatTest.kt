package com.infinite.progress.util

import com.infinite.progress.data.model.HiddenCheckinLog
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class HiddenCheckinFormatTest {
    private fun millis(y: Int, mo: Int, d: Int, h: Int, mi: Int): Long =
        LocalDateTime.of(y, mo, d, h, mi).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    @Test
    fun relativeDayText() {
        assertEquals("今天", hiddenCheckinRelativeDay("2026-12-10", "2026-12-10"))
        assertEquals("昨天", hiddenCheckinRelativeDay("2026-12-09", "2026-12-10"))
        assertEquals("3 天前", hiddenCheckinRelativeDay("2026-12-07", "2026-12-10"))
    }

    @Test
    fun lastCheckinText_and_never() {
        assertEquals("尚未打卡", hiddenCheckinLastCheckinText(null, "2026-12-10"))

        val last = HiddenCheckinLog(
            id = "l1",
            itemId = "i1",
            date = "2026-12-07",
            timestamp = millis(2026, 12, 7, 8, 30),
        )
        assertEquals("3 天前 · 12-07 08:30", hiddenCheckinLastCheckinText(last, "2026-12-10"))
        assertEquals("今天 · 12-10 09:12", hiddenCheckinLastCheckinText(last.copy(date = "2026-12-10", timestamp = millis(2026, 12, 10, 9, 12)), "2026-12-10"))
    }

    @Test
    fun timestampFormatIsMonthDayHourMinute() {
        assertEquals("12-07 08:30", hiddenCheckinTimestampText(millis(2026, 12, 7, 8, 30)))
    }
}
