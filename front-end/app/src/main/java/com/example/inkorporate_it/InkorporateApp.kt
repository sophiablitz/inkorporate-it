package com.example.inkorporate_it

import android.app.Application
import com.example.inkorporate_it.data.network.GameSocket
import com.example.inkorporate_it.data.network.KtorGameSocket
import com.example.inkorporate_it.data.network.StubServerSocket

/**
 * The app itself. Android creates exactly one of these when the app starts, before
 * any screen, and keeps it until the app's process ends. Registered in
 * AndroidManifest.xml with android:name=".InkorporateApp".
 *
 * It holds the long-lived pieces the whole app shares. Rotation and screen changes
 * recreate MainActivity but never this, so the connection survives them.
 * GameClient (the game's menu) isn't here: it holds one game's state, so each
 * GameViewModel should make its own from this socket.
 */
class InkorporateApp : Application() {

    /** The one connection to the server. Created the first time something asks for it. */
    val socket: GameSocket by lazy {
        if (USE_STUB_SERVER) StubServerSocket() else KtorGameSocket()
    }

    companion object {
        /**
         * false: connect to the real server, which can play whole games since #249. It's
         * the one on Render, or your own computer's with server.local=true (see README.md).
         * true: play alone against StubServerSocket's bots, a pretend server inside the app,
         * for building screens. From Sophia's stub-server-socket branch.
         *
         * Use true only on your own computer, and don't commit it: everyone's app would
         * stop connecting to the real server.
         */
        const val USE_STUB_SERVER = false
    }
}
