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
                ServerMessage.Stroke(part(1), version = 1),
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
    fun strokePartsJoinUpAndStrokeRemovedRemovesTheOneItNames() {
        val session = GameSession(room = drawing).after(
            ServerMessage.Stroke(part(1, done = false), version = 1),
            ServerMessage.Stroke(part(1), version = 2),
            ServerMessage.Stroke(part(2), version = 3),
            ServerMessage.StrokeRemoved(2, version = 4),
        )
        assertEquals(1, session.strokes.size)
        assertEquals(2, session.strokes.single().points.size)
        assertEquals(4, session.canvasVersion)
    }

    @Test
    fun aMissedVersionWaitsForTheWholeCanvasThenCarriesOn() {
        val missed = GameSession(room = drawing).after(
            ServerMessage.Stroke(part(1), version = 1),
            ServerMessage.Stroke(part(3), version = 3), // version 2 never arrived
        )
        assertTrue(missed.waitingForCanvas)
        assertEquals(listOf(1), missed.strokes.map { it.strokeId })

        val synced = missed.after(
            ServerMessage.CanvasCleared(version = 4), // the whole canvas is on its way, and has this already
            ServerMessage.Canvas(listOf(part(2), part(3)), version = 4),
            ServerMessage.Stroke(part(4), version = 5),
        )
        assertFalse(synced.waitingForCanvas)
        assertEquals(listOf(2, 3, 4), synced.strokes.map { it.strokeId })
    }

    @Test
    fun theDrawersOwnActionsShowOnTopUntilTheServerSettlesThem() {
        val drawer = GameSession(myPlayerId = "p1", room = drawing)
            .withMyActions(listOf(DrawingAction.AddPart(1, part(1)), DrawingAction.AddPart(2, part(2)), DrawingAction.Remove(3, 1)))
        assertEquals(listOf(2), drawer.strokes.map { it.strokeId })

        // The server's copy of stroke 1 comes back (ack 1): it's in canvas now, not shown twice.
        val oneBack = drawer.apply(ServerMessage.Stroke(part(1), version = 1, ack = 1))
        assertEquals(listOf(DrawingAction.AddPart(2, part(2)), DrawingAction.Remove(3, 1)), oneBack.myActions)
        assertEquals(listOf(2), oneBack.strokes.map { it.strokeId })

        val allBack = oneBack.after(
            ServerMessage.Stroke(part(2), version = 2, ack = 2),
            ServerMessage.StrokeRemoved(1, version = 3, ack = 3),
        )
        assertTrue(allBack.myActions.isEmpty())
        assertEquals(listOf(part(2)), allBack.strokes)
    }

    @Test
    fun aStrokeTheServerRefusedDisappearsFromTheDrawersCanvas() {
        // Drawn while getting ready (#256): before v2 the drawer kept it and nobody else saw it.
        val drawer = GameSession(myPlayerId = "p1", room = gettingReady)
            .withMyActions(listOf(DrawingAction.AddPart(1, part(1))))
            .apply(ServerMessage.Canvas(emptyList(), version = 0, ack = 1))
        assertTrue(drawer.strokes.isEmpty())
        assertTrue(drawer.myActions.isEmpty())
    }

    @Test
    fun strokeIdsAreNeverReusedInATurnEvenAfterAnUndo() {
        val drawer = GameSession(myPlayerId = "p1", room = drawing)
            .withMyActions(listOf(DrawingAction.AddPart(1, part(1)), DrawingAction.AddPart(2, part(2)), DrawingAction.Remove(3, 2)))
        // Before v2 the next stroke took the undone stroke's id, and the server refused it
        // if that undo had been lost.
        assertEquals(3, drawer.nextStrokeId())
        assertEquals(3, drawer.lastSeq)
    }

    @Test
    fun aNewTurnStartsTheCanvasAndTheNumberingOver() {
        val drawer = GameSession(myPlayerId = "p1", room = drawing)
            .apply(ServerMessage.Stroke(part(1), version = 1, ack = 1))
            .withMyActions(listOf(DrawingAction.AddPart(2, part(2))))
            .apply(ServerMessage.TurnStart(gettingReady.copy(drawerId = "p2"), "____"))
        assertEquals(GameSession(myPlayerId = "p1", room = gettingReady.copy(drawerId = "p2"), word = "____"), drawer)
        assertEquals(1, drawer.nextStrokeId())
    }

    @Test
    fun rejoiningInTheSameTurnKeepsTheDrawersUnsentActions() {
        val before = GameSession(myPlayerId = "p1", room = drawing, token = "secret", chat = listOf(ChatEntry("p2", "box?")))
            .apply(ServerMessage.Stroke(part(1), version = 1, ack = 1))
            .withMyActions(listOf(DrawingAction.AddPart(2, part(2))))
        val back = before.after(
            ServerMessage.RoomJoined("p1", drawing, token = "secret", word = "barn"),
            ServerMessage.Canvas(listOf(part(1)), version = 1, ack = 1),
        )
        assertEquals(listOf(DrawingAction.AddPart(2, part(2))), back.myActions) // still to send
        assertEquals(listOf(1, 2), back.strokes.map { it.strokeId })
        assertEquals("barn", back.word)
        assertEquals(before.chat, back.chat)
    }

    @Test
    fun rejoiningIntoANewTurnStartsItFresh() {
        val before = GameSession(myPlayerId = "p1", room = drawing, token = "secret")
            .withMyActions(listOf(DrawingAction.AddPart(1, part(1))))
        val nextTurn = gettingReady.copy(drawerId = "p2")
        val back = before.after(
            ServerMessage.RoomJoined("p1", nextTurn, token = "secret", word = "_____"),
            ServerMessage.Canvas(emptyList(), version = 0),
        )
        assertTrue(back.myActions.isEmpty())
        assertTrue(back.strokes.isEmpty())
        assertEquals("_____", back.word)
        assertEquals("secret", back.token)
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
