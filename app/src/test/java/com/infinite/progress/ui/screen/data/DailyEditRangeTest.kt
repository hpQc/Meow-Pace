package com.infinite.progress.ui.screen.data

import org.junit.Assert.assertEquals
import org.junit.Test

/** 「每日任务 · 补签」日期范围：以逻辑日为终点往前推，含当日。 */
class DailyEditRangeTest {
    @Test
    fun todayRangeIsSingleDay() {
        assertEquals("2026-12-20", dailyEditRangeFrom("2026-12-20", DailyEditRange.TODAY))
    }

    @Test
    fun weekRangeCoversTodayAndPreviousSixDays() {
        assertEquals("2026-12-14", dailyEditRangeFrom("2026-12-20", DailyEditRange.WEEK))
    }

    @Test
    fun biweekRangeCoversTodayAndPreviousThirteenDays() {
        assertEquals("2026-12-07", dailyEditRangeFrom("2026-12-20", DailyEditRange.BIWEEK))
    }

    @Test
    fun rangeCrossesMonthBoundary() {
        assertEquals("2026-11-25", dailyEditRangeFrom("2026-12-01", DailyEditRange.WEEK))
    }
}
