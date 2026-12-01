package com.corejbh.pocketcore.esplora

import org.json.JSONArray
import org.json.JSONObject
import java.io.InputStream

/**
 * A request this server has read and decoded.
 *
 * [path] is the request target without its query string and without any
 * percent-encoding of the individual segments: `/scripthash/ab%2Fcd/utxo` and
 * `/scripthash/ab/cd/utxo` are different resources, so a segment is decoded only
 * after it has been split off, never before.
 */
class EsploraRequest(
    val method: String,
    val path: String,
    val query: Map<String, String>,
    val headers: Map<String, String>,
    val body: ByteArray
) {
    fun header(name: String): String? = headers[name.lowercase()]

    /**
     * True when this exchange is the last one on its connection.
     *
     * HTTP/1.1 keeps a connection open unless the client says otherwise, and a
     * wallet polling this server every few seconds would otherwise pay a TCP
     * handshake per request. `Connection: close` is honoured when it is sent,
     * because a client that asks for it has decided how it wants to be served.
     */
    val wantsClose: Boolean
        get() {
            val value = header("connection")?.lowercase() ?: return false
            return value.split(',').any { it.trim() == "close" }
        }

    /** The body as text, trimmed of the whitespace a pasted hex may carry. */
    fun bodyText(): String = String(body, Charsets.UTF_8).trim()
}

/**
 * A refusal the router or the backend wants answered with a specific status.
 *
 * The message is the whole body of the answer, so it has to say something the
 * caller - a wallet's log, or a person with `curl` - can act on. A pruned node
 * cannot serve a block it no longer holds, and the difference between "not
 * found" and "this node was pruned past it" is the difference between a client
 * looking in the wrong place and a client asking for something that no longer
 * exists anywhere on this phone.
 */
class EsploraFailure(val status: Int, message: String) : Exception(message) {
    companion object {
        fun badRequest(message: String) = EsploraFailure(400, message)
        fun notFound(message: String) = EsploraFailure(404, message)
        fun methodNotAllowed(allowed: String) = EsploraFailure(405, "Only $allowed is served at this path.")
        fun unavailable(message: String) = EsploraFailure(503, message)

        /** A failure on this server's side: the node answered something this code cannot read. */
        fun serverError(message: String) = EsploraFailure(500, message)
    }
}

/**
 * One HTTP answer: a status, a content type and the bytes.
 *
 * Bodies are always produced whole and always carry a `Content-Length`, which is
 * what lets this server keep a connection open between requests without the
 * chunked encoding a wallet would also have to implement.
 */
class EsploraResponse(
    val status: Int,
    val contentType: String,
    val body: ByteArray,
    /** Set by the router when the answer ends the conversation (never, today). */
    val close: Boolean = false,
    val extraHeaders: List<Pair<String, String>> = emptyList()
) {
    companion object {
        const val TEXT = "text/plain; charset=utf-8"
        const val JSON = "application/json"
        const val BINARY = "application/octet-stream"

        fun text(status: Int, message: String, contentType: String = TEXT): EsploraResponse =
            EsploraResponse(status, contentType, message.toByteArray(Charsets.UTF_8))

        fun okText(message: String): EsploraResponse = text(200, message)

        fun json(body: JSONObject): EsploraResponse =
            EsploraResponse(200, JSON, body.toString().toByteArray(Charsets.UTF_8))

        fun json(array: JSONArray): EsploraResponse =
            EsploraResponse(200, JSON, array.toString().toByteArray(Charsets.UTF_8))

        fun binary(bytes: ByteArray): EsploraResponse = EsploraResponse(200, BINARY, bytes)

        fun notFound(message: String): EsploraResponse = text(404, message)

        fun badRequest(message: String): EsploraResponse = text(400, message)

        fun unavailable(message: String): EsploraResponse = text(503, message)

        fun serverError(message: String): EsploraResponse = text(500, message)
    }
}

