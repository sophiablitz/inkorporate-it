package it.inkorporate

import it.inkorporate.protocol.CloseReason
import it.inkorporate.protocol.ErrorCode
import it.inkorporate.protocol.MAX_CHAT_LENGTH
import it.inkorporate.protocol.MIN_PLAYERS_TO_START
import it.inkorporate.protocol.Player
import it.inkorporate.protocol.RECONNECT_GRACE_SECONDS
import it.inkorporate.protocol.Room
import it.inkorporate.protocol.RoomPhase
import it.inkorporate.protocol.RoomSettings
import it.inkorporate.protocol.SECONDS_TO_START
import it.inkorporate.protocol.ServerMessage
import it.inkorporate.protocol.StrokePart
import it.inkorporate.protocol.TURN_RESULTS_SECONDS
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** How long the timed steps take. Tests shrink these. */
data class TurnTiming(
    val secondsToStart: Int = SECONDS_TO_START,
    val resultsSeconds: Int = TURN_RESULTS_SECONDS,
    val reconnectGraceSeconds: Int = RECONNECT_GRACE_SECONDS,
    val millisPerSecond: Long = 1_000,
)

/**
 * One room's game: whose turn it is, the word, the timers, and every message about them.
 * Section 2 of the back-end plan (timer and drawer rotation), plus the start, leave and
 * play-again rules from section 1. The protocol header in shared/'s Protocol.kt lists
 * a turn message by message; this class is that list, in code.
 *
 * Every public function is @Synchronized: phones' messages and the timers arrive on
 * different threads, and only one may change the game at a time. Sending inside the
 * lock is fine, because PlayerConnection.send only queues the message.
 *
 * - room: Gabriel's GameRoom, for who's in it, the host and the join rules.
 * - words: the words to draw. Each word is used once per game until they run out.
 * - scope: where the timers run. The server passes its own; tests pass a test scope.
 * - now: the clock, in milliseconds, for scoring how fast each guess was.
 * - warn: where warnings go. The server passes its log; tests pass a list.
 * - onClosed: runs once when the room closes, so the server can forget this game. A room
 *   can now close with nobody's message to notice it: when the host's seat runs out after
 *   their connection dropped.
 */
