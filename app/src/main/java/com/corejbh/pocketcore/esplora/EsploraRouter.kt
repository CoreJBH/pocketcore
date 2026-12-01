package com.corejbh.pocketcore.esplora

import com.corejbh.pocketcore.electrum.ElectrumHistoryEntry
import org.json.JSONArray
import org.json.JSONObject

/**
 * The Esplora API this server answers: which URL means what, and in which shape.
 *
 * The routes are exactly the ones `rust-esplora-client` (the library `ldk-node`
 * and several mobile wallets speak Esplora through) and `ZeroWallet` use, plus
 * the two list forms `/txs/chain` and `/txs/mempool` that client asks for when it
 * pages through a script's history:
 *
 * ```
 * GET  /blocks/tip/height          plain integer
 * GET  /blocks/tip/hash            plain 64-character hash
 * GET  /block-height/{height}      plain block hash
 * GET  /block/{hash}               block JSON
 * GET  /block/{hash}/header        plain 80-byte header hex
 * GET  /block/{hash}/raw           raw block bytes
 * GET  /block/{hash}/txids         JSON array of txids
 * GET  /tx/{txid}                  transaction JSON
 * GET  /tx/{txid}/hex              plain raw hex
 * GET  /tx/{txid}/raw              raw transaction bytes
 * GET  /tx/{txid}/status           {"confirmed": ...}
 * GET  /tx/{txid}/merkle-proof     {"block_height", "merkle", "pos"}
 * POST /tx                        raw hex body -> txid, or 400 with the node's reason
 * GET  /address/{addr}/txs         JSON array of transactions
 * GET  /address/{addr}/utxo        JSON array of unspent outputs
 * GET  /scripthash/{hash}/txs      the same, by scripthash
 * GET  /scripthash/{hash}/utxo     the same, by scripthash
 * GET  /fee-estimates              {"1": 2.0, "6": 1.0, ...} in sat/vB
 * ```
 *
 * An unknown path is a 404 with a sentence, a wrong method a 405 naming the one
 * that works, and a malformed hash a 400 - never an empty 200, because a wallet
 * that receives an empty list where it asked for a transaction concludes the
 * transaction does not exist.
 */
class EsploraRouter(private val backend: EsploraBackend) {

    /** How many transactions one page of a script's history holds, as Esplora does. */
    private val pageSize = 25

    /** Which slice of a script's history a listing asks for. */
    private enum class TxFilter { ALL, CHAIN, MEMPOOL }

    suspend fun handle(request: EsploraRequest): EsploraResponse {
        val segments = request.path.split('/').filter { it.isNotEmpty() }
        if (segments.isEmpty()) return indexPage()
        return try {
            route(request, segments)
        } catch (failure: EsploraFailure) {
            EsploraResponse.text(failure.status, failure.message.orEmpty())
        }
    }

    // --- Routes -------------------------------------------------------------

    private suspend fun route(request: EsploraRequest, segments: List<String>): EsploraResponse {
        return when (segments[0]) {
            "blocks" -> tipRoute(request, segments)
            "block-height" -> blockHeightRoute(request, segments)
            "block" -> blockRoute(request, segments)
            "tx" -> transactionRoute(request, segments)
            "address" -> scriptRoute(request, segments, byAddress = true)
            "scripthash" -> scriptRoute(request, segments, byAddress = false)
            "fee-estimates" -> feeRoute(request, segments)
            else -> EsploraResponse.notFound(unknownPath(request.path))
        }
    }

    private suspend fun tipRoute(request: EsploraRequest, segments: List<String>): EsploraResponse {
        requireMethod(request, "GET")
        if (segments.size < 3 || segments[1] != "tip") {
            throw EsploraFailure.notFound(unknownPath(request.path))
        }
        return when (segments[2]) {
            "height" -> {
                val height = backend.tipHeight()
                    ?: throw EsploraFailure.unavailable("The node has not reported a chain tip yet.")
                EsploraResponse.okText(height.toString())
            }
            "hash" -> {
                val hash = backend.tipHash()
                    ?: throw EsploraFailure.unavailable("The node has not reported a chain tip yet.")
                EsploraResponse.okText(hash)
            }
            else -> throw EsploraFailure.notFound(unknownPath(request.path))
        }
    }

    private suspend fun blockHeightRoute(request: EsploraRequest, segments: List<String>): EsploraResponse {
        requireMethod(request, "GET")
        if (segments.size != 2) throw EsploraFailure.notFound(unknownPath(request.path))
        val height = segments[1].toLongOrNull()
            ?: throw EsploraFailure.badRequest("A block height is a non-negative integer, not \"${segments[1]}\".")
        if (height < 0) throw EsploraFailure.badRequest("A block height is a non-negative integer.")
        return EsploraResponse.okText(backend.blockHashAt(height))
    }

