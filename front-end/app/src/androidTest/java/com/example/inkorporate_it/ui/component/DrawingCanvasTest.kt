package com.example.inkorporate_it.ui.component

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.inkorporate_it.ui.game.createInkStroke
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The drawer's Undo and Clear buttons change this phone's canvas and tell the game, so the
 * guessers' canvases change too. Instrumented because ink's native code needs a device.
 */
@RunWith(AndroidJUnit4::class)
class DrawingCanvasTest {

    @get:Rule
    val compose = createComposeRule()

    private var undos = 0
    private var clears = 0

    /** A drawer's canvas with two strokes on it. */
    private fun showCanvas(): DrawingState {
        val state = DrawingState()
        repeat(2) { state.strokes.add(createInkStroke(listOf(Offset(0.1f, 0.1f), Offset(0.9f, 0.9f)), Color.Black)) }
        compose.setContent {
            DrawingCanvas(state = state, isDrawing = true, onUndo = { undos++ }, onClear = { clears++ })
        }
        return state
    }

    @Test
    fun undoRemovesTheNewestStrokeAndTellsTheGame() {
        val state = showCanvas()
        compose.onNodeWithContentDescription("Undo").performClick()
        assertEquals(1, state.strokes.size)
        assertEquals(1, undos)
    }

    @Test
    fun clearEmptiesTheCanvasAndTellsTheGame() {
        val state = showCanvas()
        compose.onNodeWithContentDescription("Clear").performClick()
        assertEquals(0, state.strokes.size)
        assertEquals(1, clears)
    }

    @Test
    fun undoAndClearAreDisabledOnAnEmptyCanvas() {
        compose.setContent {
            DrawingCanvas(state = DrawingState(), isDrawing = true, onUndo = { undos++ }, onClear = { clears++ })
        }
        compose.onNodeWithContentDescription("Undo").assertIsNotEnabled().performClick()
        compose.onNodeWithContentDescription("Clear").assertIsNotEnabled().performClick()
        // Tapping them anyway sends nothing, so guessers never get an undo they don't need.
        assertEquals(0, undos)
        assertEquals(0, clears)
    }
}
