package com.infinite.progress.ui.screen.pomodoro

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/** 番茄钟状态机单测：对齐第一版需求 5.2/5.3/5.4 与 9.1/9.2 的验收点。 */
class PomodoroTimerTest {

    private val config = PomodoroConfig()
    private val t0 = 1_772_000_000_000L // 固定起点，避免用当前时间导致抖动
    private val minute = 60_000L

    private fun focusSession(now: Long = t0, taskId: String? = "t1", taskTitle: String? = "写方案") =
        PomodoroTimer.newSession("s1", PomodoroPhase.FOCUS, config, now, taskId, taskTitle)

    @Test
    fun `默认时长是 25 5 15`() {
        assertEquals(25 * minute, config.durationMs(PomodoroPhase.FOCUS))
        assertEquals(5 * minute, config.durationMs(PomodoroPhase.SHORT_BREAK))
        assertEquals(15 * minute, config.durationMs(PomodoroPhase.LONG_BREAK))
        assertEquals(25 * minute, focusSession().durationMs)
    }

    @Test
    fun `开始写入 endsAt 且重复开始不会重建计时`() {
        val started = PomodoroTimer.start(focusSession(), t0)
        assertEquals(PomodoroStatus.RUNNING, started.status)
        assertEquals(t0, started.startedAt)
        assertEquals(t0 + 25 * minute, started.endsAt)

        val again = PomodoroTimer.start(started, t0 + 5 * minute)
        assertEquals(started.endsAt, again.endsAt)
        assertSame(started, again)
    }

    @Test
    fun `剩余时间由时间戳推导且超时不为负`() {
        val started = PomodoroTimer.start(focusSession(), t0)
        assertEquals(25 * minute, PomodoroTimer.remainingMs(started, t0))
        assertEquals(15 * minute, PomodoroTimer.remainingMs(started, t0 + 10 * minute))
        assertEquals(0L, PomodoroTimer.remainingMs(started, t0 + 60 * minute))
        assertTrue(PomodoroTimer.isFinished(started, t0 + 25 * minute))
        assertFalse(PomodoroTimer.isFinished(started, t0 + 24 * minute))
    }

    @Test
    fun `暂停冻结剩余时间 继续时重算 endsAt 并排除暂停区间`() {
        val started = PomodoroTimer.start(focusSession(), t0)
        val paused = PomodoroTimer.pause(started, t0 + 10 * minute)
        assertEquals(PomodoroStatus.PAUSED, paused.status)
        assertEquals(10 * minute, paused.accumulatedMs)
        assertEquals(15 * minute, PomodoroTimer.remainingMs(paused, t0 + 40 * minute))

        val resumed = PomodoroTimer.resume(paused, t0 + 40 * minute)
        assertEquals(PomodoroStatus.RUNNING, resumed.status)
        assertEquals(t0 + 55 * minute, resumed.endsAt)
        assertEquals(10 * minute, PomodoroTimer.remainingMs(resumed, t0 + 45 * minute))
        assertEquals(15 * minute, PomodoroTimer.elapsedMs(resumed, t0 + 45 * minute))
    }

    @Test
    fun `打断等于暂停加条目 恢复时关闭条目且打断时长不计入专注`() {
        val started = PomodoroTimer.start(focusSession(), t0)
        val interrupted = PomodoroTimer.interrupt(started, t0 + 5 * minute, "接听电话", "客户")
        assertEquals(PomodoroStatus.PAUSED, interrupted.status)
        assertEquals(1, interrupted.interruptions.size)
        assertEquals(null, interrupted.interruptions[0].endedAt)

        val resumed = PomodoroTimer.resume(interrupted, t0 + 12 * minute)
        assertEquals(t0 + 12 * minute, resumed.interruptions[0].endedAt)
        assertEquals("resumed", resumed.interruptions[0].resolution)
        assertEquals(7 * minute, resumed.interruptions.sumOf { (it.endedAt ?: 0L) - it.startedAt })
        assertEquals(6 * minute, PomodoroTimer.elapsedMs(resumed, t0 + 13 * minute))
        assertEquals(19 * minute, PomodoroTimer.remainingMs(resumed, t0 + 13 * minute))
    }

    @Test
    fun `结算 完成记满 主动结束记实际 暂停态结束记暂停前`() {
        val started = PomodoroTimer.start(focusSession(), t0)

        val completed = PomodoroTimer.settle(started, t0 + 30 * minute, PomodoroResult.COMPLETED)
        assertEquals(25 * minute, completed.record.effectiveMs)
        assertEquals(PomodoroResult.COMPLETED, completed.record.result)
        assertEquals("s1", completed.record.id) // 主键 = 会话 id，重复结算被挡住
        assertEquals("写方案", completed.record.taskTitle)

        val stopped = PomodoroTimer.settle(started, t0 + 8 * minute, PomodoroResult.STOPPED)
        assertEquals(8 * minute, stopped.record.effectiveMs)
        assertEquals(t0 + 8 * minute, stopped.record.endedAt)

        val paused = PomodoroTimer.pause(started, t0 + 6 * minute)
        val stoppedFromPaused = PomodoroTimer.settle(paused, t0 + 20 * minute, PomodoroResult.STOPPED)
        assertEquals(6 * minute, stoppedFromPaused.record.effectiveMs)
    }

