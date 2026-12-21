package com.example.inkorporate_it.data.network

import it.inkorporate.protocol.Avatar
import it.inkorporate.protocol.ClientMessage
import it.inkorporate.protocol.ErrorCode
import it.inkorporate.protocol.MAX_POINTS_PER_PART
import it.inkorporate.protocol.Point
import it.inkorporate.protocol.RECONNECT_GRACE_SECONDS
import it.inkorporate.protocol.ServerMessage
import it.inkorporate.protocol.StrokePart
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/*
 * The game's menu (#187): one function per thing the player can do, and the game state
 * built from everything the server says back.
 *
 *   GameViewModel ──calls──▶ GameClient ──ClientMessage──▶ GameSocket ──▶ server
 *        ▲                       │
 *        └──── state ◀───────────┘  (each ServerMessage, folded into one GameSession)
 *
 * It knows nothing about JSON: the socket turns messages into JSON and back (Sophia's
 * call: serialization stays inside the socket). Adapted from Sophia's GameClient on
 * front-end/game-client.
 *
 * The server decides everything (phase, who draws, scores, the canvas). After a send,
 * GameClient waits for the server's answer to change `state`, with one exception: the
 * drawer's own strokes, undos and clears show straight away, numbered with seq, and stay
 * on top of the server's canvas until the server deals with them (protocol v2, "The
 * canvas" in shared/'s Protocol.kt, and GameSession).
 *
 * - socket: the app's one connection (InkorporateApp.socket). It outlives this client.
 * - scope: how long to keep listening. GameViewModel passes viewModelScope, so listening
 *   stops when the player leaves the game screen, while the connection stays open.
 */
