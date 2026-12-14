package com.example.inkorporate_it.data.network

import it.inkorporate.protocol.Avatar
import it.inkorporate.protocol.ErrorCode
import it.inkorporate.protocol.Point
import it.inkorporate.protocol.RoomPhase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The real GameClient playing against the stub server, the way the app does while
 * USE_STUB_SERVER is true. Adapted from Sophia's StubServerSocketTest.
 */
class StubServerSocketTest {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    // 1 stub "second" is 10 ms, so a 20-second turn takes 0.2 s.
    private val stub = StubServerSocket(scope, millisPerSecond = 10)
    private val client = GameClient(stub, scope)

    @After
    fun tearDown() = scope.cancel()

    /** Waits (up to 2 s) until the game reaches [phase]. */
    private suspend fun awaitPhase(phase: RoomPhase) = withTimeout(2_000) {
        while (client.state.value.phase != phase) delay(2)
    }

    private val you get() = client.state.value.room!!.players.first { it.playerId == client.state.value.myPlayerId }

    @Test
    fun creatingARoomMakesYouHostWithTwoBots() = runBlocking {
        client.createRoom("Jorge", Avatar())
        val session = client.state.value
        assertEquals(RoomPhase.LOBBY, session.phase)
        assertEquals(session.myPlayerId, session.room!!.hostId)
        assertEquals(listOf("Jorge", "Stub player 1", "Stub player 2"), session.room!!.players.map { it.name })
    }

    @Test
    fun joiningTheMissingRoomCodeFailsWithRoomNotFound() = runBlocking {
        client.joinRoom(StubServerSocket.MISSING_ROOM_CODE, "Jerry", Avatar())
        val session = client.state.value
        assertNull(session.room)
        assertEquals(ErrorCode.ROOM_NOT_FOUND, (session.error as GameError.FromServer).code)
    }

    @Test
    fun joiningTheFullRoomCodeFailsWithRoomFull() = runBlocking {
        client.joinRoom(StubServerSocket.FULL_ROOM_CODE, "Jerry", Avatar())
        val session = client.state.value
        assertNull(session.room)
        assertEquals(ErrorCode.ROOM_FULL, (session.error as GameError.FromServer).code)
    }

    @Test
    fun theErrorChatAnswersWithAnErrorAndIsNotSentAsChat() = runBlocking {
        client.joinRoom("012345", "Jerry", Avatar())
        client.sendChat(StubServerSocket.ERROR_CHAT)
        val session = client.state.value
        assertEquals(StubServerSocket.ERROR_CHAT_REPLY, (session.error as GameError.FromServer).message)
        assertTrue(session.chat.none { it.text == StubServerSocket.ERROR_CHAT })
        assertTrue(session.room != null) // still in the room
    }

    @Test
    fun yourStrokesComeBackSettledAndOneDrawnBeforeTheTimerStartsDisappears() = runBlocking {
        client.createRoom("Jorge", Avatar())
        client.startGame()
        client.sendStroke(listOf(Point(0.1f, 0.1f)), "#000000", 8f) // still getting ready: refused
        assertTrue(client.state.value.strokes.isEmpty())

        client.startDrawing()
        client.sendStroke(listOf(Point(0.2f, 0.2f)), "#000000", 8f)
        client.sendStroke(listOf(Point(0.3f, 0.3f)), "#000000", 8f)
        client.undo()
        val session = client.state.value
        assertTrue(session.myActions.isEmpty()) // every action came back from the "server"
        assertEquals(listOf(2), session.strokes.map { it.strokeId })
        assertEquals(session.canvas, session.strokes)
    }

