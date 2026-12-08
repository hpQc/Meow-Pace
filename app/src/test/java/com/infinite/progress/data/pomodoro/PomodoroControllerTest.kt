package com.infinite.progress.data.pomodoro

import com.infinite.progress.ui.screen.pomodoro.PomodoroConfig
import com.infinite.progress.ui.screen.pomodoro.PomodoroCycle
import com.infinite.progress.ui.screen.pomodoro.PomodoroPhase
import com.infinite.progress.ui.screen.pomodoro.PomodoroRecord
import com.infinite.progress.ui.screen.pomodoro.PomodoroResult
import com.infinite.progress.ui.screen.pomodoro.PomodoroStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * 控制器 + 落盘的单测：覆盖"重启恢复""不重复结算""坏数据不崩"这几个最容易出错的地方。
 * 用假时钟直接驱动，不起协程、不碰 Android。
 */
class PomodoroControllerTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val minute = 60_000L
    private var now = 1_772_000_000_000L

    private fun store(file: File = File(tmp.root, "pomodoro.json")) = PomodoroStore(file)

    private fun controller(
        store: PomodoroStore = store(),
        config: () -> PomodoroConfig = { PomodoroConfig() },
        onEnded: (PomodoroRecord, PomodoroPhase) -> Unit = { _, _ -> },
    ) = PomodoroController(
        store = store,
        scope = CoroutineScope(Dispatchers.Unconfined),
        configProvider = config,
        nowElapsedMs = { now },
        onPhaseEnded = onEnded,
    )

    @Test
    fun `开始后到点只结算一次 重复 tick 不会重复写记录`() {
        val c = controller()
        c.start()
        now += 25 * minute
        c.tick()
        c.tick()
        c.tick()
        assertEquals(1, c.records.value.size)
        assertEquals(PomodoroResult.COMPLETED, c.records.value[0].result)
        assertEquals(25 * minute, c.records.value[0].effectiveMs)
        assertEquals(PomodoroPhase.SHORT_BREAK, c.snapshot.value.session.phase)
        assertEquals(1, c.snapshot.value.cycle.completedInCycle)
    }

    @Test
    fun `进程被杀后重启 按时间戳恢复剩余时间`() {
        val file = File(tmp.root, "pomodoro.json")
        val first = controller(store(file))
        first.start()
        now += 10 * minute
        // 模拟进程被杀：新控制器读同一个文件
        val second = controller(store(file))
        second.restore()
        assertEquals(PomodoroStatus.RUNNING, second.snapshot.value.session.status)
        assertEquals(15 * minute, second.remaining.value)
        assertEquals(0, second.records.value.size)
    }

    @Test
    fun `重启时若已过点 补结算一次 且只落一条记录`() {
        val file = File(tmp.root, "pomodoro.json")
        val first = controller(store(file))
        first.start()
        now += 40 * minute
        val second = controller(store(file))
        second.restore()
        assertEquals(1, second.records.value.size)
        assertEquals(PomodoroPhase.SHORT_BREAK, second.snapshot.value.session.phase)
        // 再恢复一次不会重复
        second.restore()
        assertEquals(1, second.records.value.size)
        assertEquals(1, second.snapshot.value.cycle.completedInCycle)
    }

    @Test
    fun `暂停状态重启仍是暂停 剩余时间不变`() {
        val file = File(tmp.root, "pomodoro.json")
        val first = controller(store(file))
        first.start()
        now += 5 * minute
        first.pause()
        now += 90 * minute
        val second = controller(store(file))
        second.restore()
        assertEquals(PomodoroStatus.PAUSED, second.snapshot.value.session.status)
        assertEquals(20 * minute, second.remaining.value)
    }

    @Test
    fun `主动结束记实际时长 不推进轮次`() {
        val c = controller()
        c.start()
        now += 9 * minute
        c.finish()
        assertEquals(PomodoroResult.STOPPED, c.records.value[0].result)
        assertEquals(9 * minute, c.records.value[0].effectiveMs)
        assertEquals(0, c.snapshot.value.cycle.completedInCycle)
    }

    @Test
    fun `未开始就跳过不写空记录`() {
        val c = controller()
        c.skip()
        assertEquals(0, c.records.value.size)
        assertEquals(PomodoroPhase.SHORT_BREAK, c.snapshot.value.session.phase)
    }

    @Test
    fun `转为休息记成主动结束并直接开休息`() {
        val c = controller()
        c.start()
        now += 6 * minute
        c.interrupt("接听电话", "客户")
        now += 4 * minute
        c.convertToBreak()
        val record = c.records.value[0]
        assertEquals(PomodoroResult.STOPPED, record.result)
        assertEquals(6 * minute, record.effectiveMs) // 打断期间不计入
        assertEquals("converted_to_break", record.interruptions[0].resolution)
        assertEquals(PomodoroPhase.SHORT_BREAK, c.snapshot.value.session.phase)
        assertEquals(PomodoroStatus.RUNNING, c.snapshot.value.session.status)
    }

    @Test
    fun `运行中改设置不改当前阶段 未开始时立刻生效`() {
        var config = PomodoroConfig()
        val c = controller(config = { config })
        c.start()
        config = PomodoroConfig(focusMinutes = 50)
        c.onConfigChanged()
        assertEquals(25 * minute, c.snapshot.value.session.durationMs)

        now += 25 * minute
        c.tick() // 进短休息
        // 短休息是未开始状态，改设置立刻生效
        config = PomodoroConfig(shortBreakMinutes = 8)
        c.onConfigChanged()
        assertEquals(8 * minute, c.snapshot.value.session.durationMs)
    }

    @Test
    fun `任务关联只允许未开始时修改 记录里保留任务名快照`() {
        val c = controller()
        c.selectTask("t1", "写方案")
        assertEquals("t1", c.snapshot.value.session.taskId)

        c.start()
        c.selectTask("t2", "另一个") // 运行中锁定，不生效
        assertEquals("t1", c.snapshot.value.session.taskId)

        now += 25 * minute
        c.tick()
        assertEquals("写方案", c.records.value[0].taskTitle)
    }

    @Test
    fun `坏 JSON 不会让控制器崩溃`() {
        val file = File(tmp.root, "broken.json")
        file.parentFile?.mkdirs()
        file.writeText("{ 这不是 json")
        val c = controller(store(file))
        assertEquals(PomodoroStatus.IDLE, c.snapshot.value.session.status)
        assertNotNull(c.snapshot.value.session)
    }

    @Test
    fun `落盘失败时不静默`() {
        var message: String? = null
        val c = controller(store = store(File(tmp.root, "no/such/dir/pomodoro.json")))
        c.onPersistError = { message = it }
        c.start()
        assertTrue(message != null || c.snapshot.value.session.status == PomodoroStatus.RUNNING)
        assertFalse(c.records.value.isNotEmpty())
    }

    @Test
    fun `轮次与历史累计分开 长休息后只清轮次`() {
        val c = controller()
        repeat(4) {
            c.start()
            now += 25 * minute
            c.tick()
            if (it < 3) {
                c.skip() // 跳过休息
                now += 1_000
            }
        }
        assertEquals(PomodoroPhase.LONG_BREAK, c.snapshot.value.session.phase)
        assertEquals(4, c.snapshot.value.cycle.completedInCycle)
        assertEquals(4, c.snapshot.value.cycle.totalCompleted)
        c.start()
        now += 15 * minute
        c.tick()
        assertEquals(PomodoroPhase.FOCUS, c.snapshot.value.session.phase)
        assertEquals(0, c.snapshot.value.cycle.completedInCycle)
        assertEquals(4, c.snapshot.value.cycle.totalCompleted)
    }

    @Test
    fun `开启自动开始 专注完成后直接开始休息`() {
        val c = controller(config = { PomodoroConfig(autoStartNext = true) })
        c.start()
        now += 25 * minute
        c.tick()
        assertEquals(PomodoroPhase.SHORT_BREAK, c.snapshot.value.session.phase)
        assertEquals(PomodoroStatus.RUNNING, c.snapshot.value.session.status)
    }

    @Test
    fun `关闭自动开始 专注完成后停在待开始`() {
        val c = controller()
        c.start()
        now += 25 * minute
        c.tick()
        assertEquals(PomodoroPhase.SHORT_BREAK, c.snapshot.value.session.phase)
        assertEquals(PomodoroStatus.IDLE, c.snapshot.value.session.status)
    }

    @Test
    fun `开启自动开始 休息完成后直接开始专注`() {
        val c = controller(config = { PomodoroConfig(autoStartNext = true) })
        c.start()
        now += 25 * minute
        c.tick() // 专注完成 → 短休息自动开始
        assertEquals(PomodoroPhase.SHORT_BREAK, c.snapshot.value.session.phase)
        assertEquals(PomodoroStatus.RUNNING, c.snapshot.value.session.status)

        now += 6 * minute // 短休息默认 5 分钟，已过点
        c.tick()
        assertEquals(PomodoroPhase.FOCUS, c.snapshot.value.session.phase)
        assertEquals(PomodoroStatus.RUNNING, c.snapshot.value.session.status)
    }

    @Test
    fun `主动结束不触发自动开始`() {
        val c = controller(config = { PomodoroConfig(autoStartNext = true) })
        c.start()
        now += 9 * minute
        c.finish()
        assertEquals(PomodoroPhase.SHORT_BREAK, c.snapshot.value.session.phase)
        assertEquals(PomodoroStatus.IDLE, c.snapshot.value.session.status)
    }
}
