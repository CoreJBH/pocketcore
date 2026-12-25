package com.corejbh.pocketcore.electrum

import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket

/**
 * The listening side: framing, subscriptions and the port.
 *
 * A wallet talks to this server over a socket with one JSON object per line, and
 * most of what can go wrong there is invisible to the protocol tests: a response
 * that never ends in a newline hangs the wallet, a notification that is sent as a
 * response with an id is ignored, and a port that is not closed keeps the next
 * start from binding it. The test opens a real loopback connection and reads the
 * bytes the server writes.
 */
class ElectrumServerTest {

    private var server: ElectrumServer? = null
    private var client: Socket? = null
    private var reader: BufferedReader? = null

    private val scripthash = "ab".repeat(32)

    private inner class FakeBackend : ElectrumBackend {
        override val serverVersion = "PocketCore 1.2.0"
        override val protocolVersion = "1.4"
        @Volatile var currentStatus: String? = "status-1"

        override fun banner() = "banner"
        override fun isReady() = true
        override fun pruningHeight(): Long? = null
        override suspend fun genesisHash(): String = "00".repeat(32)
        override suspend fun status(scripthash: String): String? = currentStatus
        override suspend fun history(scripthash: String): List<ElectrumHistoryEntry> = emptyList()
        override suspend fun balance(scripthash: String): ElectrumBalance = ElectrumBalance(0, 0)
        override suspend fun unspent(scripthash: String): List<ElectrumUtxo> = emptyList()
        override suspend fun tip(): ElectrumTip = ElectrumTip(1, "00".repeat(80))
        override suspend fun headerAt(height: Long): String? = "00".repeat(80)
        override suspend fun headers(start: Long, count: Int): ElectrumHeaders = ElectrumHeaders("", 0, 1)
        override suspend fun transactionGet(txid: String, verbose: Boolean): Any = "hex"
        override suspend fun broadcast(hex: String): String = "txid"
        override suspend fun estimateFee(blocks: Int): Double? = null
        override suspend fun relayFee(): Double? = 0.00001
        override suspend fun feeHistogram(): List<List<Double>> = emptyList()
        override suspend fun merkle(txid: String, height: Long): JSONObject? = null
        override fun watches(scripthash: String) = true
    }

    private val backend = FakeBackend()

    @After
    fun tearDown() {
        runCatching { client?.close() }
        server?.stop()
    }

    private fun freePort(): Int = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { it.localPort }