    private suspend fun blockRoute(request: EsploraRequest, segments: List<String>): EsploraResponse {
        requireMethod(request, "GET")
        if (segments.size < 2) throw EsploraFailure.notFound(unknownPath(request.path))
        val hash = requireHash(segments[1], "block hash")
        if (segments.size == 2) return EsploraResponse.json(backend.block(hash))
        return when (segments[2]) {
            "header" -> EsploraResponse.okText(backend.blockHeader(hash))
            "raw" -> EsploraResponse.binary(backend.rawBlock(hash))
            "txids" -> EsploraResponse.json(JSONArray().apply { backend.blockTxids(hash).forEach { put(it) } })
            else -> throw EsploraFailure.notFound(unknownPath(request.path))
        }
    }

    private suspend fun transactionRoute(request: EsploraRequest, segments: List<String>): EsploraResponse {
        if (segments.size == 1) {
            if (request.method == "POST") return broadcast(request)
            requireMethod(request, "GET", "POST")
            throw EsploraFailure.badRequest("A transaction id follows /tx/.")
        }
        requireMethod(request, "GET")
        val txid = requireHash(segments[1], "transaction id")
        if (segments.size == 2) return EsploraResponse.json(backend.transaction(txid))
        return when (segments[2]) {
            "hex" -> EsploraResponse.okText(backend.transactionHex(txid))
            "raw" -> EsploraResponse.binary(hexBytes(backend.transactionHex(txid)))
            "status" -> EsploraResponse.json(backend.transactionStatus(txid).toJson())
            "merkle-proof" -> EsploraResponse.json(backend.merkleProof(txid).toJson())
            else -> throw EsploraFailure.notFound(unknownPath(request.path))
        }
    }

    private suspend fun scriptRoute(
        request: EsploraRequest,
        segments: List<String>,
        byAddress: Boolean
    ): EsploraResponse {
        requireMethod(request, "GET")
        if (segments.size < 3) throw EsploraFailure.notFound(unknownPath(request.path))
        val scripthash = if (byAddress) {
            backend.scripthashOf(segments[1])
                ?: throw EsploraFailure.badRequest(
                    "\"${segments[1]}\" is not an address on the chain this node runs."
                )
        } else {
            requireHash(segments[1], "scripthash")
        }
        val filter = when (segments.getOrNull(3)) {
            null -> TxFilter.ALL
            "chain" -> TxFilter.CHAIN
            "mempool" -> TxFilter.MEMPOOL
            else -> throw EsploraFailure.notFound(unknownPath(request.path))
        }
        return when (segments[2]) {
            "utxo" -> {
                val array = JSONArray()
                backend.scriptUtxos(scripthash).forEach { array.put(it.toJson()) }
                EsploraResponse.json(array)
            }
            "txs" -> listTransactions(scripthash, filter, request)
            else -> throw EsploraFailure.notFound(unknownPath(request.path))
        }
    }

    private suspend fun feeRoute(request: EsploraRequest, segments: List<String>): EsploraResponse {
        requireMethod(request, "GET")
        if (segments.size != 1) throw EsploraFailure.notFound(unknownPath(request.path))
        val map = backend.feeEstimates()
        val json = JSONObject()
        // Written by ascending target: a JSON object has no order, but a stable
        // one makes two answers comparable in a log.
        for (target in map.keys.sorted()) json.put(target.toString(), map.getValue(target))
        return EsploraResponse.json(json)
    }

    // --- Handlers -----------------------------------------------------------

    /**
     * `POST /tx`: the raw transaction is in the body as hex.
     *
     * The answer is the txid as plain text on success, and the node's own
     * rejection reason with a 400 on failure - that sentence is what the wallet
     * shows its user, so it is passed through rather than replaced.
     */
    private suspend fun broadcast(request: EsploraRequest): EsploraResponse {
        val hex = request.bodyText()
        if (hex.isEmpty()) throw EsploraFailure.badRequest("The request body is empty; send the raw transaction as hex.")
        if (hex.length % 2 != 0 || hex.any { Character.digit(it, 16) < 0 }) {
            throw EsploraFailure.badRequest("The request body is not a transaction in hex.")
        }
        return EsploraResponse.okText(backend.broadcast(hex))
    }

