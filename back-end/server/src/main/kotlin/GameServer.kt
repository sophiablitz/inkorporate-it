package it.inkorporate

import io.ktor.util.logging.Logger
import it.inkorporate.protocol.Avatar
import it.inkorporate.protocol.ClientMessage
import it.inkorporate.protocol.ErrorCode
import it.inkorporate.protocol.MAX_NAME_LENGTH
import it.inkorporate.protocol.RoomSettings
import it.inkorporate.protocol.ServerMessage
import kotlinx.coroutines.CoroutineScope
import java.util.concurrent.ConcurrentHashMap

/**
 * Every game on the server, and the one place that decides where each phone's message goes (#89):
 *
 *   create_room, join_room             → RoomRegistry → a new or existing room's TurnManager
 *   rejoin_room                        → RoomRegistry → that room's TurnManager.onRejoin
 *   leave_room                         → TurnManager.onLeave
 *   a disconnect                       → TurnManager.onDisconnected (the seat is kept a while)
 *   everything else                    → this phone's room's TurnManager
 *   a game message before joining      → error not_in_room
 *
 * This isn't quite the back-end plan's routing table. The plan sends chat straight to Guessing
 * and drawing messages to CanvasState. Here, every game message goes to the room's TurnManager,
 * which uses both, so one lock covers the whole game.
 *
 * No game rules live here. Those are in TurnManager, GameRoom, Guessing and CanvasState.
 *
 * Sockets.kt calls connect() once per phone, then handle() for each game message it sends.
 */
