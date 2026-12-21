package it.inkorporate

import it.inkorporate.protocol.Avatar
import it.inkorporate.protocol.MAX_NAME_LENGTH
import it.inkorporate.protocol.MAX_PLAYERS
import it.inkorporate.protocol.MIN_PLAYERS_TO_START
import it.inkorporate.protocol.ROOM_CODE_LENGTH
import it.inkorporate.protocol.ServerMessage
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random

// Section 1 (Rooms and connections): RoomRegistry, PlayerConnection and
// GameRoom. TurnManager holds the game's state (#85) and sends its messages.

// The limits (ROOM_CODE_LENGTH, MAX_PLAYERS, MAX_NAME_LENGTH, MIN_PLAYERS_TO_START) come
// from shared/'s Models.kt, so the app and the server always agree on them (#235).

// How many codes create() tries before giving up, so it can never loop forever
// if the codes somehow run out. With a million codes it never gets close.
private const val MAX_CREATE_ATTEMPTS = 100

/**
 * One phone that has joined a room. The server picks [id]; two players can
 * share a [name], so [id] is what tells them apart.
 *
 * [sendToPhone] is how the server talks to this phone. It's a function, not the
 * WebSocket itself: Sockets.kt makes one for each phone, which adds the message to
 * that phone's queue and returns straight away. A separate coroutine sends what's in
 * the queue, so the game can call [send] while holding its lock, and one slow phone
 * never holds up the others (Sophia's review of #13). Tests pass their own function
 * to see what a phone was sent.
 *
 * A plain class, not a data class, for the same reason as [GameRoom]: two
 * players called "Sam" are still two different players.
 */
class PlayerConnection(
    val id: String,
    val name: String,
    val avatar: Avatar = Avatar(),
    sendToPhone: (ServerMessage) -> Unit = {},
    /** This player's secret for rejoin_room. Only ever sent to them, in room_joined. */
    val token: String = newPlayerId(),
) {
    var score: Int = 0

    /** Where this player's messages go: their current connection, or nowhere while they're away. */
    @Volatile
    private var sendToPhone = sendToPhone

    /**
     * Which connection this player is on. It goes up each time they rejoin, so when an
     * older connection's drop is noticed late, it can't send them away from the new one.
     */
    @Volatile
    var link: Int = 0
        private set

    /** True while their connection is down and they can still come back (RECONNECT_GRACE_SECONDS). */
    @Volatile
    var isAway: Boolean = false
        private set

    /** Queues [message] for this phone. Never waits. */
    fun send(message: ServerMessage) = sendToPhone(message)

    /** Their connection dropped. Messages go nowhere until they rejoin; the rejoin catches them up. */
    fun goAway() {
        isAway = true
        sendToPhone = {}
    }

    /** They're back on a new connection, which [send] queues messages for. Returns the new link. */
    fun reconnect(send: (ServerMessage) -> Unit): Int {
        sendToPhone = send
        isAway = false
        return ++link
    }
}

/**
 * One game. The [host] is the player who created it, and is always the first
 * entry in [players]. TurnManager holds the game's state (#85) and sends its messages.
 *
 * [onClosed] runs once the room closes: when the host leaves (#83), or when the
 * last player leaves (#84). [RoomRegistry.create] sets it to remove the room,
 * so closed rooms don't pile up on the server. A room made on its own (like in
 * a test) does nothing when it closes.
 *
 * Keep this a plain class, not a data class. [RoomRegistry.remove] relies on two
 * rooms with the same code still being different rooms.
 */
