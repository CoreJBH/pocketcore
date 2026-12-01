package com.corejbh.pocketcore.electrum

import org.json.JSONArray
import org.json.JSONObject

/** A protocol error answered as a JSON-RPC error object. */
class ElectrumError(val code: Int, message: String) : Exception(message) {
    companion object {
        /** Electrum's own code for "the server refused the request", with a message. */
        const val SERVER = 1
        const val INVALID_REQUEST = -32600
        const val METHOD_NOT_FOUND = -32601
        const val INVALID_PARAMS = -32602
        const val INTERNAL = -32603

        fun invalidParams(message: String) = ElectrumError(INVALID_PARAMS, message)
    }
}

/** The current tip as a wallet needs it: a height and the 80-byte header, as hex. */
data class ElectrumTip(val height: Long, val hex: String)

/** A run of serialized headers, for `blockchain.block.headers`. */
data class ElectrumHeaders(val hex: String, val count: Int, val max: Int)

/**
 * Everything the protocol layer asks of the rest of the app.
 *
 * The protocol is written against this interface and not against the controller
 * so that the answers a wallet receives can be tested without an Android device,
 * a daemon or a socket: [ElectrumProtocolTest] hands in a table of canned
 * answers and checks the JSON that comes back.
 */
interface ElectrumBackend {

    /** The name shown by `server.version` and `server.features`. */
    val serverVersion: String

    /** Protocol version this server speaks. */
    val protocolVersion: String

    /** The text `server.banner` returns: what this server is and what it cannot do. */
    fun banner(): String

    /** True once a scan has produced something to serve. */
    fun isReady(): Boolean

    /** Height the index was built at, or null before the first scan. */
    fun pruningHeight(): Long?

    /** The genesis block hash of the chain the node runs, for `server.features`. */
    suspend fun genesisHash(): String?

    suspend fun status(scripthash: String): String?

    suspend fun history(scripthash: String): List<ElectrumHistoryEntry>

    suspend fun balance(scripthash: String): ElectrumBalance

    suspend fun unspent(scripthash: String): List<ElectrumUtxo>

    suspend fun tip(): ElectrumTip?

    suspend fun headerAt(height: Long): String?

    suspend fun headers(start: Long, count: Int): ElectrumHeaders?

    /** Raw transaction hex, or the daemon's verbose object when [verbose]. */
    suspend fun transactionGet(txid: String, verbose: Boolean): Any

    suspend fun broadcast(hex: String): String

    /** Fee in BTC/kB for confirmation within [blocks], or null when unknown. */
    suspend fun estimateFee(blocks: Int): Double?

    /** The node's relay fee in BTC/kB. */
    suspend fun relayFee(): Double?

    /** Fee histogram [[sat/vB, vsize], ...] for the wallet's fee slider. */
    suspend fun feeHistogram(): List<List<Double>>

    /** Merkle proof of [txid] in the block at [height], or null when unknown. */
    suspend fun merkle(txid: String, height: Long): JSONObject?

    /** True when the wallet's own script is one this server watches. */
    fun watches(scripthash: String): Boolean
}

/**
 * The subset of the Electrum (Stratum) protocol this server answers.
 *
 * Framing, subscriptions and connection lifetime live in [ElectrumServer]; this
 * class is only the mapping from a method name and its parameters to a JSON
 * value, and it is deliberately free of threads, sockets and Android types.
 *
 * The protocol version is 1.4: the one BlueWallet, Sparrow and Nunchuk all
 * speak, and the one that carries fee and balance information in the shape they
 * parse. Methods a client may probe but this server has nothing to say about
 * (`server.peers.subscribe`, `server.add_peer`) are answered honestly - an empty
 * peer list, a refusal to gossip - rather than with an error, because a wallet
 * that receives an error there decides the server is broken.
 */
class ElectrumProtocol(private val backend: ElectrumBackend) {

    /**
     * Answers one request. Throws [ElectrumError] for anything a client should
     * see as a JSON-RPC error, which [ElectrumServer] turns into an error object.
     */
    suspend fun handle(method: String, params: JSONArray): Any? = when (method) {
        "server.version" -> serverVersion(params)
        "server.banner" -> backend.banner()
        "server.ping" -> null
        "server.features" -> features()
        "server.donation_address" -> ""
        "server.peers.subscribe" -> JSONArray()
        "server.add_peer" -> false
        "blockchain.headers.subscribe" -> headersSubscribe()
        "blockchain.block.header" -> blockHeader(params)
        "blockchain.block.headers" -> blockHeaders(params)
        "blockchain.scripthash.subscribe" -> scripthashStatus(params)
        "blockchain.scripthash.unsubscribe" -> scripthashUnsubscribe(params)
        "blockchain.scripthash.get_history" -> scripthashHistory(params)
        "blockchain.scripthash.get_balance" -> scripthashBalance(params)
        "blockchain.scripthash.listunspent" -> scripthashUnspent(params)
        "blockchain.scripthash.get_mempool" -> scripthashMempool(params)
        "blockchain.transaction.get" -> transactionGet(params)
        "blockchain.transaction.broadcast" -> transactionBroadcast(params)
        "blockchain.transaction.get_merkle" -> transactionMerkle(params)
        "blockchain.transaction.id_from_pos" -> throw ElectrumError(
            ElectrumError.METHOD_NOT_FOUND,
            "id_from_pos is not served: ask for a transaction by txid instead"
        )
        "blockchain.estimatefee" -> estimateFee(params)
        "blockchain.relayfee" -> relayFee()
        "mempool.get_fee_histogram" -> feeHistogram()
        else -> throw ElectrumError(ElectrumError.METHOD_NOT_FOUND, "unknown method \"$method\"")
    }

