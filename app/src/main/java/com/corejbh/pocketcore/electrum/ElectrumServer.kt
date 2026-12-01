package com.corejbh.pocketcore.electrum

import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.IOException
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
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
        var lastError: IOException? = null
        var chosen = 0
        for (offset in 0 until attempts) {
            val candidate = preferredPort + offset
            val socket = ServerSocket()
            try {
                socket.reuseAddress = true
                socket.bind(InetSocketAddress(InetAddress.getByName(host), candidate))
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

        @Volatile private var headersSubscribed = false
        @Volatile private var lastHeaderHeight: Long = -1L

        fun start() {
            socket.soTimeout = 0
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
                    val line = reader.readLine() ?: break
                    if (line.isBlank()) continue
                    handleLine(line)
                }
            } catch (error: SocketException) {
                // The peer or stop() closed the socket; nothing to report.
            } catch (error: IOException) {
                if (!closed.get()) Log.w(TAG, "Electrum client read failed: ${error.message}")
            } finally {
                close()
                remove(this)
            }
        }

        private fun handleLine(line: String) {
            val request = try {
                JSONObject(line)
            } catch (error: Exception) {
                write(errorResponse(JSONObject.NULL, ElectrumError.INVALID_REQUEST, "the request is not JSON"))
                return
            }
            // A JSON-RPC batch would arrive as an array; Electrum clients send
            // one request per line, so an object without a method is the only
            // malformed case worth reporting.
            if (request.has("method")) {
                dispatch(request)
            } else {
                write(errorResponse(JSONObject.NULL, ElectrumError.INVALID_REQUEST, "no method in the request"))
            }
        }

        private fun dispatch(request: JSONObject) {
            val id: Any = if (request.has("id")) request.opt("id") ?: JSONObject.NULL else JSONObject.NULL
            val method = request.optString("method", "")
            val params = request.optJSONArray("params") ?: JSONArray()
            scope.launch {
                try {
                    val scripthash = protocol.subscribedScripthash(method, params)
                    if (protocol.subscribesHeaders(method)) {
                        val tip = protocol.handle(method, params)
                        headersSubscribed = true
                        lastHeaderHeight = (tip as? JSONObject)?.optLong("height") ?: lastHeaderHeight
                        write(resultResponse(id, tip))
                        return@launch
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
                if (tip.height == lastHeaderHeight) return@launch
                lastHeaderHeight = tip.height
                write(
                    notification(
                        "blockchain.headers.subscribe",
                        JSONObject().put("height", tip.height).put("hex", tip.hex)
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
    }
}
