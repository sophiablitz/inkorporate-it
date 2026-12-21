package com.example.inkorporate_it.data.network

import it.inkorporate.protocol.Avatar
import it.inkorporate.protocol.ClientMessage
import it.inkorporate.protocol.ErrorCode
import it.inkorporate.protocol.MAX_POINTS_PER_PART
import it.inkorporate.protocol.Player
import it.inkorporate.protocol.Point
import it.inkorporate.protocol.Room
import it.inkorporate.protocol.RoomPhase
import it.inkorporate.protocol.ServerMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * GameClient on a FakeGameSocket: the menu and the state are the real code, the test
 * plays the server with plain messages. Dispatchers.Unconfined handles each server
 * message as soon as it's sent. Adapted from Sophia's GameClientTest.
 */
class GameClientTest {

    private val socket = FakeGameSocket()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val client = GameClient(socket, scope)

    private val drawing = Room(
        code = "012345",
        phase = RoomPhase.DRAWING,
        hostId = "p1",
        players = listOf(Player("p1", "Jorge"), Player("p2", "Jerry")),
        drawerId = "p1",
    )

    @After
    fun tearDown() = scope.cancel()

    @Test
    fun createRoomConnectsAndSendsCreateRoom() = runBlocking {
        assertTrue(client.createRoom("Jorge", Avatar()))
        assertEquals(1, socket.connectCalls)
        assertEquals(listOf(ClientMessage.CreateRoom("Jorge", Avatar())), socket.sent)
    }

    @Test
    fun everyServerMessageReachesTheState() = runBlocking {
        socket.serverSends(ServerMessage.RoomJoined("p1", drawing))
        socket.serverSends(ServerMessage.TurnStart(drawing.copy(phase = RoomPhase.GETTING_READY), "barn"))
        assertEquals("barn", client.state.value.word)
        assertEquals("p1", client.state.value.myPlayerId)
    }

    @Test
    fun theDrawersStrokeShowsRightAwayWithTheNextId() = runBlocking {
        socket.serverSends(ServerMessage.RoomJoined("p1", drawing))
        client.sendStroke(listOf(Point(0.5f, 0.5f)), "#E5484D", 8f)
        client.sendStroke(listOf(Point(0.6f, 0.6f)), "#E5484D", 8f)

        assertEquals(listOf(1, 2), client.state.value.strokes.map { it.strokeId })
        val sent = socket.sent.filterIsInstance<ClientMessage.Stroke>().map { it.part.strokeId }
        assertEquals(listOf(1, 2), sent)
    }

    @Test
    fun aLongStrokeIsSentInPartsTheServerAccepts() = runBlocking {
        val points = List(MAX_POINTS_PER_PART * 2 + 50) { Point(it / 1_000f, 0.5f) }
        client.sendStroke(points, "#000000", 8f)

        val parts = socket.sent.filterIsInstance<ClientMessage.Stroke>().map { it.part }
        assertEquals(listOf(MAX_POINTS_PER_PART, MAX_POINTS_PER_PART, 50), parts.map { it.points.size })
        assertEquals(listOf(1, 1, 1), parts.map { it.strokeId })             // one stroke
        assertEquals(listOf(1, 2, 3), socket.sent.map { (it as ClientMessage.Stroke).seq }) // each part its own action
        assertEquals(listOf(false, false, true), parts.map { it.done })      // only the last part ends it
        assertEquals(points, parts.flatMap { it.points })                    // nothing lost or reordered
        assertEquals(points, client.state.value.strokes.single().points)     // and one stroke on this phone
    }

    @Test
    fun anUndoWaitsForEveryPartOfTheStrokeBeforeIt() = runBlocking {
        // Each send pauses first, like a real network, so the undo gets a chance to cut in.
        val slowSocket = object : GameSocket by socket {
            override suspend fun send(message: ClientMessage): Boolean {
                yield()
                return socket.send(message)
            }
        }
        val slowClient = GameClient(slowSocket, scope)
        val stroke = launch { slowClient.sendStroke(List(MAX_POINTS_PER_PART * 2) { Point(0.5f, 0.5f) }, "#000000", 8f) }
        val undo = launch { slowClient.undo() }
        joinAll(stroke, undo)

        assertEquals(3, socket.sent.size) // two parts, then the undo
        assertEquals(ClientMessage.Undo(strokeId = 1, seq = 3), socket.sent.last())
    }

    @Test
    fun aStrokeWithNoPointsIsNotSent() = runBlocking {
        client.sendStroke(emptyList(), "#000000", 8f)
        assertTrue(socket.sent.isEmpty())
        assertTrue(client.state.value.strokes.isEmpty())
    }

    @Test
    fun undoAndClearChangeTheDrawersCanvasToo() = runBlocking {
        client.sendStroke(listOf(Point(0.5f, 0.5f)), "#000000", 8f)
        client.sendStroke(listOf(Point(0.6f, 0.6f)), "#000000", 8f)
        client.undo()
        assertEquals(1, client.state.value.strokes.size)
        assertEquals(ClientMessage.Undo(strokeId = 2, seq = 3), socket.sent.last())
        client.clearCanvas()
        assertTrue(client.state.value.strokes.isEmpty())
        assertEquals(ClientMessage.ClearCanvas(seq = 4), socket.sent.last())
    }

