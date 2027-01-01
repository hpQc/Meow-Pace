package com.infinite.progress.util

import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * 农历日期换算（1900-01-31 起，覆盖 1900–2100 年）。
 *
 * 使用经典 `lunarInfo` 位表（每年一个 20 位十六进制数）：
 * - bit 0..3：闰月月份（0 = 无闰月）；
 * - bit 16：闰月大小（1 = 30 天，0 = 29 天）；
 * - bit 15..4：正月至十二月的月大小（1 = 30 天，0 = 29 天）。
 * 纯 Kotlin 实现，不依赖 Android ICU，便于 JVM 单测。
 */
object LunarCalendar {
    data class LunarDate(
        val year: Int,
        val month: Int,
        val day: Int,
        val isLeapMonth: Boolean,
    )

    private val LUNAR_INFO = longArrayOf(
        0x04bd8, 0x04ae0, 0x0a570, 0x054d5, 0x0d260, 0x0d950, 0x16554, 0x056a0, 0x09ad0, 0x055d2,
        0x04ae0, 0x0a5b6, 0x0a4d0, 0x0d250, 0x1d255, 0x0b540, 0x0d6a0, 0x0ada2, 0x095b0, 0x14977,
        0x04970, 0x0a4b0, 0x0b4b5, 0x06a50, 0x06d40, 0x1ab54, 0x02b60, 0x09570, 0x052f2, 0x04970,
        0x06566, 0x0d4a0, 0x0ea50, 0x16a95, 0x05ad0, 0x02b60, 0x186e3, 0x092e0, 0x1c8d7, 0x0c950,
        0x0d4a0, 0x1d8a6, 0x0b550, 0x056a0, 0x1a5b4, 0x025d0, 0x092d0, 0x0d2b2, 0x0a950, 0x0b557,
        0x06ca0, 0x0b550, 0x15355, 0x04da0, 0x0a5b0, 0x14573, 0x052b0, 0x0a9a8, 0x0e950, 0x06aa0,
        0x0aea6, 0x0ab50, 0x04b60, 0x0aae4, 0x0a570, 0x05260, 0x0f263, 0x0d950, 0x05b57, 0x056a0,
        0x096d0, 0x04dd5, 0x04ad0, 0x0a4d0, 0x0d4d4, 0x0d250, 0x0d558, 0x0b540, 0x0b6a0, 0x195a6,
        0x095b0, 0x049b0, 0x0a974, 0x0a4b0, 0x0b27a, 0x06a50, 0x06d40, 0x0af46, 0x0ab60, 0x09570,
        0x04af5, 0x04970, 0x064b0, 0x074a3, 0x0ea50, 0x06b58, 0x05ac0, 0x0ab60, 0x096d5, 0x092e0,
        0x0c960, 0x0d954, 0x0d4a0, 0x0da50, 0x07552, 0x056a0, 0x0abb7, 0x025d0, 0x092d0, 0x0cab5,
        0x0a950, 0x0b4a0, 0x0baa4, 0x0ad50, 0x055d9, 0x04ba0, 0x0a5b0, 0x15176, 0x052b0, 0x0a930,
        0x07954, 0x06aa0, 0x0ad50, 0x05b52, 0x04b60, 0x0a6e6, 0x0a4e0, 0x0d260, 0x0ea65, 0x0d530,
        0x05aa0, 0x076a3, 0x096d0, 0x04afb, 0x04ad0, 0x0a4d0, 0x1d0b6, 0x0d250, 0x0d520, 0x0dd45,
        0x0b5a0, 0x056d0, 0x055b2, 0x049b0, 0x0a577, 0x0a4b0, 0x0aa50, 0x1b255, 0x06d20, 0x0ada0,
        0x14b63, 0x09370, 0x049f8, 0x04970, 0x064b0, 0x168a6, 0x0ea50, 0x06b20, 0x1a6c4, 0x0aae0,
        0x092e0, 0x0d2e3, 0x0c960, 0x0d557, 0x0d4a0, 0x0da50, 0x05d55, 0x056a0, 0x0a6d0, 0x055d4,
        0x052d0, 0x0a9b8, 0x0a950, 0x0b4a0, 0x0b6a6, 0x0ad50, 0x055a0, 0x0aba4, 0x0a5b0, 0x052b0,
        0x0b273, 0x06930, 0x07337, 0x06aa0, 0x0ad50, 0x14b55, 0x04b60, 0x0a570, 0x054e4, 0x0d160,
        0x0e968, 0x0d520, 0x0daa0, 0x16aa6, 0x056d0, 0x04ae0, 0x0a9d4, 0x0a2d0, 0x0d150, 0x0f252,
        0x0d520,
    )

