package com.example.inkorporate_it.ui.game

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.ink.strokes.ImmutableStrokeInputBatch
import androidx.ink.strokes.StrokeInput
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.inkorporate_it.InkorporateApp
import com.example.inkorporate_it.data.network.GameClient
import com.example.inkorporate_it.data.network.GameError
import com.example.inkorporate_it.data.network.GameSession
import com.example.inkorporate_it.data.network.GameSocket
import com.example.inkorporate_it.data.network.StubServerSocket
import com.example.inkorporate_it.model.Avatar
import it.inkorporate.protocol.CloseReason
import it.inkorporate.protocol.ErrorCode
import it.inkorporate.protocol.MIN_PLAYERS_TO_START
import it.inkorporate.protocol.Point
import it.inkorporate.protocol.RoomPhase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import androidx.ink.strokes.Stroke as InkStroke
import it.inkorporate.protocol.Avatar as WireAvatar

/*
 * Holds the game's state and handles what the player does in it.
 * GameScreen reads uiState and calls the on...() functions. It never changes state itself.
 *
 *   GameScreen ──on...()──▶ GameViewModel ──▶ GameClient ──▶ GameSocket ──▶ server
 *        ▲                       │
 *        └──── uiState ◀─────────┘  (GameClient.state, turned into GameUiState)
 *
 * Created with a join code and this player's name and avatar (see factory below):
 * - gameCode = null     → create_room: this phone starts a new room and is the host
 * - gameCode = "012345" → join_room: this phone joins that room
 * Either way, the name and avatar are what the other players see for this phone.
 *
 * Codes are 6 digits kept as text, so a leading 0 is never lost.
 *
 * Everything on screen comes from the server (or StubServerSocket, while
 * InkorporateApp.USE_STUB_SERVER is true); this class can't tell the difference.
 * Adapted from Sophia's GameViewModel on front-end/game-client.
 *
 * STUB: the placeholder screens' buttons still call stubSetPhase() to jump between
 * phases. Remove it once those screens are built.
 */
