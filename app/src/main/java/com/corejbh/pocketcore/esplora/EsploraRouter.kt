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
 * GET  /block/{hash}/status        {"in_best_chain", "height", "next_best"}
 * GET  /block/{hash}/header        plain 80-byte header hex
 * GET  /block/{hash}/raw           raw block bytes
 * GET  /block/{hash}/txids         JSON array of txids
 * GET  /tx/{txid}                  transaction JSON
 * GET  /tx/{txid}/hex              plain raw hex
 * GET  /tx/{txid}/raw              raw transaction bytes
 * GET  /tx/{txid}/status           {"confirmed": ...}
 * GET  /tx/{txid}/merkle-proof     {"block_height", "merkle", "pos"}
 * GET  /tx/{txid}/merkleblock-proof  BIP-37 MerkleBlock, as hex
 * GET  /tx/{txid}/outspend/{n}     {"spent": ..., "txid", "vin", "status"}
 * POST /tx                        raw hex body -> txid, or 400 with the node's reason
 * GET  /address/{addr}/txs         JSON array of transactions
 * GET  /address/{addr}/utxo        JSON array of unspent outputs
 * GET  /scripthash/{hash}/txs      the same, by scripthash
 * GET  /scripthash/{hash}/utxo     the same, by scripthash
 * GET  /fee-estimates              {"1": 2.0, "6": 1.0, ...} in sat/vB
 * ```
 *
 * A script's history is served in the three forms Esplora defines:
 * `/txs`, `/txs/mempool`, and `/txs/chain`. `esplora-client` (and so
 * `bdk_esplora`, which is what pages through a wallet's history) asks for the
 * next page as `/txs/chain/{last_seen_txid}` - a **path segment**, not a query
 * parameter - and honours `?last_seen_txid=` as well for the clients that send
 * it that way.
 *
 * An unknown path is a 404 with a sentence, a wrong method a 405 naming the one
 * that works, and a malformed hash a 400 - never an empty 200, because a wallet
 * that receives an empty list where it asked for a transaction concludes the
 * transaction does not exist.
 *
 * Every route here is also behind [EsploraAccess]: the request has to have named
 * this server by a loopback host and must not carry another site's `Origin`, so
 * a page in the phone's browser cannot read a balance through a rebound name or
 * broadcast a transaction with a form post (versionCode 30).
 */
class EsploraRouter(private val backend: EsploraBackend) {

    /** How many transactions one page of a script's history holds, as Esplora does. */
    private val pageSize = 25

    /** Which slice of a script's history a listing asks for. */
    private enum class TxFilter { ALL, CHAIN, MEMPOOL }

    suspend fun handle(request: EsploraRequest): EsploraResponse {
        // The same gate the reader applies, at the routing door as well: a
        // request that reaches this class by any other path is still answered
        // only when it named a loopback host and came from no other site
        // (versionCode 30).
        try {
            EsploraAccess.requireAllowed(request.headers)
        } catch (failure: EsploraFailure) {
            return EsploraResponse.text(failure.status, failure.message.orEmpty())
        }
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
            "status" -> EsploraResponse.json(backend.blockStatus(hash).toJson())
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
            // Two proofs of the same fact in two shapes, and both are asked for:
            // `esplora-client` reads the JSON branch above, while its
            // `get_merkle_block` - what `lightning-transaction-sync` calls to
            // confirm a channel's funding transaction - parses this one as a
            // BIP-37 MerkleBlock. A 404 here is `Ok(None)` to that client, and an
            // unconfirmed funding transaction never becomes a channel.
            "merkleblock-proof" -> EsploraResponse.okText(backend.merkleBlockProof(txid))
            "outspend" -> outspendRoute(request, segments, txid)
            else -> throw EsploraFailure.notFound(unknownPath(request.path))
        }
    }

    /**
     * `GET /tx/{txid}/outspend/{index}`: whether one output is spent.
     *
     * `lightning-transaction-sync` watches a channel's funding output this way,
     * so the index has to be the output's own and the answer has to be about
     * that output and no other. A missing index is a 400 rather than a guess at
     * output 0, and an index the transaction does not have is the backend's
     * 400: both mean the client asked for something that does not exist, which
     * no spent-or-not answer can express.
     */
    private suspend fun outspendRoute(
        request: EsploraRequest,
        segments: List<String>,
        txid: String
    ): EsploraResponse {
        if (segments.size < 4) {
            throw EsploraFailure.badRequest("An output index follows /tx/{txid}/outspend/.")
        }
        if (segments.size > 4) throw EsploraFailure.notFound(unknownPath(request.path))
        val index = segments[3].toIntOrNull()
            ?: throw EsploraFailure.badRequest(
                "An output index is a non-negative integer, not \"${segments[3]}\"."
            )
        if (index < 0) throw EsploraFailure.badRequest("An output index is a non-negative integer.")
        return EsploraResponse.json(backend.outputStatus(txid, index).toJson())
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
        if (segments[2] == "utxo") {
            if (segments.size > 3) throw EsploraFailure.notFound(unknownPath(request.path))
            val array = JSONArray()
            backend.scriptUtxos(scripthash).forEach { array.put(it.toJson()) }
            return EsploraResponse.json(array)
        }
        if (segments[2] != "txs") throw EsploraFailure.notFound(unknownPath(request.path))
        val filter = when (segments.getOrNull(3)) {
            null -> TxFilter.ALL
            "chain" -> TxFilter.CHAIN
            "mempool" -> TxFilter.MEMPOOL
            else -> throw EsploraFailure.notFound(unknownPath(request.path))
        }
        // The cursor `esplora-client` sends is a path segment of its own:
        // `/txs/chain/{last_seen_txid}`. It only belongs on the chain form -
        // `/txs/mempool` takes no page and `/txs` pages by starting over - so
        // anything else after it is a path this server does not have.
        val cursor = segments.getOrNull(4)
        if (cursor != null && (filter != TxFilter.CHAIN || segments.size != 5)) {
            throw EsploraFailure.notFound(unknownPath(request.path))
        }
        return listTransactions(scripthash, filter, cursor, request)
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
     * The cursor is honoured because `rust-esplora-client` pages through a
     * script by asking again with the last transaction it read: without it the
     * same page would be returned forever and a wallet would never finish a
     * scan. It arrives as the last path segment of `/txs/chain/{txid}` - the
     * form `bdk_esplora` uses - and as `?last_seen_txid=` for clients that send
     * it that way. A page holds [pageSize] transactions, and the
     * confirmed/unconfirmed split is what `/txs/chain` and `/txs/mempool` are
     * for.
     *
     * A cursor this history does not hold starts the listing at the beginning
     * again. That costs one repeated page and keeps a wallet moving: a cursor
     * can name a mempool transaction (which `/txs/chain` does not list) or a
     * transaction a reorganisation took out, and the alternative - an error, or
     * the same page forever - would either fail a sync or loop one.
     *
     * Entries whose transaction this pruned node no longer holds are left out and
     * counted in a `X-PocketCore-Missing-Txs` header: the order and the count of
     * the page are still meaningful, and `/utxo` - the answer a balance is built
     * from - is complete without any transaction being fetched at all.
     */
    private suspend fun listTransactions(
        scripthash: String,
        filter: TxFilter,
        cursor: String?,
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
        val lastSeen = cursor?.takeIf { it.isNotBlank() }
            ?: request.query["last_seen_txid"]?.takeIf { it.isNotBlank() }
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
            appendLine("GET /block/{hash} | /status | /header | /raw | /txids")
            appendLine("GET /tx/{txid} | /hex | /raw | /status | /merkle-proof | /merkleblock-proof | /outspend/{n}")
            appendLine("POST /tx  (raw transaction hex in the body)")
            appendLine("GET /address/{address}/txs | /utxo")
            appendLine("GET /scripthash/{scripthash}/txs | /utxo  (…/txs/chain/{last_seen_txid} pages)")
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
