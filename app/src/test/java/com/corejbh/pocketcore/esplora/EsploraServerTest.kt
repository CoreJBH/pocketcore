package com.corejbh.pocketcore.esplora

import com.corejbh.pocketcore.electrum.ElectrumHistoryEntry
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedInputStream
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket

/**
 * The listening side: framing over a real loopback socket, keep-alive, the port
 * and its release.
 *
 * Most of what can go wrong in an HTTP server is invisible to a test of the
 * router: a response whose `Content-Length` disagrees with its body hangs the
 * wallet, an answer that does not end in a blank line never arrives at all, a
 * connection kept open without being flushed delivers nothing, and a port that is
 * only quiet rather than closed stops the next start from binding it. The test
 * opens real connections and reads the bytes the server actually wrote.
 */
class EsploraServerTest {

    private var server: EsploraServer? = null
    private val clients = ArrayList<TestClient>()

    private val txid = "aa".repeat(32)

    private inner class FakeBackend : EsploraBackend {
        override val serverVersion = "PocketCore test"
        override fun indexReady() = true
        override val indexNote = "The local wallet index is still being built."
        override suspend fun tipHeight(): Long? = 840_000L
        override suspend fun tipHash(): String = "bb".repeat(32)
        override suspend fun blockHashAt(height: Long): String = "0".repeat(64)
        override suspend fun block(hash: String): JSONObject = JSONObject().put("id", hash).put("height", 1L)
        override suspend fun blockHeader(hash: String): String = "00".repeat(80)
        override suspend fun rawBlock(hash: String): ByteArray = byteArrayOf(0x01, 0x02)
        override suspend fun blockTxids(hash: String): List<String> = listOf(txid)
        override suspend fun blockStatus(hash: String): EsploraBlockStatus =
            EsploraBlockStatus(true, 1L, null)
        override suspend fun transaction(txid: String): JSONObject = JSONObject().put("txid", txid)
        override suspend fun transactionHex(txid: String): String = "02000000"
        override suspend fun transactionStatus(txid: String): EsploraTxStatus = EsploraTxStatus.UNCONFIRMED
        override suspend fun merkleProof(txid: String): EsploraMerkleProof = EsploraMerkleProof(1, emptyList(), 0)
        override suspend fun merkleBlockProof(txid: String): String = "00".repeat(96)
        override suspend fun outputStatus(txid: String, index: Int): EsploraOutputStatus = EsploraOutputStatus(false)
        override suspend fun broadcast(hex: String): String = txid
        override suspend fun scriptHistory(scripthash: String): List<ElectrumHistoryEntry> = emptyList()
        override suspend fun scriptUtxos(scripthash: String): List<EsploraUtxo> = emptyList()
        override suspend fun feeEstimates(): Map<Int, Double> = mapOf(1 to 2.0)
        override fun scripthashOf(address: String): String? = "cc".repeat(32)
    }

    @After
    fun tearDown() {
        for (client in clients) client.close()
        server?.stop()
    }

    private fun freePort(): Int =
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { it.localPort }

    private fun start(port: Int): EsploraServer {
        val listener = EsploraServer(EsploraRouter(FakeBackend())).also { server = it }
        listener.start(preferredPort = port)
        return listener
    }

    private fun connect(port: Int): TestClient =
        TestClient(port).also { clients.add(it) }

    @Test
    fun `a non-loopback bind is refused`() {
        // The wallet API must not be published to the network the phone is on;
        // the check is in start() rather than in the caller's argument.
        val listener = EsploraServer(EsploraRouter(FakeBackend()))
        val failure = try {
            listener.start(host = "0.0.0.0")
            null
        } catch (error: java.io.IOException) {
            error
        } finally {
            listener.stop()
        }
        assertTrue(failure != null)
        assertTrue(failure!!.message!!.contains("loopback"))
    }

    @Test
    fun `the connection ceiling is a boundary`() {
        assertTrue(connectionsAllowed(EsploraServer.MAX_CONNECTIONS - 1))
        assertTrue(!connectionsAllowed(EsploraServer.MAX_CONNECTIONS))
    }

