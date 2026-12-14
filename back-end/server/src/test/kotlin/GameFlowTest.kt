package it.inkorporate

import io.ktor.client.plugins.websocket.DefaultClientWebSocketSession
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import it.inkorporate.protocol.Avatar
import it.inkorporate.protocol.ClientMessage
import it.inkorporate.protocol.CloseReason
import it.inkorporate.protocol.ErrorCode
import it.inkorporate.protocol.Point
import it.inkorporate.protocol.RoomPhase
import it.inkorporate.protocol.ServerMessage
import it.inkorporate.protocol.StrokePart
import it.inkorporate.protocol.decodeServer
import it.inkorporate.protocol.encodeClient
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A whole game over real WebSockets on /ws, the way two phones would play it:
 * create → join → start → (Start, guess, results) for every turn → game end → lobby.
 * The back-end plan's GameFlowTest (section 5).
 *
 * The drawer taps Start, and the guesser gets it right, which ends the turn. The results
 * can't be skipped, so [fastGame] makes them and every other timer short.
 */
class GameFlowTest {

    /** The real server, but a "second" is 100 ms and the results last for one of them. */
    private fun ApplicationTestBuilder.fastGame() = application {
        configureSockets(GameServer(scope = this, timing = TurnTiming(resultsSeconds = 1, millisPerSecond = 100)))
    }

    @Test
    fun `two phones play a whole game`() = testApplication {
        fastGame()
        val client = createClient { install(WebSockets) }
        val code = CompletableDeferred<String>()

        coroutineScope {
            val guest = async {
                client.webSocket("/ws") {
                    sendGame(ClientMessage.JoinRoom(code.await(), "Jerry", Avatar(inkColor = "#E5484D")))
                    val joined = next<ServerMessage.RoomJoined>()
                    play(me = joined.playerId, isHost = false)
                }
            }
            client.webSocket("/ws") {
                sendGame(ClientMessage.CreateRoom("Jorge", Avatar()))
                val created = next<ServerMessage.RoomJoined>()
                assertEquals(RoomPhase.LOBBY, created.room.phase)
                code.complete(created.room.code)

                // Wait for Jerry, then start.
                next<ServerMessage.RoomUpdate> { it.room.players.size == 2 }
                sendGame(ClientMessage.StartGame)
                play(me = created.playerId, isHost = true)
            }
            guest.await()
        }
    }

    @Test
    fun `a game message before joining a room is not_in_room`() = testApplication {
        application { rootModule() }
        wsClient().webSocket("/ws") {
            sendGame(ClientMessage.StartGame)
            assertEquals(ErrorCode.NOT_IN_ROOM, next<ServerMessage.ErrorMessage>().code)
        }
    }

    @Test
    fun `joining a room that doesn't exist is room_not_found`() = testApplication {
        application { rootModule() }
        wsClient().webSocket("/ws") {
            sendGame(ClientMessage.JoinRoom("000000", "Jerry", Avatar()))
            assertEquals(ErrorCode.ROOM_NOT_FOUND, next<ServerMessage.ErrorMessage>().code)
        }
    }

    @Test
    fun `an empty name is invalid_name`() = testApplication {
        application { rootModule() }
        wsClient().webSocket("/ws") {
            sendGame(ClientMessage.CreateRoom("   ", Avatar()))
            assertEquals(ErrorCode.INVALID_NAME, next<ServerMessage.ErrorMessage>().code)
        }
    }

    @Test
    fun `unreadable text is bad_message, and the connection stays open`() = testApplication {
        application { rootModule() }
        wsClient().webSocket("/ws") {
            send(Frame.Text("not json"))
            assertEquals(ErrorCode.BAD_MESSAGE, next<ServerMessage.ErrorMessage>().code)
            sendGame(ClientMessage.CreateRoom("Jorge", Avatar()))
            assertEquals("Jorge", next<ServerMessage.RoomJoined>().room.players.single().name)
        }
    }

    @Test
    fun `the host's connection dropping closes the room for the guest, once their seat runs out`() = testApplication {
        fastGame() // the seat is kept for RECONNECT_GRACE_SECONDS: 3 s here
        val client = wsClient()
        val code = CompletableDeferred<String>()
        val guestJoined = CompletableDeferred<Unit>()
        coroutineScope {
            val guest = async {
                client.webSocket("/ws") {
                    sendGame(ClientMessage.JoinRoom(code.await(), "Jerry", Avatar()))
                    next<ServerMessage.RoomJoined>()
                    guestJoined.complete(Unit)
                    assertEquals(CloseReason.HOST_LEFT, next<ServerMessage.RoomClosed>().reason)
                }
            }
            client.webSocket("/ws") {
                sendGame(ClientMessage.CreateRoom("Jorge", Avatar()))
                code.complete(next<ServerMessage.RoomJoined>().room.code)
                guestJoined.await()
            } // the host's connection closes here
            guest.await()
        }
    }

