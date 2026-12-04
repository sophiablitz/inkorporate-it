package com.example.inkorporate_it.data.network

import it.inkorporate.protocol.CloseReason
import it.inkorporate.protocol.Player
import it.inkorporate.protocol.Point
import it.inkorporate.protocol.Room
import it.inkorporate.protocol.RoomPhase
import it.inkorporate.protocol.ServerMessage
import it.inkorporate.protocol.StrokePart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** GameSession.apply(): what one phone knows after each server message. Pure, so no coroutines. */
class GameSessionTest {

    private val lobby = Room(
        code = "012345",
        phase = RoomPhase.LOBBY,
        hostId = "p1",
        players = listOf(Player("p1", "Jorge"), Player("p2", "Jerry")),
        totalRounds = 3,
    )
    private val gettingReady = lobby.copy(phase = RoomPhase.GETTING_READY, round = 1, drawerId = "p1")
    private val drawing = gettingReady.copy(phase = RoomPhase.DRAWING)

    private fun part(id: Int, done: Boolean = true) = StrokePart(id, listOf(Point(0.1f, 0.2f)), "#000000", done = done)

    private fun GameSession.after(vararg messages: ServerMessage) = messages.fold(this) { s, m -> s.apply(m) }

    @Test
    fun roomJoinedSetsThisPlayerAndTheRoom() {
        val session = GameSession().apply(ServerMessage.RoomJoined("p2", lobby))
        assertEquals("p2", session.myPlayerId)
        assertEquals("012345", session.room?.code)
    }

    @Test
    fun turnStartGivesEachPlayerTheWordTheyMaySee() {
        val drawer = GameSession(myPlayerId = "p1", room = lobby).apply(ServerMessage.TurnStart(gettingReady, "barn"))
        val guesser = GameSession(myPlayerId = "p2", room = lobby).apply(ServerMessage.TurnStart(gettingReady, "____"))

        assertEquals("barn", drawer.word)
        assertTrue(drawer.isMyTurnToDraw)
        assertEquals("____", guesser.word)
        assertFalse(guesser.isMyTurnToDraw)
        assertEquals(RoomPhase.GETTING_READY, guesser.phase)
    }

    @Test
    fun aNewTurnClearsTheLastOne() {
        val endOfTurn = GameSession(myPlayerId = "p2", room = drawing)
            .after(
                ServerMessage.Stroke(part(1)),
                ServerMessage.Chat("p2", "box?"),
                ServerMessage.TurnEnd("barn", mapOf("p2" to 151), drawing.copy(phase = RoomPhase.TURN_OVER)),
            )
        assertEquals("barn", endOfTurn.word) // revealed to everyone
        assertEquals(1, endOfTurn.strokes.size) // the drawing stays up on the results screen

        val next = endOfTurn.apply(ServerMessage.TurnStart(gettingReady.copy(drawerId = "p2"), "_____"))
        assertTrue(next.strokes.isEmpty())
        assertTrue(next.chat.isEmpty())
        assertEquals("_____", next.word)
        assertTrue(next.turnScores.isEmpty())
    }

    @Test
    fun roundScoresAddUpEachTurnAndStartOverInANewRound() {
        val turnOver = drawing.copy(phase = RoomPhase.TURN_OVER)
        val round1 = GameSession(myPlayerId = "p2", room = drawing).after(
            ServerMessage.TurnEnd("barn", mapOf("p1" to 50, "p2" to 151), turnOver),
            ServerMessage.TurnStart(gettingReady.copy(drawerId = "p2"), "_____"),
            ServerMessage.TurnEnd("horse", mapOf("p1" to 100, "p2" to 20), turnOver.copy(drawerId = "p2")),
        )
        assertEquals(mapOf("p1" to 150, "p2" to 171), round1.roundScores)

        val round2 = round1.after(
            ServerMessage.TurnStart(gettingReady.copy(round = 2), "____"),
            ServerMessage.TurnEnd("tree", mapOf("p1" to 0, "p2" to 80), turnOver.copy(round = 2)),
        )
        assertEquals(mapOf("p1" to 0, "p2" to 80), round2.roundScores)
    }

    @Test
    fun startingToDrawKeepsTheWordAndTimeLeftSetsTheTimer() {
        val drawer = GameSession(myPlayerId = "p1", room = lobby).after(
            ServerMessage.TurnStart(gettingReady, "barn"),
            ServerMessage.TimeLeft(10),
            ServerMessage.RoomUpdate(drawing),
            ServerMessage.TimeLeft(80),
        )
        assertEquals("barn", drawer.word)
        assertEquals(80, drawer.secondsLeft)
        assertEquals(RoomPhase.DRAWING, drawer.phase)
    }

    @Test
    fun strokePartsJoinUpAndUndoRemovesTheNewest() {
        val session = GameSession(room = drawing).after(
            ServerMessage.Stroke(part(1, done = false)),
            ServerMessage.Stroke(part(1)),
            ServerMessage.Stroke(part(2)),
            ServerMessage.Undo,
        )
        assertEquals(1, session.strokes.size)
        assertEquals(2, session.strokes.single().points.size)
    }

    @Test
    fun aCorrectGuessIsANoteInTheChat() {
        val session = GameSession(room = drawing).apply(ServerMessage.CorrectGuess("p2"))
        assertEquals(listOf(ChatEntry(null, "Jerry guessed it!")), session.chat)
    }

    @Test
    fun roomClosedForgetsTheRoomAndSaysWhy() {
        val session = GameSession(myPlayerId = "p2", room = lobby).apply(ServerMessage.RoomClosed(CloseReason.HOST_LEFT))
        assertNull(session.room)
        assertEquals(CloseReason.HOST_LEFT, session.closedReason)
    }
}
