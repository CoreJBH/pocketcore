package com.corejbh.pocketcore.esplora

import android.util.Log
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.IOException
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.net.SocketTimeoutException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * The loopback Esplora server: HTTP/1.1 over TCP, `127.0.0.1` only.
 *
 * Esplora is the HTTP dialect of the same idea as Electrum: a wallet asks a
 * server it does not have to trust about the chain, and checks the answer
 * against block headers and Merkle proofs it validates itself. `ldk-node` and
 * wallets that speak Esplora therefore expect a different wire than an Electrum
 * client - URLs and JSON, not lines of JSON-RPC - and this class is that wire.
 *
 * It listens on loopback only, at `127.0.0.1:3000` and the ten ports above it
 * (3000 is the port `esplora-electrs` uses, and a wallet that has been pointed
 * at an Esplora server before will look for it). The port that was actually
 * opened is reported to the screen, because a wallet has to be told the number
 * that was bound rather than the one that was preferred.
 *
 * Every connection is served on its own thread and every request on it is
 * answered before the next is read, which is what a wallet's poller expects;
 * connections are kept open between requests (`Connection: keep-alive`) until the
 * client closes them or idles past [IDLE_TIMEOUT_MS]. [stop] closes the listening
 * socket and every client socket, so the port is free for the next start - the
 * same rule the Electrum listener follows.
 *
 * **What a stranger cannot do with the port** (versionCode 29). Loopback only,
 * and [start] refuses any other address itself instead of trusting its caller.
 * Past [MAX_CONNECTIONS] open sockets the accept is closed immediately, so the
 * thread each connection owns is bounded by a constant; the idle timeout keeps a
 * silent socket from holding its thread, and the request caps in
 * [EsploraHttp] keep a line or a body from growing without a limit.
 *
 * A **web page** is the one client loopback does not keep out, so the port also
 * answers only to its own names (versionCode 30): a request has to carry a `Host`
 * of `127.0.0.1`, `localhost` or `[::1]`, and a request that carries an `Origin`
 * has to carry a loopback one. A page whose domain was rebound to 127.0.0.1
 * therefore gets a 403 instead of the user's balances, and a cross-origin
 * `POST /tx` gets one instead of a broadcast. The rule is [EsploraAccess].
 */
