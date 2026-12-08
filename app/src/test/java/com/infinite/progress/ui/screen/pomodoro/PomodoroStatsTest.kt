package com.infinite.progress.ui.screen.pomodoro

import org.junit.Assert.assertEquals
import org.junit.Test

/** 统计口径单测：完成才算番茄、按开始日期归属、完成率分母是尝试次数。 */
class PomodoroStatsTest {

    private val zone = java.time.ZoneId.of("Asia/Shanghai")
    private fun at(y: Int, m: Int, d: Int, h: Int, min: Int = 0): Long =
        java.time.LocalDateTime.of(y, m, d, h, min).atZone(zone).toInstant().toEpochMilli()

    private fun record(
        id: String,
        startedAt: Long,
        phase: PomodoroPhase = PomodoroPhase.FOCUS,
        result: PomodoroResult = PomodoroResult.COMPLETED,
        effectiveMs: Long = 25 * 60_000L,
        interruptions: List<PomodoroInterruption> = emptyList(),
    ) = PomodoroRecord(
        id = id,
        phase = phase,
        result = result,
        startedAt = startedAt,
        endedAt = startedAt + effectiveMs,
        plannedMs = 25 * 60_000L,
        effectiveMs = effectiveMs,
        createdAt = startedAt + effectiveMs,
        interruptions = interruptions,
    )

    @Test
    fun `只有完成的专注才算番茄 休息与跳过不算`() {
        val day = at(2026, 3, 10, 9)
        val records = listOf(
            record("a", day, effectiveMs = 25 * 60_000L),
            record("b", day + 30 * 60_000L, result = PomodoroResult.STOPPED, effectiveMs = 10 * 60_000L),
            record("c", day + 60 * 60_000L, result = PomodoroResult.SKIPPED, effectiveMs = 0),
            record("d", day + 90 * 60_000L, phase = PomodoroPhase.SHORT_BREAK, effectiveMs = 5 * 60_000L),
            record("e", day + 100 * 60_000L, phase = PomodoroPhase.LONG_BREAK, effectiveMs = 15 * 60_000L),
        )
        val today = PomodoroStats.forDate(records, java.time.LocalDate.of(2026, 3, 10), zone)
        assertEquals(1, today.focusCount)
        assertEquals(3, today.attempts)
        assertEquals(25 * 60_000L, today.focusMs) // 只算已完成的专注，跳过/主动结束不计
        assertEquals(1f / 3f, today.completionRate, 0.0001f)
    }

    @Test
    fun `跨午夜按开始日期归属 不会劈成两天`() {
        val start = at(2026, 3, 10, 23, 50)
        val records = listOf(record("mid", start, effectiveMs = 25 * 60_000L))
        val day10 = PomodoroStats.forDate(records, java.time.LocalDate.of(2026, 3, 10), zone)
        val day11 = PomodoroStats.forDate(records, java.time.LocalDate.of(2026, 3, 11), zone)
        assertEquals(1, day10.focusCount)
        assertEquals(0, day11.focusCount)
        assertEquals(java.time.LocalDate.of(2026, 3, 10), PomodoroStats.dateOf(start, zone))
    }

    @Test
    fun `近 N 天补齐空日`() {
        val now = at(2026, 3, 10, 20)
        val records = listOf(record("x", at(2026, 3, 8, 9)), record("y", at(2026, 3, 10, 9)))
        val days = PomodoroStats.lastDays(records, 3, now, zone)
        assertEquals(3, days.size)
        assertEquals(1, days[0].second.focusCount) // 3/8
        assertEquals(0, days[1].second.focusCount) // 3/9 空
        assertEquals(1, days[2].second.focusCount) // 3/10
    }

    @Test
    fun `有打断的专注会被计数`() {
        val day = at(2026, 3, 10, 9)
        val records = listOf(
            record(
                "i",
                day,
                interruptions = listOf(PomodoroInterruption(startedAt = day + 5 * 60_000L, endedAt = day + 8 * 60_000L)),
            ),
        )
        assertEquals(1, PomodoroStats.forDate(records, java.time.LocalDate.of(2026, 3, 10), zone).interrupted)
    }

    @Test
    fun `连续完成天数 从今天往前数`() {
        val records = listOf(
            record("d1", at(2026, 3, 8, 9)),
            record("d2", at(2026, 3, 9, 9)),
            record("d3", at(2026, 3, 10, 9)),
        )
        assertEquals(3, PomodoroStats.streak(records, at(2026, 3, 10, 20), zone))
    }

    @Test
    fun `今天还没完成时从昨天起算 断档就停`() {
        val records = listOf(
            record("a", at(2026, 3, 8, 9)),
            record("b", at(2026, 3, 9, 9)),
            // 3/10 没有完成
        )
        assertEquals(2, PomodoroStats.streak(records, at(2026, 3, 10, 20), zone))
    }

    @Test
    fun `无完成记录时连续天数为0`() {
        assertEquals(0, PomodoroStats.streak(emptyList(), at(2026, 3, 10, 20), zone))
    }

    @Test
    fun `跳过与主动结束不算连续完成`() {
        val records = listOf(
            record("s", at(2026, 3, 10, 9), result = PomodoroResult.STOPPED),
            record("k", at(2026, 3, 9, 9), result = PomodoroResult.SKIPPED),
        )
        assertEquals(0, PomodoroStats.streak(records, at(2026, 3, 10, 20), zone))
    }
}