    @Test
    fun onYourTurnYouSeeTheWordAndTheBotsGuessItForPoints() = runBlocking {
        client.createRoom("Jorge", Avatar())
        client.startGame()
        assertEquals(RoomPhase.GETTING_READY, client.state.value.phase)
        assertEquals(StubServerSocket.STUB_WORD, client.state.value.word)

        client.startDrawing()
        awaitPhase(RoomPhase.TURN_OVER) // both bots guess, which ends the turn early

        val scores = client.state.value.turnScores
        assertEquals(StubServerSocket.GUESS_POINTS.take(2), listOf(scores["bot"], scores["guesser"]))
        assertEquals(2 * StubServerSocket.DRAWER_POINTS_PER_GUESS, scores[client.state.value.myPlayerId])
        assertEquals(120, you.score)
    }

    @Test
    fun guessingTheBotsWordScoresAndNeverShowsTheWordInChat() = runBlocking {
        client.joinRoom("012345", "Jerry", Avatar()) // "Stub player 1" hosts, so it draws first
        client.startGame()
        assertEquals("____", client.state.value.word) // guessers only get blanks
        awaitPhase(RoomPhase.DRAWING)

        client.sendChat("box?")
        client.sendChat("BARN")
        awaitPhase(RoomPhase.TURN_OVER)

        val session = client.state.value
        assertEquals(StubServerSocket.STUB_WORD, session.word) // revealed
        assertTrue(session.chat.any { it.text == "box?" }) // your wrong guess, among the bots' chat
        assertTrue(session.chat.none { it.playerId != null && it.text.equals("barn", ignoreCase = true) })
        assertTrue(you.score > 0)
    }

    @Test
    fun theBotsSayHiInTheLobby() = runBlocking {
        client.createRoom("Jorge", Avatar())
        withTimeout(1_000) { while (client.state.value.chat.size < 2) delay(2) }
        assertEquals(listOf("bot", "guesser"), client.state.value.chat.map { it.playerId })
    }

    @Test
    fun onYourTurnTheBotsGuessWrongInChatBeforeGettingIt() = runBlocking {
        client.createRoom("Jorge", Avatar())
        client.startGame()
        client.startDrawing()
        awaitPhase(RoomPhase.TURN_OVER)

        val chat = client.state.value.chat
        val wrong = chat.filter { it.playerId != null }.map { it.text }
        assertEquals(listOf("house?", "a box", "garage?"), wrong)
        assertTrue(wrong.none { it.contains(StubServerSocket.STUB_WORD, ignoreCase = true) })
        // Then each right guess shows up as a note, never as the word.
        assertEquals(2, chat.count { it.playerId == null && it.text.endsWith("guessed it!") })
    }

    @Test
    fun afterYouGuessYourChatIsIgnoredSoTheWordCantLeak() = runBlocking {
        // Slow enough (1 stub "second" = 200 ms) that the turn is still going after your guess.
        val slow = StubServerSocket(scope, millisPerSecond = 200)
        val slowClient = GameClient(slow, scope)
        slowClient.joinRoom("012345", "Jerry", Avatar()) // "Stub player 1" draws first
        slowClient.startGame()
        slowClient.sendChat("barn") // a lucky guess while the drawer gets ready: dropped, not shown
        assertTrue(slowClient.state.value.chat.none { it.text == "barn" })
        withTimeout(2_000) { while (slowClient.state.value.phase != RoomPhase.DRAWING) delay(2) }

        slowClient.sendChat("barn")
        slowClient.sendChat("it's a barn")

        val session = slowClient.state.value
        assertEquals(RoomPhase.DRAWING, session.phase)
        assertTrue(session.myPlayerId in session.room!!.guessedIds)
        assertTrue(session.chat.none { it.playerId == session.myPlayerId })
    }

    @Test
    fun whenABotHostsItStartsTheGameItself() = runBlocking {
        client.joinRoom("012345", "Jerry", Avatar()) // guests have no Start button
        awaitPhase(RoomPhase.GETTING_READY)
        assertEquals("bot", client.state.value.room!!.drawerId)

        client.returnToLobby() // and it starts the next game too
        assertEquals(RoomPhase.LOBBY, client.state.value.phase)
        awaitPhase(RoomPhase.GETTING_READY)
    }