    /** The scripthash a request subscribes to, or null for every other method. */
    fun subscribedScripthash(method: String, params: JSONArray): String? {
        if (method != "blockchain.scripthash.subscribe") return null
        return params.optString(0, "").takeIf { it.isNotEmpty() }
    }

    /**
     * The scripthash a request unsubscribes from, or null for every other method.
     *
     * The subscription itself lives on the connection ([ElectrumServer]), because
     * two wallets on two sockets subscribe independently: the protocol layer can
     * only say which script the call names, and the connection drops it from its
     * own table. Without that, a wallet that unsubscribed kept receiving
     * notifications for a script it had stopped watching.
     */
    fun unsubscribedScripthash(method: String, params: JSONArray): String? {
        if (method != "blockchain.scripthash.unsubscribe") return null
        return params.optString(0, "").takeIf { it.isNotEmpty() }
    }

    /**
     * The status of a script, asked outside a request: this is what a
     * subscription notification carries, and it must be the same value the
     * subscribe call returned for an unchanged history.
     */
    suspend fun statusOf(scripthash: String): String? = backend.status(scripthash)

    /** The current tip, for a `blockchain.headers.subscribe` notification. */
    suspend fun tipNow(): ElectrumTip? = backend.tip()

    fun subscribesHeaders(method: String): Boolean = method == "blockchain.headers.subscribe"

    // --- server.* ----------------------------------------------------------

    private fun serverVersion(params: JSONArray): Any {
        // The second parameter (the client's name and the versions it speaks) is
        // deliberately not used to negotiate: this server speaks 1.4 and every
        // wallet in use understands it. Answering with it keeps a handshake that
        // asked for a range or for a newer draft working instead of leaving the
        // wallet with nothing at all to say.
        return JSONArray().put(backend.serverVersion).put(backend.protocolVersion)
    }

    private suspend fun features(): JSONObject {
        val features = JSONObject()
        backend.genesisHash()?.let { features.put("genesis_hash", it) }
        features.put("hash_function", "sha256")
        features.put("server_version", backend.serverVersion)
        features.put("protocol_min", backend.protocolVersion)
        features.put("protocol_max", backend.protocolVersion)
        features.put("hosts", JSONObject())
        // The protocol's own way of saying "history below this height is not
        // there": a wallet that understands `pruning` can say so instead of
        // showing an empty history as if nothing had ever happened.
        val pruning = backend.pruningHeight()
        if (pruning != null && pruning > 0) features.put("pruning", pruning)
        return features
    }

    // --- headers -----------------------------------------------------------

    private suspend fun headersSubscribe(): JSONObject {
        val tip = backend.tip() ?: throw ElectrumError(ElectrumError.SERVER, "The node is not ready yet")
        return JSONObject().put("height", tip.height).put("hex", tip.hex)
    }

    private suspend fun blockHeader(params: JSONArray): String {
        val height = params.optLong(0, -1)
        if (height < 0) throw ElectrumError.invalidParams("height must be a positive number")
        // A checkpoint height asks for a merkle proof of the header against a
        // later header, which needs a header chain this server does not keep. A
        // plain string where the client expected an object would be parsed as a
        // failure much later and much less clearly, so the limitation is stated
        // here instead.
        val checkpoint = params.optLong(1, 0L)
        if (checkpoint > 0L) {
            throw ElectrumError(
                ElectrumError.SERVER,
                "Header checkpoints are not served by this server: ask for the header without a checkpoint height"
            )
        }
        return backend.headerAt(height)
            ?: throw ElectrumError(ElectrumError.SERVER, "Block $height is not available from this node")
    }

    private suspend fun blockHeaders(params: JSONArray): JSONObject {
        val start = params.optLong(0, -1)
        val count = params.optInt(1, 0)
        if (start < 0 || count < 0) throw ElectrumError.invalidParams("start and count must be positive")
        // Electrum caps a headers reply at 2016 at once; a wallet that asks for
        // more is told so by `count` and `max` rather than disconnected.
        val run = backend.headers(start, count.coerceAtMost(2016))
            ?: return JSONObject().put("count", 0).put("hex", "").put("max", 0)
        return JSONObject().put("count", run.count).put("hex", run.hex).put("max", run.max)
    }

