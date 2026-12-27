package com.infinite.progress.util

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OrientationLockTest {
    @Test
    fun enabledPhoneNarrowLocksPortrait() {
        assertTrue(shouldLockPortrait(lockEnabled = true, smallestScreenWidthDp = 412))
        assertTrue(shouldLockPortrait(lockEnabled = true, smallestScreenWidthDp = 320))
    }

    @Test
    fun enabledWideScreenDoesNotLock() {
        assertFalse(shouldLockPortrait(lockEnabled = true, smallestScreenWidthDp = 600))
        assertFalse(shouldLockPortrait(lockEnabled = true, smallestScreenWidthDp = 840))
    }

    @Test
    fun disabledNeverLocksEvenOnPhone() {
        assertFalse(shouldLockPortrait(lockEnabled = false, smallestScreenWidthDp = 412))
        assertFalse(shouldLockPortrait(lockEnabled = false, smallestScreenWidthDp = 600))
        assertFalse(shouldLockPortrait(lockEnabled = false, smallestScreenWidthDp = 840))
    }
}
