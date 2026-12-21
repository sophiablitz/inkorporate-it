package com.example.inkorporate_it.data.network

import it.inkorporate.protocol.ClientMessage
import it.inkorporate.protocol.CloseReason
import it.inkorporate.protocol.Room
import it.inkorporate.protocol.RoomPhase
import it.inkorporate.protocol.ServerMessage
import it.inkorporate.protocol.StrokePart

/**
 * One game, as this phone knows it. Built only from what the server said, plus the
 * drawer's own drawing actions until the server has dealt with them.
 * Every field has a default, so GameSession() is "not in a room".
 *
 * The canvas follows the server's copy (protocol v2, "The canvas" in shared/'s Protocol.kt):
 * [canvas] is the server's, at [canvasVersion]. A canvas message with any other version
 * than the next one means this phone missed one, so it sets [waitingForCanvas] (GameClient
 * then sends sync_canvas) and ignores canvas changes until the whole canvas arrives.
 * The drawer's own actions show straight away: [myActions] holds the ones the server
 * hasn't dealt with yet (seq above the last ack), and [strokes] draws them on top of
 * [canvas]. So the drawer always sees exactly the server's canvas plus what's on its way.
 *
 * Adapted from Sophia's GameSession on front-end/game-client.
 */
data class GameSession(
    val myPlayerId: String? = null,                // which player in room.players is this phone
    val token: String? = null,                     // this player's secret for rejoin_room, from room_joined
    val room: Room? = null,                        // null until room_joined, and after leaving
    val word: String? = null,                      // what this phone may see: "barn", or "____" for guessers until turn_end
    val secondsLeft: Int = 0,                      // in whatever is counting down: getting ready, drawing or the results
    val canvas: List<StrokePart> = emptyList(),    // the server's canvas this turn, oldest first, one entry per stroke
    val canvasVersion: Int = 0,                    // the server's canvas version that canvas is at
    val waitingForCanvas: Boolean = false,         // missed a canvas change, and asked for the whole canvas
    val myActions: List<DrawingAction> = emptyList(), // drawer only: actions sent that the server hasn't dealt with yet
    val lastSeq: Int = 0,                          // drawer only: the last seq used this turn
    val lastStrokeId: Int = 0,                     // drawer only: the last stroke id used this turn (never reused)
    val chat: List<ChatEntry> = emptyList(),       // this turn's chat, oldest first
    val turnScores: Map<String, Int> = emptyMap(), // playerId to points from the last turn
    val roundScores: Map<String, Int> = emptyMap(), // playerId to points from this round's turns so far
    val roundScoresRound: Int = 0,                  // the round roundScores belongs to
    val closedReason: CloseReason? = null,         // set when the room closes
    val error: GameError? = null,                  // the last thing that went wrong, to show once
) {
    val phase: RoomPhase? get() = room?.phase
    val isMyTurnToDraw: Boolean get() = myPlayerId != null && room?.drawerId == myPlayerId

    /** What the canvas shows: the server's canvas, with the drawer's own unsettled actions on top. */
    val strokes: List<StrokePart> get() = myActions.fold(canvas) { strokes, action -> action.applyTo(strokes) }

    /** The new session after [message]. Pure: no sending, so it's easy to test. */
    fun apply(message: ServerMessage): GameSession = when (message) {
        is ServerMessage.RoomJoined -> when {
            message.playerId == myPlayerId && message.room.code == room?.code -> rejoined(message)
            else -> GameSession(myPlayerId = message.playerId, room = message.room, token = message.token)
        }

        is ServerMessage.RoomUpdate -> when {
            message.room.phase == RoomPhase.LOBBY -> withEmptyCanvas().copy(
                // Back in the lobby: no turn, so nothing on the canvas.
                room = message.room, word = null,
                chat = emptyList(), turnScores = emptyMap(),
                roundScores = emptyMap(), roundScoresRound = 0,
            )
            else -> copy(room = message.room)
        }

        // A new drawer is getting ready: forget the last turn. time_left sets the timer.
        // The server's canvas starts again at version 0, and so do seq and stroke ids.
        is ServerMessage.TurnStart -> withEmptyCanvas().copy(
            room = message.room, word = message.word,
            secondsLeft = 0, chat = emptyList(), turnScores = emptyMap(),
        )

        is ServerMessage.TimeLeft -> copy(secondsLeft = message.seconds)
        is ServerMessage.Stroke -> canvasChange(message.version, message.ack) { it.withPart(message.part) }
        is ServerMessage.StrokeRemoved -> canvasChange(message.version, message.ack) { it.without(message.strokeId) }
        is ServerMessage.CanvasCleared -> canvasChange(message.version, message.ack) { emptyList() }
        is ServerMessage.Canvas ->
            copy(canvas = message.strokes, canvasVersion = message.version, waitingForCanvas = false).settledUpTo(message.ack)
        is ServerMessage.Chat -> copy(chat = chat + ChatEntry(message.playerId, message.text))

        is ServerMessage.CorrectGuess ->
            copy(chat = chat + ChatEntry(playerId = null, text = "${nameOf(message.playerId)} guessed it!"))

        is ServerMessage.TurnEnd -> copy(
            room = message.room,
            word = message.word, // revealed to everyone
            secondsLeft = 0,
            turnScores = message.turnScores,
            roundScores = addToRound(message.room.round, message.turnScores),
            roundScoresRound = message.room.round,
        )

        is ServerMessage.GameEnd -> copy(room = message.room, word = null, secondsLeft = 0)
        is ServerMessage.RoomClosed -> GameSession(closedReason = message.reason)
        is ServerMessage.ErrorMessage -> copy(error = GameError.FromServer(message.code, message.message))
    }

    /**
     * Back in the room after a dropped connection (rejoin_room). Still the same turn: keep
     * everything, including the drawer's actions the server may not have, which GameClient
     * sends again once the whole canvas (with the ack) arrives. A new turn while this phone
     * was away: start it fresh. Either way the server sends the whole canvas next.
     */
    private fun rejoined(message: ServerMessage.RoomJoined): GameSession {
        val now = message.room
        val sameTurn = now.phase != RoomPhase.LOBBY && now.round == room?.round && now.drawerId == room.drawerId
        val kept = if (sameTurn) this else withEmptyCanvas().copy(chat = emptyList(), turnScores = emptyMap())
        return kept.copy(room = now, word = message.word, token = message.token ?: token)
    }

    /**
     * One change to the server's canvas, which makes it [version]. Applied only if it's the
     * next version. Otherwise this phone missed one: wait for the whole canvas instead.
     * While waiting, changes are skipped, because the whole canvas already has them.
     */
    private fun canvasChange(version: Int, ack: Int?, change: (List<StrokePart>) -> List<StrokePart>): GameSession = when {
        waitingForCanvas -> this
        version != canvasVersion + 1 -> copy(waitingForCanvas = true)
        else -> copy(canvas = change(canvas), canvasVersion = version).settledUpTo(ack)
    }

    /** The server has dealt with the drawer's actions up to seq [ack]: they're in [canvas] now, or were refused. */
    private fun settledUpTo(ack: Int?): GameSession =
        if (ack == null) this else copy(myActions = myActions.filter { it.seq > ack })

    /** A new turn, or the lobby: nothing on the canvas, and the drawer's numbering starts over. */
    private fun withEmptyCanvas(): GameSession = copy(
        canvas = emptyList(), canvasVersion = 0, waitingForCanvas = false,
        myActions = emptyList(), lastSeq = 0, lastStrokeId = 0,
    )

    /** The id for the drawer's next stroke: above every id used this turn, so it's never reused. */
    fun nextStrokeId(): Int = maxOf(lastStrokeId, canvas.maxOfOrNull { it.strokeId } ?: 0) + 1

    /** The drawer did [actions] (numbered from lastSeq + 1): show them now, until the server deals with them. */
    fun withMyActions(actions: List<DrawingAction>): GameSession = copy(
        myActions = myActions + actions,
        lastSeq = actions.maxOfOrNull { it.seq } ?: lastSeq,
        lastStrokeId = maxOf(lastStrokeId, actions.maxOfOrNull { (it as? DrawingAction.AddPart)?.part?.strokeId ?: 0 } ?: 0),
    )

    /**
     * roundScores plus [turnScores]. The first turn_end of a new [round] starts the
     * tally over, so it only ever holds this round's points.
     */
    private fun addToRound(round: Int, turnScores: Map<String, Int>): Map<String, Int> {
        val soFar = if (round == roundScoresRound) roundScores else emptyMap()
        return (soFar.keys + turnScores.keys).associateWith { (soFar[it] ?: 0) + (turnScores[it] ?: 0) }
    }

    /** A player's name, from their id. */
    fun nameOf(playerId: String?): String =
        room?.players?.firstOrNull { it.playerId == playerId }?.name ?: "Someone"
}

