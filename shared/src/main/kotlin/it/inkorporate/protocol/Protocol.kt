package it.inkorporate.protocol

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/*
 * inkorporate.it message protocol v2: every game message the phones and the server
 * send each other.
 *
 * Each message is one JSON object with a "type" field, whose value comes from
 * @SerialName. For example ClientMessage.Chat("barn") is {"type":"chat","text":"barn"}.
 * The objects the messages carry (Room, Player, StrokePart...) are in Models.kt.
 *
 * Built from protocol v0 (#11) and Sophia's draft on front-end/game-client.
 * Change it only with the team's sign-off.
 *
 * Rules:
 *  - The server decides what is true (phase, who draws, scores, the timer, whether a
 *    guess is right). Phones only say what the player did.
 *  - Guessers never receive the secret word until turn_end.
 *  - Stroke points are 0..1 fractions of the canvas, not pixels.
 *  - A turn is one player drawing one word. A round is every player drawing once.
 *
 * A turn, message by message:
 *  1. turn_start to each player (phase getting_ready, drawerId set), with the word
 *     as they may see it.
 *  2. The drawer sends start_drawing, or SECONDS_TO_START pass.
 *  3. room_update (phase drawing) to everyone. time_left once a second (it also
 *     counts down steps 1 and 7).
 *  4. The drawer sends stroke / undo / clear_canvas. The server changes its copy of the
 *     canvas and sends each change to everyone, the drawer included (see "The canvas").
 *  5. Guessers send chat: wrong guesses come back as chat, right ones as correct_guess.
 *  6. Time runs out, everyone guessed, or the drawer left: turn_end to everyone.
 *  7. After TURN_RESULTS_SECONDS: the next turn, or game_end after the last turn of
 *     the last round.
 *
 * The canvas (protocol v2). In real games strokes went missing, and after an undo the
 * phones could show different drawings, with no way to put them right. So the server's
 * copy of the turn's canvas is now the true one, and every phone follows it:
 *  - The drawer numbers each drawing action (stroke part, undo, clear) with seq: 1, 2, 3...
 *    counting from 1 each turn.
 *  - Each change the server accepts gets the next canvas version (1, 2, 3... from 0 at
 *    turn_start), and goes to everyone as stroke, stroke_removed or canvas_cleared.
 *  - A phone that gets a version that isn't its last one + 1 missed something. It sends
 *    sync_canvas, and the server answers with the whole canvas.
 *  - The drawer's copies also carry ack: the last seq the server has dealt with. The
 *    drawer shows its own actions straight away, and keeps the ones above ack on top of
 *    the server's canvas until they come back. If the server refuses one (the drawing
 *    hasn't started, the canvas is full...), it sends the drawer the whole canvas with
 *    that ack, so the refused action disappears from the drawer's screen too.
 */

/**
 * The one set of JSON rules for every message. The app and the server both use it,
 * so the same message always turns into the same text on both sides.
 */
val ProtocolJson = Json {
    classDiscriminator = "type"   // puts @SerialName into a "type" field
    ignoreUnknownKeys = true      // an older app won't crash on a newer field
    explicitNulls = false         // null fields are left out of the JSON
    encodeDefaults = true         // fields with default values are still sent
    coerceInputValues = true      // an enum value this app doesn't know becomes the field's default
}

fun encodeClient(message: ClientMessage): String =
    ProtocolJson.encodeToString(ClientMessage.serializer(), message)

fun decodeClient(text: String): ClientMessage =
    ProtocolJson.decodeFromString(ClientMessage.serializer(), text)

fun encodeServer(message: ServerMessage): String =
    ProtocolJson.encodeToString(ServerMessage.serializer(), message)

fun decodeServer(text: String): ServerMessage =
    ProtocolJson.decodeFromString(ServerMessage.serializer(), text)

// ---------------------------------------------------------------------------
// Phone to server
// ---------------------------------------------------------------------------

@Serializable
sealed class ClientMessage {

