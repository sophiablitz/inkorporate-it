package com.example.inkorporate_it.ui.game

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.ink.brush.Brush
import androidx.ink.brush.InputToolType
import androidx.ink.brush.StockBrushes
import androidx.ink.brush.compose.createWithComposeColor
import androidx.ink.strokes.MutableStrokeInputBatch
import androidx.ink.strokes.Stroke
import androidx.ink.strokes.StrokeInput
import com.example.inkorporate_it.model.Avatar

/*
 * Everything GameScreen draws, in one read-only snapshot.
 *
 * GameViewModel builds a new copy whenever something changes; GameScreen only reads it.
 * Every field has a default, so GameUiState() is a valid "nothing yet" state and
 * previews only set the fields they care about.
 *
 * The fields are already worked out for the screen (isMyTurnToDraw, wordHint),
 * so composables never have to compare player ids or hide the word themselves.
 *
 * GamePlayer and ChatMessage are the screen's versions of the shared protocol models
 * (shared/.../protocol/Models.kt). Strokes are Jetpack Ink strokes, so DrawingCanvas can
 * draw them as they are. GameViewModel converts between them (GameSession.toUiState() and
 * onSendStrokes), so composables never see the protocol.
 */
data class GameUiState(
    val phase: GamePhase = GamePhase.Waiting,
    val roomCode: String = "",
    val isHost: Boolean = false,        // true if this phone created the room
    val players: List<GamePlayer> = emptyList(),
    val isMyTurnToDraw: Boolean = false,
    val wordHint: String = "",          // "_ _ _ _ _" for guessers, the whole word for the drawer
    val secondsLeft: Int = 0,
    val round: Int = 0,
    val totalRounds: Int = 0,
    val strokes: List<Stroke> = emptyList(),
    val chat: List<ChatMessage> = emptyList(),
    val errorMessage: String? = null,
    val isJoining: Boolean = false,          // true until the server answers create_room or join_room
    val joinFailedMessage: String? = null,  // set when creating or joining failed: leave the game and show it on Home
)

/**
 * Where the game is. Most of the screen stays the same in every phase.
 * - Waiting: in the lobby before the game starts (or after the host returns everyone to it).
 *   Players gather; the host taps Start (onStartGame). Shows LobbyScreen.
 * - GettingReady: a new turn started, but drawing hasn't. Shows the same screens as Drawing
 *   (DrawingScreen for the drawer, GuessingScreen for everyone else) with a getting-ready overlay
 *   on top: the drawer sees their word and taps Start (onStartDrawing); the guessers see who is
 *   getting ready (wordHint). Ends when the drawer taps Start or the timer runs out.
 * - Drawing: the drawer draws on DrawingScreen and the guessers guess in the chat on
 *   GuessingScreen, until everyone has guessed or the timer runs out.
 * - RoundOver: the turn just ended. EndOfRoundScreen shows the word and each player's points
 *   from that turn; the next turn starts by itself.
 * - GameOver: the last turn of the last round ended. EndOfGameScreen shows the final scores;
 *   the host can go back to the lobby (onGoToLobby) or close the room (onCloseRoom).
 * - None: this phone is no longer in a room (the room closed). GameScreen leaves the game
 *   and errorMessage says why.
 */
enum class GamePhase { Waiting, GettingReady, Drawing, RoundOver, GameOver, None }

/** One player as the game screen shows them. */
data class GamePlayer(
    val name: String,
    val avatar: Avatar = Avatar(),
    val score: Int = 0,
    val isHost: Boolean = false,
    val isDrawing: Boolean = false,
    val hasGuessed: Boolean = false,
    val pointsThisTurn: Int = 0, // this player's points from the last turn. Each player in the list has their own.
    val pointsThisRound: Int = 0, // this player's points from every turn so far this round, the last one included.
    // true once this player has been the drawer this round (including right now).
    // When every player still in the room has, this is the round's last turn.
    val hasDrawnThisRound: Boolean = false,
    // Who this is. Names don't have to be unique (two phones can both be "Jerry"), so match
    // players by this, never by name. It's the server's playerId, a random UUID (#259).
    // The previews and the stub's mockup players leave it empty.
    val id: String = "",
    val isMe: Boolean = false, // this phone's player
)

/** One line in the chat. */
data class ChatMessage(
    val sender: String,
    val text: String,
    // The id of the player who sent it (GamePlayer.id), to find their bubble.
    // null for lines from the game itself, like "Jorge guessed it!".
    val senderId: String? = null,
)

// The ids match previewChat's senderIds, so the previews show each player's guess bubble.
val previewPlayers = listOf(
    GamePlayer(name = "Alejandro", score = 120, isDrawing = true, id = "p1"),
    GamePlayer(name = "Jerry", score = 90, hasGuessed = true, id = "p2"),
    GamePlayer(name = "Jorge", score = 40, isHost = true, id = "p3"),
    GamePlayer(name = "Ismael", score = 0, id = "p4"),
)

/** An ink stroke through [points], drawn with a marker of this [color] and [width]. */
fun createInkStroke(
    points: List<Offset>,
    color: Color,
    width: Float = 8f
): Stroke {
    val brush = Brush.createWithComposeColor(
        family = StockBrushes.marker(),
        color = color,
        size = width,
        epsilon = 0.1f,
    )
    val inputs = MutableStrokeInputBatch()
    val reusableInput = StrokeInput()
    points.forEachIndexed { index, point ->
        reusableInput.update(
            toolType = InputToolType.TOUCH,
            x = point.x,
            y = point.y,
            elapsedTimeMillis = index * 16L // arbitrary value. later use real time.
        )
        inputs.add(reusableInput)
    }
    return Stroke(brush, inputs)
}

val previewStrokes = listOf(
    // A rough house: walls, then a roof.
    createInkStroke(
        points = listOf(
            Offset(200f, 500f),
            Offset(200f, 300f),
            Offset(500f, 300f),
            Offset(500f, 500f),
            Offset(200f, 500f)
        ),
        color = Color(0xFF3B4FE0),
    ),
    createInkStroke(
        points = listOf(Offset(170f, 310f), Offset(350f, 160f), Offset(530f, 310f)),
        color = Color(0xFFA626A2),
        width = 12f,
    ),
)

val previewChat = listOf(
    ChatMessage(sender = "Jorge", text = "box?", senderId = "p3"),
    ChatMessage(sender = "Ismael", text = "barn", senderId = "p4"),
    ChatMessage(sender = "Jerry", text = "Guessed it correctly", senderId = "p2"),
)

val previewGuesserState = GameUiState(
    phase = GamePhase.Drawing,
    roomCode = "123456",
    isHost = true,
    players = previewPlayers,
    isMyTurnToDraw = false,
    wordHint = "_ _ _ _ _",
    secondsLeft = 42,
    round = 2,
    totalRounds = 4,
    strokes = previewStrokes,
    chat = previewChat,
)
