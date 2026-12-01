package com.example.inkorporate_it.ui.game

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toArgb
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.inkorporate_it.data.network.GameSession
import com.example.inkorporate_it.model.BlobColors
import it.inkorporate.protocol.Point
import it.inkorporate.protocol.Room
import it.inkorporate.protocol.RoomPhase
import it.inkorporate.protocol.StrokePart
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/**
 * How the server's strokes become ink strokes on screen.
 * An instrumented test (runs on a device or emulator) because ink's native code
 * doesn't load in plain JVM unit tests. The rest of toUiState() is in GameViewModelTest.
 */
@RunWith(AndroidJUnit4::class)
class GameStrokesTest {

    @Test
    fun aStrokeFromTheServerKeepsItsPointsColorAndWidth() {
        val session = GameSession(
            myPlayerId = "p1",
            room = Room(code = "012345", phase = RoomPhase.DRAWING, hostId = "p1", players = emptyList()),
            strokes = listOf(
                StrokePart(1, listOf(Point(0.25f, 0.5f), Point(0.75f, 0.5f)), color = "#3B4FE0", width = 12f),
            ),
        )

        val stroke = session.toUiState().strokes.single()

        // Ink strokes can't be compared with ==, so check each part the server sent.
        val points = (0 until stroke.inputs.size).map { i ->
            val input = stroke.inputs.get(i)
            Offset(input.x, input.y)
        }
        assertEquals(listOf(Offset(0.25f, 0.5f), Offset(0.75f, 0.5f)), points)
        assertEquals(BlobColors.Indigo.toArgb(), stroke.brush.colorIntArgb)
        assertEquals(12f, stroke.brush.size)
    }
}