    @Test
    fun whenYouHostTheGameWaitsForYou() = runBlocking {
        client.createRoom("Jorge", Avatar())
        delay(StubServerSocket.BOT_HOST_START_SECONDS * 10L * 3) // three times as long as a bot host waits
        assertEquals(RoomPhase.LOBBY, client.state.value.phase)
    }

    @Test
    fun theGameEndsAfterEveryoneDrawsEveryRound() = runBlocking {
        client.createRoom("Jorge", Avatar())
        client.startGame()
        withTimeout(5_000) {
            while (client.state.value.phase != RoomPhase.GAME_OVER) delay(2) // every step ends on its own
        }
        assertEquals(2, client.state.value.room!!.round)
        assertTrue(client.state.value.room!!.players.all { it.score > 0 })

        client.returnToLobby()
        assertEquals(RoomPhase.LOBBY, client.state.value.phase)
    }

    @Test
    fun everyCountdownSendsTheTimeLeft() = runBlocking {
        client.createRoom("Jorge", Avatar())
        client.startGame()
        assertEquals(StubServerSocket.SECONDS_TO_START, client.state.value.secondsLeft) // looking at the word

        client.startDrawing()
        awaitPhase(RoomPhase.TURN_OVER) // the bots guess, which ends the turn
        withTimeout(1_000) { while (client.state.value.secondsLeft != StubServerSocket.RESULTS_SECONDS - 1) delay(1) }
        // The results count down too, from RESULTS_SECONDS.
    }

    @Test
    fun hurryTimerEndsEachStepASecondLater() = runBlocking {
        // 1 stub "second" = 400 ms: every step is longer than the 1 s each wait allows
        // (5 s = 2 s, 20 s = 8 s, 6 s = 2.4 s), while a hurried step takes only 0.4 s.
        val slowScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val slow = StubServerSocket(slowScope, millisPerSecond = 400)
        val slowClient = GameClient(slow, slowScope)
        suspend fun awaitSlow(phase: RoomPhase) = withTimeout(1_000) {
            while (slowClient.state.value.phase != phase) delay(5)
        }

        slowClient.createRoom("Jorge", Avatar())
        slowClient.startGame() // you draw first: 3 s to look at the word

        slow.hurryTimer()
        awaitSlow(RoomPhase.DRAWING)  // a second later, not 5
        slow.hurryTimer()
        assertEquals(1, slowClient.state.value.secondsLeft)
        awaitSlow(RoomPhase.TURN_OVER) // a second later, not 20
        slow.hurryTimer()
        awaitSlow(RoomPhase.GETTING_READY) // the next turn, a second later, not 6
        slowScope.cancel()
    }

    @Test
    fun skipResultsOnlySkipsTheResults() = runBlocking {
        // Same slow clock as above: a skipped step takes 0.4 s, a full one takes 2 s or more.
        val slowScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val slow = StubServerSocket(slowScope, millisPerSecond = 400)
        val slowClient = GameClient(slow, slowScope)
        suspend fun awaitSlow(phase: RoomPhase) = withTimeout(1_000) {
            while (slowClient.state.value.phase != phase) delay(5)
        }

        slowClient.createRoom("Jorge", Avatar())
        slowClient.startGame()
        slowClient.startDrawing()
        awaitSlow(RoomPhase.DRAWING)
        slowClient.skipResults() // while drawing: like the real server, nothing happens
        assertEquals(StubServerSocket.TURN_SECONDS, slowClient.state.value.secondsLeft)

        slow.hurryTimer()
        awaitSlow(RoomPhase.TURN_OVER)
        slowClient.skipResults() // the host's Continue button
        assertEquals(1, slowClient.state.value.secondsLeft)
        awaitSlow(RoomPhase.GETTING_READY) // the next turn, a second later, not 6
        slowScope.cancel()
    }
}
