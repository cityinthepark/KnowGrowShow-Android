package com.stoneofhope.stoneofhope.ui.sermon

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoFullScreenTest {
    @Test
    fun onlyATurnedPhoneWithAVideoGoesFullScreen() {
        assertTrue(isVideoFullScreen(hasVideo = true, smallestWidthDp = 411, landscape = true))
        assertFalse(isVideoFullScreen(hasVideo = true, smallestWidthDp = 411, landscape = false))
        assertFalse(isVideoFullScreen(hasVideo = false, smallestWidthDp = 411, landscape = true))
        assertFalse(isVideoFullScreen(hasVideo = true, smallestWidthDp = 600, landscape = true))
    }
}