    /**
     * A script's transactions, in the order Esplora lists them: confirmed by
     * height, then the mempool.
     *
     * `last_seen_txid` is honoured because `rust-esplora-client` pages through a
     * script by asking again with the last transaction it read: without it the
     * same page would be returned forever and the wallet would never finish. A
     * page holds [pageSize] transactions, and the confirmed/unconfirmed split is
     * what `/txs/chain` and `/txs/mempool` are for.
     *
     * Entries whose transaction this pruned node no longer holds are left out and
     * counted in a `X-PocketCore-Missing-Txs` header: the order and the count of
     * the page are still meaningful, and `/utxo` - the answer a balance is built
     * from - is complete without any transaction being fetched at all.
     */
    private suspend fun listTransactions(
        scripthash: String,
        filter: TxFilter,
        request: EsploraRequest
    ): EsploraResponse {
        val history = backend.scriptHistory(scripthash)
        val ordered = history.sortedWith(
            compareBy<ElectrumHistoryEntry> { if (it.height == 0L) Long.MAX_VALUE else it.height }
                .thenBy { it.txid }
        )
        val wanted = when (filter) {
            TxFilter.ALL -> ordered
            TxFilter.CHAIN -> ordered.filter { it.height > 0 }
            TxFilter.MEMPOOL -> ordered.filter { it.height == 0L }
        }
        val lastSeen = request.query["last_seen_txid"]?.takeIf { it.isNotBlank() }
        val start = if (lastSeen == null) {
            0
        } else {
            val position = wanted.indexOfFirst { it.txid == lastSeen }
            if (position < 0) 0 else position + 1
        }
        val page = wanted.drop(start).take(pageSize)

        val array = JSONArray()
        var missing = 0
        for (entry in page) {
            try {
                array.put(backend.transaction(entry.txid))
            } catch (failure: EsploraFailure) {
                if (failure.status != 404) throw failure
                missing++
            }
        }
        val headers = if (missing > 0) {
            listOf("X-PocketCore-Missing-Txs" to missing.toString())
        } else {
            emptyList()
        }
        return EsploraResponse(
            status = 200,
            contentType = EsploraResponse.JSON,
            body = array.toString().toByteArray(Charsets.UTF_8),
            extraHeaders = headers
        )
    }

    /**
     * A plain-text index at `/`, so a person who opens the address in a browser
     * sees what this server is instead of a 404. It names the limitation and the
     * handful of URLs a wallet uses, nothing more.
     */
    private fun indexPage(): EsploraResponse = EsploraResponse.okText(
        buildString {
            appendLine("${backend.serverVersion} - local Esplora server")
            appendLine("This phone's own Bitcoin node, served over 127.0.0.1 only.")
            appendLine()
            appendLine("GET /blocks/tip/height")
            appendLine("GET /blocks/tip/hash")
            appendLine("GET /block-height/{height}")
            appendLine("GET /block/{hash} | /block/{hash}/header | /block/{hash}/raw | /block/{hash}/txids")
            appendLine("GET /tx/{txid} | /tx/{txid}/hex | /tx/{txid}/raw | /tx/{txid}/status | /tx/{txid}/merkle-proof")
            appendLine("POST /tx  (raw transaction hex in the body)")
            appendLine("GET /address/{address}/txs | /address/{address}/utxo")
            appendLine("GET /scripthash/{scripthash}/txs | /scripthash/{scripthash}/utxo")
            appendLine("GET /fee-estimates")
            appendLine()
            append(PRUNED_NOTE)
        }
    )

    // --- Helpers ------------------------------------------------------------

    private fun unknownPath(path: String): String =
        "No endpoint at $path on this server. GET / lists the ones it serves."

    private fun requireMethod(request: EsploraRequest, vararg allowed: String) {
        if (allowed.any { it == request.method }) return
        // HEAD is the same request as GET without a body - that is how HTTP
        // defines it - so a route that serves GET serves HEAD too. A browser or a
        // `curl -I` then sees the status and the length instead of a 405.
        if (request.method == "HEAD" && allowed.any { it == "GET" }) return
        throw EsploraFailure.methodNotAllowed(allowed.joinToString(" or "))
    }

    private fun requireHash(text: String, what: String): String {
        if (text.length != 64 || text.any { Character.digit(it, 16) < 0 }) {
            throw EsploraFailure.badRequest("\"$text\" is not a $what: 64 hex characters are expected.")
        }
        return text.lowercase()
    }

    private fun hexBytes(hex: String): ByteArray {
        if (hex.length % 2 != 0) throw EsploraFailure.serverError("The node returned an odd-length transaction.")
        val out = ByteArray(hex.length / 2)
        for (index in out.indices) {
            val high = Character.digit(hex[index * 2], 16)
            val low = Character.digit(hex[index * 2 + 1], 16)
            if (high < 0 || low < 0) throw EsploraFailure.serverError("The node returned a transaction that is not hex.")
            out[index] = ((high shl 4) or low).toByte()
        }
        return out
    }

    companion object {
        /**
         * The sentence the screen and the index page carry: what a pruned node
         * can and cannot answer, in one line.
         */
        const val PRUNED_NOTE =
            "Pruned node: serves tip blocks, mempool & tracked UTXOs; history before pruned blocks is unavailable"
    }
}