    // --- scripthash --------------------------------------------------------

    private fun requireScripthash(params: JSONArray): String {
        val scripthash = params.optString(0, "").trim().lowercase()
        if (scripthash.length != 64 || !scripthash.all { it in '0'..'9' || it in 'a'..'f' }) {
            throw ElectrumError.invalidParams("scripthash must be 64 hexadecimal characters")
        }
        return scripthash
    }

    private suspend fun scripthashStatus(params: JSONArray): Any {
        val scripthash = requireScripthash(params)
        // A script no wallet registered is not an error: the client may be
        // asking about an address from a wallet it has not finished restoring.
        // The honest answer is "no history", which is null.
        return backend.status(scripthash) ?: JSONObject.NULL
    }

    /**
     * The protocol's answer to `blockchain.scripthash.unsubscribe`.
     *
     * Electrum answers `true` when the script was subscribed and `false` when it
     * was not. Whether this connection was subscribed is known by the connection,
     * not here, so the value is `true` after a valid request and the connection
     * removes the entry; a client that unsubscribed from something it had not
     * subscribed to is not told otherwise, because the outcome it asked for - not
     * being notified - is what it gets either way.
     */
    private fun scripthashUnsubscribe(params: JSONArray): Boolean {
        requireScripthash(params)
        return true
    }

    private suspend fun scripthashHistory(params: JSONArray): JSONArray {
        val scripthash = requireScripthash(params)
        val array = JSONArray()
        for (entry in backend.history(scripthash)) {
            array.put(
                JSONObject()
                    .put("tx_hash", entry.txid)
                    .put("height", entry.height)
            )
        }
        return array
    }

    private suspend fun scripthashBalance(params: JSONArray): JSONObject {
        val scripthash = requireScripthash(params)
        val balance = backend.balance(scripthash)
        return JSONObject()
            .put("confirmed", balance.confirmed)
            .put("unconfirmed", balance.unconfirmed)
    }

    private suspend fun scripthashUnspent(params: JSONArray): JSONArray {
        val scripthash = requireScripthash(params)
        val array = JSONArray()
        for (utxo in backend.unspent(scripthash)) {
            array.put(
                JSONObject()
                    .put("tx_hash", utxo.txid)
                    .put("tx_pos", utxo.vout)
                    .put("height", utxo.height)
                    .put("value", utxo.satoshis)
            )
        }
        return array
    }

    /** Protocol 1.2 shape, kept for clients that still ask before 1.4. */
    private suspend fun scripthashMempool(params: JSONArray): JSONArray {
        val scripthash = requireScripthash(params)
        val array = JSONArray()
        for (entry in backend.history(scripthash)) {
            if (entry.height != 0L) continue
            array.put(JSONObject().put("tx_hash", entry.txid).put("height", 0).put("fee", 0))
        }
        return array
    }

    // --- transactions ------------------------------------------------------

    private fun transactionId(params: JSONArray): String {
        val txid = params.optString(0, "").trim().lowercase()
        if (txid.length != 64 || !txid.all { it in '0'..'9' || it in 'a'..'f' }) {
            throw ElectrumError.invalidParams("txid must be 64 hexadecimal characters")
        }
        return txid
    }

    private suspend fun transactionGet(params: JSONArray): Any {
        val txid = transactionId(params)
        val verbose = when (val value = params.opt(1)) {
            is Boolean -> value
            is Number -> value.toInt() != 0
            else -> false
        }
        return backend.transactionGet(txid, verbose)
    }

    private suspend fun transactionBroadcast(params: JSONArray): String {
        val hex = params.optString(0, "").trim()
        if (hex.isEmpty()) throw ElectrumError.invalidParams("a raw transaction is required")
        if (hex.length % 2 != 0 || !hex.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) {
            throw ElectrumError.invalidParams("the raw transaction must be hexadecimal")
        }
        return backend.broadcast(hex.lowercase())
    }

    private suspend fun transactionMerkle(params: JSONArray): JSONObject {
        val txid = transactionId(params)
        val height = params.optLong(1, -1)
        if (height < 0) throw ElectrumError.invalidParams("a block height is required")
        return backend.merkle(txid, height)
            ?: throw ElectrumError(ElectrumError.SERVER, "Block $height is not available from this node")
    }

    // --- fees --------------------------------------------------------------

    private suspend fun estimateFee(params: JSONArray): Double {
        val blocks = params.optInt(0, 2).coerceIn(1, 1008)
        // -1 is the protocol's "I do not know", and it is the honest answer when
        // a young node has too little data for an estimate.
        return backend.estimateFee(blocks) ?: -1.0
    }

    private suspend fun relayFee(): Double = backend.relayFee() ?: 0.0

    private suspend fun feeHistogram(): JSONArray {
        val array = JSONArray()
        for (entry in backend.feeHistogram()) {
            array.put(JSONArray().put(entry.getOrElse(0) { 0.0 }).put(entry.getOrElse(1) { 0.0 }))
        }
        return array
    }
}