    private const val BASE_YEAR = 1900
    private const val LAST_YEAR = 2100
    private val BASE_DATE: LocalDate = LocalDate.of(1900, 1, 31)

    private val MONTH_NAMES = arrayOf("正", "二", "三", "四", "五", "六", "七", "八", "九", "十", "冬", "腊")
    private val DAY_NAMES = arrayOf(
        "初一", "初二", "初三", "初四", "初五", "初六", "初七", "初八", "初九", "初十",
        "十一", "十二", "十三", "十四", "十五", "十六", "十七", "十八", "十九", "二十",
        "廿一", "廿二", "廿三", "廿四", "廿五", "廿六", "廿七", "廿八", "廿九", "三十",
    )
    private val WEEKDAY_NAMES = arrayOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")

    /** 常见农历节日（按「月-日」映射；除夕单独按腊月最后一天判断）。 */
    private val FESTIVALS = mapOf(
        "1-1" to "春节",
        "1-15" to "元宵",
        "5-5" to "端午",
        "7-7" to "七夕",
        "8-15" to "中秋",
        "9-9" to "重阳",
        "12-8" to "腊八",
    )

    private fun leapMonth(year: Int): Int = (LUNAR_INFO[year - BASE_YEAR] and 0x0fL).toInt()

    private fun leapDays(year: Int): Int {
        if (leapMonth(year) == 0) return 0
        return if ((LUNAR_INFO[year - BASE_YEAR] and 0x10000L) != 0L) 30 else 29
    }

    private fun monthDays(year: Int, month: Int): Int =
        if ((LUNAR_INFO[year - BASE_YEAR] and (0x10000L shr month)) != 0L) 30 else 29

    private fun yearDays(year: Int): Int {
        var sum = 348 // 12 个月各 29 天
        var bit = 0x8000L
        while (bit > 0x8L) {
            if ((LUNAR_INFO[year - BASE_YEAR] and bit) != 0L) sum += 1
            bit = bit shr 1
        }
        return sum + leapDays(year)
    }

    /** 公历日期 → 农历日期；超出 1900–2100 表范围返回 null。 */
    fun from(date: LocalDate): LunarDate? {
        var offset = ChronoUnit.DAYS.between(BASE_DATE, date).toInt()
        if (offset < 0) return null
        var year = BASE_YEAR
        while (year <= LAST_YEAR) {
            val days = yearDays(year)
            if (offset < days) break
            offset -= days
            year++
        }
        if (year > LAST_YEAR) return null

        val leap = leapMonth(year)
        var month = 1
        var isLeap = false
        var daysInMonth: Int
        while (true) {
            daysInMonth = if (isLeap) leapDays(year) else monthDays(year, month)
            if (offset < daysInMonth) break
            offset -= daysInMonth
            if (leap > 0 && month == leap && !isLeap) {
                isLeap = true
            } else {
                isLeap = false
                month++
            }
        }
        return LunarDate(year, month, offset + 1, isLeap)
    }

    private fun festivalName(l: LunarDate): String? {
        if (l.isLeapMonth) return null
        FESTIVALS["${l.month}-${l.day}"]?.let { return it }
        if (l.month == 12 && l.day == monthDays(l.year, 12)) return "除夕"
        return null
    }

    /** 农历月日短标签：节日优先（春节 / 腊八 / 除夕…），否则「冬月廿四」「腊月初六」。 */
    fun monthDayLabel(date: LocalDate): String? {
        val l = from(date) ?: return null
        festivalName(l)?.let { return it }
        val monthName = (if (l.isLeapMonth) "闰" else "") + MONTH_NAMES[l.month - 1] + "月"
        return monthName + DAY_NAMES[l.day - 1]
    }

    /**
     * 主页 Hero 日期行：`2027年1月1日 · 周五 · 冬月廿四`
     * （超出农历表范围时只保留公历年月日 + 周几）。
     */
    fun homeDateLine(date: LocalDate): String {
        val weekday = WEEKDAY_NAMES[date.dayOfWeek.value - 1]
        val lunar = monthDayLabel(date)?.let { " · $it" } ?: ""
        return "${date.year}年${date.monthValue}月${date.dayOfMonth}日 · $weekday$lunar"
    }
}
