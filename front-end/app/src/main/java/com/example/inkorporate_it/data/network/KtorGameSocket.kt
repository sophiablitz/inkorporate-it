package com.example.inkorporate_it.data.network

import android.util.Log
import com.example.inkorporate_it.BuildConfig
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.websocket.DefaultClientWebSocketSession
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import it.inkorporate.protocol.ClientMessage
import it.inkorporate.protocol.ServerMessage
import it.inkorporate.protocol.decodeServer
import it.inkorporate.protocol.encodeClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.SerializationException
import java.util.concurrent.TimeUnit

/**
 * The real [GameSocket]: a Ktor WebSocket to the server's /ws route.
 *
 * It's the only part of the app that knows messages travel as JSON. It turns each
 * message into JSON with shared/'s helpers before sending, and each JSON text from
 * the server back into a message, so the server and the app use one codec.
 *
 * The connection is a loop that keeps listening until the call ends. That loop runs
 * in this class's own [scope], not in a screen's, so it stays open while screens come
 * and go. InkorporateApp keeps the one instance for as long as the app runs.
 */
class KtorGameSocket(
    // Render, or your own computer with server.local=true in local.properties (see app/build.gradle.kts).
    private val url: String = BuildConfig.SERVER_URL,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) : GameSocket {

    private val client = HttpClient(OkHttp) {
        engine {
            // Ping the server every PING_SECONDS. Without it, a dead connection (Wi-Fi gone,
            // switching networks) looks open for a long time, and what the app sends in the
            // meantime is lost. With it, no answer by the next ping ends the connection,
            // so GameClient can reconnect and rejoin the room (rejoin_room).
            config { pingInterval(PING_SECONDS, TimeUnit.SECONDS) }
        }
        install(WebSockets)
    }

    /** The open socket, or null while disconnected. */
    @Volatile
    private var session: DefaultClientWebSocketSession? = null
    private var connectionJob: Job? = null

    private val _status = MutableStateFlow(ConnectionStatus.Disconnected)
    override val status: StateFlow<ConnectionStatus> = _status.asStateFlow()

    private val _incoming = MutableSharedFlow<ServerMessage>(extraBufferCapacity = 64)
    override val incoming: SharedFlow<ServerMessage> = _incoming.asSharedFlow()

    private val _unreadable = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    override val unreadable: SharedFlow<Unit> = _unreadable.asSharedFlow()

    /** So a message that keeps failing (like time_left, every second) is only reported once per connection. */
    private var reportedUnreadable = false

    @Synchronized
    override fun connect() {
        if (connectionJob?.isActive == true) return // already open or opening
        // Connecting from the moment connect() returns, not from when run() starts. So once
        // status leaves Connecting, this try is over (Connected, or Disconnected: it failed),
        // and a caller can wait for that rather than for a timeout (GameClient's rejoin).
        _status.value = ConnectionStatus.Connecting
        connectionJob = scope.launch { run() }
    }

    /** Connects, then passes on everything the server sends until the connection ends. */
    private suspend fun run() {
        reportedUnreadable = false
        try {
            client.webSocket(url) {
                session = this
                _status.value = ConnectionStatus.Connected
                Log.d(TAG, "Connected to $url")
                try {
                    for (frame in incoming) {
                        if (frame is Frame.Text) receive(frame.readText())
                    }
                } finally {
                    session = null
                    Log.d(TAG, "Disconnected from $url")
                }
            }
        } catch (e: CancellationException) {
            throw e // the app is closing the connection on purpose, not an error
        } catch (e: Exception) {
            Log.w(TAG, "Couldn't connect to $url", e)
        } finally {
            _status.value = ConnectionStatus.Disconnected
        }
    }

    /**
     * Decodes one text from the server and passes it on. If it's broken, or a type this
     * app doesn't know, logs it, reports it on [unreadable], and keeps listening.
     */
    private suspend fun receive(text: String) {
        try {
            _incoming.emit(decodeServer(text))
        } catch (e: SerializationException) {
            Log.e(TAG, "Couldn't read a message from the server: ${text.take(200)}", e)
            if (!reportedUnreadable) {
                reportedUnreadable = true
                _unreadable.emit(Unit)
            }
        }
    }

    override suspend fun send(message: ClientMessage): Boolean {
        val current = session ?: return false
        return try {
            current.send(Frame.Text(encodeClient(message)))
            true
        } catch (e: Exception) {
            // The connection closed between the check above and the send. That's a failed
            // send (false), not a crash, unless it's the caller that was cancelled.
            if (e is CancellationException && !currentCoroutineContext().isActive) throw e
            Log.w(TAG, "Couldn't send ${message::class.simpleName}: the connection closed", e)
            false
        }
    }

    override fun close() {
        connectionJob?.cancel()
    }

    private companion object {
        const val TAG = "KtorGameSocket"
        const val PING_SECONDS = 10L
    }
}
