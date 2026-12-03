package com.example.inkorporate_it.ui.game

import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.inkorporate_it.ui.component.DrawingState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The drawer's screen after a rotation. Instrumented because ink's native code needs a device. */
@RunWith(AndroidJUnit4::class)
class DrawingScreenTest {

    @get:Rule
    val compose = createComposeRule()

    /** Shows the drawer's screen in a tester that can fake a rotation. */
    private fun showDrawerScreen(state: GameUiState): StateRestorationTester {
        val restorer = StateRestorationTester(compose)
        restorer.setContent {
            DrawingScreen(
                state = state,
                onSendStroke = {},
                onClearCanvas = {},
                onUndo = {},
                onStartDrawing = {},
            )
        }
        return restorer
    }

    @Test
    fun afterRotatingTheDrawerCanStillUndoTheirStrokes() {
        val restorer = showDrawerScreen(previewGuesserState.copy(isMyTurnToDraw = true, strokes = previewStrokes))

        // Rotating recreates the screen, which forgets everything kept with a plain remember.
        restorer.emulateSavedInstanceStateRestore()

        compose.onNodeWithContentDescription("Undo").assertIsEnabled()
    }

    @Test
    fun afterRotatingTheBrushKeepsItsSize() {
        val restorer = showDrawerScreen(previewGuesserState.copy(isMyTurnToDraw = true))
        compose.onNodeWithContentDescription("Large brush").performClick()

        restorer.emulateSavedInstanceStateRestore()

        compose.onNodeWithContentDescription("Large brush").assertIsSelected()
    }

    @Test
    fun theSaverKeepsTheBrushColor() {
        val restorer = StateRestorationTester(compose)
        lateinit var drawingState: DrawingState
        restorer.setContent {
            drawingState = rememberSaveable(saver = DrawingState.saver(emptyList())) { DrawingState() }
        }
        compose.runOnIdle { drawingState.color = Color.Red }

        restorer.emulateSavedInstanceStateRestore()

        compose.runOnIdle { assertEquals(Color.Red, drawingState.color) }
    }
}