    private fun connect(port: Int) {
        val socket = Socket(InetAddress.getByName("127.0.0.1"), port)
        socket.soTimeout = 5_000
        client = socket
        // One reader per socket, kept for the whole test: a fresh BufferedReader
        // per line takes the bytes of the next answer with it when it is thrown
        // away, which stays invisible until a test reads two answers in a row.
        reader = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.UTF_8))
    }

    private fun send(text: String) {
        val writer = BufferedWriter(OutputStreamWriter(client!!.getOutputStream(), Charsets.UTF_8))
        writer.write(text)
        writer.write("\n")
        writer.flush()
    }

    private fun readLine(): JSONObject {
        val line = reader!!.readLine() ?: error("connection closed")
        return JSONObject(line)
    }

    @Test
    fun `a request is answered on the same line with its id`() {
        val port = freePort()
        server = ElectrumServer(ElectrumProtocol(backend))
        assertEquals(port, server!!.start(preferredPort = port))
        connect(port)

        send("""{"id":7,"method":"server.version","params":["Sparrow 1.8","1.4"]}""")
        val reply = readLine()
        assertEquals(7, reply.getInt("id"))
        assertEquals("2.0", reply.getString("jsonrpc"))
        assertTrue(reply.getJSONArray("result").getString(0).startsWith("PocketCore"))
    }

    @Test
    fun `a request for an unknown method is an error object, not a closed socket`() {
        val port = freePort()
        server = ElectrumServer(ElectrumProtocol(backend))
        server!!.start(preferredPort = port)
        connect(port)

        send("""{"id":1,"method":"nope","params":[]}""")
        assertEquals(ElectrumError.METHOD_NOT_FOUND, readLine().getJSONObject("error").getInt("code"))

        // The connection is still usable.
        send("""{"id":2,"method":"server.ping","params":[]}""")
        val reply = readLine()
        assertEquals(2, reply.getInt("id"))
        assertTrue(reply.isNull("result"))
    }

    @Test
    fun `a line that is not JSON is answered and ends the connection`() {
        val port = freePort()
        server = ElectrumServer(ElectrumProtocol(backend))
        server!!.start(preferredPort = port)
        connect(port)

        send("this is not json")
        assertEquals(ElectrumError.INVALID_REQUEST, readLine().getJSONObject("error").getInt("code"))
        assertEquals(-1, client!!.getInputStream().read())
    }

    /** What a browser sends when any web page posts text to 127.0.0.1. */
    @Test
    fun `a request hidden in a web page's POST is never run`() {
        val port = freePort()
        val asked = java.util.concurrent.atomic.AtomicInteger()
        server = ElectrumServer(ElectrumProtocol(object : ElectrumBackend by backend {
            override suspend fun broadcast(hex: String): String {
                asked.incrementAndGet()
                return "00".repeat(32)
            }
        }))
        server!!.start(preferredPort = port)
        connect(port)

        val body = """{"id":1,"method":"blockchain.transaction.broadcast","params":["00"]}"""
        runCatching {
            send("POST / HTTP/1.1\r\nHost: 127.0.0.1:$port\r\nContent-Type: text/plain\r\nContent-Length: ${body.length}\r\n\r\n$body")
        }
        assertEquals(ElectrumError.INVALID_REQUEST, readLine().getJSONObject("error").getInt("code"))
        assertEquals(-1, runCatching { client!!.getInputStream().read() }.getOrDefault(-1))
        assertEquals(0, asked.get())
    }

    @Test
    fun `a subscription is notified only when the status changes`() {
        val port = freePort()
        server = ElectrumServer(ElectrumProtocol(backend))
        server!!.start(preferredPort = port)
        connect(port)

        send("""{"id":1,"method":"blockchain.scripthash.subscribe","params":["$scripthash"]}""")
        assertEquals("status-1", readLine().getString("result"))

        // Nothing changed: no notification is written, so the next line that
        // arrives is the answer to the next request.
        server!!.notifyScripthashes(setOf(scripthash))
        send("""{"id":2,"method":"server.ping","params":[]}""")
        assertEquals(2, readLine().getInt("id"))

        backend.currentStatus = "status-2"
        server!!.notifyScripthashes(setOf(scripthash))
        val notification = readLine()
        assertEquals("blockchain.scripthash.subscribe", notification.getString("method"))
        assertTrue(notification.isNull("id") || !notification.has("id"))
        val params = notification.getJSONArray("params")
        assertEquals(scripthash, params.getString(0))
        assertEquals("status-2", params.getString(1))
    }

    @Test
    fun `a second server on a busy port takes the next one`() {
        val port = freePort()
        val first = ElectrumServer(ElectrumProtocol(backend))
        val second = ElectrumServer(ElectrumProtocol(backend))
        try {
            assertEquals(port, first.start(preferredPort = port))
            val secondPort = second.start(preferredPort = port, attempts = 3)
            assertEquals(port + 1, secondPort)
        } finally {
            first.stop()
            second.stop()
        }
    }

    @Test
    fun `stopping the server releases the port for the next start`() {
        val port = freePort()
        val first = ElectrumServer(ElectrumProtocol(backend))
        first.start(preferredPort = port)
        first.stop()
        val second = ElectrumServer(ElectrumProtocol(backend))
        try {
            assertEquals(port, second.start(preferredPort = port))
        } finally {
            second.stop()
        }
    }

    @Test
    fun `the connection count follows the clients`() {
        val port = freePort()
        var count = 0
        server = ElectrumServer(ElectrumProtocol(backend)) { count = it }
        server!!.start(preferredPort = port)
        connect(port)
        send("""{"id":1,"method":"server.ping","params":[]}""")
        readLine()
        // The accept loop and the callback run on their own threads.
        var waited = 0
        while (count == 0 && waited < 2_000) {
            Thread.sleep(20)
            waited += 20
        }
        assertEquals(1, count)
    }

    @Test
    fun `an unsubscribe stops the notifications for that script`() {
        val port = freePort()
        server = ElectrumServer(ElectrumProtocol(backend))
        server!!.start(preferredPort = port)
        connect(port)

        send("""{"id":1,"method":"blockchain.scripthash.subscribe","params":["$scripthash"]}""")
        assertEquals("status-1", readLine().getString("result"))

        send("""{"id":2,"method":"blockchain.scripthash.unsubscribe","params":["$scripthash"]}""")
        assertEquals(true, readLine().getBoolean("result"))

        // A change after the unsubscribe must not reach this connection: the next
        // line read is the answer to the request that follows, not a notification.
        backend.currentStatus = "status-2"
        server!!.notifyScripthashes(setOf(scripthash))
        send("""{"id":3,"method":"server.ping","params":[]}""")
        assertEquals(3, readLine().getInt("id"))
    }

    @Test
    fun `a headers subscription is answered with the tip`() {
        val port = freePort()
        server = ElectrumServer(ElectrumProtocol(backend))
        server!!.start(preferredPort = port)
        connect(port)
        send("""{"id":9,"method":"blockchain.headers.subscribe","params":[]}""")
        val result = readLine().getJSONObject("result")
        assertEquals(1L, result.getLong("height"))
        assertEquals(160, result.getString("hex").length)
    }

    @Test
    fun `the protocol's null status is sent as null`() {
        backend.currentStatus = null
        val port = freePort()
        server = ElectrumServer(ElectrumProtocol(backend))
        server!!.start(preferredPort = port)
        connect(port)
        send("""{"id":1,"method":"blockchain.scripthash.get_history","params":["$scripthash"]}""")
        val result = readLine().get("result")
        assertEquals(0, (result as JSONArray).length())
    }

    @Test
    fun `a balance query over the socket has the protocol's shape`() = runBlocking {
        val port = freePort()
        server = ElectrumServer(ElectrumProtocol(backend))
        server!!.start(preferredPort = port)
        connect(port)
        send("""{"id":4,"method":"blockchain.scripthash.get_balance","params":["$scripthash"]}""")
        val result = readLine().getJSONObject("result")
        assertEquals(0L, result.getLong("confirmed"))
        assertEquals(0L, result.getLong("unconfirmed"))
    }

    // --- What a stranger can do with the port (versionCode 29) --------------

    @Test
    fun `a non-loopback bind is refused`() {
        val refused = ElectrumServer(ElectrumProtocol(backend))
        val failure = try {
            refused.start(host = "0.0.0.0")
            null
        } catch (error: java.io.IOException) {
            error
        } finally {
            refused.stop()
        }
        assertTrue(failure != null)
        assertTrue(failure!!.message!!.contains("loopback"))
    }

    @Test
    fun `the connection ceiling is a boundary, not a suggestion`() {
        // The thread each connection owns is what the ceiling protects. The
        // boundary is stated here so a change to the rule has to say so.
        assertTrue(connectionsAllowed(ElectrumServer.MAX_CONNECTIONS - 1))
        assertTrue(!connectionsAllowed(ElectrumServer.MAX_CONNECTIONS))
    }

    @Test
    fun `the subscription ceiling is a boundary too`() {
        assertTrue(subscriptionsAllowed(ElectrumServer.MAX_SUBSCRIPTIONS - 1))
        assertTrue(!subscriptionsAllowed(ElectrumServer.MAX_SUBSCRIPTIONS))
    }

    @Test
    fun `a connection that pipelines past the queue cap is answered instead of queued`() {
        // One request holds the node, so every other line is still waiting when
        // the last one arrives: the cap is what decides whether a coroutine is
        // created for it, and the answer says so.
        val gate = java.util.concurrent.CountDownLatch(1)
        val holding = object : ElectrumBackend by backend {
            override suspend fun history(scripthash: String): List<ElectrumHistoryEntry> {
                gate.await()
                return emptyList()
            }
        }
        val port = freePort()
        server = ElectrumServer(ElectrumProtocol(holding))
        server!!.start(preferredPort = port)
        connect(port)

        val sent = ElectrumServer.MAX_QUEUED_PER_CONNECTION + 1
        val lines = buildString {
            for (id in 1..sent) {
                append("{\"id\":$id,\"method\":\"blockchain.scripthash.get_history\",\"params\":[\"$scripthash\"]}\n")
            }
        }
        send(lines.trimEnd('\n'))

        // The refusal is the only line that can be written while the node is
        // held, so it arrives first and names itself.
        val refused = readLine()
        assertEquals(ElectrumError.SERVER, refused.getJSONObject("error").getInt("code"))
        assertTrue(refused.getJSONObject("error").getString("message").contains("already has"))
        assertEquals(sent, refused.getInt("id"))

        // Everything that was queued is still answered once the node answers.
        gate.countDown()
        val answered = HashSet<Int>()
        while (answered.size < sent - 1) answered.add(readLine().getInt("id"))
        assertEquals((1 until sent).toSet(), answered)
    }

    @Test
    fun `a line past the cap is answered and the connection ends`() {
        val port = freePort()
        server = ElectrumServer(ElectrumProtocol(backend))
        server!!.start(preferredPort = port)
        connect(port)
        // The write can fail at the tail once the server has stopped reading and
        // closed: what this test is about is the answer, not the send.
        runCatching {
            send("{\"id\":1,\"method\":\"server.ping\",\"params\":[\"" + "a".repeat(ElectrumServer.MAX_LINE_CHARS) + "\"]}")
        }
        // The answer says why, and the socket ends after it: the framing is lost
        // once a line is cut, so there is no next request to read.
        val reply = readLine()
        assertEquals(ElectrumError.INVALID_REQUEST, reply.getJSONObject("error").getInt("code"))
        assertEquals(-1, client!!.getInputStream().read())
    }

    @Test
    fun `a reorganisation at the same height still reaches a subscribed wallet`() {
        val port = freePort()
        var tip = ElectrumTip(5, "11".repeat(80))
        val movingBackend = object : ElectrumBackend by backend {
            override suspend fun tip(): ElectrumTip = tip
        }
        server = ElectrumServer(ElectrumProtocol(movingBackend))
        server!!.start(preferredPort = port)
        connect(port)
        send("""{"id":9,"method":"blockchain.headers.subscribe","params":[]}""")
        assertEquals(5L, readLine().getJSONObject("result").getLong("height"))

        // A different block at the same height is a new header, and a wallet that
        // is never told keeps validating against the one that was reorged out.
        tip = ElectrumTip(5, "22".repeat(80))
        server!!.notifyHeaders()
        val notification = readLine()
        assertEquals("blockchain.headers.subscribe", notification.getString("method"))
        val params = notification.getJSONArray("params")
        assertEquals(1, params.length())
        assertEquals(5L, params.getJSONObject(0).getLong("height"))
        assertEquals("22".repeat(80), params.getJSONObject(0).getString("hex"))
    }
}