    @Test
    fun `跳过产生零有效专注并回到待开始`() {
        val started = PomodoroTimer.start(focusSession(), t0)
        val settled = PomodoroTimer.settle(started, t0 + 2 * minute, PomodoroResult.SKIPPED)
        assertEquals(PomodoroResult.SKIPPED, settled.record.result)
        assertEquals(PomodoroStatus.IDLE, settled.session.status)
    }

    @Test
    fun `手改系统时间不会出负数也不会超额`() {
        val started = PomodoroTimer.start(focusSession(), t0)
        assertEquals(0L, PomodoroTimer.elapsedMs(started, t0 - 10 * minute))
        assertEquals(25 * minute, PomodoroTimer.remainingMs(started, t0 - 10 * minute))
        assertEquals(25 * minute, PomodoroTimer.elapsedMs(started, t0 + 90 * minute))
    }

    @Test
    fun `第四个专注完成后进长休息 长休息完成回到专注且轮次归零`() {
        var cycle = PomodoroCycle()
        val phases = mutableListOf<PomodoroPhase>()
        repeat(4) {
            val step = PomodoroTimer.advance(cycle, PomodoroPhase.FOCUS, PomodoroResult.COMPLETED, config)
            cycle = step.cycle
            phases += step.nextPhase
        }
        assertEquals(
            listOf(
                PomodoroPhase.SHORT_BREAK,
                PomodoroPhase.SHORT_BREAK,
                PomodoroPhase.SHORT_BREAK,
                PomodoroPhase.LONG_BREAK,
            ),
            phases,
        )
        assertEquals(4, cycle.completedInCycle)
        assertEquals(4, cycle.totalCompleted)

        val afterLong = PomodoroTimer.advance(cycle, PomodoroPhase.LONG_BREAK, PomodoroResult.COMPLETED, config)
        assertEquals(PomodoroPhase.FOCUS, afterLong.nextPhase)
        assertEquals(0, afterLong.cycle.completedInCycle)
        assertEquals(4, afterLong.cycle.totalCompleted)
    }

    @Test
    fun `跳过与主动结束都不加完成数`() {
        val cycle = PomodoroCycle(1, 1)
        val skipped = PomodoroTimer.advance(cycle, PomodoroPhase.FOCUS, PomodoroResult.SKIPPED, config)
        assertEquals(1, skipped.cycle.completedInCycle)
        assertEquals(PomodoroPhase.SHORT_BREAK, skipped.nextPhase)
        val stopped = PomodoroTimer.advance(cycle, PomodoroPhase.FOCUS, PomodoroResult.STOPPED, config)
        assertEquals(1, stopped.cycle.totalCompleted)
    }

    @Test
    fun `轮次显示 专注阶段显示正在进行的第 n 个`() {
        val shown = PomodoroTimer.position(PomodoroCycle(2, 9), PomodoroPhase.FOCUS, config)
        assertEquals(3, shown.position)
        assertEquals(4, shown.interval)
        assertEquals(2, shown.completed)
        assertEquals(1, PomodoroTimer.position(PomodoroCycle(), PomodoroPhase.FOCUS, config).position)
    }

    @Test
    fun `配置越界被夹到合法范围`() {
        val wild = PomodoroConfig(focusMinutes = 999, shortBreakMinutes = 0, longBreakMinutes = 500, longBreakInterval = 1)
        val fixed = wild.normalized()
        assertEquals(180, fixed.focusMinutes)
        assertEquals(1, fixed.shortBreakMinutes)
        assertEquals(120, fixed.longBreakMinutes)
        assertEquals(2, fixed.longBreakInterval)
    }

    @Test
    fun `逻辑日以当地凌晨4点为界 04点前算前一天`() {
        val zone = ZoneId.of("Asia/Shanghai")
        fun at(d: Int, h: Int, mi: Int): Long =
            LocalDate.of(2026, 3, d).atTime(h, mi).atZone(zone).toInstant().toEpochMilli()

        val beforeFour = PomodoroTimer.cycleEpochDay(at(10, 3, 59), zone)
        val prevNight = PomodoroTimer.cycleEpochDay(at(9, 23, 0), zone)
        val afterFour = PomodoroTimer.cycleEpochDay(at(10, 4, 0), zone)

        // 03:59 仍归属前一天（与前一晚 23:00 同一个逻辑日）
        assertEquals(prevNight, beforeFour)
        // 04:00 起进入新的逻辑日
        assertEquals(beforeFour + 1, afterFour)
    }
}
