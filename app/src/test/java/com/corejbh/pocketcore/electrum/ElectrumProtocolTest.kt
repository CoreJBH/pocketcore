package com.corejbh.pocketcore.electrum

import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The protocol layer with the node taken out.
 *
 * Every method a wallet calls is checked against the JSON shape the protocol
 * specifies, and against the two answers that matter most when something is
 * wrong: an unknown method is an error object and not a dropped connection, and
 * a request for a script this server does not watch is an empty history rather
 * than a failure. The backend is a table of canned answers, so a test failure
 * here means the server said the wrong thing - never that a node was unavailable.
 */
class ElectrumProtocolTest {

    private val scripthash = "ab".repeat(32)

    private inner class FakeBackend : ElectrumBackend {
        override val serverVersion = "PocketCore 1.2.0"
        override val protocolVersion = "1.4"
        var ready = true
        var pruning: Long? = 812_345
        var genesis: String? = "000000000019d6689c085ae165831e934ff763ae46a2a6c172b3f1b60a8ce26f"
        var broadcastError: String? = null
        var lastTransactionGet: Triple<String, Boolean, Int>? = null

        override fun banner() = "PocketCore Electrum server"
        override fun isReady() = ready
        override fun pruningHeight(): Long? = pruning
        override suspend fun genesisHash(): String? = genesis

        override suspend fun status(scripthash: String): String? =
            if (scripthash == this@ElectrumProtocolTest.scripthash) "status-hash" else null

        override suspend fun history(scripthash: String): List<ElectrumHistoryEntry> =
            if (scripthash == this@ElectrumProtocolTest.scripthash) {
                listOf(ElectrumHistoryEntry("a1", 100), ElectrumHistoryEntry("m1", 0))
            } else {
                emptyList()
            }

        override suspend fun balance(scripthash: String): ElectrumBalance =
            if (scripthash == this@ElectrumProtocolTest.scripthash) {
                ElectrumBalance(1_500, -200)
            } else {
                ElectrumBalance(0, 0)
            }

        override suspend fun unspent(scripthash: String): List<ElectrumUtxo> = listOf(
            ElectrumUtxo("a1", 0, "0014aa", scripthash, 1_500, 100)
        )

        override suspend fun tip(): ElectrumTip = ElectrumTip(900_000, "00".repeat(80))

        override suspend fun headerAt(height: Long): String? =
            if (height == 900_000L) "00".repeat(80) else null

        override suspend fun headers(start: Long, count: Int): ElectrumHeaders =
            ElectrumHeaders("11".repeat(80), 1, 900_001)

        override suspend fun transactionGet(txid: String, verbose: Boolean): Any {
            lastTransactionGet = Triple(txid, verbose, 0)
            return if (verbose) JSONObject().put("txid", txid) else "deadbeef"
        }

        override suspend fun broadcast(hex: String): String {
            broadcastError?.let { throw ElectrumError(ElectrumError.SERVER, it) }
            return "txid-of-broadcast"
        }

        override suspend fun estimateFee(blocks: Int): Double? = if (blocks == 1) 0.00012 else null

        override suspend fun relayFee(): Double = 0.00001

        override suspend fun feeHistogram(): List<List<Double>> = listOf(listOf(12.0, 1_000.0), listOf(3.0, 1_000.0))

        override suspend fun merkle(txid: String, height: Long): JSONObject? = JSONObject()
            .put("block_height", height)
            .put("merkle", JSONArray().put("aa".repeat(32)))
            .put("pos", 1)
            .put("root", "bb".repeat(32))

        override fun watches(scripthash: String): Boolean = scripthash == this@ElectrumProtocolTest.scripthash
    }

    private val backend = FakeBackend()
    private val protocol = ElectrumProtocol(backend)

    private fun call(method: String, vararg params: Any?): Any? = runBlocking {
        protocol.handle(method, JSONArray(params.toList()))
    }

    @Test
    fun `server version answers with the name and protocol version`() {
        val result = call("server.version", "BlueWallet 6.0", "1.4") as JSONArray
        assertEquals("PocketCore 1.2.0", result.getString(0))
        assertEquals("1.4", result.getString(1))
    }