class GameViewModel(
    gameCode: String?,
    private val username: String,
    private val avatar: Avatar,
    private val socket: GameSocket,
) : ViewModel() {

    /** Listens for as long as this ViewModel lives; the socket itself stays open after. */
    private val client = GameClient(socket, viewModelScope)

    // Joining until the server answers create_room or join_room.
    private val _uiState = MutableStateFlow(GameUiState(isJoining = true))

    /** What GameScreen draws. Read-only from outside. */
    val uiState: StateFlow<GameUiState> = _uiState.asStateFlow()

    // The server doesn't send who has drawn this round, so keep track here.
    private var drawers = DrawersThisRound()

    // Runs once, when the ViewModel is created (not on rotation: the same ViewModel is kept).
    init {
        viewModelScope.launch {
            client.state.collect { session -> onServerUpdate(session) }
        }
        viewModelScope.launch {
            if (gameCode == null) {
                client.createRoom(username, avatar.toWire())
            } else {
                client.joinRoom(gameCode, username, avatar.toWire())
            }
        }
    }

    /** The player confirmed Leave (button or Back). GameScreen pops the screen right after. */
    fun leaveGame() {
        viewModelScope.launch { client.leaveRoom() }
    }

    /** The host tapped Start in the lobby. */
    fun onStartGame() {
        viewModelScope.launch { client.startGame() }
    }

    /** The drawer has seen their word and tapped Start (#160). */
    fun onStartDrawing() {
        viewModelScope.launch { client.startDrawing() }
    }

    /**
     * The host's Continue button on the End of Round screen (#282): skip the rest of the
     * results. The next turn starts a second later. If nobody taps it, it starts on its own.
     */
    fun onStartNextRound() {
        viewModelScope.launch { client.skipResults() }
    }

    /** The host's call to return to the lobby to start a new game. */
    fun onGoToLobby() {
        viewModelScope.launch { client.returnToLobby() }
    }

    /** The host's call to close the room. */
    fun onCloseRoom() {
        viewModelScope.launch { client.closeRoom() }
    }

    /** The player sent a message. Guesses are chat messages too. */
    fun onSendMessage(text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch { client.sendChat(trimmed) }
    }

    /** The points of an ink stroke, as the protocol sends them. */
    private fun convertInkStrokeToModelPoints(inputBatch: ImmutableStrokeInputBatch): List<Point> {
        val input = StrokeInput()
        return List(inputBatch.size) { index ->
            inputBatch.populate(index, input)
            Point(input.x, input.y)
        }
    }

    /**
     * The drawer finished one or more strokes. Their points must be 0..1 fractions of the canvas
     * (Offset(x / width, y / height)), so every screen size draws it the same.
     */
    fun onSendStrokes(strokes: List<InkStroke>) {
        viewModelScope.launch {
            for (stroke in strokes) {
                client.sendStroke(
                    points = convertInkStrokeToModelPoints(stroke.inputs),
                    color = colorToHex(Color(stroke.brush.colorIntArgb)),
                    width = stroke.brush.size
                )
            }
        }
    }

    /** The drawer tapped Undo. */
    fun onUndo() {
        viewModelScope.launch { client.undo() }
    }

    /** The drawer tapped Clear. */
    fun onClearCanvas() {
        viewModelScope.launch { client.clearCanvas() }
    }

    /** The screen showed state.errorMessage; don't show it again. */
    fun onErrorShown() {
        client.clearError()
        _uiState.update { it.copy(errorMessage = null) }
    }

    /**
     * STUB ONLY: the placeholder screens' buttons, so the team can walk through the game.
     * Delete this once those screens are built.
     *
     * In a room, the buttons do what the real game would: "back to the lobby" sends
     * return_to_lobby, and the others bring StubServerSocket's current timer down to 1 second,
     * so the step ends the normal way. Outside a room, it only changes this screen.
     * (Changing only this screen doesn't work in a room: the server's next message, like
     * time_left every second, puts the screen right back.)
     */
    fun stubSetPhase(phase: GamePhase, isMyTurnToDraw: Boolean = false) {
        if (client.state.value.room != null) {
            if (phase == GamePhase.Waiting) onGoToLobby() else (socket as? StubServerSocket)?.hurryTimer()
            return
        }
        _uiState.update {
            it.copy(
                phase = phase,
                isMyTurnToDraw = isMyTurnToDraw,
                // STUB: the end screen is designed for 8 players with scores, so it gets the
                // mockup's players, with this phone in Jerry's place (4th).
                players = if (phase == GamePhase.GameOver) {
                    previewFinalPlayers.map { player ->
                        if (player.name == "Jerry") player.copy(name = username, avatar = avatar) else player
                    }
                } else {
                    it.players
                },
            )
        }
    }

    /**
     * The server said something.
     * - In a room: show the room.
     * - Still joining, and the server said no (wrong code, room full...): set
     *   joinFailedMessage, so GameScreen goes back to Home and shows it there (#232).
     * - Otherwise not in a room (the room closed): keep what's on screen and show why.
     */
    private fun onServerUpdate(session: GameSession) {
        if (session.room != null) {
            val ui = session.toUiState()
            drawers = drawers.next(phase = ui.phase, round = ui.round, drawerId = session.room.drawerId)
            _uiState.value = ui.copy(
                players = ui.players.map { it.copy(hasDrawnThisRound = it.id in drawers.ids) },
            )
        } else if (_uiState.value.isJoining) {
            val error = session.error?.toText() ?: return // no answer yet: keep waiting
            _uiState.update { it.copy(joinFailedMessage = error) }
        } else {
            val error = session.error?.toText() ?: session.closedReason?.toText()
            _uiState.update { it.copy(phase = GamePhase.None, errorMessage = error) }
        }
    }

    companion object {
        /**
         * Builds a GameViewModel for a join code (null = create a new game) and this player.
         * Needed because the ViewModel takes constructor arguments, and plain viewModel()
         * only knows how to build ViewModels with no arguments.
         * The socket is the app's one connection, from InkorporateApp.
         */
        fun factory(
            gameCode: String?,
            username: String,
            avatar: Avatar,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[APPLICATION_KEY] as InkorporateApp
                GameViewModel(gameCode, username, avatar, app.socket)
            }
        }
    }
}

// --- Server objects → screen objects (and back). Adapted from Sophia's front-end/game-client. ---

