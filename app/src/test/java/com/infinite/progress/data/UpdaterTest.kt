package com.infinite.progress.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdaterTest {
    @Test
    fun newerVersionComparison() {
        assertTrue(Updater.isNewer("0.5.0", "0.4.6"))
        assertTrue(Updater.isNewer("v0.4.6", "0.4.5"))
        assertFalse(Updater.isNewer("0.4.6", "0.4.6"))
        assertFalse(Updater.isNewer("0.4.5", "0.4.6"))
        // 多位数按数字比，而不是字符串比
        assertTrue(Updater.isNewer("0.4.10", "0.4.9"))
        assertTrue(Updater.isNewer("1.0.0", "0.9.9"))
    }
}