/**
 * Reads HTTP/1.1 requests off a socket byte by byte.
 *
 * This is deliberately a small parser for a small server: one request line, a
 * flat header block, a `Content-Length` body and nothing else. What it does not
 * implement it also does not pretend to - no chunked bodies, no HTTP/2, no
 * pipelining ahead of the answer - because the only clients it exists for are
 * wallet apps on this phone, and a request it cannot read is answered with a 400
 * instead of a guess.
 *
 * Limits are part of the contract: a request line, header or body past the caps
 * below is refused rather than buffered, so a socket cannot be used to make the
 * app allocate an arbitrary amount of memory. The body cap covers a transaction
 * in hex comfortably (the largest a block can carry is under 2 MB of hex).
 *
 * **Framing is decided by `Content-Length` alone** (versionCode 29). A request
 * that carries `Transfer-Encoding` is refused with 501, because a body whose end
 * is marked in the body itself is a second, contradictory length, and answering
 * one is how a request smuggles a second request past a proxy in front of this
 * server. Two `Content-Length` headers, or a value that is not a non-negative
 * decimal, are refused with 400 for the same reason: the older read joined
 * repeated headers with `", "` and looked the result up with
 * `toIntOrNull() ?: 0`, so a duplicate length became a body of zero bytes and
 * the bytes that followed it were read as the next request. The request line's
 * `HTTP/1.x` is checked too - this parser is HTTP/1.1's wire format and nothing
 * else.
 */
internal object EsploraHttp {

    /** A request line longer than this is not a request this server serves. */
    private const val MAX_LINE = 8 * 1024

    /** Headers past this count are dropped; no wallet sends a fraction of it. */
    private const val MAX_HEADERS = 64

    /** A body larger than this is refused with 413 rather than read. */
    private const val MAX_BODY = 2 * 1024 * 1024

    /**
     * The next request on [input], or null when the peer closed the connection
     * cleanly between requests (which is how keep-alive ends).
     */
    fun read(input: InputStream): EsploraRequest? {
        val requestLine = readLine(input) ?: return null
        if (requestLine.isBlank()) throwsEmptyLine()
        val parts = requestLine.split(' ', limit = 3)
        if (parts.size < 2) throw EsploraFailure.badRequest("The request line is not \"METHOD path HTTP/x.y\".")
        val method = parts[0].uppercase()
        val target = parts[1]
        if (method.any { it !in 'A'..'Z' }) throw EsploraFailure.badRequest("The request method is not a token.")
        // HTTP/1.0 or 1.1 only: the version decides how the body's end and the
        // connection's lifetime are framed, and this parser knows one wire format.
        val version = parts.getOrNull(2)
        if (version != null && !version.startsWith("HTTP/1.")) {
            throw EsploraFailure.badRequest("This server speaks HTTP/1.x only.")
        }

        val headers = HashMap<String, String>()
        var count = 0
        var contentLength: String? = null
        while (true) {
            val line = readLine(input) ?: throw EsploraFailure.badRequest("The request ended inside its headers.")
            if (line.isEmpty()) break
            count++
            if (count > MAX_HEADERS) throw EsploraFailure.badRequest("Too many request headers.")
            val separator = line.indexOf(':')
            if (separator <= 0) throw EsploraFailure.badRequest("A request header has no name.")
            val name = line.substring(0, separator).trim().lowercase()
            val value = line.substring(separator + 1).trim()
            when (name) {
                // A chunked body ends on a marker this parser does not read, and
                // a request that carries two lengths is the classic smuggling
                // frame: both are refused instead of guessed at.
                "transfer-encoding" ->
                    throw EsploraFailure(501, "Transfer-Encoding is not served: send a body with Content-Length.")
                "content-length" -> {
                    if (contentLength != null) {
                        throw EsploraFailure.badRequest("The request carries more than one Content-Length.")
                    }
                    contentLength = value
                    // Kept verbatim in `headers` as well, so a router that reads
                    // it sees the one value that was accepted.
                    headers[name] = value
                    continue
                }
            }
            // Repeated headers are joined, which is what the few that may repeat
            // (Connection, Accept) mean together.
            headers[name] = headers[name]?.let { "$it, $value" } ?: value
        }

        val length = when {
            contentLength == null -> 0
            contentLength.all { it in '0'..'9' } && contentLength.isNotEmpty() -> {
                contentLength.toIntOrNull()
                    ?: throw EsploraFailure(413, "The request body is larger than this server accepts.")
            }
            else -> throw EsploraFailure.badRequest("Content-Length is not a number.")
        }
        if (length > MAX_BODY) throw EsploraFailure(413, "The request body is larger than this server accepts.")
        val body = if (length == 0) ByteArray(0) else readBody(input, length)

        val path = target.substringBefore('?').substringBefore('#')
        val query = parseQuery(target.substringAfter('?', ""))
        return EsploraRequest(method, decodePath(path), query, headers, body)
    }