    @Test
    fun `a chunked request is refused over the socket and the connection closes`() {
        val port = freePort()
        start(port)
        val client = connect(port)
        client.write(
            "POST /tx HTTP/1.1\r\nHost: 127.0.0.1\r\nTransfer-Encoding: chunked\r\n\r\n" +
                "5\r\nhello\r\n0\r\n\r\n"
        )
        val response = client.read()
        assertEquals(501, response.status)
        assertEquals("close", response.headers["connection"])
    }

    @Test
    fun `a tip height is answered as plain text over the socket`() {
        val port = freePort()
        start(port)
        val client = connect(port)
        client.write("GET /blocks/tip/height HTTP/1.1\r\nHost: 127.0.0.1\r\n\r\n")
        val response = client.read()
        assertEquals(200, response.status)
        assertTrue(response.headers["content-type"]!!.startsWith("text/plain"))
        assertEquals("840000", response.bodyText())
        assertEquals(response.body.size.toString(), response.headers["content-length"])
    }

    @Test
    fun `one connection serves several requests`() {
        val port = freePort()
        start(port)
        val client = connect(port)
        client.write("GET /blocks/tip/height HTTP/1.1\r\nHost: 127.0.0.1\r\n\r\n")
        assertEquals("840000", client.read().bodyText())
        client.write("GET /blocks/tip/hash HTTP/1.1\r\nHost: 127.0.0.1\r\n\r\n")
        assertEquals("bb".repeat(32), client.read().bodyText())
    }

    @Test
    fun `connection close ends the exchange`() {
        val port = freePort()
        start(port)
        val client = connect(port)
        client.write("GET /blocks/tip/height HTTP/1.1\r\nHost: 127.0.0.1\r\nConnection: close\r\n\r\n")
        val response = client.read()
        assertEquals("close", response.headers["connection"])
        assertEquals(null, client.readLineOrNull())
    }

    @Test
    fun `a post body is handed to the route and its txid comes back`() {
        val port = freePort()
        start(port)
        val client = connect(port)
        val body = "0200000001abcd"
        client.write("POST /tx HTTP/1.1\r\nHost: 127.0.0.1\r\nContent-Length: ${body.length}\r\n\r\n$body")
        val response = client.read()
        assertEquals(200, response.status)
        assertEquals(txid, response.bodyText())
    }

    @Test
    fun `an unknown path is a 404 with a sentence in the body`() {
        val port = freePort()
        start(port)
        val client = connect(port)
        client.write("GET /nothing HTTP/1.1\r\nHost: 127.0.0.1\r\n\r\n")
        val response = client.read()
        assertEquals(404, response.status)
        assertTrue(response.bodyText().contains("/nothing"))
    }

    @Test
    fun `a malformed request is answered with 400 and the connection ends`() {
        val port = freePort()
        start(port)
        val client = connect(port)
        client.write("GARBAGE\r\n\r\n")
        val response = client.read()
        assertEquals(400, response.status)
        assertEquals(null, client.readLineOrNull())    }

    @Test
    fun `a head request carries the headers and no body`() {
        val port = freePort()
        start(port)
        val client = connect(port)
        client.write("HEAD /blocks/tip/height HTTP/1.1\r\nHost: 127.0.0.1\r\n\r\n")
        val head = client.readHeadersOnly()
        assertEquals("6", head["content-length"])
        assertEquals("keep-alive", head["connection"])
    }

    @Test
    fun `a second server on a busy port takes the next one`() {
        val port = freePort()
        val first = EsploraServer(EsploraRouter(FakeBackend()))
        val second = EsploraServer(EsploraRouter(FakeBackend()))
        try {
            assertEquals(port, first.start(preferredPort = port))
            assertEquals(port + 1, second.start(preferredPort = port, attempts = 3))
        } finally {
            first.stop()
            second.stop()
        }
    }

    @Test
    fun `stopping the server releases the port for the next start`() {
        val port = freePort()
        val first = EsploraServer(EsploraRouter(FakeBackend()))
        first.start(preferredPort = port)
        first.stop()
        val second = EsploraServer(EsploraRouter(FakeBackend()))
        try {
            assertEquals(port, second.start(preferredPort = port))
        } finally {
            second.stop()
        }
    }

