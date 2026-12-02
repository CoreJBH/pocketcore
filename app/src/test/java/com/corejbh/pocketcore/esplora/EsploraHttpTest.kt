package com.corejbh.pocketcore.esplora

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

/**
 * The byte-level side of the listener: how a request line, headers and a body
 * become an [EsploraRequest], and what happens to a request that is not one.
 *
 * A wallet that sends a bad frame has to keep its socket able to learn why, and a
 * socket has to be impossible to use for making the app allocate memory: both of
 * those are decided here, not in the router.
 */
class EsploraHttpTest {

    private fun read(text: String): EsploraRequest? =
        EsploraHttp.read(ByteArrayInputStream(text.toByteArray(Charsets.UTF_8)))

    private fun failureOf(text: String): EsploraFailure {
        return try {
            EsploraHttp.read(ByteArrayInputStream(text.toByteArray(Charsets.UTF_8)))
            throw AssertionError("the request was accepted")
        } catch (failure: EsploraFailure) {
            failure
        }
    }

    @Test
    fun `a request line, its headers and its path are read`() {
        val request = read(
            "GET /blocks/tip/height HTTP/1.1\r\n" +
                "Host: 127.0.0.1:3000\r\n" +
                "Accept: text/plain\r\n" +
                "\r\n"
        )!!
        assertEquals("GET", request.method)
        assertEquals("/blocks/tip/height", request.path)
        assertEquals("127.0.0.1:3000", request.header("host"))
        assertEquals("text/plain", request.header("accept"))
        assertEquals(0, request.body.size)
        assertTrue(!request.wantsClose)
    }

    @Test
    fun `a lower-case method is read as the method it is`() {
        val request = read("get /tx HTTP/1.1\r\nHost: 127.0.0.1\r\n\r\n")!!
        assertEquals("GET", request.method)
    }

    @Test
    fun `a query string is split off the path`() {
        val request = read("GET /scripthash/ab/txs?last_seen_txid=cd&limit=25 HTTP/1.1\r\nHost: 127.0.0.1\r\n\r\n")!!
        assertEquals("/scripthash/ab/txs", request.path)
        assertEquals("cd", request.query["last_seen_txid"])
        assertEquals("25", request.query["limit"])
    }

    @Test
    fun `a percent-encoded path segment is decoded`() {
        val request = read("GET /tx/aa%2Fbb/status HTTP/1.1\r\nHost: 127.0.0.1\r\n\r\n")!!
        assertEquals("/tx/aa/bb/status", request.path)
    }

    @Test
    fun `a post body is read to the length the client declared`() {
        val body = "0200000001abc"
        val request = read(
            "POST /tx HTTP/1.1\r\nHost: 127.0.0.1\r\nContent-Length: ${body.length}\r\n\r\n$body"
        )!!
        assertEquals("POST", request.method)
        assertEquals(body, request.bodyText())
    }

    @Test
    fun `connection close is seen when the client asks for it`() {
        val request = read("GET / HTTP/1.1\r\nHost: 127.0.0.1\r\nConnection: keep-alive, close\r\n\r\n")!!
        assertTrue(request.wantsClose)
    }

    @Test
    fun `an empty connection is the end of the conversation, not an error`() {
        assertNull(read(""))
    }

    @Test
    fun `a request line that is not method-path-version is refused`() {
        assertEquals(400, failureOf("nonsense\r\n\r\n").status)
    }

    @Test
    fun `a header without a name is refused`() {
        assertEquals(400, failureOf("GET / HTTP/1.1\r\nbroken\r\n\r\n").status)
    }

    @Test
    fun `a line longer than the cap is refused instead of buffered`() {
        val failure = failureOf("GET /" + "a".repeat(9_000) + " HTTP/1.1\r\n\r\n")
        assertEquals(400, failure.status)
        assertTrue(failure.message!!.contains("too long"))
    }

