package com.stoneofhope.stoneofhope.ui.common

import android.content.pm.ActivityInfo
import org.junit.Assert.assertEquals
import org.junit.Test

class OrientationLockTest {
    @Test fun phoneIsPortraitUnlessAScreenAllowsLandscape() {
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, OrientationLock.requested(411, 0))
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED, OrientationLock.requested(411, 1))
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED, OrientationLock.requested(600, 0))
    }
}
