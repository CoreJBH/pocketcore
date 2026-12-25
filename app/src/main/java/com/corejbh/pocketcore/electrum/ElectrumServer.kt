package com.corejbh.pocketcore.electrum

import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.IOException
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.io.Reader
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.net.SocketTimeoutException
import java.util.Collections
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The loopback Electrum server: newline-delimited JSON-RPC over TCP.
 *
 * It listens on 127.0.0.1 only - the port is the wallet app's way of reaching
 * this phone, not of reaching this phone from the network - and speaks the wire
 * format Electrum wallets use: one JSON object per line in each direction, a
 * request carrying `id`, `method` and `params`, and a response carrying the same
 * `id`. Anything that is not a line ending in `\n` is not a message, and a line
 * that is not JSON is answered with a parse error and does not close the
 * connection: a client that sends one bad frame keeps its socket.
 *
 * Every connection is handled on its own thread, so a wallet that opens a
 * subscription and stops reading cannot block another wallet, and every request
 * is answered on a coroutine because most of them wait on the node's RPC.
 *
 * **What a stranger cannot do with the port** (versionCode 29). Loopback only,
 * and the check is made on the address [start] is given rather than trusted to
 * the caller ([start] refuses anything that is not a loopback address). At most
 * [MAX_CONNECTIONS] sockets are served at once: past that the accept is closed
 * immediately, so the thread-per-connection design has a ceiling instead of one
 * thread per opened socket. A connection that sends nothing for
 * [IDLE_TIMEOUT_MS] is closed ([Socket.soTimeout]), a line longer than
 * [MAX_LINE_CHARS] is answered with an error and the connection is closed, one
 * connection may hold at most [MAX_SUBSCRIPTIONS] scripthash subscriptions, and
 * at most [MAX_IN_FLIGHT] requests are answered at the same time across the
 * server - each of them waits on the node, and an unbounded launch per request
 * was a way to queue thousands of RPCs behind a 200-byte line.
 *
 * The queue itself is bounded too (versionCode 30): one connection may have at
 * most [MAX_QUEUED_PER_CONNECTION] requests waiting for an answer, and a line
 * past that is answered with an error instead of a coroutine. The in-flight cap
 * alone was not enough - a client that writes faster than the node answers put
 * one suspended coroutine per line between its socket and that cap.
 *
 * **Lifecycle.** [start] binds and returns the port that was actually opened;
 * [stop] closes the listening socket and every client socket, which is what ends
 * the accept loop and releases the port. Nothing here outlives the object: when
 * the node stops, the controller calls [stop] and the port is free again for the
 * next start - or for this one, if the preferred port had to be left alone.
 */
