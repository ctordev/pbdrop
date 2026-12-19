package org.pbdrop.android.server

import fi.iki.elonen.NanoHTTPD

/** Owns the HTTP server instance; Android concerns live in the service. */
class BookServer {

    private var server: NanoHTTPD? = null

    val isRunning: Boolean
        get() = server != null

    /**
     * Binds to [port] using a router created by [routerFactory].
     * Propagates IOException if the port cannot be bound.
     */
    fun start(port: Int, routerFactory: (Int) -> NanoHTTPD) {
        stop()
        val router = routerFactory(port)
        router.start()
        server = router
    }

    fun stop() {
        val current = server ?: return
        server = null
        runCatching { current.stop() }
    }
}