    @Test
    fun `a guest whose connection drops rejoins on a new one, with the same seat`() = testApplication {
        fastGame()
        val client = wsClient()
        lateinit var code: String
        lateinit var guest: ServerMessage.RoomJoined
        client.webSocket("/ws") {
            sendGame(ClientMessage.CreateRoom("Jorge", Avatar()))
            code = next<ServerMessage.RoomJoined>().room.code
            client.webSocket("/ws") {
                sendGame(ClientMessage.JoinRoom(code, "Jerry", Avatar()))
                guest = next<ServerMessage.RoomJoined>()
            } // the guest's connection closes here
            client.webSocket("/ws") {
                sendGame(ClientMessage.RejoinRoom(code, guest.playerId, guest.token!!))
                val back = next<ServerMessage.RoomJoined>()
                assertEquals(guest.playerId, back.playerId)
                assertEquals(listOf("Jorge", "Jerry"), back.room.players.map { it.name })
                assertEquals(ServerMessage.Canvas(emptyList(), version = 0), next<ServerMessage.Canvas>())
            }
        }
    }

    /**
     * One phone's side of the game, from the first turn to the lobby. Each turn: the drawer
     * gets the word in their turn_start, taps Start and draws a stroke. The guesser gets blanks,
     * waits for the drawing, sends one wrong guess (which comes back as chat), then the right
     * one (which ends the turn). A real guesser would read the drawing; this one reads the
     * word the drawer's side put in [wordFor].
     */
    private suspend fun DefaultClientWebSocketSession.play(me: String, isHost: Boolean) {
        var turns = 0
        while (true) {
            val message = next<ServerMessage> {
                it is ServerMessage.TurnStart || it is ServerMessage.GameEnd
            }
            if (message is ServerMessage.GameEnd) {
                assertEquals(6, turns) // 2 players × 3 rounds
                assertTrue(message.room.players.all { it.score > 0 })
                if (isHost) sendGame(ClientMessage.ReturnToLobby)
                assertEquals(RoomPhase.LOBBY, next<ServerMessage.RoomUpdate>().room.phase)
                return
            }
            turns++
            val start = message as ServerMessage.TurnStart
            val room = start.room
            assertEquals(RoomPhase.GETTING_READY, room.phase)
            if (room.drawerId == me) {
                wordFor[room.round to turns] = start.word
                sendGame(ClientMessage.StartDrawing)
                next<ServerMessage.RoomUpdate> { it.room.phase == RoomPhase.DRAWING }
                sendGame(ClientMessage.Stroke(StrokePart(1, listOf(Point(0.5f, 0.5f)), "#000000"), seq = 1))
            } else {
                val word = waitForWord(room.round to turns)
                assertEquals(hiddenWord(word), start.word) // blanks, never the word
                next<ServerMessage.RoomUpdate> { it.room.phase == RoomPhase.DRAWING }
                assertEquals(1, next<ServerMessage.Stroke>().part.strokeId)
                sendGame(ClientMessage.Chat("not it"))
                next<ServerMessage.Chat> { it.text == "not it" }
                sendGame(ClientMessage.Chat(word.uppercase()))
            }
            val end = next<ServerMessage.TurnEnd>()
            assertEquals(wordFor[room.round to turns], end.word)
        }
    }

    /** The drawer's word for each turn, so the guesser's phone can "guess" it. Tests only. */
    private val wordFor = java.util.concurrent.ConcurrentHashMap<Pair<Int, Int>, String>()

    private suspend fun waitForWord(turn: Pair<Int, Int>): String = withTimeout(5_000) {
        while (wordFor[turn] == null) kotlinx.coroutines.delay(5)
        wordFor.getValue(turn)
    }

    // --- helpers ---

    private fun ApplicationTestBuilder.wsClient() = createClient { install(WebSockets) }

    private suspend fun DefaultClientWebSocketSession.sendGame(message: ClientMessage) =
        send(Frame.Text(encodeClient(message)))

    /** The next game message of type [T] that matches [where], skipping others (like time_left). */
    private suspend inline fun <reified T : ServerMessage> DefaultClientWebSocketSession.next(
        crossinline where: (T) -> Boolean = { true },
    ): T = withTimeout(5_000) {
        while (true) {
            val text = (incoming.receive() as Frame.Text).readText()
            val message = decodeServer(text)
            if (message is T && where(message)) return@withTimeout message
        }
        @Suppress("UNREACHABLE_CODE") error("unreachable")
    }
}