    /** Create a new room with this player as host. Answer: room_joined, or error. */
    @Serializable @SerialName("create_room")
    data class CreateRoom(val name: String, val avatar: Avatar) : ClientMessage()

    /** Join the room with this code, in the lobby only. Answer: room_joined, or error (room_not_found, room_full...). */
    @Serializable @SerialName("join_room")
    data class JoinRoom(val code: String, val name: String, val avatar: Avatar) : ClientMessage()

    /**
     * Back in after a dropped connection: the room's code, and this player's id and token
     * from room_joined. Works for RECONNECT_GRACE_SECONDS after the connection dropped; the
     * player keeps their seat, score and turn until then. Answer: room_joined (with the word
     * as this player may see it), time_left if something is counting down, then the whole
     * canvas. Or error room_not_found if the seat is gone.
     */
    @Serializable @SerialName("rejoin_room")
    data class RejoinRoom(val code: String, val playerId: String, val token: String) : ClientMessage()

    /** This player leaves. If the host leaves, the room closes for everyone. */
    @Serializable @SerialName("leave_room")
    data object LeaveRoom : ClientMessage()

    /** Host only: close the room for everyone. */
    @Serializable @SerialName("close_room")
    data object CloseRoom : ClientMessage()

    /** Host only, in the lobby: start the game. Needs MIN_PLAYERS_TO_START players. */
    @Serializable @SerialName("start_game")
    data object StartGame : ClientMessage()

    /** Drawer only, while getting ready: "I've seen my word, start the timer" (#160). */
    @Serializable @SerialName("start_drawing")
    data object StartDrawing : ClientMessage()

    /**
     * Drawer only, while drawing: part of a stroke. See StrokePart.
     * seq numbers the drawer's drawing actions (see "The canvas" at the top). Answer: stroke
     * to everyone, or the whole canvas to the drawer if the server refused it.
     */
    @Serializable @SerialName("stroke")
    data class Stroke(val part: StrokePart, val seq: Int) : ClientMessage()

    /**
     * Drawer only: remove the stroke with this id, the newest on the drawer's screen.
     * Naming the stroke, not "the newest", means an undo can never take away a different
     * stroke on the server than on the drawer's phone. Answer: stroke_removed to everyone.
     */
    @Serializable @SerialName("undo")
    data class Undo(val strokeId: Int, val seq: Int) : ClientMessage()

    /** Drawer only: clear the canvas for everyone. Answer: canvas_cleared to everyone. */
    @Serializable @SerialName("clear_canvas")
    data class ClearCanvas(val seq: Int) : ClientMessage()

    /**
     * Anyone, any time: "send me the whole canvas". A phone sends it when a canvas
     * message's version shows it missed one. Answer: canvas.
     */
    @Serializable @SerialName("sync_canvas")
    data object SyncCanvas : ClientMessage()

    /**
     * A chat message. This is also how guessing works: the server checks it against the word.
     * The drawer's chat is ignored while they draw, so they can't give the word away.
     */
    @Serializable @SerialName("chat")
    data class Chat(val text: String) : ClientMessage()

    /** Host only, after the game ends: everyone back to the lobby, scores back to 0. */
    @Serializable @SerialName("return_to_lobby")
    data object ReturnToLobby : ClientMessage()

    /**
     * Host only, while a turn's results show: "we've seen them, keep going". The results
     * countdown drops to 1 second (time_left 1), then the next turn starts as usual. It's the
     * End of Round screen's Continue button (#282), and does what the stub's hurryTimer() did.
     */
    @Serializable @SerialName("skip_results")
    data object SkipResults : ClientMessage()
}

// ---------------------------------------------------------------------------
// Server to phone
// ---------------------------------------------------------------------------

@Serializable
sealed class ServerMessage {

    /**
     * To the joiner only, after create_room, join_room or rejoin_room works. playerId is
     * "you". token is this player's secret for rejoin_room: keep it, and never show it.
     * word is only set on a rejoin during a turn: the word as this player may see it.
     */
    @Serializable @SerialName("room_joined")
    data class RoomJoined(
        val playerId: String,
        val room: Room,
        val token: String? = null,
        val word: String? = null,
    ) : ServerMessage()

