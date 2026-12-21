package it.inkorporate

import it.inkorporate.protocol.MAX_POINTS_PER_PART
import it.inkorporate.protocol.MAX_POINTS_PER_TURN
import it.inkorporate.protocol.StrokePart

/**
 * The server's copy of one room's canvas (#18): the true one, which every phone follows
 * (protocol v2, "The canvas" in Protocol.kt). Each room has its own.
 *
 * TurnManager checks that the player is the drawer (#60), changes this copy, and sends each
 * change it accepts to everyone with the new [version] (#59). A phone that missed a change
 * asks for [snapshot]. Keeping every stroke is cheap: about 20 bytes a point, so at most
 * about 400 KB a room at MAX_POINTS_PER_TURN, and only for the current turn.
 *
 * Not thread-safe by itself: TurnManager only calls it while holding its own lock.
 */
class CanvasState {
    // strokeId -> everything received of that stroke so far, oldest stroke first.
    private val strokes = LinkedHashMap<Int, StrokePart>()

    /** How many points are on the canvas, so checking the limit doesn't mean counting them all. */
    private var pointCount = 0

    /**
     * The highest strokeId seen this turn, removed or cleared strokes included. A new
     * stroke must be above it, so an id is never used twice in a turn (Models.kt).
     */
    private var highestId = 0

    /** Goes up by 1 with each change this copy accepts. 0 at the start of each turn. */
    var version = 0
        private set

    /** Everything on the canvas, oldest stroke first. */
    fun snapshot(): List<StrokePart> = strokes.values.toList()

    /**
     * Adds [part] to the canvas: a new stroke, or the next part of one still being drawn.
     * Returns false, and changes nothing, if:
     * - the part has too many points, or the turn's canvas is full (the limits in Models.kt)
     * - its stroke is already done
     * - it starts a new stroke whose id isn't above every id seen this turn. That's also
     *   how a late part of a stroke that was undone or cleared is turned away.
     * - it would start a stroke with no points. Those wouldn't count towards the limit, so
     *   a phone could add them forever. (A stroke's last part can be empty.)
     */
    fun addPart(part: StrokePart): Boolean {
        val soFar = strokes[part.strokeId]
        if (part.points.size > MAX_POINTS_PER_PART) return false
        if (pointCount + part.points.size > MAX_POINTS_PER_TURN) return false
        if (soFar?.done == true) return false
        if (soFar == null && (part.strokeId <= highestId || part.points.isEmpty())) return false
        strokes[part.strokeId] = part.copy(points = soFar?.points.orEmpty() + part.points)
        pointCount += part.points.size
        highestId = maxOf(highestId, part.strokeId)
        version++
        return true
    }

    /** Removes the stroke with this id (the drawer's undo). Returns false if it isn't on the canvas. */
    fun remove(strokeId: Int): Boolean {
        val removed = strokes.remove(strokeId) ?: return false
        pointCount -= removed.points.size
        version++
        return true
    }

    /** The drawer tapped Clear. Always works, even on an empty canvas. Ids keep counting up. */
    fun clear() {
        strokes.clear()
        pointCount = 0
        version++
    }

    /** A new turn: an empty canvas at version 0, and stroke ids can start from 1 again (#61). */
    fun reset() {
        strokes.clear()
        pointCount = 0
        highestId = 0
        version = 0
    }
}
