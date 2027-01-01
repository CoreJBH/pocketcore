package com.corejbh.pocketcore.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.Base64

/** Thrown when bitcoind answers with a JSON-RPC error object. */
class RpcException(val code: Int, message: String) : Exception(message)

/**
 * Error codes the app decides on.
 *
 * The negative values are Bitcoin Core's own (`src/rpc/protocol.h` v32.1);
 * [TRANSPORT] is not: the HTTP exchange itself failed, which is a different
 * fact from "Core answered and refused". An earlier build reported both as -1,
 * so a node that answered RPC_MISC_ERROR was read as unreachable (and the other
 * way round), and the startup warm-up branch could hide a real error. The value
 * sits outside Core's numbering, so no server-side error can collide with it.
 */
object RpcCode {
    /** `RPC_MISC_ERROR`: Core answered, and the answer was an error. */
    const val MISC = -1

    /** `RPC_IN_WARMUP`: Core is still loading and is not ready for this call. */
    const val IN_WARMUP = -28

    /** No HTTP answer: connection refused, reset or timed out. Not a Core code. */
    const val TRANSPORT = -1000
}

/**
 * Parameters of one `getrawtransaction` call.
 *
 * Verbosity 2 - not the boolean `true` - is what carries each input's `prevout`
 * and therefore the input values: without them the input total is unknown and
 * the screen has no fee to show. A block hash given by the caller pins the
 * lookup to that block (versionCode 20).
 */
internal fun rawTransactionParams(txid: String, blockHash: String?): List<Any?> =
    if (blockHash.isNullOrBlank()) {
        listOf(txid, 2)
    } else {
        listOf(txid, 2, blockHash)
    }

/**
 * Upper bound on one RPC reply, in bytes.
 *
 * The largest honest reply this client asks for is a block as hex: 4 MB of block
 * is 8 MB of hex, plus the JSON around it. Sixteen megabytes covers that with
 * room to spare and still keeps a reply from filling the heap: the reader used
 * to read whatever the socket held, and a process on the port that answered
 * with an endless body was an OutOfMemoryError in an app already running a node
 * (versionCode 29).
 */
internal const val MAX_RPC_REPLY_BYTES = 16 * 1024 * 1024

/**
 * Reads one reply into text, refusing to hold more than [MAX_RPC_REPLY_BYTES].
 *
 * Throws [RpcException] with [RpcCode.TRANSPORT] when the cap is passed, which a
 * caller treats like any other broken exchange: the request failed, and the
 * caller's next poll asks again.
 */
internal fun readBoundedReply(stream: java.io.InputStream?): String {
    if (stream == null) return ""
    val out = java.io.ByteArrayOutputStream(32 * 1024)
    val buffer = ByteArray(16 * 1024)
    stream.use { input ->
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            if (out.size() + read > MAX_RPC_REPLY_BYTES) {
                throw RpcException(
                    RpcCode.TRANSPORT,
                    "The node's reply is larger than ${MAX_RPC_REPLY_BYTES / (1024 * 1024)} MB."
                )
            }
            out.write(buffer, 0, read)
        }
    }
    return String(out.toByteArray(), StandardCharsets.UTF_8)
}

/**
 * Minimal blocking JSON-RPC client for the local daemon.
 *
 * Only loopback HTTP is used; the app's network security config permits
 * cleartext for 127.0.0.1 alone. Every call opens its own connection, so a long
 * running call (a descriptor scan, a snapshot dump) never blocks the polling
 * loop.
 */