    /** A blank line where the request line belongs is reported, not ignored. */
    private fun throwsEmptyLine(): Nothing =
        throw EsploraFailure.badRequest("The request started with an empty line.")

    private fun readBody(input: InputStream, length: Int): ByteArray {
        val bytes = ByteArray(length)
        var read = 0
        while (read < length) {
            val next = input.read(bytes, read, length - read)
            if (next < 0) throw EsploraFailure.badRequest("The request body ended early.")
            read += next
        }
        return bytes
    }

    private fun readLine(input: InputStream): String? {
        val builder = StringBuilder(64)
        while (true) {
            val next = input.read()
            if (next < 0) {
                if (builder.isEmpty()) return null
                throw EsploraFailure.badRequest("The request ended before its line did.")
            }
            if (next == '\n'.code) {
                if (builder.isNotEmpty() && builder[builder.length - 1] == '\r') {
                    builder.setLength(builder.length - 1)
                }
                return builder.toString()
            }
            builder.append(next.toChar())
            if (builder.length > MAX_LINE) throw EsploraFailure.badRequest("A request line is too long.")
        }
    }

    /**
     * Splits a target into its query parameters.
     *
     * Only the form this server answers is supported: `name=value` pairs
     * separated by `&`, percent-decoded. A parameter without `=` is kept with an
     * empty value, which is how `?mempool` would be read if a client sent it.
     */
    private fun parseQuery(raw: String): Map<String, String> {
        if (raw.isEmpty()) return emptyMap()
        val out = HashMap<String, String>()
        for (pair in raw.split('&')) {
            if (pair.isEmpty()) continue
            val name = percentDecode(pair.substringBefore('=')) ?: continue
            val value = percentDecode(pair.substringAfter('=', "")) ?: ""
            out[name] = value
        }
        return out
    }

    /**
     * Percent-decodes each path segment and leaves the separators alone: a hash
     * or an address never contains a slash, so decoding before splitting would
     * only make a crafted path look like a deeper one.
     */
    private fun decodePath(path: String): String {
        if (!path.contains('%')) return path
        return path.split('/').joinToString("/") { segment -> percentDecode(segment) ?: segment }
    }

    /** Decodes %XX escapes; a malformed escape is left as written. */
    fun percentDecode(text: String): String? {
        if (!text.contains('%')) return text
        val bytes = java.io.ByteArrayOutputStream(text.length)
        var position = 0
        while (position < text.length) {
            val character = text[position]
            if (character == '%' && position + 2 < text.length) {
                val high = Character.digit(text[position + 1], 16)
                val low = Character.digit(text[position + 2], 16)
                if (high >= 0 && low >= 0) {
                    bytes.write((high shl 4) or low)
                    position += 3
                    continue
                }
            }
            val encoded = character.toString().toByteArray(Charsets.UTF_8)
            bytes.write(encoded, 0, encoded.size)
            position++
        }
        return String(bytes.toByteArray(), Charsets.UTF_8)
    }

    /** The reason phrase for the status codes this server writes. */
    fun phrase(status: Int): String = when (status) {
        200 -> "OK"
        400 -> "Bad Request"
        404 -> "Not Found"
        405 -> "Method Not Allowed"
        413 -> "Payload Too Large"
        500 -> "Internal Server Error"
        501 -> "Not Implemented"
        503 -> "Service Unavailable"
        else -> if (status in 200..299) "OK" else "Error"
    }
}
