package com.example.inkorporate_it

import android.content.pm.ActivityInfo
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The app stays in portrait (#297): the game screens have no room for the canvas in
 * landscape, and strokes are sent in pixels (#254), so a landscape canvas would cut off
 * a drawing made in portrait.
 */
@RunWith(AndroidJUnit4::class)
class PortraitOnlyTest {

    @Test
    fun theAppAsksForPortrait() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                assertEquals(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, activity.requestedOrientation)
            }
        }
    }
}
