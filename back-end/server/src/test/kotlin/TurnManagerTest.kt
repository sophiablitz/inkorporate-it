package it.inkorporate

import it.inkorporate.protocol.CloseReason
import it.inkorporate.protocol.ErrorCode
import it.inkorporate.protocol.Point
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
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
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

    /** A game with host and ana in the lobby. The word is always "barn". Players draw in join order. */
    private fun TestScope.game(
        rounds: Int = 3,
        pickDrawer: (List<PlayerConnection>) -> PlayerConnection = { it.first() },
    ): TurnManager {
        val game = TurnManager(
            room = room,
            words = listOf("barn"),
            scope = backgroundScope,
            settings = RoomSettings(rounds = rounds, turnSeconds = 80),
            now = { testScheduler.currentTime },
            warn = { warnings += it },
            pickDrawer = pickDrawer,
        )
        game.onCreated()
        assertEquals(null, game.join(ana.player))
        return game
    }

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
    fun `the drawer's strokes reach everyone else, and guessers can't draw`() = runTest {
        val game = game()
        game.onStartGame(host.player)
        game.onStartDrawing(host.player)

        game.onStroke(host.player, stroke(1))
        game.onUndo(host.player)
        assertEquals(1, ana.all<ServerMessage.Stroke>().size)
        assertEquals(1, ana.all<ServerMessage.Undo>().size)
        assertTrue(host.all<ServerMessage.Stroke>().isEmpty()) // not echoed back to the drawer

        game.onStroke(ana.player, stroke(2))
        assertEquals(ErrorCode.NOT_DRAWER, ana.lastError())
    }

    @Test
    fun `clear and undo reach everyone else, and a refused stroke doesn't`() = runTest {
        val game = game()
        game.onStartGame(host.player)
        game.onStartDrawing(host.player)

        game.onUndo(host.player) // nothing to undo
        game.onStroke(host.player, stroke(1))
        game.onStroke(host.player, stroke(1)) // stroke 1 is already done
        game.onClearCanvas(host.player)
        game.onStroke(host.player, stroke(1)) // the canvas is empty again, so id 1 is free

        assertTrue(ana.all<ServerMessage.Undo>().isEmpty())
        assertEquals(2, ana.all<ServerMessage.Stroke>().size)
        assertEquals(1, ana.all<ServerMessage.ClearCanvas>().size)
    }

    @Test
    fun `refused strokes log one warning a turn`() = runTest {
        val game = game()
        game.onStartGame(host.player)
        game.onStartDrawing(host.player)
        game.onStroke(host.player, stroke(1))
        assertTrue(warnings.isEmpty())

        game.onStroke(host.player, stroke(1)) // stroke 1 is already done
        game.onStroke(host.player, stroke(1))
        assertEquals(listOf("Room 123456: refused stroke 1 from player host (1 points)"), warnings)

        game.onChat(ana.player, "barn")
        waitForResults()
        game.onStartDrawing(ana.player)
        game.onStroke(ana.player, stroke(1))
        game.onStroke(ana.player, stroke(1))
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
    fun `in a random order, everyone still draws once each round`() = runTest {
        val ben = Phone("ben")
        val phones = listOf(host, ana, ben)
        val random = Random(seed = 7)
        val game = game(rounds = 2, pickDrawer = { it.random(random) })
        game.join(ben.player)
        game.onStartGame(host.player)

        val drawers = mutableListOf<String>()
        repeat(6) {
            val drawerId = host.last<ServerMessage.TurnStart>().room.drawerId!!
            drawers += drawerId
            game.onStartDrawing(phones.first { it.player.id == drawerId }.player)
            phones.filter { it.player.id != drawerId }.forEach { game.onChat(it.player, "barn") }
            waitForResults()
        }

        assertEquals(setOf("host", "ana", "ben"), drawers.take(3).toSet())
        assertEquals(setOf("host", "ana", "ben"), drawers.drop(3).toSet())
        assertEquals(RoomPhase.GAME_OVER, host.last<ServerMessage.GameEnd>().room.phase)
    }

    @Test
    fun `a game left with one player ends`() = runTest {
        val game = game()
        game.onStartGame(host.player)
        game.onLeave(ana.player)
        assertEquals(RoomPhase.GAME_OVER, host.last<ServerMessage.GameEnd>().room.phase)
    }
}