    @Test
    fun `the counters follow the requests and the clients`() {
        val port = freePort()
        var connected = -1
        val listener = EsploraServer(EsploraRouter(FakeBackend())) { connected = it }.also { server = it }
        listener.start(preferredPort = port)
        val client = connect(port)
        client.write("GET /blocks/tip/height HTTP/1.1\r\nHost: 127.0.0.1\r\n\r\n")
        client.read()
        var waited = 0
        while (connected <= 0 && waited < 2_000) {
            Thread.sleep(20)
            waited += 20
        }
        assertEquals(1, connected)
        assertEquals(1L, listener.requestCount)
        assertNotNull(server)
    }

    @Test
    fun `a stopped server closes its clients`() {
        val port = freePort()
        val listener = start(port)
        val client = connect(port)
        client.write("GET /blocks/tip/height HTTP/1.1\r\nHost: 127.0.0.1\r\n\r\n")
        client.read()
        listener.stop()
        // The next read on the closed socket ends rather than hanging.
        assertEquals(null, client.readLineOrNull())
    }

    @Test
    fun `a rebinding host is refused over the socket and the connection closes`() {
        // The connection landed on 127.0.0.1, but the request says it was for a
        // name the page controls: answering would hand that page the balances.
        val port = freePort()
        start(port)
        val client = connect(port)
        client.write("GET /blocks/tip/height HTTP/1.1\r\nHost: evil.example:3000\r\n\r\n")
        val response = client.read()
        assertEquals(403, response.status)
        assertTrue(response.bodyText().contains("evil.example"))
        assertEquals("close", response.headers["connection"])
        assertEquals(null, client.readLineOrNull())
    }

    @Test
    fun `a cross-origin broadcast is refused over the socket`() {
        val port = freePort()
        start(port)
        val client = connect(port)
        val body = "0200000001abcd"
        client.write(
            "POST /tx HTTP/1.1\r\nHost: 127.0.0.1:3000\r\nOrigin: https://evil.example\r\n" +
                "Content-Length: ${body.length}\r\n\r\n$body"
        )
        val response = client.read()
        assertEquals(403, response.status)
        // The broadcast never reached a route: nothing was counted as served.
        assertEquals(0L, server!!.requestCount)
    }

    /** A raw HTTP client, so the test reads the bytes the server wrote. */
    private class TestClient(port: Int) : AutoCloseable {
        private val socket = Socket("127.0.0.1", port).apply { soTimeout = 5_000 }
        private val input: InputStream = BufferedInputStream(socket.getInputStream())
        private val output = socket.getOutputStream()

        fun write(text: String) {
            output.write(text.toByteArray(Charsets.UTF_8))
            output.flush()
        }

        class Response(val status: Int, val headers: Map<String, String>, val body: ByteArray) {
            fun bodyText(): String = String(body, Charsets.UTF_8)
        }

        fun read(): Response {
            val statusLine = readLineOrNull() ?: error("the connection closed before a status line")
            val status = statusLine.split(' ')[1].toInt()
            val headers = readHeaderBlock()
            val length = headers["content-length"]?.toInt() ?: 0
            val body = ByteArray(length)
            var read = 0
            while (read < length) {
                val next = input.read(body, read, length - read)
                if (next < 0) break
                read += next
            }
            return Response(status, headers, body)
        }

        fun readHeadersOnly(): Map<String, String> {
            val statusLine = readLineOrNull() ?: error("the connection closed before a status line")
            check(statusLine.startsWith("HTTP/1.1"))
            return readHeaderBlock()
        }

        private fun readHeaderBlock(): Map<String, String> {
            val headers = HashMap<String, String>()
            while (true) {
                val line = readLineOrNull() ?: break
                if (line.isEmpty()) break
                headers[line.substringBefore(':').trim().lowercase()] = line.substringAfter(':').trim()
            }
            return headers
        }

        fun readLineOrNull(): String? {
            val builder = StringBuilder()
            while (true) {
                val next = input.read()
                if (next < 0) return if (builder.isEmpty()) null else builder.toString()
                if (next == '\n'.code) {
                    if (builder.isNotEmpty() && builder[builder.length - 1] == '\r') {
                        builder.setLength(builder.length - 1)
                    }
                    return builder.toString()
                }
                builder.append(next.toChar())
            }
        }

        override fun close() {
            runCatching { socket.close() }
        }
    }
}
