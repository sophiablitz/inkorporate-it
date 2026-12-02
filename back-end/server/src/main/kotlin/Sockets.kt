package it.inkorporate

import io.ktor.server.application.*
import io.ktor.server.plugins.origin
import io.ktor.server.routing.*
import io.ktor.server.websocket.*
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import it.inkorporate.protocol.ErrorCode
import it.inkorporate.protocol.ServerMessage
import it.inkorporate.protocol.decodeClient
import it.inkorporate.protocol.encodeServer
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.serialization.SerializationException
import kotlin.time.Duration.Companion.seconds

/** How many messages can wait for one phone. A phone this far behind is too slow to keep up anyway. */
private const val OUTBOX_SIZE = 256

/**
 * The /ws connection: turns each phone's JSON into a ClientMessage for [game] (#89), and
 * [game]'s answers back into JSON. No game rules here, and no JSON anywhere else.
 * Tests pass their own [game], with shorter timers.
 */
fun Application.configureSockets(game: GameServer = GameServer(scope = this, log = log)) {
    install(WebSockets) {
        pingPeriod = 15.seconds   // the server pings each phone every 15 s
        timeout = 15.seconds      // no reply within 15 s: close the connection
        maxFrameSize = 64 * 1024L // 64 KB: a stroke part is at most MAX_POINTS_PER_PART points, a few KB
    }

    routing {
        webSocket("/ws") {
            val who = call.request.origin.remoteAddress
            log.info("WebSocket opened from $who")

            // Everything for this phone goes through one queue, written by one coroutine, so
            // messages keep their order and the game never waits on a slow connection.
            val outbox = Channel<String>(OUTBOX_SIZE)
            val writer = launch { for (text in outbox) send(Frame.Text(text)) }
            fun queue(message: ServerMessage) {
                if (outbox.trySend(encodeServer(message)).isFailure) {
                    log.warn("Dropped a message for $who: their queue is full or closed")
                }
            }
            val connection = game.connect { message -> queue(message) }

            try {
                for (frame in incoming) {
                    if (frame !is Frame.Text) continue // our messages are always text (JSON)
                    val text = frame.readText()
                    val message = try {
                        decodeClient(text)
                    } catch (e: SerializationException) {
                        // Unknown type or broken JSON: say so, and keep the connection open.
                        log.warn("Couldn't read a message from $who: ${text.take(200)}")
                        queue(ServerMessage.ErrorMessage(ErrorCode.BAD_MESSAGE, "Couldn't read that message."))
                        continue
                    }
                    connection.handle(message)
                }
            } finally {
                connection.disconnected()
                outbox.close()
                writer.cancel()
                log.info("WebSocket closed from $who")
            }
        }
    }
}