/** What the screen shows for this game session. Only call it once session.room isn't null. */
internal fun GameSession.toUiState(): GameUiState {
    val room = requireNotNull(room)
    val drawerName = room.players.firstOrNull { it.playerId == room.drawerId }?.name.orEmpty()
    val wordShown = if (room.phase == RoomPhase.GETTING_READY && !isMyTurnToDraw) {
        "$drawerName is getting ready"
    } else {
        withGaps(word.orEmpty()) // the server already hid any letters this player can't see
    }
    return GameUiState(
        phase = when (room.phase) {
            RoomPhase.LOBBY -> GamePhase.Waiting
            RoomPhase.GETTING_READY -> GamePhase.GettingReady
            RoomPhase.DRAWING -> GamePhase.Drawing
            RoomPhase.TURN_OVER -> GamePhase.RoundOver // shown after every turn
            RoomPhase.GAME_OVER -> GamePhase.GameOver
        },
        roomCode = room.code,
        isHost = room.hostId == myPlayerId,
        players = room.players.map { player ->
            GamePlayer(
                name = player.name,
                avatar = Avatar(
                    hatId = player.avatar.hatId,
                    eyesId = player.avatar.eyesId,
                    inkColor = hexToColor(player.avatar.inkColor),
                ),
                score = player.score,
                isHost = player.playerId == room.hostId,
                isDrawing = player.playerId == room.drawerId,
                hasGuessed = player.playerId in room.guessedIds,
                pointsThisTurn = turnScores[player.playerId] ?: 0,
                pointsThisRound = roundScores[player.playerId] ?: 0,
                id = player.playerId,
                isMe = player.playerId == myPlayerId,
            )
        },
        isMyTurnToDraw = isMyTurnToDraw,
        wordHint = wordShown,
        secondsLeft = secondsLeft,
        round = room.round,
        totalRounds = room.totalRounds,
        strokes = strokes.map { part ->
            createInkStroke(
                part.points.map { Offset(it.x, it.y) },
                hexToColor(part.color),
                part.width
            )
        },
        chat = chat.map {
            ChatMessage(
                sender = if (it.playerId == null) "" else nameOf(it.playerId),
                text = it.text,
                senderId = it.playerId,
            )
        },
        errorMessage = error?.toText(),
    )
}

/**
 * The ids of the players who have drawn in [round], the current drawer included.
 * Players who left stay in [ids], but the screen only asks about players still in the room,
 * so a player leaving never makes the round look longer or shorter than it is.
 */
internal data class DrawersThisRound(val round: Int = 0, val ids: Set<String> = emptySet())

/**
 * Who has drawn after an update from the server. Every update that has a drawer adds them
 * (adding the same drawer again changes nothing); a new round starts the list over with its
 * first drawer, and so does the lobby.
 */
internal fun DrawersThisRound.next(phase: GamePhase, round: Int, drawerId: String?): DrawersThisRound = when {
    phase == GamePhase.Waiting -> DrawersThisRound()
    drawerId == null -> this
    round != this.round -> DrawersThisRound(round = round, ids = setOf(drawerId))
    else -> copy(ids = ids + drawerId)
}

/** "____" → "_ _ _ _", so each blank is easy to count. A word with nothing hidden stays as it is. */
internal fun withGaps(word: String): String =
    if ('_' in word) word.toList().joinToString(" ") else word

/** What to tell the player about this error. */
internal fun GameError.toText(): String = when (this) {
    GameError.NotConnected -> "Couldn't reach the server. Check your connection."
    GameError.UnreadableMessage -> "The server sent something this app can't read. The app may need an update."
    is GameError.FromServer -> when (code) {
        ErrorCode.ROOM_NOT_FOUND -> "There's no room with that code."
        ErrorCode.ROOM_FULL -> "That room is full."
        ErrorCode.GAME_ALREADY_STARTED -> "That game has already started."
        ErrorCode.NOT_ENOUGH_PLAYERS -> "You need at least $MIN_PLAYERS_TO_START players to start."
        ErrorCode.INVALID_NAME -> "Enter a name first."
        ErrorCode.NOT_HOST -> "Only the host can do that."
        ErrorCode.NOT_DRAWER -> "Only the drawer can do that."
        ErrorCode.NOT_IN_ROOM -> "You're not in a room."
        ErrorCode.WRONG_PHASE, ErrorCode.BAD_MESSAGE -> "That didn't work. Try again."
        ErrorCode.UNKNOWN -> message // a newer code, so use the server's own text
    }
}

/** What to tell the player when the room closes. */
internal fun CloseReason.toText(): String = when (this) {
    CloseReason.HOST_LEFT -> "The room closed because the host left."
    CloseReason.HOST_CLOSED -> "The host closed the room."
    CloseReason.UNKNOWN -> "The room closed."
}

internal fun Avatar.toWire() = WireAvatar(hatId = hatId, eyesId = eyesId, inkColor = colorToHex(inkColor))

/** Color → "#RRGGBB". */
internal fun colorToHex(color: Color): String = "#%06X".format(color.toArgb() and 0xFFFFFF)

/** "#RRGGBB" → Color. Anything else is black. */
internal fun hexToColor(hex: String): Color {
    val rgb = hex.removePrefix("#").takeIf { it.length == 6 }?.toLongOrNull(16) ?: 0L
    return Color(0xFF000000 or rgb)
}
