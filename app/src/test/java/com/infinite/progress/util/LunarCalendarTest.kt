package com.infinite.progress.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class LunarCalendarTest {

    @Test
    fun convertsKnownNewYearAndLabaDates() {
        assertEquals(LunarCalendar.LunarDate(2024, 1, 1, false), LunarCalendar.from(LocalDate.of(2024, 2, 10)))
        assertEquals(LunarCalendar.LunarDate(2025, 1, 1, false), LunarCalendar.from(LocalDate.of(2025, 1, 29)))
        assertEquals(LunarCalendar.LunarDate(2026, 1, 1, false), LunarCalendar.from(LocalDate.of(2026, 2, 17)))
        assertEquals(LunarCalendar.LunarDate(2027, 1, 1, false), LunarCalendar.from(LocalDate.of(2027, 2, 6)))
        // 2025-01-07 = 甲辰年腊月初八
        assertEquals(LunarCalendar.LunarDate(2024, 12, 8, false), LunarCalendar.from(LocalDate.of(2025, 1, 7)))
        assertEquals("腊八", LunarCalendar.monthDayLabel(LocalDate.of(2025, 1, 7)))
    }

    @Test
    fun formatsLunarLabelsAndHomeDateLineWithYear() {
        // 2027-01-01 = 丙午年冬月廿四（周五）
        assertEquals(LunarCalendar.LunarDate(2026, 11, 24, false), LunarCalendar.from(LocalDate.of(2027, 1, 1)))
        assertEquals("冬月廿四", LunarCalendar.monthDayLabel(LocalDate.of(2027, 1, 1)))
        assertEquals("2027年1月1日 · 周五 · 冬月廿四", LunarCalendar.homeDateLine(LocalDate.of(2027, 1, 1)))

        // 腊八前一天是腊月初六（用户要的「初六」类月日写法）
        assertEquals("腊月初六", LunarCalendar.monthDayLabel(LocalDate.of(2025, 1, 5)))
        assertEquals("2025年1月7日 · 周二 · 腊八", LunarCalendar.homeDateLine(LocalDate.of(2025, 1, 7)))

        // 常见节日：春节 / 除夕
        assertEquals("春节", LunarCalendar.monthDayLabel(LocalDate.of(2026, 2, 17)))
        assertEquals("除夕", LunarCalendar.monthDayLabel(LocalDate.of(2024, 2, 9)))
    }

    @Test
    fun handlesLeapMonthAndOutOfRangeDates() {
        // 2023 年闰二月：2023-03-22 = 闰二月初一
        val leap = LunarCalendar.from(LocalDate.of(2023, 3, 22))
        assertEquals(LunarCalendar.LunarDate(2023, 2, 1, true), leap)
        assertTrue(leap!!.isLeapMonth)
        assertEquals("闰二月初一", LunarCalendar.monthDayLabel(LocalDate.of(2023, 3, 22)))

        // 超出 1900–2100 农历表范围：不崩溃、不显示农历，只保留公历
        assertNull(LunarCalendar.from(LocalDate.of(1899, 12, 31)))
        assertEquals("1899年12月31日 · 周日", LunarCalendar.homeDateLine(LocalDate.of(1899, 12, 31)))
    }
}