class RpcClient(
    /** Loopback port this client speaks to; the caller checks who listens on it. */
    val port: Int,
    private val user: String,
    private val password: String
) {

    private val auth: String
        get() = "Basic " + Base64.getEncoder()
            .encodeToString("$user:$password".toByteArray(StandardCharsets.UTF_8))

    suspend fun call(
        method: String,
        params: List<Any?> = emptyList(),
        timeoutMs: Int = 10_000
    ): Any? = withContext(Dispatchers.IO) {
        val body = JSONObject().apply {
            put("jsonrpc", "1.0")
            put("id", "pocketcore")
            put("method", method)
            put("params", JSONArray(params))
        }.toString()

        val connection = (URL("http://127.0.0.1:$port/").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 4_000
            readTimeout = timeoutMs
            doOutput = true
            // A loopback daemon answers this request itself: it never redirects,
            // and a reply that said it did would be a reason to stop, not to
            // follow it to another host with the credentials attached.
            instanceFollowRedirects = false
            useCaches = false
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Authorization", auth)
        }

        try {
            connection.outputStream.use { it.write(body.toByteArray(StandardCharsets.UTF_8)) }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val text = readBoundedReply(stream)
            val envelope = if (text.isBlank()) {
                JSONObject()
            } else {
                runCatching { JSONObject(text) }.getOrElse {
                    throw RpcException(code, "Unexpected reply from the process on port $port")
                }
            }
            val error = envelope.optJSONObject("error")
            if (error != null) {
                throw RpcException(error.optInt("code"), error.optString("message", "RPC error"))
            }
            if (code !in 200..299) throw RpcException(code, "HTTP $code from bitcoind")
            envelope.opt("result")
        } catch (error: RpcException) {
            throw error
        } catch (error: IOException) {
            throw RpcException(RpcCode.TRANSPORT, error.message ?: "Cannot reach bitcoind")
        } finally {
            connection.disconnect()
        }
    }

    // --- Node status -------------------------------------------------------

    suspend fun blockchainInfo(): BlockchainInfo =
        BlockchainInfo.from(call("getblockchaininfo").asObject())

    suspend fun networkInfo(): NetworkInfo =
        NetworkInfo.from(call("getnetworkinfo").asObject())

    suspend fun mempoolInfo(): MempoolInfo =
        MempoolInfo.from(call("getmempoolinfo").asObject())

    /**
     * The P2P layer's byte counters.
     *
     * Read once a second by the pulse sampler; the answer is two 64-bit values
     * and the daemon's clock, so this is the cheapest call the app makes.
     */
    suspend fun netTotals(): NetTotals =
        NetTotals.from(call("getnettotals").asObject())

    suspend fun peers(): List<PeerInfo> {
        val result = call("getpeerinfo") as? JSONArray ?: return emptyList()
        return PeerInfo.list(result)
    }

    /**
     * Turns log categories on (debug level) or off, at runtime.
     *
     * The NODE tab's pulse card reads `debug.log` for the P2P messages Core
     * exchanges with peers (`net`) and for the transactions it accepts
     * (`mempool`). Both are off by default in Core 32.1 and both are loud: a
     * synced node with peers writes several lines a second, which no phone
     * should spend on a card nobody is looking at. So the categories are asked
     * for when the card is on screen and dropped when it is not - Core keeps
     * writing for a while after it is asked, and that is the only cost left.
     *
     * The reply is Core's category table; a caller that gets an exception knows
     * the change did not happen (see [NodeController.syncPulseLog]).
     */
    suspend fun setLogCategories(include: List<String>, exclude: List<String>): JSONObject =
        call("logging", listOf(JSONArray(include), JSONArray(exclude))).asObject()

    suspend fun uptime(): Long = (call("uptime") as? Number)?.toLong() ?: 0L

    /**
     * `setnetworkactive`: the P2P network on or off, the running daemon untouched.
     *
     * The thermal guard's only lever ([ThermalGuard]) - it disconnects the peers
     * and stops downloading without stopping the node, so the blocks already on
     * disk keep being verified while the phone cools. A short timeout: the call
     * is made while the daemon may be busy connecting a block, and a guard tick
     * that blocks for ten seconds would be a guard that does not tick.
     *
     * The reply is Core's boolean - the state the network is in now - or null if
     * Core did not answer with one. A caller that receives an exception knows the
     * state was not changed, and the next tick asks again.
     */
    suspend fun setNetworkActive(active: Boolean): Boolean? =
        call("setnetworkactive", listOf(active), timeoutMs = 5_000) as? Boolean

    suspend fun chainStates(): List<ChainStateInfo> =
        ChainStateInfo.list(call("getchainstates").asObject())

    suspend fun stop(): Any? = call("stop", timeoutMs = 20_000)

    /** Used to retire an orphan daemon that still holds the RPC port. */
    suspend fun stopQuick(timeoutMs: Int = 1_500): Boolean = runCatching {
        call("stop", timeoutMs = timeoutMs)
        true
    }.getOrDefault(false)

    // --- AssumeUTXO --------------------------------------------------------

    suspend fun loadTxOutSet(path: String): JSONObject =
        call("loadtxoutset", listOf(path), timeoutMs = 120_000).asObject()

    suspend fun txOutSetInfo(): JSONObject? = runCatching {
        call("gettxoutsetinfo").asObject()
    }.getOrNull()

    // --- Peer actions ------------------------------------------------------

    /** Core 32.1 takes the address first: disconnectnode "host:port". */
    suspend fun disconnectNode(address: String): Any? =
        call("disconnectnode", listOf(address))

    suspend fun setBan(subnet: String, command: String = "add", banTime: Long = 86_400L): Any? =
        call("setban", listOf(subnet, command, banTime))

    // --- Block and transaction explorer -----------------------------------

    suspend fun blockHash(height: Long): String =
        call("getblockhash", listOf(height)).asString()

    suspend fun blockHeader(hash: String): JSONObject =
        call("getblockheader", listOf(hash, true), timeoutMs = 20_000).asObject()

    /** Verbosity 2: the block with every transaction fully expanded. */
    suspend fun block(hash: String): JSONObject =
        call("getblock", listOf(hash, 2), timeoutMs = 60_000).asObject()

    /**
     * A block with its transaction ids but not their bodies (verbosity 1).
     *
     * This is the form the Esplora server answers `/block/{hash}` and
     * `/block/{hash}/txids` from: it carries the identity and the measurements of
     * the block (`size`, `weight`, `nTx`, the merkle root) without the megabytes
     * of transaction JSON a phone would have to tokenize for a number it only
     * counts.
     */
    suspend fun blockVerbose(hash: String): JSONObject =
        call("getblock", listOf(hash, 1), timeoutMs = 60_000).asObject()

    /**
     * A transaction with its inputs expanded (verbosity 2, [rawTransactionParams]).
     */
    suspend fun rawTransaction(txid: String, blockHash: String? = null): JSONObject =
        call("getrawtransaction", rawTransactionParams(txid, blockHash), timeoutMs = 30_000).asObject()

    suspend fun sendRawTransaction(hex: String): String =
        call("sendrawtransaction", listOf(hex), timeoutMs = 30_000).asString()

    /**
     * The node's own reading of a raw transaction, before it is sent.
     *
     * `decoderawtransaction` names every output's address and value without
     * needing the transaction to exist anywhere: it is what the broadcast card
     * shows the user before BROADCAST sends anything (versionCode 29).
     */
    suspend fun decodeRawTransaction(hex: String): JSONObject =
        call("decoderawtransaction", listOf(hex), timeoutMs = 20_000).asObject()

    /**
     * Whether the node would accept a transaction into its mempool.
     *
     * `testmempoolaccept` returns one object per input: `allowed`, the `txid`, the
     * `vsize` and the `fees.base` the transaction would pay, or the
     * `reject-reason` it would be refused with. Nothing is relayed and the
     * mempool is not changed - the transaction is only validated.
     */
    suspend fun testMempoolAccept(hex: String): JSONObject {
        val array = call("testmempoolaccept", listOf(JSONArray().put(hex)), timeoutMs = 30_000) as? JSONArray
        return array?.optJSONObject(0) ?: JSONObject()
    }

    // --- Electrum server ---------------------------------------------------

    /**
     * The addresses a descriptor derives, in index order.
     *
     * This is how the local Electrum server turns a wallet's public descriptor
     * into the scriptPubKeys it has to watch: the node expands the descriptor
     * itself, so the addresses are the very ones `scantxoutset` will find coins
     * for, and nothing in the app has to implement BIP32 arithmetic to agree
     * with it. A ranged descriptor needs the range; Core refuses one without it
     * ("Range must be specified for a ranged descriptor").
     */
    suspend fun deriveAddresses(descriptor: String, range: IntRange? = null): List<String> {
        val params: List<Any?> = if (range == null) {
            listOf(descriptor)
        } else {
            listOf(descriptor, JSONArray().put(range.first).put(range.last))
        }
        val result = call("deriveaddresses", params, timeoutMs = 60_000)
        val array = result as? JSONArray ?: return emptyList()
        return buildList {
            for (index in 0 until array.length()) {
                array.optString(index, "").takeIf { it.isNotBlank() }?.let { add(it) }
            }
        }
    }

    /** A block as raw bytes, as the hex the parser in the Electrum server reads. */
    suspend fun blockHex(hash: String): String =
        call("getblock", listOf(hash, 0), timeoutMs = 60_000).asString()

    /** The txids of a block, in block order (verbosity 1). */
    suspend fun blockTxids(hash: String): List<String> =
        blockTxidList(call("getblock", listOf(hash, 1), timeoutMs = 60_000))

    private fun blockTxidList(result: Any?): List<String> {
        val object0 = result as? JSONObject ?: return emptyList()
        val array = object0.optJSONArray("tx") ?: return emptyList()
        return buildList {
            for (index in 0 until array.length()) {
                array.optString(index, "").takeIf { it.isNotBlank() }?.let { add(it) }
            }
        }
    }

    /** The 80-byte header of a block, as hex, for `blockchain.block.header`. */
    suspend fun headerHex(hash: String): String =
        call("getblockheader", listOf(hash, false)).asString()

    /** Every transaction waiting in the mempool, by txid. */
    suspend fun rawMempool(): List<String> {
        val array = call("getrawmempool", listOf(false), timeoutMs = 30_000) as? JSONArray ?: return emptyList()
        return buildList {
            for (index in 0 until array.length()) {
                array.optString(index, "").takeIf { it.isNotBlank() }?.let { add(it) }
            }
        }
    }

    /**
     * Which mempool transaction spends each of [outpoints], when one does.
     *
     * The Electrum server has to know that one of the wallet's coins left, and
     * by which transaction, without reading the whole mempool: Core answers
     * exactly that for a list of outpoints in one call (version 25 and later),
     * and an outpoint nothing spends is simply returned without a spending txid.
     *
     * Returns outpoint (as "txid:vout") -> spending txid.
     */
    suspend fun spendingPrevout(outpoints: List<Pair<String, Int>>): Map<String, String> {
        if (outpoints.isEmpty()) return emptyMap()
        val params = JSONArray()
        for ((txid, vout) in outpoints) {
            params.put(JSONObject().put("txid", txid).put("vout", vout))
        }
        val result = call("gettxspendingprevout", listOf(params), timeoutMs = 20_000) as? JSONArray
            ?: return emptyMap()
        val out = HashMap<String, String>(result.length())
        for (index in 0 until result.length()) {
            val item = result.optJSONObject(index) ?: continue
            val txid = item.optString("txid", "")
            val vout = item.optInt("vout", -1)
            val spending = item.optString("spendingtxid", "")
            if (txid.isBlank() || spending.isBlank()) continue
            out["$txid:$vout"] = spending
        }
        return out
    }

    /** `getrawtransaction` as raw hex, pinned to [blockHash] when one is given. */
    suspend fun rawTransactionHex(txid: String, blockHash: String? = null): String {
        val params: List<Any?> = if (blockHash.isNullOrBlank()) listOf(txid, 0) else listOf(txid, 0, blockHash)
        return call("getrawtransaction", params, timeoutMs = 30_000).asString()
    }

    /**
     * The coin at an outpoint from the node's UTXO set, or null when there is
     * none - which is what "spent" means.
     *
     * `includeMempool` is on so an output a mempool transaction spends reads as
     * spent before its block exists; a null is not proof that the outpoint ever
     * existed, which is why the caller checks the transaction first.
     */
    suspend fun txOut(txid: String, vout: Int, includeMempool: Boolean = true): JSONObject? =
        call("gettxout", listOf(txid, vout, includeMempool)) as? JSONObject

    /**
     * The node's fee estimate for [blocks] confirmations, in BTC/kB, or null
     * when it has too little data to give one.
     */
    suspend fun estimateSmartFee(blocks: Int): Double? {
        val result = runCatching { call("estimatesmartfee", listOf(blocks)) }.getOrNull() as? JSONObject
            ?: return null
        if (!result.has("feerate")) return null
        return result.optDouble("feerate").takeIf { it > 0.0 }
    }

    // --- Watch-only descriptors -------------------------------------------

    suspend fun descriptorInfo(descriptor: String): DescriptorInfo =
        DescriptorInfo.from(call("getdescriptorinfo", listOf(descriptor)).asObject())

    /**
     * Starts a UTXO scan. The call returns only when the scan finishes, which
     * can take minutes on a phone; the caller polls [scanStatus] meanwhile.
     */
    suspend fun scanTxOutSet(descriptor: String, isRange: Boolean): JSONObject {
        val scanObject = JSONObject().apply {
            put("desc", descriptor)
            if (isRange) put("range", JSONArray().put(0).put(Descriptors.RANGE_END))
        }
        return scanTxOutSet(JSONArray().put(scanObject))
    }

    /** Progress and best-block information of a scan that is still running. */
    suspend fun scanStatus(): JSONObject =
        call("scantxoutset", listOf("status"), timeoutMs = 10_000).asObject()

    /**
     * Starts a UTXO scan over several descriptors at once.
     *
     * `scantxoutset` accepts a list of scan objects and walks the UTXO set once
     * for all of them, which is what the local Electrum server needs: every
     * wallet it answers for is scanned in one pass instead of one walk per
     * wallet. Each object is `{"desc": ..., "range": [0, n]}` for a ranged
     * descriptor and `{"desc": ...}` for one with a fixed path.
     */
    suspend fun scanTxOutSet(objects: JSONArray): JSONObject = scanTurns.scan { startScan(objects) }

    private suspend fun startScan(objects: JSONArray): JSONObject =
        call(
            "scantxoutset",
            listOf("start", objects),
            timeoutMs = 60 * 60 * 1000
        ).asObject()

    suspend fun scanAbort(): Any? = call("scantxoutset", listOf("abort"), timeoutMs = 10_000)

    /**
     * Makes Core write its coins to the disk, and returns the height they are at.
     *
     * Core has no command for that, but it does so before it looks through them, and
     * keeps its cache. So a search for nothing is started and ended again at once:
     * looking through all coins would take a phone many minutes. Null while a scan of
     * the owner is under way (see [ScanTurns]).
     */
    suspend fun writeCoins(): Long? = scanTurns.save {
        coroutineScope {
            val search = async { startScan(JSONArray()) }
            // An "abort" that comes before Core is done writing is forgotten by Core
            // when the search begins, so it is repeated.
            while (withTimeoutOrNull(300) { search.join() } == null) runCatching { scanAbort() }
            search.await().optLong("height")
        }
    }

    // --- UTXO snapshot export ----------------------------------------------

    /**
     * Writes the UTXO set to [path] with `dumptxoutset`.
     *
     * [path] is absolute, so Core does not resolve it against its datadir;
     * [rollbackHeight] null means the current tip (`latest`). Core refuses a
     * file that already exists and writes `<path>.incomplete` while it works, so
     * the caller clears both first and again afterwards.
     *
     * The call returns only when the dump is complete, which on a phone can
     * take minutes, so the read timeout is long rather than the default.
     */
    suspend fun dumpTxOutSet(
        path: String,
        rollbackHeight: Long? = null,
        timeoutMs: Int = DUMP_TIMEOUT_MS
    ): JSONObject = call(
        "dumptxoutset",
        dumpTxOutSetParams(path, rollbackHeight),
        timeoutMs = timeoutMs
    ).asObject()

    private fun Any?.asObject(): JSONObject = this as? JSONObject ?: JSONObject()

    private fun Any?.asString(): String = when (this) {
        is String -> this
        null -> ""
        else -> toString()
    }

    private companion object {
        /**
         * `dumptxoutset` runs for as long as the chainstate walk takes. On a
         * phone that is minutes even for a snapshot of a pruned node, so the
         * read timeout is two hours: a shorter one would fail a dump that is
         * still making progress.
         */
        const val DUMP_TIMEOUT_MS = 2 * 60 * 60 * 1000

        /** One for the app: every client talks to the same daemon. */
        val scanTurns = ScanTurns()
    }
}
