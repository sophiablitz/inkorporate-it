package it.inkorporate

import it.inkorporate.protocol.Point
import it.inkorporate.protocol.StrokePart
import kotlin.test.Test
import kotlin.test.assertEquals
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
}
