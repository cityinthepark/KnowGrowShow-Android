package com.stoneofhope.stoneofhope.data.sermon

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** The video page's quick setting and the Settings page read one value, so a change shows in both. */
@RunWith(AndroidJUnit4::class)
class ScriptCapturePreferencesTest {

    @Test fun aChangeReachesEveryoneWatchingTheFlow() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = ScriptCapturePreferences(context)
        val before = prefs.secondsFlow.value
        prefs.seconds = if (before == 20) 15 else 20
        assertEquals(prefs.seconds, prefs.secondsFlow.value)
        prefs.seconds = 99 // clamped
        assertEquals(ScriptCaptureDuration.clamped(99), prefs.secondsFlow.value)
    }
}