    @Test
    fun `server version accepts a range of versions`() {
        val range = JSONArray().put("1.2").put("1.4.2")
        val result = runBlocking { protocol.handle("server.version", JSONArray().put("Sparrow").put(range)) } as JSONArray
        assertEquals("1.4", result.getString(1))
    }

    @Test
    fun `server ping answers null`() {
        assertNull(call("server.ping"))
    }

    @Test
    fun `features name the chain, the hash function and the pruning height`() {
        val features = call("server.features") as JSONObject
        assertEquals("sha256", features.getString("hash_function"))
        assertEquals(812_345L, features.getLong("pruning"))
        assertTrue(features.getString("genesis_hash").startsWith("000000000019d"))
        assertNotNull(features.getJSONObject("hosts"))
    }

    @Test
    fun `features omit pruning when the node is not pruned`() {
        backend.pruning = null
        val features = call("server.features") as JSONObject
        assertTrue(!features.has("pruning"))
    }

    @Test
    fun `headers subscribe answers the tip height and header`() {
        val tip = call("blockchain.headers.subscribe") as JSONObject
        assertEquals(900_000L, tip.getLong("height"))
        assertEquals(160, tip.getString("hex").length)
    }

    @Test
    fun `a header with a checkpoint height is refused instead of answered in the wrong shape`() {
        val error = runCatching { call("blockchain.block.header", 900_000, 900_100) }.exceptionOrNull()
        assertTrue(error is ElectrumError)
        assertEquals(ElectrumError.SERVER, (error as ElectrumError).code)
        // Without one, the header is the plain hex the protocol expects.
        assertEquals(160, (call("blockchain.block.header", 900_000) as String).length)
    }

    @Test
    fun `a scripthash subscribe answers the status`() {
        assertEquals("status-hash", call("blockchain.scripthash.subscribe", scripthash))
    }

    @Test
    fun `a script nobody watches answers with null rather than an error`() {
        assertEquals(JSONObject.NULL, call("blockchain.scripthash.subscribe", "cd".repeat(32)))
        val balance = call("blockchain.scripthash.get_balance", "cd".repeat(32)) as JSONObject
        assertEquals(0L, balance.getLong("confirmed"))
        assertEquals(0L, balance.getLong("unconfirmed"))
        val history = call("blockchain.scripthash.get_history", "cd".repeat(32)) as JSONArray
        assertEquals(0, history.length())
    }

    @Test
    fun `a malformed scripthash is an invalid params error`() {
        val error = runCatching { call("blockchain.scripthash.get_history", "not-a-hash") }.exceptionOrNull()
        assertTrue(error is ElectrumError)
        assertEquals(ElectrumError.INVALID_PARAMS, (error as ElectrumError).code)
    }

    @Test
    fun `history lists confirmed and unconfirmed transactions`() {
        val history = call("blockchain.scripthash.get_history", scripthash) as JSONArray
        assertEquals(2, history.length())
        assertEquals("a1", history.getJSONObject(0).getString("tx_hash"))
        assertEquals(100L, history.getJSONObject(0).getLong("height"))
        assertEquals("m1", history.getJSONObject(1).getString("tx_hash"))
        assertEquals(0L, history.getJSONObject(1).getLong("height"))
    }

    @Test
    fun `balance is confirmed and unconfirmed in satoshis`() {
        val balance = call("blockchain.scripthash.get_balance", scripthash) as JSONObject
        assertEquals(1_500L, balance.getLong("confirmed"))
        assertEquals(-200L, balance.getLong("unconfirmed"))
    }

    @Test
    fun `listunspent uses the protocol's field names`() {
        val unspent = call("blockchain.scripthash.listunspent", scripthash) as JSONArray
        val entry = unspent.getJSONObject(0)
        assertEquals("a1", entry.getString("tx_hash"))
        assertEquals(0, entry.getInt("tx_pos"))
        assertEquals(100L, entry.getLong("height"))
        assertEquals(1_500L, entry.getLong("value"))
    }

    @Test
    fun `transaction get returns hex, and the verbose form when asked`() {
        assertEquals("deadbeef", call("blockchain.transaction.get", "aa".repeat(32)))
        val verbose = call("blockchain.transaction.get", "aa".repeat(32), true)
        assertTrue(verbose is JSONObject)
    }

