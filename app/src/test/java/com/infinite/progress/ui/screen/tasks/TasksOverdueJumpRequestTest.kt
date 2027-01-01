package com.infinite.progress.ui.screen.tasks

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TasksOverdueJumpRequestTest {
    @Test
    fun freshRequestIsConsumedOnceAndStaleRequestIsDiscarded() {
        // 没有请求时绝不触发滚动
        assertFalse(TasksOverdueJumpRequest.takeIfFresh())

        TasksOverdueJumpRequest.request()
        assertTrue("fresh request should be accepted", TasksOverdueJumpRequest.takeIfFresh())
        assertFalse("a consumed request must not fire again", TasksOverdueJumpRequest.takeIfFresh())

        // 过期请求（例如切 Tab 被去抖拦下、用户很久后才手动进任务页）自动作废
        TasksOverdueJumpRequest.request()
        Thread.sleep(40)
        assertFalse(TasksOverdueJumpRequest.takeIfFresh(maxAgeMs = 20))
        assertFalse(TasksOverdueJumpRequest.takeIfFresh())
    }
}
