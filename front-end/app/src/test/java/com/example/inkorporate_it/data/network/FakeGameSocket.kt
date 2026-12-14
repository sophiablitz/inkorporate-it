package com.example.inkorporate_it.data.network

import it.inkorporate.protocol.ClientMessage
import it.inkorporate.protocol.ServerMessage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * A [GameSocket] for tests: no network and no JSON. Everything above it (GameClient
 * and the ViewModels) is the real code.
 *
 * The test plays the server: [serverSends] pretends a message arrived, and [sent]
 * lists every message the app sent.
 */
class FakeGameSocket : GameSocket {

    override val status = MutableStateFlow(ConnectionStatus.Disconnected)

    private val fromServer = MutableSharedFlow<ServerMessage>(extraBufferCapacity = 16)
    override val incoming: Flow<ServerMessage> = fromServer

    /** A test emits here to pretend the server sent something unreadable. */
    override val unreadable = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /** Every message the app sent, in order. */
    val sent = mutableListOf<ClientMessage>()

    var connectCalls = 0
        private set

    /** How many of the next connect() calls fail at once, like with no network. */
    var connectsToFail = 0

    override fun connect() {
        connectCalls++
        status.value = ConnectionStatus.Connecting
        if (connectsToFail > 0) {
            connectsToFail--
            status.value = ConnectionStatus.Disconnected
        } else {
            status.value = ConnectionStatus.Connected
        }
    }

    override suspend fun send(message: ClientMessage): Boolean {
        if (status.value != ConnectionStatus.Connected) return false
        sent += message
        return true
    }

    override fun close() {
        status.value = ConnectionStatus.Disconnected
    }

    /** Pretends the server sent [message]. */
    suspend fun serverSends(message: ServerMessage) = fromServer.emit(message)
}
