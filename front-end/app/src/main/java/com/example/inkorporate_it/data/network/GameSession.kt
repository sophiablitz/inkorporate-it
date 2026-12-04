package com.example.inkorporate_it.data.network

import it.inkorporate.protocol.CloseReason
import it.inkorporate.protocol.Room
import it.inkorporate.protocol.RoomPhase
import it.inkorporate.protocol.ServerMessage
import it.inkorporate.protocol.StrokePart

/**
 * One game, as this phone knows it. Built only from what the server said (plus the
 * drawer's own strokes, which the server doesn't send back to the drawer).
 * Every field has a default, so GameSession() is "not in a room".
 *
 * Adapted from Sophia's GameSession on front-end/game-client.
 */
data class GameSession(
    val myPlayerId: String? = null,                // which player in room.players is this phone
    val room: Room? = null,                        // null until room_joined, and after leaving
    val word: String? = null,                      // what this phone may see: "barn", or "____" for guessers until turn_end
    val secondsLeft: Int = 0,                      // in whatever is counting down: getting ready, drawing or the results
    val strokes: List<StrokePart> = emptyList(),   // this turn's canvas, oldest first, one entry per stroke
    val chat: List<ChatEntry> = emptyList(),       // this turn's chat, oldest first
    val turnScores: Map<String, Int> = emptyMap(), // playerId to points from the last turn
    val roundScores: Map<String, Int> = emptyMap(), // playerId to points from this round's turns so far
    val roundScoresRound: Int = 0,                  // the round roundScores belongs to
    val closedReason: CloseReason? = null,         // set when the room closes
    val error: GameError? = null,                  // the last thing that went wrong, to show once
) {
    val phase: RoomPhase? get() = room?.phase
    val isMyTurnToDraw: Boolean get() = myPlayerId != null && room?.drawerId == myPlayerId

    /** The new session after [message]. Pure: no sending, so it's easy to test. */
    fun apply(message: ServerMessage): GameSession = when (message) {
        is ServerMessage.RoomJoined -> GameSession(myPlayerId = message.playerId, room = message.room)

        is ServerMessage.RoomUpdate -> when {
            message.room.phase == RoomPhase.LOBBY -> copy(
                // Back in the lobby: no turn, so nothing on the canvas.
                room = message.room, word = null,
                strokes = emptyList(), chat = emptyList(), turnScores = emptyMap(),
                roundScores = emptyMap(), roundScoresRound = 0,
            )
            else -> copy(room = message.room)
        }

        // A new drawer is getting ready: forget the last turn. time_left sets the timer.
        is ServerMessage.TurnStart -> copy(
            room = message.room, word = message.word,
            secondsLeft = 0, strokes = emptyList(), chat = emptyList(), turnScores = emptyMap(),
        )

        is ServerMessage.TimeLeft -> copy(secondsLeft = message.seconds)
        is ServerMessage.Stroke -> withStroke(message.part)
        ServerMessage.Undo -> copy(strokes = strokes.dropLast(1))
        ServerMessage.ClearCanvas -> copy(strokes = emptyList())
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

    /** Adds [part] to the canvas: a new stroke, or the next part of one being drawn. */
    fun withStroke(part: StrokePart): GameSession {
        val index = strokes.indexOfFirst { it.strokeId == part.strokeId }
        if (index < 0) return copy(strokes = strokes + part)
        val joined = strokes[index].let { it.copy(points = it.points + part.points, done = part.done) }
        return copy(strokes = strokes.toMutableList().also { it[index] = joined })
    }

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

/** One line in the chat. playerId is null for the server's own notes ("Jerry guessed it!"). */
data class ChatEntry(
    val playerId: String?,
    val text: String,
)