class GameClient(
    private val socket: GameSocket,
    private val scope: CoroutineScope,
) {

    private val _state = MutableStateFlow(GameSession())

    /**
     * Lets one drawing action (a stroke, undo or clear) finish sending before the next
     * starts. Otherwise an undo could land between two parts of a long stroke: the server
     * would remove the first part, then treat the second as a new stroke.
     */
    private val drawing = Mutex()

    /** Everything the server has told this phone about the current game. */
    val state: StateFlow<GameSession> = _state.asStateFlow()

    /**
     * True from a dropped connection until the server has taken this phone back
     * (rejoin_room answered with the whole canvas). Drawing actions wait meanwhile: a
     * new connection isn't in the room until the rejoin, so the server would refuse them.
     */
    private val rejoining = MutableStateFlow(false)

    /** Whether the phone is connected right now. */
    val connection: StateFlow<ConnectionStatus> = socket.status

    init {
        // Listen before anything is sent, so no answer is missed.
        scope.launch {
            socket.incoming.collect { message ->
                var missedOne = false
                _state.update { old -> old.apply(message).also { missedOne = !old.waitingForCanvas && it.waitingForCanvas } }
                // A canvas version this phone didn't expect: ask for the whole canvas.
                // Launched, so listening doesn't wait on the send.
                if (missedOne) scope.launch { send(ClientMessage.SyncCanvas) }
                if (rejoining.value) onRejoinAnswer(message)
            }
        }
        scope.launch {
            // Don't replace an error the screen hasn't shown yet.
            socket.unreadable.collect { _state.update { it.copy(error = it.error ?: GameError.UnreadableMessage) } }
        }
        scope.launch { watchConnection() }
    }

    // --- Room ---

    /** Ask for a new room with this player as host. Answer: room_joined (with the code), or an error. */
    suspend fun createRoom(name: String, avatar: Avatar) = send(ClientMessage.CreateRoom(name, avatar))

    /** Ask to join the room with this 6-digit code. Answer: room_joined, or an error. */
    suspend fun joinRoom(code: String, name: String, avatar: Avatar) = send(ClientMessage.JoinRoom(code, name, avatar))

    /**
     * Tell the server this player left, then forget the game.
     * NonCancellable: the player is leaving the screen, which cancels the caller's
     * scope, and the message should still go out.
     */
    suspend fun leaveRoom() {
        withContext(NonCancellable) { send(ClientMessage.LeaveRoom) }
        _state.value = GameSession()
    }

    /** Host only: close the room for everyone. Answer: room_closed. */
    suspend fun closeRoom() = send(ClientMessage.CloseRoom)

    // --- Game flow (the server checks who's allowed) ---

    /** Host only, in the lobby. Answer: turn_start, with the first drawer getting ready. */
    suspend fun startGame() = send(ClientMessage.StartGame)

    /** Drawer only, after seeing their word (#160). Answer: a room_update with phase drawing. */
    suspend fun startDrawing() = send(ClientMessage.StartDrawing)

    /** Host only, after the game ends: everyone back to the lobby. */
    suspend fun returnToLobby() = send(ClientMessage.ReturnToLobby)

    /**
     * Host only, while a turn's results show: the results drop to 1 second (time_left 1),
     * then the next turn starts as usual. Answer: time_left, or an error for anyone else.
     */
    suspend fun skipResults() = send(ClientMessage.SkipResults)

    // --- During a turn ---

    /** A chat message. Guesses are chat messages: the server checks them against the word. */
    suspend fun sendChat(text: String) = send(ClientMessage.Chat(text))

    /**
     * Drawer only: one finished stroke, with points as 0..1 fractions of the canvas.
     * It shows on this phone right away, then goes to the server.
     *
     * The server drops any part with more than MAX_POINTS_PER_PART points, so a long
     * stroke goes out as several parts with the same strokeId. Only the last one is done.
     * Each part is its own action, with its own seq.
     */
    suspend fun sendStroke(points: List<Point>, color: String, width: Float) {
        if (points.isEmpty()) return
        act { session ->
            val id = session.nextStrokeId()
            val parts = points.chunked(MAX_POINTS_PER_PART)
            parts.mapIndexed { index, part ->
                DrawingAction.AddPart(session.lastSeq + index + 1, StrokePart(id, part, color, width, done = index == parts.lastIndex))
            }
        }
    }

    /**
     * Drawer only: remove the newest stroke on this phone's canvas, here and on everyone
     * else's. The undo names that stroke, so the server can't remove a different one.
     */
    suspend fun undo() = act { session ->
        listOfNotNull(session.strokes.lastOrNull()?.let { DrawingAction.Remove(session.lastSeq + 1, it.strokeId) })
    }

    /** Drawer only: clear the canvas for everyone, this phone included. */
    suspend fun clearCanvas() = act { session -> listOf(DrawingAction.Clear(session.lastSeq + 1)) }

    /**
     * One drawing action from the drawer: [actionsFor] turns the current session into the
     * actions to take (numbered from lastSeq + 1). They show on this phone at once, then go
     * to the server in order. If a send fails, the action stays on this phone's screen.
     *
     * The [drawing] lock keeps one action's sends together, so an undo can't land between
     * two parts of a long stroke.
     */
    private suspend fun act(actionsFor: (GameSession) -> List<DrawingAction>) = drawing.withLock {
        var actions = emptyList<DrawingAction>()
        // update may run its block more than once if a server message lands at the same
        // time, so the actions are worked out inside it, from the session it applies to.
        _state.update { session -> actionsFor(session).also { actions = it }.let(session::withMyActions) }
        // Reconnecting: they stay on screen, and go out once the server has this phone back.
        if (rejoining.value) return@withLock
        for (action in actions) {
            if (!send(action.toMessage())) return@withLock
        }
    }

    /** Forget the last error, once the screen has shown it. */
    fun clearError() {
        _state.update { it.copy(error = null) }
    }

    // --- A dropped connection ---

    /**
     * When the connection drops while this phone is in a room, get back in. The server keeps
     * the seat for RECONNECT_GRACE_SECONDS (before protocol v2, a drop meant leaving the game,
     * and the app then sent everything on a new connection the server didn't know: not_in_room).
     */
    private suspend fun watchConnection() {
        var wasConnected = false
        socket.status.collect { status ->
            if (status == ConnectionStatus.Connected) wasConnected = true
            if (status == ConnectionStatus.Disconnected && wasConnected) {
                wasConnected = false
                if (_state.value.room != null) rejoin()
            }
        }
    }

    /**
     * Reconnects and sends rejoin_room, trying again with growing waits until the server
     * answers. Then [onRejoinAnswer] takes over. If it never works, the game is over for
     * this phone: it says it couldn't reach the server.
     *
     * It keeps trying for REJOIN_TRY_MS, twice the server's RECONNECT_GRACE_SECONDS: the
     * server can notice a dropped connection up to about 30 s after the phone does (its
     * ping, then its timeout, 15 s each), and its grace only counts from then. A seat that's
     * gone ends this sooner: the server answers room_not_found.
     */
    private suspend fun rejoin() {
        val session = _state.value
        val code = session.room?.code ?: return
        val me = session.myPlayerId ?: return
        val token = session.token ?: return
        rejoining.value = true
        val giveUpAt = System.currentTimeMillis() + REJOIN_TRY_MS
        var wait = 1_000L
        while (rejoining.value && System.currentTimeMillis() < giveUpAt) {
            socket.connect()
            // This try ends as soon as it's Connected, or failed (no network fails at once).
            val ended = withTimeoutOrNull(CONNECT_TIMEOUT_MS) { socket.status.first { it != ConnectionStatus.Connecting } }
            if (ended == ConnectionStatus.Connected && socket.send(ClientMessage.RejoinRoom(code, me, token))) {
                if (withTimeoutOrNull(CONNECT_TIMEOUT_MS) { rejoining.first { !it } } != null) return
            }
            delay(wait)
            wait = (wait * 2).coerceAtMost(MAX_RECONNECT_WAIT_MS)
        }
        if (rejoining.value) giveUp()
    }

    /**
     * A message while rejoining. The whole canvas comes last in the server's answer, so once
     * it's here the phone is back: send the drawing actions the server didn't get (those
     * above its ack; GameSession has already dropped the rest). Any seq the server has dealt
     * with already is skipped, so sending one twice is harmless.
     */
    private fun onRejoinAnswer(message: ServerMessage) {
        when {
            message is ServerMessage.Canvas -> {
                rejoining.value = false
                scope.launch {
                    drawing.withLock {
                        for (action in _state.value.myActions) {
                            if (!send(action.toMessage())) break
                        }
                    }
                }
            }
            // The seat is gone: it ran out, or the server restarted (a deploy).
            message is ServerMessage.ErrorMessage && message.code == ErrorCode.ROOM_NOT_FOUND -> giveUp()
        }
    }

    /** Couldn't get back in: leave the game, and say the server couldn't be reached. */
    private fun giveUp() {
        rejoining.value = false
        _state.value = GameSession(error = GameError.NotConnected)
    }

    // --- Sending ---

    /**
     * Send [message]. Opens the connection first if it isn't open, and waits up to
     * CONNECT_TIMEOUT_MS for it. Returns false (and sets state.error) if it couldn't be sent.
     */
    private suspend fun send(message: ClientMessage): Boolean {
        socket.connect()
        val connected = withTimeoutOrNull(CONNECT_TIMEOUT_MS) {
            socket.status.first { it == ConnectionStatus.Connected }
        }
        val sent = connected != null && socket.send(message)
        if (!sent) _state.update { it.copy(error = GameError.NotConnected) }
        return sent
    }

    private companion object {
        const val CONNECT_TIMEOUT_MS = 5_000L
        const val MAX_RECONNECT_WAIT_MS = 5_000L
        const val REJOIN_TRY_MS = 2 * RECONNECT_GRACE_SECONDS * 1_000L
    }
}
