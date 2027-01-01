package com.infinite.progress.util

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OrientationLockTest {
    @Test
    fun enabledAlwaysLocksPortrait() {
        assertTrue(shouldLockPortrait(lockEnabled = true))
    }

    @Test
    fun disabledNeverLocks() {
        assertFalse(shouldLockPortrait(lockEnabled = false))
    }
}
