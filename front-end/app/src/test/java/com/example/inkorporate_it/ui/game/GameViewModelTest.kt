package com.example.inkorporate_it.ui.game

import androidx.compose.ui.graphics.Color
import com.example.inkorporate_it.data.network.ChatEntry
import com.example.inkorporate_it.data.network.GameError
import com.example.inkorporate_it.data.network.GameSession
import com.example.inkorporate_it.model.Avatar
import com.example.inkorporate_it.model.BlobColors
import it.inkorporate.protocol.CloseReason
import it.inkorporate.protocol.ErrorCode
import it.inkorporate.protocol.Player
import it.inkorporate.protocol.Room
import it.inkorporate.protocol.RoomPhase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * How GameViewModel turns what the server said (GameSession) into what the screen draws.
 * Adapted from Sophia's GameViewModelTest on front-end/game-client.
 */
class GameViewModelTest {

    private val drawingRoom = Room(
        code = "012345",
        phase = RoomPhase.DRAWING,
        hostId = "p1",
        players = listOf(
            Player("p1", "Jorge", it.inkorporate.protocol.Avatar(inkColor = "#E5484D"), score = 40),
            Player("p2", "Jerry", score = 90),
        ),
        round = 2,
        totalRounds = 3,
        drawerId = "p2",
        guessedIds = listOf("p1"),
    )

    @Test
    fun aGuesserSeesBlanksThePlayersAndTheChat() {
        val session = GameSession(
            myPlayerId = "p1",
            room = drawingRoom,
            word = "____",
            secondsLeft = 42,
            // No strokes: ink strokes need ink's native code, which only loads on a device.
            // GameStrokesTest in androidTest checks them.
            chat = listOf(ChatEntry("p2", "hi"), ChatEntry(null, "Jorge guessed it!")),
        )

        val ui = session.toUiState()

        assertEquals(GamePhase.Drawing, ui.phase)
        assertTrue(ui.isHost)
        assertFalse(ui.isMyTurnToDraw)
        assertEquals("_ _ _ _", ui.wordHint)
        assertEquals(42, ui.secondsLeft)
        assertEquals(2, ui.round)

        val (jorge, jerry) = ui.players
        assertEquals(BlobColors.Red, jorge.avatar.inkColor)
        assertTrue(jorge.isHost && jorge.hasGuessed && !jorge.isDrawing)
        assertTrue(jerry.isDrawing && !jerry.isHost)

        assertEquals(listOf(ChatMessage("Jerry", "hi", senderId = "p2"), ChatMessage("", "Jorge guessed it!")), ui.chat)
    }

    @Test
    fun playersWithTheSameNameStayApart() {
        // Two phones both named "Jerry" (#259): each keeps its own id, and only this phone is "me".
        val twoJerrys = drawingRoom.copy(
            players = listOf(Player("p1", "Jerry"), Player("p2", "Jerry")),
        )
        val session = GameSession(
            myPlayerId = "p2",
            room = twoJerrys,
            chat = listOf(ChatEntry("p1", "barn"), ChatEntry("p2", "boat")),
        )

        val ui = session.toUiState()

        assertEquals(listOf("p1", "p2"), ui.players.map { it.id })
        assertEquals(listOf(false, true), ui.players.map { it.isMe })
        assertEquals(listOf("p1", "p2"), ui.chat.map { it.senderId })
    }

    @Test
    fun onceInARoomTheScreenIsNoLongerJoining() {
        val ui = GameSession(myPlayerId = "p1", room = drawingRoom).toUiState()
        assertFalse(ui.isJoining)
        assertEquals(null, ui.joinFailedMessage)
    }

    @Test
    fun whileGettingReadyTheDrawerSeesTheWordAndGuessersSeeWhoIsDrawing() {
        val ready = drawingRoom.copy(phase = RoomPhase.GETTING_READY)
        val drawer = GameSession(myPlayerId = "p2", room = ready, word = "barn").toUiState()
        val guesser = GameSession(myPlayerId = "p1", room = ready, word = "____").toUiState()

        assertEquals(GamePhase.GettingReady, drawer.phase)
        assertEquals(GamePhase.GettingReady, guesser.phase)
        assertTrue(drawer.isMyTurnToDraw)
        assertEquals("barn", drawer.wordHint)
        assertEquals("Jerry is getting ready", guesser.wordHint)
    }

    @Test
    fun hiddenWordsGetGapsAndCluesKeepTheirLetters() {
        assertEquals("_ a _ _", withGaps("_a__"))
        assertEquals("_ _ _   _ _", withGaps("___ __")) // the space between two words stays wider
        assertEquals("ice cream", withGaps("ice cream"))
    }

    @Test
    fun theEndOfATurnShowsTheWordAndEachPlayersPoints() {
        val over = drawingRoom.copy(phase = RoomPhase.TURN_OVER)
        val ui = GameSession(myPlayerId = "p1", room = over, word = "barn", turnScores = mapOf("p1" to 151)).toUiState()

        assertEquals(GamePhase.RoundOver, ui.phase)
        assertEquals("barn", ui.wordHint) // what the top bar shows on the results
        assertEquals(listOf(151, 0), ui.players.map { it.pointsThisTurn })
    }

    @Test
    fun errorsAndCloseReasonsBecomeText() {
        // A known code uses the app's own text. An unknown one uses the server's.
        assertEquals("That room is full.", GameError.FromServer(ErrorCode.ROOM_FULL, "from the server").toText())
        assertEquals("from the server", GameError.FromServer(ErrorCode.UNKNOWN, "from the server").toText())
        assertEquals("The host closed the room.", CloseReason.HOST_CLOSED.toText())
    }

    @Test
    fun colorsAndAvatarsSurviveTheTripToTheServerAndBack() {
        BlobColors.all.forEach { color -> assertEquals(color, hexToColor(colorToHex(color))) }

        val wire = Avatar(hatId = "beanie", eyesId = "wide", inkColor = BlobColors.Teal).toWire()
        assertEquals(it.inkorporate.protocol.Avatar("beanie", "wide", "#2BB5C9"), wire)
    }

    @Test
    fun aBadColorIsBlack() {
        assertEquals(Color.Black, hexToColor("not a color"))
    }

    @Test
    fun drawersAreTrackedEachRoundAndStartOverInTheLobby() {
        var drawers = DrawersThisRound()
        fun step(phase: GamePhase, round: Int, drawerId: String?): Set<String> {
            drawers = drawers.next(phase, round, drawerId)
            return drawers.ids
        }

        assertEquals(setOf("p1"), step(GamePhase.GettingReady, round = 1, drawerId = "p1"))
        assertEquals(setOf("p1"), step(GamePhase.Drawing, round = 1, drawerId = "p1")) // same turn
        assertEquals(setOf("p1"), step(GamePhase.RoundOver, round = 1, drawerId = "p1"))
        assertEquals(setOf("p1", "p2"), step(GamePhase.GettingReady, round = 1, drawerId = "p2"))
        assertEquals(setOf("p3"), step(GamePhase.GettingReady, round = 2, drawerId = "p3")) // new round
        assertEquals(emptySet<String>(), step(GamePhase.Waiting, round = 0, drawerId = null)) // lobby
    }
}