class GameServer(
    private val scope: CoroutineScope,
    private val log: Logger? = null,
    private val settings: RoomSettings = RoomSettings(),
    private val timing: TurnTiming = TurnTiming(),
    private val words: List<String> = loadWords(),
) {
    private val registry = RoomRegistry()

    /** Each live room's game. GameRoom is a plain class, so each room is its own key. */
    private val games = ConcurrentHashMap<GameRoom, TurnManager>()

    /** A new phone connected. [send] queues a message for it; it never waits. */
    fun connect(send: (ServerMessage) -> Unit): Connection = Connection(send)

    /**
     * One phone's connection: which player it is and which room it's in, if any.
     * A phone's messages arrive one at a time, so this needs no lock of its own.
     */
    inner class Connection internal constructor(private val sendToPhone: (ServerMessage) -> Unit) {
        private var player: PlayerConnection? = null
        private var game: TurnManager? = null

        /** Which of [player]'s connections this is (PlayerConnection.link), for onDisconnected. */
        private var link = 0

        fun handle(message: ClientMessage) {
            // The room may have closed since this phone's last message (the host left).
            if (game?.isClosed == true) forgetRoom()

            when (message) {
                is ClientMessage.CreateRoom -> createRoom(message.name, message.avatar)
                is ClientMessage.JoinRoom -> joinRoom(message.code, message.name, message.avatar)
                is ClientMessage.RejoinRoom -> rejoinRoom(message.code, message.playerId, message.token)
                ClientMessage.LeaveRoom -> leave()
                else -> inRoom(message)
            }
        }

        /**
         * The phone disconnected. Not the same as leaving: the player keeps their seat for
         * RECONNECT_GRACE_SECONDS, in case the phone comes back with rejoin_room.
         */
        fun disconnected() {
            val me = player ?: return
            if (game?.onDisconnected(me, link) == true) {
                log?.info("${me.name} lost their connection to room ${game?.room?.code}")
            }
            forgetRoom()
        }

        private fun createRoom(name: String, avatar: Avatar) {
            leave()
            val me = newPlayer(name, avatar) ?: return
            val room = registry.create(me)
            val created = TurnManager(
                room, words, scope, settings, timing,
                warn = { log?.warn(it) },
                onClosed = { games.remove(room) },
            )
            games[room] = created
            player = me
            game = created
            link = me.link
            created.onCreated()
            log?.info("Room ${room.code} created by ${me.name}")
        }

        private fun joinRoom(code: String, name: String, avatar: Avatar) {
            leave()
            val room = registry.find(code.trim())
            val joining = room?.let { games[it] }
                ?: return error(ErrorCode.ROOM_NOT_FOUND, "There's no room with the code $code.")
            val me = newPlayer(name, avatar) ?: return
            when (joining.join(me)) {
                null -> {
                    player = me
                    game = joining
                    link = me.link
                    log?.info("${me.name} joined room ${room.code}")
                }
                ErrorCode.ROOM_FULL -> error(ErrorCode.ROOM_FULL, "That room is full.")
                ErrorCode.GAME_ALREADY_STARTED -> error(ErrorCode.GAME_ALREADY_STARTED, "That game has already started.")
                else -> error(ErrorCode.ROOM_NOT_FOUND, "There's no room with the code $code.")
            }
        }

        /** A player whose connection dropped is back, on this connection. */
        private fun rejoinRoom(code: String, playerId: String, token: String) {
            leave()
            val joining = registry.find(code.trim())?.let { games[it] }
            val me = joining?.onRejoin(playerId, token, sendToPhone)
                ?: return error(ErrorCode.ROOM_NOT_FOUND, "Your seat in room $code is gone.")
            player = me
            game = joining
            link = me.link
            log?.info("${me.name} rejoined room ${joining.room.code}")
        }

        /** Messages that only make sense inside a room. */
        private fun inRoom(message: ClientMessage) {
            val me = player
            val current = game
            if (me == null || current == null) {
                return error(ErrorCode.NOT_IN_ROOM, "Create or join a room first.")
            }
            when (message) {
                ClientMessage.CloseRoom -> current.onCloseRoom(me)
                ClientMessage.StartGame -> current.onStartGame(me)
                ClientMessage.StartDrawing -> current.onStartDrawing(me)
                is ClientMessage.Stroke -> current.onStroke(me, message.part, message.seq)
                is ClientMessage.Undo -> current.onUndo(me, message.strokeId, message.seq)
                is ClientMessage.ClearCanvas -> current.onClearCanvas(me, message.seq)
                ClientMessage.SyncCanvas -> current.onSyncCanvas(me)
                is ClientMessage.Chat -> current.onChat(me, message.text)
                ClientMessage.ReturnToLobby -> current.onReturnToLobby(me)
                ClientMessage.SkipResults -> current.onSkipResults(me)
                // Handled in handle(), before this.
                is ClientMessage.CreateRoom, is ClientMessage.JoinRoom, is ClientMessage.RejoinRoom, ClientMessage.LeaveRoom -> Unit
            }
            if (current.isClosed) forgetRoom()
        }

        private fun leave() {
            val me = player ?: return
            game?.onLeave(me)
            forgetRoom()
        }

        private fun forgetRoom() {
            game?.let { if (it.isClosed) games.remove(it.room) }
            player = null
            game = null
        }

        /** A new player for this phone, or null (and an invalid_name error) if the name is empty. */
        private fun newPlayer(name: String, avatar: Avatar): PlayerConnection? {
            val clean = cleanName(name)
                ?: return null.also { error(ErrorCode.INVALID_NAME, "Pick a name (up to $MAX_NAME_LENGTH characters).") }
            return PlayerConnection(newPlayerId(), clean, avatar, sendToPhone)
        }

        private fun error(code: ErrorCode, message: String) = sendToPhone(ServerMessage.ErrorMessage(code, message))
    }

    /** How many rooms are open right now, for logs and tests. */
    val roomCount: Int get() = games.size
}

/** The words to draw, from Chris's words.json. A single fallback word if the file is missing. */
fun loadWords(): List<String> {
    val json = GameServer::class.java.getResource("/words.json")?.readText() ?: return listOf("ink")
    return WordBank().apply { loadJson(json) }.updateList().toList()
}