class ElectrumServer(
    private val protocol: ElectrumProtocol,
    private val onConnections: (Int) -> Unit = {}
) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val running = AtomicBoolean(false)

    @Volatile private var serverSocket: ServerSocket? = null

    /** Accepts only while the server runs; kept to interrupt a blocked accept. */
    @Volatile private var acceptThread: Thread? = null

    private val connections = CopyOnWriteArrayList<Connection>()

    /**
     * Caps the requests being answered at once across every connection.
     *
     * Each answer may be one RPC to the daemon, and the daemon is on the same
     * phone: a wallet (or anything that can reach the port) that pipelines a
     * thousand requests used to launch a thousand coroutines that all queue on the
     * node's RPC listener. Past this many, a request waits for a permit instead.
     */
    private val dispatchPermits = Semaphore(MAX_IN_FLIGHT)

    /** The port this server listens on, or 0 before [start]. */
    @Volatile var port: Int = 0
        private set

    /**
     * Binds [host]:[preferredPort], falling back to the next free port in
     * [portWindow] when it is taken.
     *
     * The Electrum port for a plain TCP connection is 50001 and every wallet
     * looks for that number first, so it is tried first - but another Electrum
     * server (a desktop one, another wallet's) may hold it on the same phone.
     * The fallback is reported to the screen rather than silently used, because
     * the wallet has to be pointed at the number that was actually opened.
     *
     * Returns the bound port, or throws when no port in the window is free.
     */
    @Throws(IOException::class)
    fun start(host: String = LOOPBACK, preferredPort: Int = DEFAULT_PORT, attempts: Int = PORT_ATTEMPTS): Int {
        if (running.get()) return port
        // The wallet server is a loopback service, and that is a property of
        // this function rather than of its caller: an address of 0.0.0.0 (or a
        // LAN address) would serve the wallet's balances and the node's mempool
        // to the whole network the phone is on.
        val address = InetAddress.getByName(host)
        if (!address.isLoopbackAddress) {
            throw IOException("The Electrum server only binds a loopback address, not $host.")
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
        val thread = Thread({ acceptLoop() }, "pocketcore-electrum")
        acceptThread = thread
        thread.isDaemon = true
        thread.start()
        Log.i(TAG, "Electrum server listening on $host:$chosen")
        return chosen
    }

    /**
     * Closes the listener and every connection.
     *
     * Both closes are what makes [start] able to bind the same port again: a
     * `ServerSocket` that is only stopped from accepting keeps the port until it
     * is closed, and a client socket that is only ignored keeps its file
     * descriptor until the peer goes away.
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
        Log.i(TAG, "Electrum server stopped")
    }

    val connectionCount: Int get() = connections.size

    /**
     * Sends a new status to every connection subscribed to one of [scripthashes].
     *
     * The status is recomputed per connection because subscriptions differ; a
     * script whose status has not changed since that connection was told is not
     * re-sent, which is what keeps a wallet from re-fetching its whole history
     * every ten seconds.
     */
    fun notifyScripthashes(scripthashes: Set<String>) {
        if (scripthashes.isEmpty()) return
        for (connection in connections) {
            connection.notifyScripthashes(scripthashes)
        }
    }

    /** Tells every subscribed connection that the header tip moved. */
    fun notifyHeaders() {
        for (connection in connections) connection.notifyHeaders()
    }

    private fun acceptLoop() {
        while (running.get()) {
            val socket = try {
                serverSocket?.accept() ?: break
            } catch (error: IOException) {
                // A closed server socket is how stop() ends this loop.
                if (running.get()) Log.w(TAG, "Electrum accept failed: ${error.message}")
                break
            }
            // Past the ceiling the socket is closed instead of served: a wallet
            // that cannot connect is told so at once, and the app keeps its
            // threads for the wallets that are already here.
            if (!connectionsAllowed(connections.size)) {
                Log.w(TAG, "Electrum connection refused: $MAX_CONNECTIONS already open")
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
     * One wallet's socket.
     *
     * Reads lines on its own thread and answers each on the shared IO dispatcher.
     * Writes are serialized by [writeLock] because notifications are sent from
     * the tracker's thread while a response may be written from a coroutine: two
     * writers interleaving bytes on one socket would produce a line neither side
     * can parse.
     */
    private inner class Connection(private val socket: Socket) {

        private val writeLock = Any()
        private val closed = AtomicBoolean(false)
        private var readerThread: Thread? = null
        private val writer: BufferedWriter by lazy {
            BufferedWriter(OutputStreamWriter(socket.getOutputStream(), Charsets.UTF_8))
        }

        /** scripthash -> the last status this connection was told. */
        private val subscriptions = Collections.synchronizedMap(HashMap<String, String>())

        /**
         * How many of this connection's requests may be waiting for an answer.
         *
         * One slot is taken per line read and given back when that line has been
         * answered, so this is the ceiling on coroutines the connection can
         * create: without it a client that writes faster than the node answers
         * queued a coroutine per line, and the socket, not the node, decided how
         * much memory the app used.
         */
        private val queued = Semaphore(MAX_QUEUED_PER_CONNECTION)

        @Volatile private var headersSubscribed = false
        @Volatile private var lastHeaderHeight: Long = -1L

        /**
         * The header hex this connection was last told about.
         *
         * The height alone is not enough: a reorganisation at the same height
         * replaces the header without moving the tip, and a wallet that is never
         * told has a stale header for a block the index has already rolled back
         * (versionCode 29).
         */
        @Volatile private var lastHeaderHex: String = ""

        fun start() {
            // A connection that sends nothing is closed by the read timeout; a
            // wallet keeps its socket alive with requests (server.ping at least)
            // or simply reconnects, which the protocol allows at any time.
            socket.soTimeout = IDLE_TIMEOUT_MS
            runCatching { socket.tcpNoDelay = true }
            val thread = Thread({ readLoop() }, "pocketcore-electrum-client")
            readerThread = thread
            thread.isDaemon = true
            thread.start()
        }

        private fun readLoop() {
            try {
                val reader = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.UTF_8))
                while (!closed.get()) {
                    val line = try {
                        readLineBounded(reader) ?: break
                    } catch (tooLong: LineTooLong) {
                        // The framing is lost - there is no telling where this
                        // line ends - so the answer is sent and the connection
                        // ends with it.
                        write(errorResponse(JSONObject.NULL, ElectrumError.INVALID_REQUEST, "the request line is too long"))
                        break
                    }
                    if (line.isBlank()) continue
                    if (!handleLine(line)) break
                }
            } catch (error: SocketTimeoutException) {
                // An idle connection, closed by the read timeout above.
            } catch (error: SocketException) {
                // The peer or stop() closed the socket; nothing to report.
            } catch (error: IOException) {
                if (!closed.get()) Log.w(TAG, "Electrum client read failed: ${error.message}")
            } finally {
                close()
                remove(this)
            }
        }

        /**
         * One line, read no further than [MAX_LINE_CHARS].
         *
         * `BufferedReader.readLine()` has no ceiling: a socket that never sends a
         * newline made the app grow a string until the heap ran out. A line at the
         * cap is refused ([LineTooLong]) and the caller closes the connection.
         */
        private fun readLineBounded(reader: Reader): String? {
            val builder = StringBuilder(128)
            while (true) {
                val next = reader.read()
                if (next < 0) return if (builder.isEmpty()) null else builder.toString()
                if (next == '\n'.code) {
                    if (builder.isNotEmpty() && builder[builder.length - 1] == '\r') {
                        builder.setLength(builder.length - 1)
                    }
                    return builder.toString()
                }
                if (builder.length >= MAX_LINE_CHARS) throw LineTooLong()
                builder.append(next.toChar())
            }
        }

        /**
         * Answers one line. False when the connection has to end with it.
         *
         * A line that is not JSON ends it, because the peer is not an Electrum
         * client. The one that matters is a web page: a browser lets any page POST
         * to 127.0.0.1, and its request starts with HTTP lines and goes on with a
         * body the page chose. Reading on would run that body as Electrum requests,
         * a broadcast included. The Esplora server refuses the same page by its
         * `Origin`; there is no such header here, only the first line.
         */
        private fun handleLine(line: String): Boolean {
            val request = try {
                JSONObject(line)
            } catch (error: Exception) {
                write(errorResponse(JSONObject.NULL, ElectrumError.INVALID_REQUEST, "the request is not JSON"))
                return false
            }
            // A JSON-RPC batch would arrive as an array; Electrum clients send
            // one request per line, so an object without a method is the only
            // malformed case worth reporting.
            if (request.has("method")) {
                dispatch(request)
            } else {
                write(errorResponse(JSONObject.NULL, ElectrumError.INVALID_REQUEST, "no method in the request"))
            }
            return true
        }

        private fun dispatch(request: JSONObject) {
            val id: Any = if (request.has("id")) request.opt("id") ?: JSONObject.NULL else JSONObject.NULL
            val method = request.optString("method", "")
            val params = request.optJSONArray("params") ?: JSONArray()
            // A pipelined line takes a slot on this connection before a coroutine
            // is launched for it. Past the cap the request is answered at once
            // and no coroutine is left waiting: an Electrum client that streams
            // lines faster than this phone can answer them used to grow one
            // suspended coroutine per line, all of them waiting for
            // [dispatchPermits] while the socket fed them (versionCode 30).
            if (!queued.tryAcquire()) {
                write(
                    errorResponse(
                        id,
                        ElectrumError.SERVER,
                        "this connection already has $MAX_QUEUED_PER_CONNECTION requests waiting; " +
                            "send the next one after this one is answered"
                    )
                )
                return
            }
            scope.launch {
                try {
                    dispatchPermits.withPermit {
                        answer(id, method, params)
                    }
                } finally {
                    // Released whether the answer was written, failed or was
                    // cancelled with the connection: the slot is the coroutine.
                    queued.release()
                }
            }
        }

        /** Answers one request, with a permit from [dispatchPermits] held. */
        private suspend fun answer(id: Any, method: String, params: JSONArray) {
            try {
                val scripthash = protocol.subscribedScripthash(method, params)
                if (scripthash != null && !subscriptions.containsKey(scripthash) &&
                    !subscriptionsAllowed(subscriptions.size)
                ) {
                    write(
                        errorResponse(
                            id,
                            ElectrumError.SERVER,
                            "this connection already holds $MAX_SUBSCRIPTIONS subscriptions"
                        )
                    )
                    return
                }
                if (protocol.subscribesHeaders(method)) {
                    val tip = protocol.handle(method, params)
                    headersSubscribed = true
                    lastHeaderHeight = (tip as? JSONObject)?.optLong("height") ?: lastHeaderHeight
                    lastHeaderHex = (tip as? JSONObject)?.optString("hex") ?: lastHeaderHex
                    write(resultResponse(id, tip))
                    return
                }
                val result = protocol.handle(method, params)
                if (scripthash != null) {
                    // The subscribe call's result *is* the current status; it
                    // is remembered so the next notification only fires when
                    // the status really changed.
                    val text = if (result == JSONObject.NULL) null else result as? String
                    subscriptions[scripthash] = text ?: ""
                }
                // An unsubscribe ends this connection's interest in the
                // script. The protocol answers `true`; dropping the entry is
                // what makes it true - the notification loop compares against
                // the subscriptions it holds.
                protocol.unsubscribedScripthash(method, params)?.let { dropped ->
                    subscriptions.remove(dropped)
                }
                write(resultResponse(id, result))
            } catch (error: ElectrumError) {
                write(errorResponse(id, error.code, error.message.orEmpty()))
            } catch (error: Exception) {
                Log.w(TAG, "Electrum request $method failed: ${error.message}")
                write(errorResponse(id, ElectrumError.INTERNAL, error.message ?: "internal error"))
            }
        }

        fun notifyScripthashes(candidates: Set<String>) {
            if (subscriptions.isEmpty()) return
            val subscribed = synchronized(subscriptions) { subscriptions.keys.toList() }
            val touched = subscribed.filter { candidates.contains(it) }
            if (touched.isEmpty()) return
            scope.launch {
                for (scripthash in touched) {
                    val status = try {
                        protocol.statusOf(scripthash)
                    } catch (error: Exception) {
                        continue
                    }
                    val text = status ?: ""
                    val previous = subscriptions[scripthash]
                    if (previous == text) continue
                    subscriptions[scripthash] = text
                    write(
                        notification(
                            "blockchain.scripthash.subscribe",
                            JSONArray().put(scripthash).put(status ?: JSONObject.NULL)
                        )
                    )
                }
            }
        }

        fun notifyHeaders() {
            if (!headersSubscribed) return
            scope.launch {
                val tip = try {
                    protocol.tipNow()
                } catch (error: Exception) {
                    null
                } ?: return@launch
                if (tip.height == lastHeaderHeight && tip.hex == lastHeaderHex) return@launch
                lastHeaderHeight = tip.height
                lastHeaderHex = tip.hex
                // Protocol 1.4 sends the tip object inside `params` as a
                // one-element array. The bare object this used to send is what
                // `blockchain.headers.subscribe` *returns*, not what its
                // notification carries, and a wallet reading `params[0]` saw
                // nothing at all (versionCode 29).
                write(
                    notification(
                        "blockchain.headers.subscribe",
                        JSONArray().put(JSONObject().put("height", tip.height).put("hex", tip.hex))
                    )
                )
            }
        }

        private fun resultResponse(id: Any, result: Any?): JSONObject = JSONObject().apply {
            put("jsonrpc", "2.0")
            put("id", id)
            put("result", result ?: JSONObject.NULL)
        }

        private fun errorResponse(id: Any, code: Int, message: String): JSONObject = JSONObject().apply {
            put("jsonrpc", "2.0")
            put("id", id)
            put("error", JSONObject().put("code", code).put("message", message))
        }

        private fun notification(method: String, params: Any): JSONObject = JSONObject().apply {
            put("jsonrpc", "2.0")
            put("method", method)
            put("params", params)
        }

        private fun write(message: JSONObject) {
            if (closed.get()) return
            synchronized(writeLock) {
                try {
                    writer.write(message.toString())
                    writer.write("\n")
                    writer.flush()
                } catch (error: IOException) {
                    // The wallet went away mid-write: close it, do not log a
                    // stack trace for a phone that lost its socket.
                    close()
                }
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

        /** The standard Electrum port for a plain TCP connection on mainnet. */
        const val DEFAULT_PORT = 50001

        /** How many ports above the default are tried before a start fails. */
        const val PORT_ATTEMPTS = 10

        /**
         * Sockets served at once.
         *
         * Each one owns a reader thread, so this is what bounds the server's
         * threads. One wallet opens one or two connections; 64 leaves room for a
         * wallet that reconnects while its old socket is still closing and still
         * keeps the ceiling where a phone can hold it.
         */
        const val MAX_CONNECTIONS = 64

        /** Requests answered at once across the server; the rest wait a turn. */
        const val MAX_IN_FLIGHT = 16

        /**
         * Requests one connection may have waiting for an answer.
         *
         * A wallet that pipelines its first requests - a header subscription, a
         * handful of scripthash subscriptions, their histories - sends a few
         * dozen lines before it reads anything, so the cap has to be above that.
         * Past it the line is answered with an error instead of being queued,
         * which is the difference between a bounded server and one that a single
         * socket can make allocate without a limit: 64 connections at this cap
         * is 4096 coroutines at worst, each of them waiting on the node rather
         * than on the socket.
         */
        const val MAX_QUEUED_PER_CONNECTION = 64

        /**
         * Longest line this server will read.
         *
         * A broadcast is the one request that is large: a standard transaction is
         * at most 100 kvB, or 200,000 hex characters, and 2 MB leaves an order of
         * magnitude of room. A line past it is refused and the connection ends.
         *
         * The limit is a character count. A request is UTF-8 and a JSON object, so
         * a byte and a character are the same size for what a wallet sends.
         */
        const val MAX_LINE_CHARS = 2 * 1024 * 1024

        /** Scripthash subscriptions one connection may hold. */
        const val MAX_SUBSCRIPTIONS = 256

        /**
         * How long a connection may go without sending anything.
         *
         * Electrum wallets send `server.ping` (or another request) well inside
         * this; a socket that never sends anything is holding a thread for
         * nothing. Ten minutes is long enough that a wallet which treats the
         * connection as a subscription channel is not cut off between blocks.
         */
        const val IDLE_TIMEOUT_MS = 10 * 60 * 1000
    }

    /** A line that reached [MAX_LINE_CHARS] without ending. */
    private class LineTooLong : Exception()
}

/**
 * Whether one more socket may be served.
 *
 * Pulled out of the accept loop so the ceiling is a fact about a number rather
 * than a property of a socket table: a test can ask about 63, 64 and 65 without
 * opening sixty-four sockets.
 */
internal fun connectionsAllowed(current: Int): Boolean = current < ElectrumServer.MAX_CONNECTIONS

/** Whether a connection may add one more scripthash subscription. */
internal fun subscriptionsAllowed(current: Int): Boolean = current < ElectrumServer.MAX_SUBSCRIPTIONS