    @Test
    fun `transaction broadcast returns the txid`() {
        assertEquals("txid-of-broadcast", call("blockchain.transaction.broadcast", "0100"))
    }

    @Test
    fun `a refused broadcast is an error the wallet can show`() {
        backend.broadcastError = "min relay fee not met"
        val error = runCatching { call("blockchain.transaction.broadcast", "0100") }.exceptionOrNull()
        assertTrue(error is ElectrumError)
        assertEquals(ElectrumError.SERVER, (error as ElectrumError).code)
        assertEquals("min relay fee not met", error.message)
    }

    @Test
    fun `broadcast of something that is not hex is refused before the node is asked`() {
        val error = runCatching { call("blockchain.transaction.broadcast", "zzz") }.exceptionOrNull()
        assertTrue(error is ElectrumError)
        assertEquals(ElectrumError.INVALID_PARAMS, (error as ElectrumError).code)
    }

    @Test
    fun `an unknown fee estimate is minus one, as the protocol says`() {
        assertEquals(-1.0, call("blockchain.estimatefee", 6) as Double, 0.0)
        assertEquals(0.00012, call("blockchain.estimatefee", 1) as Double, 0.0)
    }

    @Test
    fun `relay fee is a number`() {
        assertEquals(0.00001, call("blockchain.relayfee") as Double, 0.0)
    }

    @Test
    fun `the fee histogram is a list of rate and size pairs`() {
        val histogram = call("mempool.get_fee_histogram") as JSONArray
        assertEquals(2, histogram.length())
        assertEquals(12.0, histogram.getJSONArray(0).getDouble(0), 0.0)
        assertEquals(1_000.0, histogram.getJSONArray(0).getDouble(1), 0.0)
    }

    @Test
    fun `a merkle proof carries the branch and the root`() {
        val proof = call("blockchain.transaction.get_merkle", "aa".repeat(32), 900_000) as JSONObject
        assertEquals(900_000L, proof.getLong("block_height"))
        assertEquals(1, proof.getInt("pos"))
        assertEquals(1, proof.getJSONArray("merkle").length())
    }

    @Test
    fun `an unknown method is an error object, not a dropped connection`() {
        val error = runCatching { call("blockchain.made.up") }.exceptionOrNull()
        assertTrue(error is ElectrumError)
        assertEquals(ElectrumError.METHOD_NOT_FOUND, (error as ElectrumError).code)
    }

    @Test
    fun `the methods a wallet may probe but this server does not gossip about answer honestly`() {
        assertEquals(0, (call("server.peers.subscribe") as JSONArray).length())
        assertEquals(false, call("server.add_peer"))
        assertEquals("", call("server.donation_address"))
    }

    @Test
    fun `a subscribe call is recognised so the connection can record it`() {
        val params = JSONArray().put(scripthash)
        assertEquals(scripthash, protocol.subscribedScripthash("blockchain.scripthash.subscribe", params))
        assertNull(protocol.subscribedScripthash("blockchain.scripthash.get_history", params))
        assertTrue(protocol.subscribesHeaders("blockchain.headers.subscribe"))
    }

    @Test
    fun `an unsubscribe call is recognised so the connection can drop it`() {
        val params = JSONArray().put(scripthash)
        assertEquals(scripthash, protocol.unsubscribedScripthash("blockchain.scripthash.unsubscribe", params))
        assertNull(protocol.unsubscribedScripthash("blockchain.scripthash.subscribe", params))
        assertEquals(true, call("blockchain.scripthash.unsubscribe", scripthash))
    }

    @Test
    fun `an unsubscribe with a malformed scripthash is an invalid params error`() = runBlocking {
        val failure = try {
            protocol.handle("blockchain.scripthash.unsubscribe", JSONArray().put("zz"))
            null
        } catch (error: ElectrumError) {
            error
        }
        assertEquals(ElectrumError.INVALID_PARAMS, failure?.code)
    }

    @Test
    fun `the status asked for a notification is the same one a subscribe returns`() = runBlocking {
        assertEquals(protocol.statusOf(scripthash), call("blockchain.scripthash.subscribe", scripthash))
    }
}
