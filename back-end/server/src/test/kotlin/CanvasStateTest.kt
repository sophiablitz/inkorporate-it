package it.inkorporate

import it.inkorporate.protocol.MAX_POINTS_PER_PART
import it.inkorporate.protocol.MAX_POINTS_PER_TURN
import it.inkorporate.protocol.Point
import it.inkorporate.protocol.StrokePart
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CanvasStateTest {
    /** One part of a black stroke, with a single point at ([x], 0.5). */
    private fun part(strokeId: Int, x: Float = 0.5f, done: Boolean = true) =
        StrokePart(strokeId, listOf(Point(x, 0.5f)), "#000000", done = done)

    @Test
    fun `parts of one stroke add up in order`() {
        val canvas = CanvasState()
        canvas.addPart(part(1, x = 0.1f, done = false))
        canvas.addPart(part(1, x = 0.2f))
        val whole = part(1).copy(points = listOf(Point(0.1f, 0.5f), Point(0.2f, 0.5f)))
        assertEquals(listOf(whole), canvas.snapshot())
    }

    @Test
    fun `strokes stay oldest first when their parts are mixed`() {
        val canvas = CanvasState()
        canvas.addPart(part(2, done = false))
        canvas.addPart(part(1))
        canvas.addPart(part(2))
        assertEquals(listOf(2, 1), canvas.snapshot().map { it.strokeId })
    }

    @Test
    fun `a new turn can reuse a strokeId after reset`() {
        val canvas = CanvasState()
        canvas.addPart(part(1, x = 0.1f))
        canvas.reset()
        assertTrue(canvas.snapshot().isEmpty())
        canvas.addPart(part(1, x = 0.9f))
        assertEquals(listOf(part(1, x = 0.9f)), canvas.snapshot())
    }

    /** A whole stroke with this many points. */
    private fun stroke(strokeId: Int, points: Int) =
        StrokePart(strokeId, List(points) { Point(0.5f, 0.5f) }, "#000000")

    @Test
    fun `a finished stroke takes no more parts`() {
        val canvas = CanvasState()
        assertTrue(canvas.addPart(part(1)))
        assertFalse(canvas.addPart(part(1)))
    }

    @Test
    fun `a stroke can't start with no points, but its last part can be empty`() {
        val canvas = CanvasState()
        assertFalse(canvas.addPart(stroke(1, points = 0)))
        assertTrue(canvas.snapshot().isEmpty())

        assertTrue(canvas.addPart(part(1, done = false)))
        assertTrue(canvas.addPart(stroke(1, points = 0)))
        assertTrue(canvas.snapshot().single().done)
    }

    @Test
    fun `undo removes the newest stroke`() {
        val canvas = CanvasState()
        canvas.addPart(part(1))
        canvas.addPart(part(2))

        assertTrue(canvas.undo())
        assertEquals(listOf(1), canvas.snapshot().map { it.strokeId })
    }

    @Test
    fun `undo on an empty canvas does nothing`() {
        assertFalse(CanvasState().undo())
    }

    @Test
    fun `a part with too many points is dropped`() {
        assertFalse(CanvasState().addPart(stroke(1, MAX_POINTS_PER_PART + 1)))
    }

    @Test
    fun `the canvas stops at the turn's limit, and undo or reset makes room again`() {
        val canvas = CanvasState()
        repeat(MAX_POINTS_PER_TURN / MAX_POINTS_PER_PART) {
            assertTrue(canvas.addPart(stroke(it + 1, MAX_POINTS_PER_PART)))
        }
        assertFalse(canvas.addPart(part(998)))

        canvas.undo()
        assertTrue(canvas.addPart(part(998)))
        canvas.reset()
        assertTrue(canvas.addPart(part(999)))
    }
}