class GameRoom(
    val code: String,
    val host: PlayerConnection,
    private val onClosed: (GameRoom) -> Unit = {},
) {
    private val joined = mutableListOf(host)

    /** True once the room has closed, so [onClosed] never runs twice. */
    private var closed = false
    //This is just a flag for the function that we're gonna see further bellow... 

    /**
     * Everyone in the room, in join order (which is also the turn order).
     * It is a copy, so nobody can change the room from outside, and so it
     * cannot change under you while you loop over it.
     */
    val players: List<PlayerConnection>
        get() = synchronized(this) { joined.toList() }

    // Two phones can join or leave the same room at the same moment, and a
    // plain list breaks if two threads change it at once. synchronized lets
    // only one of them in at a time.

    /**
     * Add [player] to the end of the room, unless it's full or closed. Returns
     * false when the room already has [MAX_PLAYERS] (#81), or when it has
     * already closed. Without the closed check, a phone that found the room just
     * before the last player left could join after it was removed from the
     * registry, and end up in a room nobody else can find.
     *
     * The checks and the add happen inside the same lock. If they didn't, two
     * phones could both see 7 players, both get in, and make 9.
     *
     * A Boolean can't tell "full" (ROOM_FULL) apart from "closed" (ROOM_NOT_FOUND),
     * so TurnManager.join (#80) checks whether the room is closed first.
     */
    fun addPlayer(player: PlayerConnection): Boolean = synchronized(this) {
        if (closed || joined.size >= MAX_PLAYERS) false else joined.add(player)
    }

    /**
     * Take [player] out of the room. The room closes, and [onClosed] runs, if
     * they were the host (#83) or the last one left (#84).
     *
     * [closed] makes sure onClosed only runs once. After the host leaves, the
     * others leave too (later they'll get room_closed), and without the flag
     * the last of them would close the room a second time. "Was removed" also
     * means removing the same player twice (say, leave_room and then the
     * disconnect) does nothing the second time.
     *
     * onClosed runs after the synchronized block, so the room isn't locked
     * while the registry does its part.
     */
    fun removePlayer(player: PlayerConnection) { // function remove the player (player param, using the PlayerConnection class) from the room (GameRoom class)
        val closesNow = synchronized(this) { //Lock this room so that no other thread can modify it while we are removing the player (The last expression is the val), this is how Kotlin blocks work
            val removed = joined.remove(player) // This is a boolean. If the player is in the room, remove them and return true, otherwise return false (They were never in the room). 
            val shouldClose = removed && !closed && (player === host || joined.isEmpty())
            // Im gonna need alot of lines to describe this: 
            // This is a tripple boolean expression, conjointed with ANDS. it checks the following: 
            // 1. removed (Did the player get removed from this room?), it's a checker for duplicate removals.
            // 2. !closed (Is the room still open or not?)... This is to ensure that the room is for one, open, and for two, that it only closes once. 
            // 3. player === host || joined.isEmpty (was the player the same host that created the room, or is the room just empty?) These are the main reasons a room closes at all: if the host leaves, or if there's nobody left inside. I'll have to check what happens if a player is left logged inside when they aren't the host, could be trouble, but that's in the future..... 
            if (shouldClose) closed = true
            // This is a removal mark. If the removal closes the room, mark this under the block immediately, and line 91 gets (closed = true). This means, in easy terms, it won't close twice ever. 
            shouldClose
        }   //this is what goes into closes now.
        if (closesNow) onClosed(this)
        //This basically tells the outside of the block "Hey, if you're listening to this, the room is closed!"
    }

    /**
     * Set everyone's score back to 0, for play_again (#87). Same room, same
     * players in the same order, just a fresh scoreboard.
     *
     * It loops over [joined] inside the lock, so a player joining or leaving
     * at that moment can't break the loop halfway through.
     */
    fun resetScores() = synchronized(this) { //This is a function called resetScores. Right here, it's defining the function and also calling a lock
        joined.forEach { it.score = 0 } //Here's what the function itself is doing: when a player taps play_again, they stay in the same room, same order, but the score goes back to 0. 
        //Nothing should be touching joined here. like at all. The lock is to ensure that the server doesn't crash if someone joins in the middle of a reset, changing the list and making it so that the list could loop indefinitely.
    }

    /**
     * True if [player] is this room's host. Only the host may start the game
     * (#86), so start_game checks this first.
     *
     * === means "the very same player", not "a player with the same id and
     * name". So nobody becomes host by copying the host's details.
     */
    fun isHost(player: PlayerConnection): Boolean = player === host // This is a function that basically says: 
    //Hey, start game (remember push #86?) wants the host to be the one to start the game. 
    //Start game will send the host's player object to the server, and this function checks if the player object is the same as the host's player object (=== is to check the object content itself, == checks if the id and name match...). If it is, then yes, this player is the host. If not, then no, this player is not the host.
    //Funilly enough this doesn't even need a lock. Host is always a val, and it doesn't change as of this moment.

    /**
     * True once the room has at least [MIN_PLAYERS_TO_START] players, so
     * start_game can begin (#86). A drawing game needs someone to guess.
     */
    val hasEnoughPlayers: Boolean
        get() = synchronized(this) { joined.size >= MIN_PLAYERS_TO_START }
} 
    //So we need 2 max players to start. this function gives us that. 
    //It's a boolean function, locks itself and then basically says 
    //"Hey, is the joined list size bigger than or equal to 2?"
    //That's it. 

