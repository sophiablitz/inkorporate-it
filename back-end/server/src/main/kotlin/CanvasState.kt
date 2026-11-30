package it.inkorporate

import it.inkorporate.protocol.MAX_POINTS_PER_PART
import it.inkorporate.protocol.MAX_POINTS_PER_TURN
import it.inkorporate.protocol.StrokePart

/**
 * The server's copy of one room's canvas (#18). Each room has its own.
 * TurnManager checks that the player is the drawer (#60), updates this copy, and passes
 * on each change it accepts (#59). The copy is how the server enforces the limits on
 * stroke parts. Later, snapshot() could catch up a phone that reconnects.
 *
 * Not thread-safe by itself: TurnManager only calls it while holding its own lock.
 */
class CanvasState {
    // strokeId -> everything received of that stroke so far, oldest stroke first.
    private val strokes = LinkedHashMap<Int, StrokePart>()

    /** How many points are on the canvas, so checking the limit doesn't mean counting them all. */
    private var pointCount = 0

    /** Everything on the canvas, oldest stroke first. */
    fun snapshot(): List<StrokePart> = strokes.values.toList()

    /**
     * Adds [part] to the canvas: a new stroke, or the next part of one already there.
     * Returns false, and changes nothing, if:
     * - the part has too many points, or the turn's canvas is full (the limits in Models.kt)
     * - its stroke is already done
     * - it would start a stroke with no points. Those wouldn't count towards the limit, so
     *   a phone could add them forever. (A stroke's last part can be empty.)
     *
     * Only pass on parts that return true, so every phone's canvas matches this one.
     */
    fun addPart(part: StrokePart): Boolean {
        val soFar = strokes[part.strokeId]
        if (part.points.size > MAX_POINTS_PER_PART) return false
        if (pointCount + part.points.size > MAX_POINTS_PER_TURN) return false
        if (soFar?.done == true) return false
        if (soFar == null && part.points.isEmpty()) return false
        strokes[part.strokeId] = part.copy(points = soFar?.points.orEmpty() + part.points)
        pointCount += part.points.size
        return true
    }

    /** Removes the newest stroke. Returns false if the canvas was already empty. */
    fun undo(): Boolean {
        val newest = strokes.keys.lastOrNull() ?: return false
        pointCount -= strokes.remove(newest)?.points?.size ?: 0
        return true
    }

    /** Empties the canvas, when a new turn starts (#61) or the drawer taps Clear. */
    fun reset() {
        strokes.clear()
        pointCount = 0
    }
}