    @Test
    fun `a body shorter than its content-length is refused`() {
        assertEquals(400, failureOf("POST /tx HTTP/1.1\r\nHost: 127.0.0.1\r\nContent-Length: 10\r\n\r\nabc").status)
    }

    @Test
    fun `a body larger than the cap is refused with 413`() {
        val failure = failureOf("POST /tx HTTP/1.1\r\nHost: 127.0.0.1\r\nContent-Length: 99999999\r\n\r\n")
        assertEquals(413, failure.status)
    }

    @Test
    fun `two requests can be read from one stream, as keep-alive needs`() {
        val stream = ByteArrayInputStream(
            ("GET /a HTTP/1.1\r\nHost: 127.0.0.1\r\n\r\n" + "GET /b HTTP/1.1\r\nHost: 127.0.0.1\r\n\r\n").toByteArray()
        )
        assertEquals("/a", EsploraHttp.read(stream)!!.path)
        assertEquals("/b", EsploraHttp.read(stream)!!.path)
        assertNull(EsploraHttp.read(stream))
    }

    // --- The framing cannot be smuggled through (versionCode 29) -------------

    @Test
    fun `a chunked body is refused instead of framed as an empty one`() {
        // A body whose end is marked in the body is a second, contradictory
        // length: answering one is how a request smuggles another past a proxy in
        // front of this server.
        val failure = failureOf(
            "POST /tx HTTP/1.1\r\nHost: 127.0.0.1\r\nTransfer-Encoding: chunked\r\n\r\n" +
                "5\r\nhello\r\n0\r\n\r\n"
        )
        assertEquals(501, failure.status)
        assertTrue(failure.message!!.contains("Transfer-Encoding"))
    }

    @Test
    fun `two content lengths are refused instead of read as zero`() {
        // The old read joined the two values into "5, 5", failed to parse it as
        // a number and took 0 - so the five bytes that followed were read as the
        // next request on the connection.
        val failure = failureOf(
            "POST /tx HTTP/1.1\r\nHost: 127.0.0.1\r\nContent-Length: 5\r\nContent-Length: 5\r\n\r\nhello"
        )
        assertEquals(400, failure.status)
    }

    @Test
    fun `a content length that is not a plain number is refused`() {
        assertEquals(
            400,
            failureOf("POST /tx HTTP/1.1\r\nHost: 127.0.0.1\r\nContent-Length: 5, 5\r\n\r\nhello").status
        )
        assertEquals(
            400,
            failureOf("POST /tx HTTP/1.1\r\nHost: 127.0.0.1\r\nContent-Length: -1\r\n\r\n").status
        )
        assertEquals(
            400,
            failureOf("POST /tx HTTP/1.1\r\nHost: 127.0.0.1\r\nContent-Length: five\r\n\r\n").status
        )
    }

    @Test
    fun `an http version this parser does not speak is refused`() {
        assertEquals(400, failureOf("GET / HTTP/2.0\r\nHost: 127.0.0.1\r\n\r\n").status)
        assertEquals(400, failureOf("GET / HTTP/0.9\r\nHost: 127.0.0.1\r\n\r\n").status)
        // Both versions of HTTP/1 are this wire format and are accepted.
        assertEquals("/", read("GET / HTTP/1.0\r\nHost: 127.0.0.1\r\n\r\n")!!.path)
    }

    @Test
    fun `a content length is read once and kept for the router`() {
        val body = "0200000001abc"
        val request = read(
            "POST /tx HTTP/1.1\r\nHost: 127.0.0.1\r\nContent-Length: ${body.length}\r\n\r\n$body"
        )!!
        assertEquals(body.length.toString(), request.header("content-length"))
        assertEquals(body, request.bodyText())
    }

    // --- Who may ask (versionCode 30) ----------------------------------------

    @Test
    fun `every loopback spelling of the host is answered`() {
        // A wallet is pointed at one of these, and a browser sends the name it
        // was given with the port it was given.
        listOf(
            "127.0.0.1",
            "127.0.0.1:3000",
            "localhost",
            "LOCALHOST:3000",
            "[::1]",
            "[::1]:3000"
        ).forEach { host ->
            val request = read("GET /blocks/tip/height HTTP/1.1\r\nHost: $host\r\n\r\n")
            assertEquals("the host $host is this server's", "/blocks/tip/height", request!!.path)
        }
    }