    /** To everyone, whenever players, scores, the phase or who has guessed change. */
    @Serializable @SerialName("room_update")
    data class RoomUpdate(val room: Room) : ServerMessage()

    /**
     * To each player, when a turn begins and the drawer is getting ready (#160).
     * Everyone gets their own copy, because word is what that player may see: "barn" for
     * the drawer, "____" for the guessers. Never send the drawer's copy to a guesser.
     * Hidden letters are one underscore each. Spaces and hyphens stay, and the app adds
     * any gaps between letters.
     *
     * The drawing starts when the drawer sends start_drawing, or after SECONDS_TO_START,
     * whichever comes first. A room_update with phase drawing tells everyone.
     */
    @Serializable @SerialName("turn_start")
    data class TurnStart(val room: Room, val word: String) : ServerMessage()

    /**
     * To everyone, once a second while anything is counting down: the drawer looking at
     * their word, the drawing, and the turn's results. So every screen can show how long
     * is left in the step it's on. Each step starts with its full time.
     */
    @Serializable @SerialName("time_left")
    data class TimeLeft(val seconds: Int) : ServerMessage()

    /*
     * The canvas messages. Each one goes to everyone, the drawer included, and says which
     * canvas version it makes. ack is only on the drawer's copy (null for everyone else):
     * the last seq of theirs the server has dealt with. See "The canvas" at the top.
     */

    /** The server added this stroke part to its canvas. */
    @Serializable @SerialName("stroke")
    data class Stroke(val part: StrokePart, val version: Int, val ack: Int? = null) : ServerMessage()

    /** The drawer undid this stroke. */
    @Serializable @SerialName("stroke_removed")
    data class StrokeRemoved(val strokeId: Int, val version: Int, val ack: Int? = null) : ServerMessage()

    /** The drawer cleared the canvas. */
    @Serializable @SerialName("canvas_cleared")
    data class CanvasCleared(val version: Int, val ack: Int? = null) : ServerMessage()

    /**
     * The whole canvas, oldest stroke first. To one phone: after sync_canvas, or to the
     * drawer when the server refused one of their drawing actions. Replaces whatever the
     * phone had.
     */
    @Serializable @SerialName("canvas")
    data class Canvas(val strokes: List<StrokePart>, val version: Int, val ack: Int? = null) : ServerMessage()

    /** To everyone: a chat message or wrong guess. A correct guess is NEVER sent as chat. */
    @Serializable @SerialName("chat")
    data class Chat(val playerId: String, val text: String) : ServerMessage()

    /** To everyone: this player guessed the word. Does not include the word. */
    @Serializable @SerialName("correct_guess")
    data class CorrectGuess(val playerId: String) : ServerMessage()

    /** To everyone, when the timer runs out, everyone has guessed, or the drawer left. Reveals the word. */
    @Serializable @SerialName("turn_end")
    data class TurnEnd(
        val word: String,
        val turnScores: Map<String, Int>, // playerId to points earned this turn
        val room: Room,
    ) : ServerMessage()

    /** To everyone, after the last turn of the last round. room.players has the final scores. */
    @Serializable @SerialName("game_end")
    data class GameEnd(val room: Room) : ServerMessage()

    /** To everyone, when the host closes the room or leaves. The app picks the text to show. */
    @Serializable @SerialName("room_closed")
    data class RoomClosed(val reason: CloseReason = CloseReason.UNKNOWN) : ServerMessage()

    /**
     * To one phone, when something it asked for failed. The app picks the text to show from
     * code. message is for logs, and for codes the app doesn't know.
     * Not named Error, so it doesn't hide Kotlin's Error.
     */
    @Serializable @SerialName("error")
    data class ErrorMessage(val code: ErrorCode = ErrorCode.UNKNOWN, val message: String) : ServerMessage()
}