class EsploraServer(
    private val router: EsploraRouter,
    private val onConnections: (Int) -> Unit = {}
) {

    private val running = AtomicBoolean(false)

    @Volatile private var serverSocket: ServerSocket? = null

    /** Accepts only while the server runs; kept to interrupt a blocked accept. */
    @Volatile private var acceptThread: Thread? = null

    private val connections = CopyOnWriteArrayList<Connection>()

    private val served = AtomicLong(0)

    /** The port this server listens on, or 0 before [start]. */
    @Volatile var port: Int = 0
        private set

    /** Requests answered since this server was constructed, for the screen. */
    val requestCount: Long get() = served.get()

    val connectionCount: Int get() = connections.size

    /**
     * Binds [host]:[preferredPort], falling back to the next free port in
     * [attempts] steps.
     *
     * Returns the bound port, or throws when no port in the window is free. A
     * start that finds the preferred port taken is not a failure: another app may
     * hold 3000, and the wallet is simply pointed at the port that was opened.
     */
    @Throws(IOException::class)
    fun start(host: String = LOOPBACK, preferredPort: Int = DEFAULT_PORT, attempts: Int = PORT_ATTEMPTS): Int {
        if (running.get()) return port
        // The wallet API is a loopback service. A bind on 0.0.0.0 would publish
        // every balance the index holds to the network the phone is on, so the
        // address is checked here rather than left to the caller's argument.
        val address = InetAddress.getByName(host)
        if (!address.isLoopbackAddress) {
            throw IOException("The Esplora server only binds a loopback address, not $host.")
        }
        var lastError: IOException? = null
        var chosen = 0
        for (offset in 0 until attempts) {
            val candidate = preferredPort + offset
            val socket = ServerSocket()
            try {
                socket.reuseAddress = true
                socket.bind(InetSocketAddress(address, candidate))
                serverSocket = socket
                chosen = candidate
                break
            } catch (error: IOException) {
                lastError = error
                runCatching { socket.close() }
            }
        }
        if (chosen == 0) {
            throw lastError ?: IOException("No free port was found from $preferredPort upward.")
        }
        port = chosen
        running.set(true)
        val thread = Thread({ acceptLoop() }, "pocketcore-esplora")
        acceptThread = thread
        thread.isDaemon = true
        thread.start()
        Log.i(TAG, "Esplora server listening on $host:$chosen")
        return chosen
    }

    /**
     * Closes the listener and every connection.
     *
     * The listening socket has to be closed, not merely stopped from accepting:
     * an unclosed `ServerSocket` keeps the port, and a client socket that is only
     * ignored keeps its file descriptor until the peer gives up.
     */
    fun stop() {
        if (!running.getAndSet(false)) {
            runCatching { serverSocket?.close() }
            serverSocket = null
            return
        }
        runCatching { serverSocket?.close() }
        serverSocket = null
        for (connection in connections) connection.close()
        connections.clear()
        acceptThread?.interrupt()
        acceptThread = null
        port = 0
        publishConnectionCount()
        Log.i(TAG, "Esplora server stopped")
    }

    private fun acceptLoop() {
        while (running.get()) {
            val socket = try {
                serverSocket?.accept() ?: break
            } catch (error: IOException) {
                // A closed server socket is how stop() ends this loop.
                if (running.get()) Log.w(TAG, "Esplora accept failed: ${error.message}")
                break
            }
            // A connection past the ceiling is closed instead of served: the
            // thread it would own is the resource being protected.
            if (!connectionsAllowed(connections.size)) {
                Log.w(TAG, "Esplora connection refused: $MAX_CONNECTIONS already open")
                runCatching { socket.close() }
                continue
            }
            val connection = Connection(socket)
            connections.add(connection)
            publishConnectionCount()
            connection.start()
        }
    }

    private fun publishConnectionCount() {
        runCatching { onConnections(connections.size) }
    }

    private fun remove(connection: Connection) {
        connections.remove(connection)
        publishConnectionCount()
    }

    /**
     * One client's socket.
     *
     * The request is dispatched on a coroutine because most answers wait on the
     * node's RPC, and it is awaited before the next request is read: HTTP/1.1
     * allows pipelining, but answering two requests out of order on one socket
     * would be worse than answering them one after another for the handful of
     * milliseconds this server needs.
     */
    private inner class Connection(private val socket: Socket) {

        private val closed = AtomicBoolean(false)

        fun start() {
            val thread = Thread({ readLoop() }, "pocketcore-esplora-client")
            thread.isDaemon = true
            thread.start()
        }

        private fun readLoop() {
            try {
                socket.soTimeout = IDLE_TIMEOUT_MS
                runCatching { socket.tcpNoDelay = true }
                val input = BufferedInputStream(socket.getInputStream(), 8 * 1024)
                val output = BufferedOutputStream(socket.getOutputStream(), 8 * 1024)
                while (!closed.get() && running.get()) {
                    val request = try {
                        EsploraHttp.read(input) ?: break
                    } catch (failure: EsploraFailure) {
                        // The framing is unknown after a malformed request, so the
                        // answer is written and the connection ends there.
                        write(output, null, EsploraResponse.text(failure.status, failure.message.orEmpty()), close = true)
                        break
                    }
                    served.incrementAndGet()
                    val response = kotlinx.coroutines.runBlocking { dispatch(request) }
                    val keepOpen = !request.wantsClose && !response.close
                    write(output, request, response, close = !keepOpen)
                    if (!keepOpen) break
                }
            } catch (error: SocketTimeoutException) {
                // An idle keep-alive connection ends here; a wallet will open a
                // new one when it next asks.
            } catch (error: SocketException) {
                // The peer or stop() closed the socket; nothing to report.
            } catch (error: IOException) {
                if (!closed.get()) Log.w(TAG, "Esplora client read failed: ${error.message}")
            } finally {
                close()
                remove(this)
            }
        }

        private suspend fun dispatch(request: EsploraRequest): EsploraResponse {
            return try {
                router.handle(request)
            } catch (failure: EsploraFailure) {
                EsploraResponse.text(failure.status, failure.message.orEmpty())
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (error: Exception) {
                Log.w(TAG, "Esplora request ${request.method} ${request.path} failed: ${error.message}")
                EsploraResponse.serverError("The request failed: ${error.message ?: "unknown error"}")
            }
        }

        private fun write(output: OutputStream, request: EsploraRequest?, response: EsploraResponse, close: Boolean) {
            if (closed.get()) return
            try {
                val head = StringBuilder(256)
                head.append("HTTP/1.1 ").append(response.status).append(' ')
                    .append(EsploraHttp.phrase(response.status)).append("\r\n")
                head.append("Content-Type: ").append(response.contentType).append("\r\n")
                head.append("Content-Length: ").append(response.body.size).append("\r\n")
                head.append("Connection: ").append(if (close) "close" else "keep-alive").append("\r\n")
                // Chain data changes every few seconds; a cached answer is a wrong
                // answer, and a wallet's own poll is cheap on loopback.
                head.append("Cache-Control: no-store\r\n")
                for ((name, value) in response.extraHeaders) {
                    head.append(name).append(": ").append(value).append("\r\n")
                }
                head.append("\r\n")
                synchronized(this) {
                    output.write(head.toString().toByteArray(Charsets.UTF_8))
                    if (request?.method != "HEAD") output.write(response.body)
                    output.flush()
                }
            } catch (error: IOException) {
                close()
            }
        }

        fun close() {
            if (!closed.getAndSet(true)) {
                runCatching { socket.close() }
            }
        }
    }

    companion object {
        private const val TAG = "PocketCore"

        /** Where a wallet running on the same phone connects. */
        const val LOOPBACK = "127.0.0.1"

        /** The port esplora and electrs use for their HTTP API. */
        const val DEFAULT_PORT = 3000

        /** How many ports above the default are tried before a start fails. */
        const val PORT_ATTEMPTS = 11

        /**
         * Sockets served at once.
         *
         * Each one owns a thread, so this is the ceiling on this server's
         * threads. An HTTP wallet opens a handful of connections at most; 32
         * leaves room for a burst of reconnects while `stop()` is closing the
         * sockets of a previous session.
         */
        const val MAX_CONNECTIONS = 32

        /** How long a kept-alive connection may sit idle before it is closed. */
        private const val IDLE_TIMEOUT_MS = 30_000
    }
}

/** Whether one more HTTP connection may be served (see [EsploraServer.MAX_CONNECTIONS]). */
internal fun connectionsAllowed(current: Int): Boolean = current < EsploraServer.MAX_CONNECTIONS
