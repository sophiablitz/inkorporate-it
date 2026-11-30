package it.inkorporate

import it.inkorporate.protocol.StrokePart

/**
 * The server's copy of one room's canvas (#18). Each room has its own.
 * handle() for stroke, undo and clear comes next (#59).
 *
 * Not thread-safe by itself: the room must not call it from two phones at once.
 */
class CanvasState {
    // strokeId -> everything received of that stroke so far, oldest stroke first.
    private val strokes = LinkedHashMap<Int, StrokePart>()

    /** Everything on the canvas, oldest stroke first. */
    fun snapshot(): List<StrokePart> = strokes.values.toList()

    /** Adds [part] to the canvas: a new stroke, or the next part of one already there. */
    fun addPart(part: StrokePart) {
        val soFar = strokes[part.strokeId]?.points.orEmpty()
        strokes[part.strokeId] = part.copy(points = soFar + part.points)
    }

    /** Empties the canvas when a new turn starts (#61). */
    fun reset() = strokes.clear()
}
