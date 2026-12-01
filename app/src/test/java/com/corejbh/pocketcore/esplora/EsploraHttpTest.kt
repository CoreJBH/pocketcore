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
        val request = read("get /tx HTTP/1.1\r\nHost: x\r\n\r\n")!!
        assertEquals("GET", request.method)
    }

    @Test
    fun `a query string is split off the path`() {
        val request = read("GET /scripthash/ab/txs?last_seen_txid=cd&limit=25 HTTP/1.1\r\nHost: x\r\n\r\n")!!
        assertEquals("/scripthash/ab/txs", request.path)
        assertEquals("cd", request.query["last_seen_txid"])
        assertEquals("25", request.query["limit"])
    }

    @Test
    fun `a percent-encoded path segment is decoded`() {
        val request = read("GET /tx/aa%2Fbb/status HTTP/1.1\r\nHost: x\r\n\r\n")!!
        assertEquals("/tx/aa/bb/status", request.path)
    }

    @Test
    fun `a post body is read to the length the client declared`() {
        val body = "0200000001abc"
        val request = read(
            "POST /tx HTTP/1.1\r\nHost: x\r\nContent-Length: ${body.length}\r\n\r\n$body"
        )!!
        assertEquals("POST", request.method)
        assertEquals(body, request.bodyText())
    }

    @Test
    fun `connection close is seen when the client asks for it`() {
        val request = read("GET / HTTP/1.1\r\nHost: x\r\nConnection: keep-alive, close\r\n\r\n")!!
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
        assertEquals(400, failureOf("POST /tx HTTP/1.1\r\nHost: x\r\nContent-Length: 10\r\n\r\nabc").status)
    }

    @Test
    fun `a body larger than the cap is refused with 413`() {
        val failure = failureOf("POST /tx HTTP/1.1\r\nHost: x\r\nContent-Length: 99999999\r\n\r\n")
        assertEquals(413, failure.status)
    }

    @Test
    fun `two requests can be read from one stream, as keep-alive needs`() {
        val stream = ByteArrayInputStream(
            ("GET /a HTTP/1.1\r\nHost: x\r\n\r\n" + "GET /b HTTP/1.1\r\nHost: x\r\n\r\n").toByteArray()
        )
        assertEquals("/a", EsploraHttp.read(stream)!!.path)
        assertEquals("/b", EsploraHttp.read(stream)!!.path)
        assertNull(EsploraHttp.read(stream))
    }
}