    @Test
    fun undoOnAnEmptyCanvasSendsNothing() = runBlocking {
        client.undo()
        assertTrue(socket.sent.isEmpty())
    }

    @Test
    fun theServersCopyOfTheDrawersStrokeSettlesIt() = runBlocking {
        client.sendStroke(listOf(Point(0.5f, 0.5f)), "#000000", 8f)
        val sent = socket.sent.single() as ClientMessage.Stroke
        socket.serverSends(ServerMessage.Stroke(sent.part, version = 1, ack = sent.seq))

        assertTrue(client.state.value.myActions.isEmpty())
        assertEquals(listOf(sent.part), client.state.value.strokes) // once, not twice
    }

    @Test
    fun aMissedCanvasVersionAsksForTheWholeCanvasOnce() = runBlocking {
        socket.serverSends(ServerMessage.RoomJoined("p2", drawing))
        socket.connect()
        socket.serverSends(ServerMessage.CanvasCleared(version = 2)) // version 1 was lost
        socket.serverSends(ServerMessage.CanvasCleared(version = 3))
        assertEquals(listOf(ClientMessage.SyncCanvas), socket.sent)

        socket.serverSends(ServerMessage.Canvas(emptyList(), version = 3))
        assertTrue(!client.state.value.waitingForCanvas)
    }

    @Test
    fun aDroppedConnectionRejoinsThenSendsWhatTheServerDidntGet() = runBlocking {
        socket.serverSends(ServerMessage.RoomJoined("p1", drawing, token = "secret"))
        client.sendStroke(listOf(Point(0.1f, 0.1f)), "#000000", 8f) // seq 1
        client.sendStroke(listOf(Point(0.2f, 0.2f)), "#000000", 8f) // seq 2
        val (first, second) = socket.sent.map { it as ClientMessage.Stroke }
        socket.serverSends(ServerMessage.Stroke(first.part, version = 1, ack = 1)) // stroke 2 is lost with the connection

        socket.close() // the connection drops
        assertEquals(ClientMessage.RejoinRoom("012345", "p1", "secret"), socket.sent.last())
        client.sendStroke(listOf(Point(0.3f, 0.3f)), "#000000", 8f) // drawn while getting back in: waits
        assertEquals(ClientMessage.RejoinRoom("012345", "p1", "secret"), socket.sent.last())
        assertEquals(3, client.state.value.strokes.size) // but it shows

        socket.serverSends(ServerMessage.RoomJoined("p1", drawing, token = "secret", word = "barn"))
        socket.serverSends(ServerMessage.Canvas(listOf(first.part), version = 1, ack = 1))
        val resent = socket.sent.takeLastWhile { it !is ClientMessage.RejoinRoom }.map { it as ClientMessage.Stroke }
        assertEquals(listOf(second, ClientMessage.Stroke(resent[1].part.copy(strokeId = 3), seq = 3)), resent)
        assertEquals(3, client.state.value.strokes.size)
    }

    @Test
    fun aFailedReconnectIsTriedAgainAfterAShortWaitNotTheWholeConnectTimeout() = runBlocking {
        socket.serverSends(ServerMessage.RoomJoined("p1", drawing, token = "secret"))
        socket.connect()
        socket.connectsToFail = 1 // still no network on the first try
        socket.close()

        // The first try fails at once, so the second comes 1 s later (not after CONNECT_TIMEOUT_MS).
        withTimeout(3_000) { while (socket.sent.isEmpty()) delay(50) }
        assertEquals(ClientMessage.RejoinRoom("012345", "p1", "secret"), socket.sent.single())
        assertEquals(3, socket.connectCalls)
    }

    @Test
    fun aRejoinThatFindsNoSeatLeavesTheGameSayingTheServerCouldntBeReached() = runBlocking {
        socket.serverSends(ServerMessage.RoomJoined("p1", drawing, token = "secret"))
        socket.connect()
        socket.close()
        socket.serverSends(ServerMessage.ErrorMessage(ErrorCode.ROOM_NOT_FOUND, "Your seat in room 012345 is gone."))

        assertNull(client.state.value.room)
        assertEquals(GameError.NotConnected, client.state.value.error)
    }

    @Test
    fun startDrawingSendsItsMessage() = runBlocking {
        client.startDrawing()
        assertEquals(listOf(ClientMessage.StartDrawing), socket.sent)
    }

    @Test
    fun anUnreadableMessageIsAnErrorButNeverReplacesAnother() = runBlocking {
        socket.unreadable.emit(Unit)
        assertEquals(GameError.UnreadableMessage, client.state.value.error)

        socket.serverSends(ServerMessage.ErrorMessage(ErrorCode.ROOM_FULL, "That room is full."))
        socket.unreadable.emit(Unit)
        assertEquals(GameError.FromServer(ErrorCode.ROOM_FULL, "That room is full."), client.state.value.error)
    }

    @Test
    fun leaveRoomSendsLeaveRoomAndForgetsTheGame() = runBlocking {
        socket.serverSends(ServerMessage.RoomJoined("p1", drawing))
        client.leaveRoom()
        assertEquals(ClientMessage.LeaveRoom, socket.sent.single())
        assertNull(client.state.value.room)
    }
}