    @Test
    fun `a host that is not loopback is refused with 403`() {
        // DNS rebinding: the page's own name arrives in Host even though the
        // connection landed on 127.0.0.1.
        val failure = failureOf("GET /blocks/tip/height HTTP/1.1\r\nHost: evil.example:3000\r\n\r\n")
        assertEquals(403, failure.status)
        assertTrue(failure.message!!.contains("evil.example"))
        assertEquals("Forbidden", EsploraHttp.phrase(403))
    }

    @Test
    fun `a host that only looks loopback is refused`() {
        listOf(
            // A name that starts with the loopback name is another name.
            "127.0.0.1.evil.example",
            "localhost.evil.example",
            "127.0.0.1:3000.evil.example",
            // A port that is not a port, and a bare IPv6 address a Host header
            // never carries.
            "127.0.0.1:e",
            "127.0.0.1:99999",
            "::1",
            "[::1]:e",
            // The user-information form: the host after the @ is what is looked
            // at, so a value like this must not pass as the loopback in front.
            "127.0.0.1@evil.example"
        ).forEach { host ->
            assertEquals("the host $host is not", 403, failureOf("GET / HTTP/1.1\r\nHost: $host\r\n\r\n").status)
        }
    }

    @Test
    fun `a request with no host header is refused`() {
        val failure = failureOf("GET /blocks/tip/height HTTP/1.1\r\n\r\n")
        assertEquals(403, failure.status)
        assertTrue(failure.message!!.contains("Host"))
    }

    @Test
    fun `a request whose host is given twice is refused when either value is foreign`() {
        // The reader joins repeated headers, so the joined value is not a
        // loopback host and the request is refused rather than first-wins.
        assertEquals(
            403,
            failureOf("GET / HTTP/1.1\r\nHost: 127.0.0.1\r\nHost: evil.example\r\n\r\n").status
        )
    }

    @Test
    fun `a page on another site may not call this server`() {
        // The cross-origin POST /tx: it cannot read the answer, but the
        // broadcast would still happen.
        val failure = failureOf(
            "POST /tx HTTP/1.1\r\nHost: 127.0.0.1:3000\r\nOrigin: https://evil.example\r\n" +
                "Content-Length: 4\r\n\r\n0200"
        )
        assertEquals(403, failure.status)
        assertTrue(failure.message!!.contains("evil.example"))

        // `Origin: null` is a sandboxed frame or a file:// page, not loopback.
        assertEquals(
            403,
            failureOf("POST /tx HTTP/1.1\r\nHost: 127.0.0.1\r\nOrigin: null\r\n\r\n").status
        )
    }

    @Test
    fun `a page served from loopback may call this server`() {
        listOf(
            "http://127.0.0.1:3000",
            "http://127.0.0.1",
            "https://localhost:3000",
            "http://[::1]:3000",
            "HTTPS://LOCALHOST"
        ).forEach { origin ->
            val request = read("GET /fee-estimates HTTP/1.1\r\nHost: 127.0.0.1:3000\r\nOrigin: $origin\r\n\r\n")
            assertEquals("the origin $origin is loopback", "/fee-estimates", request!!.path)
        }
    }

    @Test
    fun `an origin that is not a loopback origin is refused`() {
        listOf(
            "https://evil.example",
            "http://127.0.0.1.evil.example",
            "http://127.0.0.1@evil.example",
            "ftp://127.0.0.1",
            "//127.0.0.1",
            "null"
        ).forEach { origin ->
            assertEquals(
                "the origin $origin is not loopback",
                403,
                failureOf("GET / HTTP/1.1\r\nHost: 127.0.0.1\r\nOrigin: $origin\r\n\r\n").status
            )
        }
    }
}
