package com.example.inkorporate_it.data.network

import it.inkorporate.protocol.ErrorCode

/** Something that went wrong. GameViewModel picks the text to show for each one. */
sealed interface GameError {

    /**
     * The server couldn't do what this phone asked. [message] is the server's own text,
     * for logs and for codes this app doesn't know.
     */
    data class FromServer(val code: ErrorCode, val message: String) : GameError

    /** A message couldn't be sent, because there's no connection. */
    data object NotConnected : GameError

    /**
     * The server sent a message this app can't read. The app may be out of date, or the
     * server may have a bug. The app can't tell which yet, because that needs a version
     * check when it connects.
     */
    data object UnreadableMessage : GameError
}