/**
 * A new id for a player who creates or joins a room (#79, #80). The server
 * picks it, never the phone, so nobody can pretend to be someone else.
 *
 * A random UUID, like "3f2b9c1e-...". There are so many of them that two
 * players getting the same one won't happen in practice, so unlike room codes
 * there's nothing to check or retry.
 */
fun newPlayerId(): String = UUID.randomUUID().toString()

/**
 * The name a player typed, tidied up, or null if nothing is left of it (#79,
 * #80). create_room and join_room send INVALID_NAME when this is null.
 *
 * Spaces at both ends are dropped, then the name is cut to [MAX_NAME_LENGTH]
 * characters. The end is trimmed again after the cut, because cutting can
 * leave a space at the end ("Bartholomew     Jones" becomes "Bartholomew").
 */
fun cleanName(name: String): String? = //This is a function that basically mods the name of a person to make it readable: 
    name.trim().take(MAX_NAME_LENGTH).trimEnd().ifEmpty { null } //name (drop spaces) (Keep the firstmost 16 letters) (trim the end of the word again, for spaces in the end) (if theres nothing left, throw null and createroom / joinroom will return invalid.)
//Sidenote: why are we cutting, instead of just rejecting? 
//well, it's because it keeps the general game flow going, while the text field
//can only accept 16 characters anyway. If you guys want me to change this ask.

//If the phone sends its own Id, other people could copy another player's ID and pretend to be them. 
//There's no real retry loop... because the chance of getting a collision is small asf. 

/**
 * Every live room on the server, by code. There is one registry for the whole
 * server, and every phone's connection uses it at the same time, so it has to
 * be safe when two phones create or leave rooms at the same moment.
 */
class RoomRegistry {
    companion object {
        /** A random room code: exactly ROOM_CODE_LENGTH digits, leading zeros allowed. */
        fun randomRoomCode(random: Random = Random.Default): String =
            buildString { repeat(ROOM_CODE_LENGTH) { append(random.nextInt(10)) } }
    }
    private val rooms = ConcurrentHashMap<String, GameRoom>()

    val size: Int get() = rooms.size

    /**
     * Make a new room under a code nobody else has, and return it.
     * [host] becomes the room's first player.
     *
     * putIfAbsent checks and adds in one step, so two phones creating rooms at
     * the same moment can never end up with the same code. It returns null when
     * the code was free (our room went in), or the room already there when it
     * wasn't, in which case we try another code.
     */
    fun create(host: PlayerConnection): GameRoom {
        repeat(MAX_CREATE_ATTEMPTS) {
            val room = GameRoom(randomRoomCode(), host, onClosed = { remove(it) })
            if (rooms.putIfAbsent(room.code, room) == null) return room
        }
        error("No free room code after $MAX_CREATE_ATTEMPTS tries")
    }

    /** The room with this code, or null if there isn't one (join_room sends ROOM_NOT_FOUND). */
    fun find(code: String): GameRoom? = rooms[code]

    /**
     * Take [room] out of the registry.
     *
     * It takes the room, not just the code, on purpose: if this room was already
     * removed and a new room got the same code, removing by code alone would
     * delete the new room. The two-argument remove only removes the entry if the
     * code still points at this exact room.
     */
    fun remove(room: GameRoom) {
        rooms.remove(room.code, room)
    }
}
