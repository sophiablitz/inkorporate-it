package it.inkorporate

import it.inkorporate.protocol.CloseReason
import it.inkorporate.protocol.ErrorCode
import it.inkorporate.protocol.Point
import it.inkorporate.protocol.RECONNECT_GRACE_SECONDS
import it.inkorporate.protocol.RoomPhase
import it.inkorporate.protocol.RoomSettings
import it.inkorporate.protocol.SECONDS_TO_START
import it.inkorporate.protocol.ServerMessage
import it.inkorporate.protocol.StrokePart
import it.inkorporate.protocol.TURN_RESULTS_SECONDS
import it.inkorporate.protocol.encodeServer
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * One room's game, with no sockets: each "phone" is a list of what it was sent.
 * Timers run on virtual time, so advanceTimeBy(10_000) is 10 seconds passing instantly.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class TurnManagerTest {

    /** A pretend phone: everything the server sends it lands in [got]. */
    private class Phone(name: String) {
        val got = mutableListOf<ServerMessage>()
        val player = PlayerConnection(id = name, name = name, sendToPhone = { got += it })

        inline fun <reified T : ServerMessage> all(): List<T> = got.filterIsInstance<T>()
        inline fun <reified T : ServerMessage> last(): T = all<T>().last()
        fun lastError(): ErrorCode = last<ServerMessage.ErrorMessage>().code
    }

    private val host = Phone("host")
    private val ana = Phone("ana")
    private val room = GameRoom("123456", host.player)

    /** Every warning the game logged. */
    private val warnings = mutableListOf<String>()

    /** How many times the game told the server it closed. */
    private var closedCalls = 0

    /** A game with host and ana in the lobby. The word is always "barn". */
    private fun TestScope.game(rounds: Int = 3): TurnManager {
        val game = TurnManager(
            room = room,
            words = listOf("barn"),
            scope = backgroundScope,
            settings = RoomSettings(rounds = rounds, turnSeconds = 80),
            now = { testScheduler.currentTime },
            warn = { warnings += it },
            onClosed = { closedCalls++ },
        )
        game.onCreated()
        assertEquals(null, game.join(ana.player))
        return game
    }

    /** Lets a dropped player's seat run out (RECONNECT_GRACE_SECONDS). */
    private fun TestScope.waitForSeatToRunOut() = advanceTimeBy(RECONNECT_GRACE_SECONDS * 1_000L + 1)

    /** Lets the turn's results run out, so the next turn (or the end of the game) begins. */
    private fun TestScope.waitForResults() = advanceTimeBy(TURN_RESULTS_SECONDS * 1_000L + 1)

    private fun stroke(id: Int) = StrokePart(id, listOf(Point(0.5f, 0.5f)), "#000000")

    // --- the lobby ---

    @Test
    fun `joining tells the joiner they're in and everyone else who joined`() = runTest {
        game()
        assertEquals("ana", ana.last<ServerMessage.RoomJoined>().playerId)
        assertEquals(listOf("host", "ana"), host.last<ServerMessage.RoomUpdate>().room.players.map { it.name })
    }

    @Test
    fun `only the host can start, and not alone`() = runTest {
        val game = game()
        game.onStartGame(ana.player)
        assertEquals(ErrorCode.NOT_HOST, ana.lastError())

        game.onLeave(ana.player)
        game.onStartGame(host.player)
        assertEquals(ErrorCode.NOT_ENOUGH_PLAYERS, host.lastError())
    }

    @Test
    fun `nobody can join once the game has started`() = runTest {
        val game = game()
        game.onStartGame(host.player)
        assertEquals(ErrorCode.GAME_ALREADY_STARTED, game.join(Phone("late").player))
    }

    // --- getting ready (#160) ---

    @Test
    fun `only the drawer gets the word, and everyone sees they're getting ready`() = runTest {
        val game = game()
        game.onStartGame(host.player)

        assertEquals("barn", host.last<ServerMessage.TurnStart>().word) // host joined first, so draws first
        assertEquals("____", ana.last<ServerMessage.TurnStart>().word)
        val room = ana.last<ServerMessage.TurnStart>().room
        assertEquals(RoomPhase.GETTING_READY, room.phase)
        assertEquals("host", room.drawerId)
        assertEquals(1, room.round)
    }

    @Test
    fun `the drawer's Start begins the turn, and nobody else's does`() = runTest {
        val game = game()
        game.onStartGame(host.player)

        game.onStartDrawing(ana.player)
        assertEquals(ErrorCode.NOT_DRAWER, ana.lastError())

        game.onStartDrawing(host.player)
        assertEquals(RoomPhase.DRAWING, ana.last<ServerMessage.RoomUpdate>().room.phase)
        assertEquals(1, ana.all<ServerMessage.TurnStart>().size) // the word is only sent once a turn
    }

    @Test
    fun `nothing sent to a guesser has the word in it until turn_end`() = runTest {
        val game = game()
        game.onStartGame(host.player)
        game.onChat(ana.player, "barn") // a lucky guess before the drawing starts
        game.onStartDrawing(host.player)
        game.onChat(host.player, "barn")
        game.onChat(ana.player, "barn")

        val beforeTheReveal = ana.got.takeWhile { it !is ServerMessage.TurnEnd }
        assertTrue(beforeTheReveal.size < ana.got.size) // so this really checked a whole turn
        assertTrue(beforeTheReveal.none { "barn" in encodeServer(it).lowercase() })
    }

    @Test
    fun `hidden words keep their spaces and hyphens`() {
        assertEquals("____", hiddenWord("barn"))
        assertEquals("___ _____", hiddenWord("ice cream"))
        assertEquals("_-_____", hiddenWord("t-shirt"))
    }

    @Test
    fun `the turn starts on its own once the drawer's time to look runs out`() = runTest {
        val game = game()
        game.onStartGame(host.player)

        advanceTimeBy(SECONDS_TO_START * 1_000L - 1)
        assertTrue(ana.all<ServerMessage.RoomUpdate>().none { it.room.phase == RoomPhase.DRAWING })
        advanceTimeBy(2)
        assertEquals(1, ana.all<ServerMessage.RoomUpdate>().count { it.room.phase == RoomPhase.DRAWING })
    }

    // --- drawing and guessing ---

    @Test
    fun `each stroke goes to everyone with the next canvas version, and only the drawer's copy has the ack`() = runTest {
        val game = game()
        game.onStartGame(host.player)
        game.onStartDrawing(host.player)

        game.onStroke(host.player, stroke(1), seq = 1)
        game.onStroke(host.player, stroke(2), seq = 2)
        assertEquals(listOf(ServerMessage.Stroke(stroke(1), 1), ServerMessage.Stroke(stroke(2), 2)), ana.all<ServerMessage.Stroke>())
        assertEquals(listOf(ServerMessage.Stroke(stroke(1), 1, ack = 1), ServerMessage.Stroke(stroke(2), 2, ack = 2)), host.all<ServerMessage.Stroke>())
    }

    @Test
    fun `undo removes the stroke it names, for everyone, and guessers can't draw`() = runTest {
        val game = game()
        game.onStartGame(host.player)
        game.onStartDrawing(host.player)
        game.onStroke(host.player, stroke(1), seq = 1)
        game.onStroke(host.player, stroke(2), seq = 2)

        game.onUndo(host.player, strokeId = 1, seq = 3)
        assertEquals(ServerMessage.StrokeRemoved(1, version = 3), ana.last<ServerMessage.StrokeRemoved>())
        assertEquals(ServerMessage.StrokeRemoved(1, version = 3, ack = 3), host.last<ServerMessage.StrokeRemoved>())
        game.onClearCanvas(host.player, seq = 4)
        assertEquals(ServerMessage.CanvasCleared(version = 4), ana.last<ServerMessage.CanvasCleared>())
        assertEquals(ServerMessage.CanvasCleared(version = 4, ack = 4), host.last<ServerMessage.CanvasCleared>())

        game.onStroke(ana.player, stroke(5), seq = 1)
        game.onUndo(ana.player, strokeId = 2, seq = 2)
        assertEquals(ErrorCode.NOT_DRAWER, ana.lastError())
        assertEquals(1, ana.all<ServerMessage.CanvasCleared>().size + ana.all<ServerMessage.Canvas>().size)
    }

    @Test
    fun `a stroke drawn while getting ready is refused, and only the drawer gets the canvas back (#256)`() = runTest {
        val game = game()
        game.onStartGame(host.player)
        game.onStroke(host.player, stroke(1), seq = 1)

        // The drawer's phone already shows stroke 1. This empty canvas with ack 1 takes it away.
        assertEquals(ServerMessage.Canvas(emptyList(), version = 0, ack = 1), host.last<ServerMessage.Canvas>())
        assertTrue(ana.all<ServerMessage.Canvas>().isEmpty() && ana.all<ServerMessage.Stroke>().isEmpty())
        assertTrue(warnings.isEmpty()) // nothing went wrong on the server's side

        game.onStartDrawing(host.player)
        game.onStroke(host.player, stroke(2), seq = 2)
        assertEquals(ServerMessage.Stroke(stroke(2), version = 1), ana.last<ServerMessage.Stroke>())
    }

    @Test
    fun `a reused stroke id or an undo of a missing stroke is refused, with the canvas to the drawer`() = runTest {
        val game = game()
        game.onStartGame(host.player)
        game.onStartDrawing(host.player)
        game.onStroke(host.player, stroke(1), seq = 1)
        game.onStroke(host.player, stroke(2), seq = 2)
        game.onUndo(host.player, strokeId = 2, seq = 3)

        game.onStroke(host.player, stroke(2), seq = 4) // the id of the stroke just undone
        assertEquals(ServerMessage.Canvas(listOf(stroke(1)), version = 3, ack = 4), host.last<ServerMessage.Canvas>())
        game.onUndo(host.player, strokeId = 7, seq = 5)
        assertEquals(ServerMessage.Canvas(listOf(stroke(1)), version = 3, ack = 5), host.last<ServerMessage.Canvas>())
        assertEquals(2, ana.all<ServerMessage.Stroke>().size) // ana saw neither
    }

    @Test
    fun `an action with a seq already dealt with is skipped, so a resent one isn't applied twice`() = runTest {
        val game = game()
        game.onStartGame(host.player)
        game.onStartDrawing(host.player)
        game.onStroke(host.player, StrokePart(1, listOf(Point(0.1f, 0.1f)), "#000000", done = false), seq = 1)
        game.onStroke(host.player, StrokePart(1, listOf(Point(0.1f, 0.1f)), "#000000", done = false), seq = 1)
        game.onClearCanvas(host.player, seq = 2)
        game.onClearCanvas(host.player, seq = 2)

        assertEquals(1, ana.all<ServerMessage.Stroke>().size)
        assertEquals(1, ana.all<ServerMessage.CanvasCleared>().size)
        assertTrue(host.all<ServerMessage.Canvas>().isEmpty())
    }

    @Test
    fun `sync_canvas sends the whole canvas, oldest first, with the ack only for the drawer`() = runTest {
        val game = game()
        game.onStartGame(host.player)
        game.onStartDrawing(host.player)
        game.onStroke(host.player, stroke(1), seq = 1)
        game.onStroke(host.player, stroke(2), seq = 2)
        game.onUndo(host.player, strokeId = 1, seq = 3)
        game.onStroke(host.player, stroke(3), seq = 4)

        game.onSyncCanvas(ana.player)
        assertEquals(ServerMessage.Canvas(listOf(stroke(2), stroke(3)), version = 4), ana.last<ServerMessage.Canvas>())
        game.onSyncCanvas(host.player)
        assertEquals(ServerMessage.Canvas(listOf(stroke(2), stroke(3)), version = 4, ack = 4), host.last<ServerMessage.Canvas>())
    }

    @Test
    fun `a new turn starts the canvas at version 0, with seq and stroke ids from 1 again`() = runTest {
        val game = game()
        game.onStartGame(host.player)
        game.onStartDrawing(host.player)
        game.onStroke(host.player, stroke(1), seq = 1)
        game.onChat(ana.player, "barn")
        waitForResults()

        game.onStartDrawing(ana.player)
        game.onStroke(ana.player, stroke(1), seq = 1)
        assertEquals(ServerMessage.Stroke(stroke(1), version = 1), host.last<ServerMessage.Stroke>())
        assertEquals(ServerMessage.Stroke(stroke(1), version = 1, ack = 1), ana.last<ServerMessage.Stroke>())
    }

    @Test
    fun `refused strokes log one warning a turn`() = runTest {
        val game = game()
        game.onStartGame(host.player)
        game.onStartDrawing(host.player)
        game.onStroke(host.player, stroke(1), seq = 1)
        assertTrue(warnings.isEmpty())

        game.onStroke(host.player, stroke(1), seq = 2) // stroke 1 is already done
        game.onStroke(host.player, stroke(1), seq = 3)
        assertEquals(listOf("Room 123456: refused stroke 1 from player host (1 points)"), warnings)

        game.onChat(ana.player, "barn")
        waitForResults()
        game.onStartDrawing(ana.player)
        game.onStroke(ana.player, stroke(1), seq = 1)
        game.onStroke(ana.player, stroke(1), seq = 2)
        assertEquals(2, warnings.size) // a new turn, so it warns again
    }

    @Test
    fun `a wrong guess is chat, a right one is correct_guess and never chat`() = runTest {
        val game = game()
        game.onStartGame(host.player)
        game.onStartDrawing(host.player)

        game.onChat(ana.player, "box?")
        game.onChat(ana.player, "  BARN ")

        assertEquals(listOf("box?"), host.all<ServerMessage.Chat>().map { it.text })
        assertEquals("ana", host.last<ServerMessage.CorrectGuess>().playerId)
    }

    @Test
    fun `the drawer's chat is ignored during their turn`() = runTest {
        val game = game()
        game.onStartGame(host.player)
        game.onChat(host.player, "it's a barn") // while getting ready
        game.onStartDrawing(host.player)
        game.onChat(host.player, "barn")       // while drawing
        assertTrue(ana.all<ServerMessage.Chat>().isEmpty())
    }

    @Test
    fun `everyone guessing ends the turn with points for the guesser and the drawer`() = runTest {
        val game = game()
        game.onStartGame(host.player)
        game.onStartDrawing(host.player)

        advanceTimeBy(9_000)
        game.onChat(ana.player, "barn")

        val end = host.last<ServerMessage.TurnEnd>()
        assertEquals("barn", end.word)
        assertEquals(RoomPhase.TURN_OVER, end.room.phase)
        assertEquals(151, end.turnScores["ana"]) // first guesser at 9 s of 80, from the design doc's table
        assertTrue((end.turnScores["host"] ?: 0) > 0)
        assertEquals(151, end.room.players.first { it.playerId == "ana" }.score)
    }

    @Test
    fun `every step counts down from its full time, and drawing ends the turn`() = runTest {
        val game = game()
        game.onStartGame(host.player)
        advanceTimeBy((SECONDS_TO_START + 80 + TURN_RESULTS_SECONDS) * 1_000L)
        runCurrent() // getting ready, drawing and the results all ran out, so turn 2 is getting ready

        val expected = (SECONDS_TO_START downTo 0) + (80 downTo 0) + (TURN_RESULTS_SECONDS downTo 0) + SECONDS_TO_START
        assertEquals(expected, ana.all<ServerMessage.TimeLeft>().map { it.seconds })
        assertEquals(mapOf("host" to 0), ana.last<ServerMessage.TurnEnd>().turnScores) // nobody guessed
    }

    @Test
    fun `starting to draw early stops the getting-ready countdown`() = runTest {
        val game = game()
        game.onStartGame(host.player)
        advanceTimeBy(1_001) // a second in, so there's still time left to skip
        game.onStartDrawing(host.player)
        advanceTimeBy(2_001)

        assertEquals(listOf(SECONDS_TO_START, SECONDS_TO_START - 1, 80, 79, 78), ana.all<ServerMessage.TimeLeft>().map { it.seconds })
    }

    // --- from turn to turn ---

    @Test
    fun `after the results the next player draws, and a new round starts once everyone has drawn`() = runTest {
        val game = game()
        game.onStartGame(host.player)
        game.onStartDrawing(host.player)
        game.onChat(ana.player, "barn")
        waitForResults()
        assertEquals("barn", ana.last<ServerMessage.TurnStart>().word) // ana draws turn 2
        assertEquals("____", host.last<ServerMessage.TurnStart>().word)

        game.onStartDrawing(ana.player)
        game.onChat(host.player, "barn")
        waitForResults()
        assertEquals(2, host.last<ServerMessage.TurnStart>().room.round) // both drew, so round 2
    }

    @Test
    fun `the host can skip the results, so the next turn starts after 1 second`() = runTest {
        val game = game()
        game.onStartGame(host.player)
        game.onStartDrawing(host.player)
        game.onChat(ana.player, "barn")
        advanceTimeBy(2_001) // 2 seconds into the results, so 6 left
        assertEquals(6, ana.last<ServerMessage.TimeLeft>().seconds)

        game.onSkipResults(host.player)
        assertEquals(1, ana.last<ServerMessage.TimeLeft>().seconds)
        assertEquals(1, ana.all<ServerMessage.TurnStart>().size) // the next turn hasn't started yet

        advanceTimeBy(1_001)
        assertEquals("ana", ana.last<ServerMessage.TurnStart>().room.drawerId)
        assertEquals(2, ana.all<ServerMessage.TurnStart>().size)
        advanceTimeBy(TURN_RESULTS_SECONDS * 1_000L) // the old countdown is gone, so no third turn
        assertEquals(2, ana.all<ServerMessage.TurnStart>().size)
    }

    @Test
    fun `only the host can skip the results, and only while they show`() = runTest {
        val game = game()
        game.onSkipResults(host.player) // still in the lobby
        assertEquals(ErrorCode.WRONG_PHASE, host.lastError())

        game.onStartGame(host.player)
        game.onStartDrawing(host.player)
        game.onSkipResults(host.player) // while drawing: this would cut the turn short
        assertEquals(ErrorCode.WRONG_PHASE, host.lastError())
        assertEquals(80, ana.last<ServerMessage.TimeLeft>().seconds)

        game.onChat(ana.player, "barn")
        game.onSkipResults(ana.player)
        assertEquals(ErrorCode.NOT_HOST, ana.lastError())
        assertEquals(TURN_RESULTS_SECONDS, ana.last<ServerMessage.TimeLeft>().seconds)
    }

    @Test
    fun `skipping the results with 1 second left changes nothing`() = runTest {
        val game = game()
        game.onStartGame(host.player)
        game.onStartDrawing(host.player)
        game.onChat(ana.player, "barn")
        advanceTimeBy((TURN_RESULTS_SECONDS - 1) * 1_000L + 1) // 1 second left
        val ticks = ana.all<ServerMessage.TimeLeft>().size

        game.onSkipResults(host.player)
        assertEquals(ticks, ana.all<ServerMessage.TimeLeft>().size) // no extra time_left 1
        advanceTimeBy(1_001)
        assertEquals("ana", ana.last<ServerMessage.TurnStart>().room.drawerId)
    }

    @Test
    fun `after every player draws every round the game ends, and the host can go back to the lobby`() = runTest {
        val game = game(rounds = 2)
        game.onStartGame(host.player)
        repeat(4) { // 2 players × 2 rounds = 4 turns
            val drawer = if (host.last<ServerMessage.TurnStart>().room.drawerId == "host") host else ana
            val guesser = if (drawer === host) ana else host
            game.onStartDrawing(drawer.player)
            game.onChat(guesser.player, "barn")
            waitForResults()
        }

        val end = ana.last<ServerMessage.GameEnd>()
        assertEquals(RoomPhase.GAME_OVER, end.room.phase)
        assertEquals(2, end.room.round)
        assertTrue(end.room.players.all { it.score > 0 })

        game.onReturnToLobby(host.player)
        val lobby = ana.last<ServerMessage.RoomUpdate>().room
        assertEquals(RoomPhase.LOBBY, lobby.phase)
        assertTrue(lobby.players.all { it.score == 0 })
        assertTrue(lobby.guessedIds.isEmpty())
    }

    // --- leaving ---

    @Test
    fun `the host leaving closes the room for everyone`() = runTest {
        val game = game()
        game.onLeave(host.player)

        assertEquals(CloseReason.HOST_LEFT, ana.last<ServerMessage.RoomClosed>().reason)
        assertTrue(game.isClosed)
    }

    @Test
    fun `only the host can close the room`() = runTest {
        val game = game()
        game.onCloseRoom(ana.player)
        assertEquals(ErrorCode.NOT_HOST, ana.lastError())

        game.onCloseRoom(host.player)
        assertEquals(CloseReason.HOST_CLOSED, ana.last<ServerMessage.RoomClosed>().reason)
        assertEquals(CloseReason.HOST_CLOSED, host.last<ServerMessage.RoomClosed>().reason)
    }

    @Test
    fun `a guest leaving the lobby only updates the room`() = runTest {
        val game = game()
        game.onLeave(ana.player)
        assertEquals(listOf("host"), host.last<ServerMessage.RoomUpdate>().room.players.map { it.name })
        assertTrue(host.all<ServerMessage.RoomClosed>().isEmpty())
    }

    @Test
    fun `the turn ends if the only player who hasn't guessed leaves`() = runTest {
        val ben = Phone("ben")
        val game = game()
        game.join(ben.player)
        game.onStartGame(host.player)
        game.onStartDrawing(host.player)
        game.onChat(ana.player, "barn")
        assertTrue(ana.all<ServerMessage.TurnEnd>().isEmpty()) // ben hasn't guessed

        game.onLeave(ben.player)
        assertEquals(1, ana.all<ServerMessage.TurnEnd>().size)
        // 1 of the 2 guessers got it, so the drawer gets half of 250, even though ben left.
        assertEquals(125, host.last<ServerMessage.TurnEnd>().turnScores["host"])
    }

    @Test
    fun `someone who leaves before the drawing starts doesn't count as a guesser`() = runTest {
        val ben = Phone("ben")
        val game = game()
        game.join(ben.player)
        game.onStartGame(host.player)
        game.onLeave(ben.player) // while the host is getting ready
        game.onStartDrawing(host.player)
        game.onChat(ana.player, "barn")

        // ana was the only guesser, so the drawer gets all 250.
        assertEquals(250, host.last<ServerMessage.TurnEnd>().turnScores["host"])
    }

    @Test
    fun `the drawer leaving ends their turn, and nobody gets points for it`() = runTest {
        val ben = Phone("ben")
        val game = game()
        game.join(ben.player)
        game.onStartGame(host.player)
        game.onStartDrawing(host.player)
        game.onChat(ana.player, "barn")
        game.onChat(ben.player, "barn") // everyone guessed, so turn 1 ends
        waitForResults()                // ana draws turn 2
        assertEquals("ana", ben.last<ServerMessage.TurnStart>().room.drawerId)

        game.onStartDrawing(ana.player)
        game.onChat(ben.player, "barn") // the host hasn't guessed yet, so the turn goes on
        val benBefore = ben.player.score

        game.onLeave(ana.player)

        assertEquals(2, ben.all<ServerMessage.TurnEnd>().size)
        val end = ben.last<ServerMessage.TurnEnd>()
        assertEquals(RoomPhase.TURN_OVER, end.room.phase)
        assertTrue(end.turnScores.isEmpty())
        assertEquals(benBefore, ben.player.score) // even though ben had guessed it

        waitForResults() // and the game carries on
        assertEquals("ben", host.last<ServerMessage.TurnStart>().room.drawerId)
    }

    @Test
    fun `a game left with one player ends`() = runTest {
        val game = game()
        game.onStartGame(host.player)
        game.onLeave(ana.player)
        assertEquals(RoomPhase.GAME_OVER, host.last<ServerMessage.GameEnd>().room.phase)
    }

    // --- a dropped connection, and rejoin_room ---

    @Test
    fun `everyone's room_joined has their own token for rejoin_room`() = runTest {
        game()
        assertEquals(host.player.token, host.last<ServerMessage.RoomJoined>().token)
        assertEquals(ana.player.token, ana.last<ServerMessage.RoomJoined>().token)
        assertTrue(host.player.token != ana.player.token)
    }

    @Test
    fun `a dropped guesser keeps their seat, and rejoining catches them up with the whole canvas`() = runTest {
        val game = game()
        game.onStartGame(host.player)
        game.onStartDrawing(host.player)
        game.onStroke(host.player, stroke(1), seq = 1)

        game.onDisconnected(ana.player, link = 0)
        game.onStroke(host.player, stroke(2), seq = 2) // ana misses this one
        advanceTimeBy(5_000)
        assertEquals(listOf("host", "ana"), host.last<ServerMessage.RoomUpdate>().room.players.map { it.name })

        val newPhone = mutableListOf<ServerMessage>()
        assertEquals(ana.player, game.onRejoin("ana", ana.player.token) { newPhone += it })
        val joined = newPhone[0] as ServerMessage.RoomJoined
        assertEquals(RoomPhase.DRAWING, joined.room.phase)
        assertEquals("____", joined.word) // still hidden from a guesser
        assertEquals(host.last<ServerMessage.TimeLeft>(), newPhone[1]) // where the countdown is now
        assertEquals(ServerMessage.Canvas(listOf(stroke(1), stroke(2)), version = 2), newPhone[2])

        game.onStroke(host.player, stroke(3), seq = 3)
        assertEquals(ServerMessage.Stroke(stroke(3), version = 3), newPhone.last()) // on the new connection
    }

    @Test
    fun `a rejoining drawer gets their ack, and actions they send again aren't applied twice`() = runTest {
        val game = game()
        game.onStartGame(host.player)
        game.onStartDrawing(host.player)
        game.onStroke(host.player, stroke(1), seq = 1)
        game.onStroke(host.player, stroke(2), seq = 2)
        game.onDisconnected(host.player, link = 0)

        val newPhone = mutableListOf<ServerMessage>()
        game.onRejoin("host", host.player.token) { newPhone += it }
        assertEquals("barn", (newPhone[0] as ServerMessage.RoomJoined).word)
        assertEquals(ServerMessage.Canvas(listOf(stroke(1), stroke(2)), version = 2, ack = 2), newPhone.last())

        // The phone wasn't sure stroke 2 arrived, so it sends it again, then the next one.
        game.onStroke(host.player, stroke(2), seq = 2)
        game.onStroke(host.player, stroke(3), seq = 3)
        assertEquals(listOf(1, 2, 3), ana.all<ServerMessage.Stroke>().map { it.part.strokeId })
    }

    @Test
    fun `a wrong token can't take a seat, and neither can anyone once it has run out`() = runTest {
        val game = game()
        game.onStartGame(host.player)
        game.onDisconnected(ana.player, link = 0)
        assertEquals(null, game.onRejoin("ana", "guessed-token") {})

        waitForSeatToRunOut()
        assertEquals(listOf("host"), room.players.map { it.name })
        assertEquals(null, game.onRejoin("ana", ana.player.token) {})
    }

    @Test
    fun `a drop noticed after the player already rejoined doesn't send them away`() = runTest {
        val game = game()
        game.onStartGame(host.player)
        game.onDisconnected(ana.player, link = 0)
        game.onRejoin("ana", ana.player.token) {}

        assertFalse(game.onDisconnected(ana.player, link = 0)) // the old connection, noticed late
        waitForSeatToRunOut()
        assertEquals(listOf("host", "ana"), room.players.map { it.name })
        assertFalse(ana.player.isAway)
    }

    @Test
    fun `a host who doesn't come back closes the room once their seat runs out, as leaving did`() = runTest {
        val game = game()
        val sam = Phone("sam")
        game.join(sam.player)
        game.onStartGame(host.player)
        game.onStartDrawing(host.player)
        game.onDisconnected(host.player, link = 0)
        assertTrue(ana.all<ServerMessage.TurnEnd>().isEmpty()) // the turn goes on while they might come back

        waitForSeatToRunOut()
        // The host leaving closes the room, as before.
        assertEquals(ServerMessage.RoomClosed(CloseReason.HOST_LEFT), ana.last<ServerMessage.RoomClosed>())
        assertEquals(1, closedCalls)
    }

    @Test
    fun `a drawer who doesn't come back ends their turn with no points, as leaving did`() = runTest {
        val game = game()
        val sam = Phone("sam")
        game.join(sam.player)
        game.onStartGame(host.player)
        game.onChat(ana.player, "barn")
        game.onStartDrawing(host.player)
        game.onChat(ana.player, "barn")
        game.onChat(sam.player, "barn")
        waitForResults()
        assertEquals("ana", ana.last<ServerMessage.TurnStart>().room.drawerId)

        game.onDisconnected(ana.player, link = 0)
        waitForSeatToRunOut()
        assertEquals(emptyMap(), host.last<ServerMessage.TurnEnd>().turnScores)
        assertEquals(listOf("host", "sam"), room.players.map { it.name })
    }
}