/**
 * One of the drawer's drawing actions, numbered with seq (protocol v2). Kept until the
 * server has dealt with it, so the drawer sees it straight away.
 */
sealed class DrawingAction {
    abstract val seq: Int

    /** The canvas with this action done to it. */
    abstract fun applyTo(strokes: List<StrokePart>): List<StrokePart>

    /** What to send the server. */
    abstract fun toMessage(): ClientMessage

    data class AddPart(override val seq: Int, val part: StrokePart) : DrawingAction() {
        override fun applyTo(strokes: List<StrokePart>) = strokes.withPart(part)
        override fun toMessage() = ClientMessage.Stroke(part, seq)
    }

    data class Remove(override val seq: Int, val strokeId: Int) : DrawingAction() {
        override fun applyTo(strokes: List<StrokePart>) = strokes.without(strokeId)
        override fun toMessage() = ClientMessage.Undo(strokeId, seq)
    }

    data class Clear(override val seq: Int) : DrawingAction() {
        override fun applyTo(strokes: List<StrokePart>) = emptyList<StrokePart>()
        override fun toMessage() = ClientMessage.ClearCanvas(seq)
    }
}

/** These strokes plus [part]: a new stroke, or the next part of one being drawn. */
internal fun List<StrokePart>.withPart(part: StrokePart): List<StrokePart> {
    val index = indexOfFirst { it.strokeId == part.strokeId }
    if (index < 0) return this + part
    val joined = this[index].let { it.copy(points = it.points + part.points, done = part.done) }
    return toMutableList().also { it[index] = joined }
}

/** These strokes without the one with [strokeId]. */
internal fun List<StrokePart>.without(strokeId: Int): List<StrokePart> = filterNot { it.strokeId == strokeId }

/** One line in the chat. playerId is null for the server's own notes ("Jerry guessed it!"). */
data class ChatEntry(
    val playerId: String?,
    val text: String,
)