class TurnManager(
    val room: GameRoom,
    private val words: List<String>,
    private val scope: CoroutineScope,
    private val settings: RoomSettings = RoomSettings(),
    private val timing: TurnTiming = TurnTiming(),
    private val now: () -> Long = System::currentTimeMillis,
    private val warn: (String) -> Unit = {},
    private val onClosed: () -> Unit = {},
) {
    private var phase = RoomPhase.LOBBY
    private var round = 0
    private var drawer: PlayerConnection? = null
    private var word = ""
    private var turnStartedAt = 0L

    /**
     * How many guessers there were when the drawing started, for the drawer's score. Counting
     * at the end would give the drawer more points when a guesser leaves (Nathaniel's review of #249).
     */
    private var guessersAtStart = 0

    /** Who has drawn in the current round. Players are compared as objects, like in GameRoom. */
    private val drewThisRound = mutableListOf<PlayerConnection>()
    private var wordBank = WordBank(words)
    private val guessing = Guessing()
    private val canvas = CanvasState()

    /** So a phone that keeps sending bad strokes only adds one warning to the log each turn. */
    private var warnedAboutStroke = false

    /**
     * The last seq of the drawer's that the server has dealt with this turn, accepted or
     * refused. It goes back to the drawer as ack (protocol v2, "The canvas" in Protocol.kt),
     * so their phone knows which of its own actions are settled.
     */
    private var drawerSeq = 0

    /** The running countdown (getting ready, drawing, or results), so a new step can cancel it. */
    private var timer: Job? = null

    /**
     * Goes up whenever a countdown starts or stops. A tick that was already waiting for
     * the lock when its countdown was cancelled has an old number, so it does nothing.
     */
    private var countdownId = 0

    /** What the last time_left said, so skip_results knows if there's anything left to skip. */
    private var secondsLeft = 0

    /**
     * True once the room has closed. The server then forgets this game.
     * @Volatile, because GameServer reads it from other phones' threads without the lock.
     */
    @Volatile
    var isClosed = false
        private set

    // --- Joining and leaving ---

    /** The host just created the room: tell them they're in. */
    @Synchronized
    fun onCreated() {
        room.host.send(ServerMessage.RoomJoined(room.host.id, protocolRoom(), room.host.token))
    }

    /** [player] wants in. Returns why not, or null once they're in and everyone has been told. */
    @Synchronized
    fun join(player: PlayerConnection): ErrorCode? {
        if (isClosed) return ErrorCode.ROOM_NOT_FOUND
        if (phase != RoomPhase.LOBBY) return ErrorCode.GAME_ALREADY_STARTED
        // Rooms only close under this lock, so the room is still open here. false means it's full.
        if (!room.addPlayer(player)) return ErrorCode.ROOM_FULL
        player.send(ServerMessage.RoomJoined(player.id, protocolRoom(), player.token))
        broadcast(ServerMessage.RoomUpdate(protocolRoom()), except = player)
        return null
    }

    /** [player] left or disconnected. The host leaving closes the room. */
    @Synchronized
    fun onLeave(player: PlayerConnection) {
        if (isClosed || player !in room.players) return
        val wasHost = room.isHost(player)
        val wasDrawer = player === drawer
        room.removePlayer(player)

        when {
            wasHost -> close(CloseReason.HOST_LEFT) // the host is always in an open room, so this covers an empty one too
            isPlaying && room.players.size < MIN_PLAYERS_TO_START -> endGame()
            wasDrawer && (phase == RoomPhase.GETTING_READY || phase == RoomPhase.DRAWING) -> endTurn(drawerLeft = true)
            // They were the only one who hadn't guessed, so there's nobody left to wait for.
            phase == RoomPhase.DRAWING && everyoneHasGuessed() -> endTurn()
            else -> broadcast(ServerMessage.RoomUpdate(protocolRoom()))
        }
    }

    /**
     * [player]'s connection number [link] dropped. Leaving on purpose is leave_room; this is
     * a lost connection, so they keep their seat, score and turn for RECONNECT_GRACE_SECONDS
     * in case the phone comes back with rejoin_room. After that, it's the same as leaving.
     * The game carries on meanwhile: their turn's timer keeps running.
     * Returns false if this changed nothing: they had already left, or are already back on
     * a newer connection (the server noticed this one's drop after they rejoined).
     */
    @Synchronized
    fun onDisconnected(player: PlayerConnection, link: Int): Boolean {
        if (isClosed || player !in room.players || player.link != link) return false
        player.goAway()
        scope.launch {
            delay(timing.reconnectGraceSeconds * timing.millisPerSecond)
            seatRunsOut(player, link)
        }
        return true
    }

    /** The grace period after [player]'s drop on [link] is over. If they haven't come back, they've left. */
    @Synchronized
    private fun seatRunsOut(player: PlayerConnection, link: Int) {
        if (player.isAway && player.link == link) onLeave(player)
    }

    /**
     * rejoin_room: the player with this id and token is back, on the connection [send]
     * writes to. Catches them up: room_joined (with the word they may see), time_left if
     * something is counting down, and the whole canvas (with ack, if they're drawing, so
     * their phone knows which of its drawing actions to send again).
     * Returns the player, or null if there's no such seat (wrong token, or it ran out).
     */
    @Synchronized
    fun onRejoin(playerId: String, token: String, send: (ServerMessage) -> Unit): PlayerConnection? {
        if (isClosed) return null
        val player = room.players.firstOrNull { it.id == playerId && it.token == token } ?: return null
        player.reconnect(send)
        player.send(ServerMessage.RoomJoined(player.id, protocolRoom(), player.token, wordFor(player)))
        if (phase == RoomPhase.GETTING_READY || phase == RoomPhase.DRAWING || phase == RoomPhase.TURN_OVER) {
            player.send(ServerMessage.TimeLeft(secondsLeft))
        }
        player.send(ServerMessage.Canvas(canvas.snapshot(), canvas.version, ack = if (player === drawer) drawerSeq else null))
        return player
    }

    /** The word as [player] may see it right now, or null outside a turn. */
    private fun wordFor(player: PlayerConnection): String? = when (phase) {
        RoomPhase.GETTING_READY, RoomPhase.DRAWING -> if (player === drawer) word else hiddenWord(word)
        RoomPhase.TURN_OVER -> word // revealed to everyone by turn_end
        RoomPhase.LOBBY, RoomPhase.GAME_OVER -> null
    }

    /** Host only: close the room for everyone. */
    @Synchronized
    fun onCloseRoom(by: PlayerConnection) {
        if (!room.isHost(by)) return fail(by, ErrorCode.NOT_HOST, "Only the host can close the room.")
        close(CloseReason.HOST_CLOSED)
    }

    // --- Starting, and moving from turn to turn ---

    /** Host only, in the lobby, with enough players: round 1, turn 1. */
    @Synchronized
    fun onStartGame(by: PlayerConnection) {
        if (!room.isHost(by)) return fail(by, ErrorCode.NOT_HOST, "Only the host can start the game.")
        if (phase != RoomPhase.LOBBY) return fail(by, ErrorCode.WRONG_PHASE, "The game has already started.")
        if (!room.hasEnoughPlayers) {
            return fail(by, ErrorCode.NOT_ENOUGH_PLAYERS, "You need at least $MIN_PLAYERS_TO_START players to start.")
        }
        room.resetScores()
        round = 1
        drewThisRound.clear()
        wordBank = WordBank(words)
        startNextTurn()
    }

    /** Drawer only, while getting ready: start the timer now (#160). */
    @Synchronized
    fun onStartDrawing(by: PlayerConnection) {
        if (by !== drawer) return fail(by, ErrorCode.NOT_DRAWER, "Only the drawer can start drawing.")
        if (phase != RoomPhase.GETTING_READY) return fail(by, ErrorCode.WRONG_PHASE, "The turn has already started.")
        beginDrawing()
    }

    /**
     * Host only, while a turn's results show: the End of Round screen's Continue button (#282).
     * The results drop to their last second, then the next turn starts the usual way. With only
     * 1 second left, there's nothing to skip, so it does nothing.
     */
    @Synchronized
    fun onSkipResults(by: PlayerConnection) {
        if (!room.isHost(by)) return fail(by, ErrorCode.NOT_HOST, "Only the host can skip the results.")
        if (phase != RoomPhase.TURN_OVER) return fail(by, ErrorCode.WRONG_PHASE, "There are no results to skip.")
        if (secondsLeft <= 1) return
        countDown(1) { startNextTurn() }
    }

    /** Host only, after the game: back to the lobby with scores at 0. */
    @Synchronized
    fun onReturnToLobby(by: PlayerConnection) {
        if (!room.isHost(by)) return fail(by, ErrorCode.NOT_HOST, "Only the host can go back to the lobby.")
        if (phase != RoomPhase.GAME_OVER) return fail(by, ErrorCode.WRONG_PHASE, "The game isn't over yet.")
        room.resetScores()
        phase = RoomPhase.LOBBY
        round = 0
        drawer = null
        guessing.startTurn() // so the lobby doesn't show who guessed in the last turn
        canvas.reset()       // and sync_canvas in the lobby doesn't send the last game's drawing
        broadcast(ServerMessage.RoomUpdate(protocolRoom()))
    }

    // --- During a turn ---

    /** Drawer only, while drawing: add the part to the canvas, and send it to everyone. */
    @Synchronized
    fun onStroke(by: PlayerConnection, part: StrokePart, seq: Int) {
        val outcome = onDrawingAction(by, seq, change = { canvas.addPart(part) }) { version, ack ->
            ServerMessage.Stroke(part, version, ack)
        }
        if (outcome == DrawingOutcome.REFUSED && phase == RoomPhase.DRAWING && !warnedAboutStroke) {
            // The app splits long strokes, so this means either a bug or a full canvas (Sam's review of #249).
            warnedAboutStroke = true
            warn("Room ${room.code}: refused stroke ${part.strokeId} from player ${by.id} (${part.points.size} points)")
        }
    }

    /** Drawer only, while drawing: remove the stroke they named. */
    @Synchronized
    fun onUndo(by: PlayerConnection, strokeId: Int, seq: Int) {
        onDrawingAction(by, seq, change = { canvas.remove(strokeId) }) { version, ack ->
            ServerMessage.StrokeRemoved(strokeId, version, ack)
        }
    }

    /** Drawer only, while drawing: empty the canvas. */
    @Synchronized
    fun onClearCanvas(by: PlayerConnection, seq: Int) {
        onDrawingAction(by, seq, change = { canvas.clear(); true }) { version, ack ->
            ServerMessage.CanvasCleared(version, ack)
        }
    }

    /**
     * Anyone, any time: send them the whole canvas. Their phone missed a change (a canvas
     * version it didn't expect). The drawer's copy carries ack, like every canvas message.
     */
    @Synchronized
    fun onSyncCanvas(by: PlayerConnection) {
        by.send(ServerMessage.Canvas(canvas.snapshot(), canvas.version, ack = if (by === drawer) drawerSeq else null))
    }

    /**
     * Chat, which is also how guessing works. During a turn the drawer's chat is ignored
     * (so they can't type the word), and so is chat from someone who already guessed.
     * A right guess becomes correct_guess, never chat, so the word can't leak.
     */
    @Synchronized
    fun onChat(by: PlayerConnection, text: String) {
        val message = text.trim().take(MAX_CHAT_LENGTH)
        if (message.isEmpty()) return

        if (phase == RoomPhase.GETTING_READY) {
            // The drawer already knows the word, and a lucky early guess would show it to everyone.
            if (by === drawer || guessMatches(message, word)) return
        }
        if (phase == RoomPhase.DRAWING) {
            if (by === drawer || guessing.hasGuessed(by.id)) return
            if (guessMatches(message, word)) {
                val secondsTaken = ((now() - turnStartedAt) / timing.millisPerSecond).toInt()
                guessing.recordCorrect(by.id, secondsTaken)
                broadcast(ServerMessage.CorrectGuess(by.id))
                if (everyoneHasGuessed()) endTurn() else broadcast(ServerMessage.RoomUpdate(protocolRoom()))
                return
            }
        }
        broadcast(ServerMessage.Chat(by.id, message))
    }

    // --- The steps of a turn ---

    /** The next player in join order who hasn't drawn this round. After the last one, the next round, or the end. */
    private fun startNextTurn() {
        stopCountdown()
        var next = room.players.firstOrNull { player -> drewThisRound.none { it === player } }
        if (next == null) {
            round++
            drewThisRound.clear()
            if (round > settings.rounds) return endGame()
            next = room.players.first()
        }
        drawer = next
        drewThisRound += next
        word = pickWord()
        guessing.startTurn()
        canvas.reset()
        drawerSeq = 0
        warnedAboutStroke = false
        phase = RoomPhase.GETTING_READY

        // Each player gets their own copy. Never broadcast this one: it would give the word away.
        val current = protocolRoom()
        val hidden = hiddenWord(word)
        room.players.forEach { player ->
            player.send(ServerMessage.TurnStart(current, word = if (player === next) word else hidden))
        }
        countDown(timing.secondsToStart) { beginDrawing() }
    }

    /** The drawer tapped Start, or their time to look at the word ran out: the drawing starts. */
    private fun beginDrawing() {
        phase = RoomPhase.DRAWING
        turnStartedAt = now()
        guessersAtStart = room.players.count { it !== drawer }
        broadcast(ServerMessage.RoomUpdate(protocolRoom()))
        countDown(settings.turnSeconds) { endTurn() }
    }

    /**
     * Time's up, everyone guessed, or the drawer left: reveal the word and add up the points.
     * If the drawer left, nobody gets any points for the turn (#101).
     */
    private fun endTurn(drawerLeft: Boolean = false) {
        stopCountdown()
        val scores = if (drawerLeft) emptyMap() else guessing.turnScores(drawer?.id, guessersAtStart, settings.turnSeconds, room.players.size)
        room.players.forEach { it.score += scores[it.id] ?: 0 }
        phase = RoomPhase.TURN_OVER

        broadcast(ServerMessage.TurnEnd(word, scores, protocolRoom()))
        countDown(timing.resultsSeconds) { startNextTurn() }
    }

    private fun endGame() {
        stopCountdown()
        phase = RoomPhase.GAME_OVER
        drawer = null
        round = minOf(round, settings.rounds)
        broadcast(ServerMessage.GameEnd(protocolRoom()))
    }

    private fun close(reason: CloseReason) {
        stopCountdown()
        isClosed = true
        broadcast(ServerMessage.RoomClosed(reason))
        // Removing the host closes Gabriel's GameRoom, which takes it out of the registry.
        // If the host already left, the room closed then.
        room.removePlayer(room.host)
        onClosed()
    }

    // --- Countdowns ---

    /**
     * Counts [seconds] down for everyone, then runs [done]. Replaces any countdown already
     * running. The protocol's rule: time_left goes out once a second in every timed step
     * (getting ready, drawing, results), starting with the step's full time.
     */
    private fun countDown(seconds: Int, done: () -> Unit) {
        stopCountdown()
        val id = countdownId
        this.secondsLeft = seconds
        broadcast(ServerMessage.TimeLeft(seconds))
        timer = scope.launch {
            for (secondsLeft in seconds - 1 downTo 0) {
                delay(timing.millisPerSecond)
                tick(id, secondsLeft, done)
            }
        }
    }

    /** One second of countdown [id] has passed. */
    @Synchronized
    private fun tick(id: Int, secondsLeft: Int, done: () -> Unit) {
        if (id != countdownId) return // replaced or stopped while this tick waited for the lock
        this.secondsLeft = secondsLeft
        broadcast(ServerMessage.TimeLeft(secondsLeft))
        if (secondsLeft == 0) done()
    }

    private fun stopCountdown() {
        timer?.cancel()
        countdownId++
    }

    // --- Helpers ---

    /** True from the first turn until the final scores. */
    private val isPlaying: Boolean get() = phase != RoomPhase.LOBBY && phase != RoomPhase.GAME_OVER

    /**
     * One of the drawer's drawing actions, numbered [seq]. [change] tries it on the canvas.
     * - Not the drawer: error not_drawer, as before v2.
     * - A seq already dealt with: skipped. Only a phone resending after a reconnect does that.
     * - Accepted: everyone gets [message] with the new canvas version, the drawer's copy with ack.
     * - Refused (the drawing hasn't started or is over, the canvas is full, the stroke isn't
     *   there...): only the drawer hears about it. They get the whole canvas with this ack,
     *   so the action they already show disappears from their screen too. Before v2 the
     *   drawer kept refused strokes, and every undo after that removed a different stroke
     *   on their phone than on everyone else's.
     */
    private fun onDrawingAction(
        by: PlayerConnection,
        seq: Int,
        change: () -> Boolean,
        message: (version: Int, ack: Int?) -> ServerMessage,
    ): DrawingOutcome {
        if (by !== drawer) {
            fail(by, ErrorCode.NOT_DRAWER, "Only the drawer can draw.")
            return DrawingOutcome.SKIPPED
        }
        if (seq <= drawerSeq) return DrawingOutcome.SKIPPED
        drawerSeq = seq
        if (phase == RoomPhase.DRAWING && change()) {
            room.players.forEach { it.send(message(canvas.version, if (it === by) seq else null)) }
            return DrawingOutcome.ACCEPTED
        }
        by.send(ServerMessage.Canvas(canvas.snapshot(), canvas.version, ack = seq))
        return DrawingOutcome.REFUSED
    }

    private enum class DrawingOutcome { ACCEPTED, REFUSED, SKIPPED }

    private fun everyoneHasGuessed(): Boolean =
        room.players.all { it === drawer || guessing.hasGuessed(it.id) }

    /** A word nobody has drawn yet this game. Once they've all been used, they're all available again. */
    private fun pickWord(): String {
        val picked = wordBank.chooseWord() ?: WordBank(words).also { wordBank = it }.chooseWord() ?: "ink"
        wordBank.updateList()
        return picked
    }

    private fun broadcast(message: ServerMessage, except: PlayerConnection? = null) {
        room.players.forEach { if (it !== except) it.send(message) }
    }

    private fun fail(to: PlayerConnection, code: ErrorCode, message: String) {
        to.send(ServerMessage.ErrorMessage(code, message))
    }

    /** The room as phones see it: no secret word, no connections. */
    private fun protocolRoom(): Room = Room(
        code = room.code,
        phase = phase,
        hostId = room.host.id,
        players = room.players.map { Player(it.id, it.name, it.avatar, it.score) },
        round = round,
        totalRounds = settings.rounds,
        drawerId = drawer?.id,
        guessedIds = guessing.guessedIds,
        settings = settings,
    )
}

/**
 * [word] as guessers see it in turn_start: one underscore for each letter or number.
 * Spaces, hyphens and other punctuation stay, so "ice cream" is "___ _____" (the protocol's rule).
 */
internal fun hiddenWord(word: String): String =
    word.map { if (it.isLetterOrDigit()) '_' else it }.joinToString("")
