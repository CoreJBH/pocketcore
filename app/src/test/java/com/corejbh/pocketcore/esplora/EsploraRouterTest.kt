package com.corejbh.pocketcore.esplora

import com.corejbh.pocketcore.electrum.ElectrumHistoryEntry
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The URL layer: what a path means, which status comes back, and the shape of
 * the answer.
 *
 * The backend here is a table of canned answers, so a failure is a failure of the
 * routing or of the JSON and never of a node. What this test can catch is exactly
 * what a wallet would hit first: a block-height path that answers 200 with an
 * empty body, a transaction status that omits `confirmed`, a fee map whose keys
 * are numbers instead of strings, or a 404 that a client cannot tell from "no
 * transactions here".
 */
class EsploraRouterTest {

    private val txid = "aa".repeat(32)
    private val blockHash = "bb".repeat(32)
    private val scripthash = "cc".repeat(32)
    private val nextTxid = "dd".repeat(32)

    private var ready = true
    private var missing: EsploraFailure? = null
    private var broadcastError: String? = null
    private var outputSpent = true
    private val history = ArrayList<ElectrumHistoryEntry>()

    private inner class FakeBackend : EsploraBackend {
        override val serverVersion = "PocketCore test"
        override fun indexReady() = ready
        override val indexNote = "The local wallet index is still being built."
        override suspend fun tipHeight(): Long? = 840_000L
        override suspend fun tipHash(): String = blockHash
        override suspend fun blockHashAt(height: Long): String {
            if (height > 840_000L) throw EsploraFailure.notFound("The chain this node runs has no block at height $height.")
            return "0".repeat(62) + "%02x".format(height % 256)
        }
        override suspend fun block(hash: String): JSONObject {
            missing?.let { throw it }
            return JSONObject()
                .put("id", hash)
                .put("height", 840_000L)
                .put("version", 536870912L)
                .put("timestamp", 1710000000L)
                .put("tx_count", 2L)
                .put("size", 1_000L)
                .put("weight", 3_900L)
                .put("merkle_root", "ee".repeat(32))
                .put("previousblockhash", "ff".repeat(32))
                .put("mediantime", 1709999000L)
                .put("nonce", 12345L)
                .put("bits", 386089497L)
                .put("difficulty", 83_000_000_000_000.0)
        }
        override suspend fun blockHeader(hash: String): String = "00".repeat(80)
        override suspend fun rawBlock(hash: String): ByteArray = byteArrayOf(1, 2, 3)
        override suspend fun blockTxids(hash: String): List<String> = listOf(txid, nextTxid)
        override suspend fun blockStatus(hash: String): EsploraBlockStatus {
            missing?.let { throw it }
            if (hash == blockHash) return EsploraBlockStatus(true, 840_000L, null)
            if (hash == "ee".repeat(32)) return EsploraBlockStatus(false, null, null)
            return EsploraBlockStatus(true, 839_999L, blockHash)
        }
        override suspend fun transaction(txid: String): JSONObject {
            missing?.let { throw it }
            val known = txid == this@EsploraRouterTest.txid ||
                txid == nextTxid ||
                history.any { it.txid == txid }
            if (!known) {
                throw EsploraFailure.notFound("The node does not have the transaction $txid.")
            }
            return JSONObject()
                .put("txid", txid)
                .put("version", 2L)
                .put("locktime", 0L)
                .put("vin", org.json.JSONArray())
                .put("vout", org.json.JSONArray())
                .put("size", 226L)
                .put("weight", 574L)
                .put("fee", 2000L)
                .put("status", EsploraTxStatus.UNCONFIRMED.toJson())
        }
        override suspend fun transactionHex(txid: String): String = "02000000abcd"
        override suspend fun transactionStatus(txid: String): EsploraTxStatus =
            EsploraTxStatus.confirmed(840_000L, blockHash, 1710000000L)
        override suspend fun merkleProof(txid: String): EsploraMerkleProof {
            missing?.let { throw it }
            return EsploraMerkleProof(840_000L, listOf("11".repeat(32)), 1)
        }
        override suspend fun merkleBlockProof(txid: String): String {
            missing?.let { throw it }
            if (txid != this@EsploraRouterTest.txid) {
                throw EsploraFailure.notFound("The node does not have the transaction $txid in a block.")
            }
            return "00".repeat(80) + "02".repeat(32)
        }
        override suspend fun outputStatus(txid: String, index: Int): EsploraOutputStatus {
            missing?.let { throw it }
            if (txid != this@EsploraRouterTest.txid) {
                throw EsploraFailure.notFound("The node does not have the transaction $txid.")
            }
            if (index != 0) {
                throw EsploraFailure.badRequest("That transaction has one output; there is no output $index.")
            }
            if (!outputSpent) return EsploraOutputStatus(spent = false)
            return EsploraOutputStatus(
                spent = true,
                txid = nextTxid,
                vin = 3L,
                status = EsploraTxStatus.confirmed(840_000L, blockHash, 1710000000L)
            )
        }
        override suspend fun broadcast(hex: String): String {
            broadcastError?.let { throw EsploraFailure.badRequest(it) }
            return txid
        }
        override suspend fun scriptHistory(scripthash: String): List<ElectrumHistoryEntry> {
            if (!ready) throw EsploraFailure.unavailable(indexNote)
            return history
        }
        override suspend fun scriptUtxos(scripthash: String): List<EsploraUtxo> {
            if (!ready) throw EsploraFailure.unavailable(indexNote)
            return listOf(
                EsploraUtxo(
                    txid = txid,
                    vout = 0,
                    valueSat = 150_000L,
                    status = EsploraTxStatus.confirmed(840_000L, blockHash, 1710000000L)
                )
            )
        }
        override suspend fun feeEstimates(): Map<Int, Double> =
            linkedMapOf(144 to 2.0, 1 to 12.5, 6 to 4.0)
        override fun scripthashOf(address: String): String? =
            if (address == "bc1qtest") scripthash else null
    }

    private val router = EsploraRouter(FakeBackend())

    private fun request(method: String, path: String, body: String = ""): EsploraRequest {
        val target = path.substringBefore('?')
        val query = if (path.contains('?')) {
            path.substringAfter('?').split('&').associate {
                it.substringBefore('=') to it.substringAfter('=', "")
            }
        } else {
            emptyMap()
        }
        // A request a wallet would send: it addressed this server by one of the
        // names it answers to (versionCode 30).
        val headers = mapOf("host" to "127.0.0.1:3000")
        return EsploraRequest(method, target, query, headers, body.toByteArray(Charsets.UTF_8))
    }

    private fun get(path: String): EsploraResponse = runBlocking { router.handle(request("GET", path)) }

    private fun text(response: EsploraResponse): String = String(response.body, Charsets.UTF_8)

    private fun json(response: EsploraResponse): JSONObject = JSONObject(text(response))

    @Test
    fun `the tip is answered as a plain integer and a plain hash`() {
        val height = get("/blocks/tip/height")
        assertEquals(200, height.status)
        assertEquals("840000", text(height))
        assertTrue(height.contentType.startsWith("text/plain"))

        val hash = get("/blocks/tip/hash")
        assertEquals(200, hash.status)
        assertEquals(blockHash, text(hash))
    }

    @Test
    fun `a height maps to its block hash and an impossible one to a 404`() {
        assertEquals(200, get("/block-height/840000").status)
        assertEquals(404, get("/block-height/900001").status)
        assertEquals(400, get("/block-height/not-a-number").status)
    }

    @Test
    fun `a block is answered in Esplora's shape`() {
        val response = get("/block/$blockHash")
        assertEquals(200, response.status)
        assertEquals(EsploraResponse.JSON, response.contentType)
        val body = json(response)
        assertEquals(blockHash, body.getString("id"))
        assertEquals(2L, body.getLong("tx_count"))
        assertEquals(386089497L, body.getLong("bits"))
        assertEquals(
            "00".repeat(80),
            text(get("/block/$blockHash/header"))
        )
        assertEquals(2, org.json.JSONArray(text(get("/block/$blockHash/txids"))).length())
        assertEquals(3, get("/block/$blockHash/raw").body.size)
    }

    @Test
    fun `a block hash that is not one is a 400, not a lookup`() {
        assertEquals(400, get("/block/nothex").status)
        assertEquals(400, get("/tx/short").status)
    }

    @Test
    fun `a transaction has json, hex, raw, status and proof endpoints`() {
        val json = json(get("/tx/$txid"))
        assertEquals(txid, json.getString("txid"))
        assertEquals(2000L, json.getLong("fee"))
        assertEquals("02000000abcd", text(get("/tx/$txid/hex")))
        assertEquals(6, get("/tx/$txid/raw").body.size)
        assertTrue(json(get("/tx/$txid/status")).getBoolean("confirmed"))
        val proof = json(get("/tx/$txid/merkle-proof"))
        assertEquals(1, proof.getInt("pos"))
        assertEquals(840000L, proof.getLong("block_height"))
        assertEquals(1, proof.getJSONArray("merkle").length())
    }

    @Test
    fun `a pruned block is answered with a 404 that says why`() {
        missing = EsploraFailure.notFound("The block is before this node's prune horizon: its data is no longer on disk.")
        val response = get("/block/$blockHash")
        assertEquals(404, response.status)
        assertTrue(text(response).contains("prune horizon"))
    }

    @Test
    fun `broadcasting returns the txid and a refusal returns the node's reason with a 400`() {
        val accepted = runBlocking { router.handle(request("POST", "/tx", "02000000abcd")) }
        assertEquals(200, accepted.status)
        assertEquals(txid, text(accepted))

        broadcastError = "min relay fee not met"
        val refused = runBlocking { router.handle(request("POST", "/tx", "02000000abcd")) }
        assertEquals(400, refused.status)
        assertEquals("min relay fee not met", text(refused))

        val notHex = runBlocking { router.handle(request("POST", "/tx", "zzz")) }
        assertEquals(400, notHex.status)
        assertTrue(text(notHex).contains("hex"))

        val empty = runBlocking { router.handle(request("POST", "/tx", "")) }
        assertEquals(400, empty.status)
    }

    @Test
    fun `a scripthash's utxos carry satoshis and the block of each output`() {
        val response = get("/scripthash/$scripthash/utxo")
        assertEquals(200, response.status)
        val array = org.json.JSONArray(text(response))
        assertEquals(1, array.length())
        val utxo = array.getJSONObject(0)
        assertEquals(150_000L, utxo.getLong("value"))
        assertEquals(840_000L, utxo.getJSONObject("status").getLong("block_height"))
        assertEquals(blockHash, utxo.getJSONObject("status").getString("block_hash"))
    }

    @Test
    fun `an address is turned into a scripthash and an unknown address is a 400`() {
        assertEquals(200, get("/address/bc1qtest/utxo").status)
        assertEquals(400, get("/address/bc1qother/utxo").status)
    }

    @Test
    fun `a script's history is paged and split into chain and mempool`() {
        history.clear()
        history.add(ElectrumHistoryEntry(txid, 840_000L))
        history.add(ElectrumHistoryEntry(nextTxid, 0L))

        val all = org.json.JSONArray(text(get("/scripthash/$scripthash/txs")))
        assertEquals(2, all.length())
        // Confirmed first, mempool last - the order Esplora lists them in.
        assertEquals(txid, all.getJSONObject(0).getString("txid"))
        assertEquals(nextTxid, all.getJSONObject(1).getString("txid"))

        val chain = org.json.JSONArray(text(get("/scripthash/$scripthash/txs/chain")))
        assertEquals(1, chain.length())
        val mempool = org.json.JSONArray(text(get("/scripthash/$scripthash/txs/mempool")))
        assertEquals(1, mempool.length())

        // The client's next page starts after the last transaction it read.
        val rest = org.json.JSONArray(text(get("/scripthash/$scripthash/txs?last_seen_txid=$txid")))
        assertEquals(1, rest.length())
        assertEquals(nextTxid, rest.getJSONObject(0).getString("txid"))
    }

    @Test
    fun `a block's status says whether it is on the best chain`() {
        val tip = json(get("/block/$blockHash/status"))
        assertEquals(200, get("/block/$blockHash/status").status)
        assertTrue(tip.getBoolean("in_best_chain"))
        assertEquals(840_000L, tip.getLong("height"))
        assertTrue(tip.isNull("next_best"))

        // A block with one mined on top of it names it, which is how a client
        // walks forward from a block it already knows.
        val older = json(get("/block/${"22".repeat(32)}/status"))
        assertTrue(older.getBoolean("in_best_chain"))
        assertEquals(839_999L, older.getLong("height"))
        assertEquals(blockHash, older.getString("next_best"))

        // A block on a side chain has no height in this chain and no child in it.
        val stale = json(get("/block/${"ee".repeat(32)}/status"))
        assertTrue(!stale.getBoolean("in_best_chain"))
        assertTrue(stale.isNull("height"))
        assertTrue(stale.isNull("next_best"))

        missing = EsploraFailure.notFound("The node does not have the block $blockHash.")
        assertEquals(404, get("/block/$blockHash/status").status)
    }

    @Test
    fun `an output's spend status names the transaction that spent it`() {
        val spent = json(get("/tx/$txid/outspend/0"))
        assertEquals(200, get("/tx/$txid/outspend/0").status)
        assertTrue(spent.getBoolean("spent"))
        assertEquals(nextTxid, spent.getString("txid"))
        assertEquals(3L, spent.getLong("vin"))
        assertTrue(spent.getJSONObject("status").getBoolean("confirmed"))
        assertEquals(840_000L, spent.getJSONObject("status").getLong("block_height"))

        // An unspent output is the one-key answer Esplora gives.
        outputSpent = false
        val unspent = json(get("/tx/$txid/outspend/0"))
        assertTrue(!unspent.getBoolean("spent"))
        assertEquals(1, unspent.length())

        // The index has to be the output's own, and the transaction's.
        assertEquals(400, get("/tx/$txid/outspend/5").status)
        assertEquals(400, get("/tx/$txid/outspend/not-a-number").status)
        assertEquals(400, get("/tx/$txid/outspend").status)
        assertEquals(404, get("/tx/${"77".repeat(32)}/outspend/0").status)
        assertEquals(404, get("/tx/$txid/outspend/0/extra").status)
    }

    @Test
    fun `a history longer than one page is paged to its end without repeating`() {
        history.clear()
        val ids = (1..27).map { "%064x".format(it) }
        ids.forEachIndexed { position, id -> history.add(ElectrumHistoryEntry(id, 800_000L + position)) }

        val collected = ArrayList<String>()
        var cursor: String? = null
        var pages = 0
        while (true) {
            val path = if (cursor == null) {
                "/scripthash/$scripthash/txs/chain"
            } else {
                "/scripthash/$scripthash/txs/chain/$cursor"
            }
            val page = org.json.JSONArray(text(get(path)))
            pages++
            assertTrue("a page came back empty before the history ended", page.length() > 0)
            for (position in 0 until page.length()) {
                collected.add(page.getJSONObject(position).getString("txid"))
            }
            if (page.length() < 25) break
            cursor = collected.last()
            assertTrue("paging did not advance", pages < 10)
        }

        assertEquals(ids, collected)
        assertEquals(2, pages)
    }

    @Test
    fun `a path cursor starts after the transaction it names and both forms take one`() {
        history.clear()
        val ids = (1..30).map { "%064x".format(it) }
        ids.forEachIndexed { position, id -> history.add(ElectrumHistoryEntry(id, 800_000L + position)) }

        val rest = org.json.JSONArray(text(get("/scripthash/$scripthash/txs/chain/${ids[24]}")))
        assertEquals(5, rest.length())
        assertEquals(ids[25], rest.getJSONObject(0).getString("txid"))
        assertEquals(5, org.json.JSONArray(text(get("/address/bc1qtest/txs/chain/${ids[24]}"))).length())

        // The query form the older clients send means the same thing.
        assertEquals(5, org.json.JSONArray(text(get("/scripthash/$scripthash/txs?last_seen_txid=${ids[24]}"))).length())

        // A cursor this history does not hold starts the listing again rather
        // than returning the page it just returned: a repeated page, not a loop.
        val unknown = org.json.JSONArray(text(get("/scripthash/$scripthash/txs/chain/${"ff".repeat(32)}")))
        assertEquals(25, unknown.length())
        assertEquals(ids[0], unknown.getJSONObject(0).getString("txid"))

        // Only the chain form pages: a cursor after the mempool form is not a
        // path this server serves.
        assertEquals(404, get("/scripthash/$scripthash/txs/mempool/${ids[24]}").status)
        assertEquals(404, get("/scripthash/$scripthash/txs/chain/${ids[24]}/extra").status)
    }

    @Test
    fun `a wallet answer waits for the index and says so`() {
        ready = false
        val response = get("/scripthash/$scripthash/utxo")
        assertEquals(503, response.status)
        assertTrue(text(response).contains("index"))
        // The chain endpoints do not need the index and keep answering.
        assertEquals(200, get("/blocks/tip/height").status)
    }

    @Test
    fun `fee estimates are string keys in ascending target order`() {
        val response = get("/fee-estimates")
        assertEquals(200, response.status)
        val body = json(response)
        assertEquals(12.5, body.getDouble("1"), 0.0001)
        assertEquals(4.0, body.getDouble("6"), 0.0001)
        assertEquals(2.0, body.getDouble("144"), 0.0001)
        assertEquals(3, body.length())
    }

    @Test
    fun `a merkle block proof is the hex a bip-37 client parses, apart from the json branch`() {
        val response = get("/tx/$txid/merkleblock-proof")
        assertEquals(200, response.status)
        assertTrue(response.contentType.startsWith("text/plain"))
        val hex = text(response)
        assertTrue("the proof is hex", hex.length % 2 == 0 && hex.none { Character.digit(it, 16) < 0 })
        assertEquals(hex.lowercase(), hex)
        // The header the backend sent comes first, unchanged: a client checks the
        // proof against the block it already knows.
        assertTrue(hex.startsWith("00".repeat(80)))
        // The JSON branch is still JSON and is still a different answer.
        assertEquals(EsploraResponse.JSON, get("/tx/$txid/merkle-proof").contentType)

        // A transaction this node cannot place in a block is a 404, which the
        // client reads as "not confirmed" rather than as a broken server.
        assertEquals(404, get("/tx/${"99".repeat(32)}/merkleblock-proof").status)
    }

    @Test
    fun `an unknown path is a 404 with a sentence and a wrong method a 405`() {
        val unknown = get("/mempool")
        assertEquals(404, unknown.status)
        assertTrue(text(unknown).contains("/"))

        val wrongMethod = runBlocking { router.handle(request("POST", "/blocks/tip/height")) }
        assertEquals(405, wrongMethod.status)
    }

    @Test
    fun `the root is a plain text index of what is served`() {
        val root = get("/")
        assertEquals(200, root.status)
        assertTrue(text(root).contains("/scripthash/{scripthash}/txs"))
        assertTrue(text(root).contains("/outspend/{n}"))
        assertTrue(text(root).contains("/merkleblock-proof"))
        assertTrue(text(root).contains("Pruned node"))
    }

    @Test
    fun `a request that did not name a loopback host is refused before it is routed`() {
        // The router is the second door in: a request built by anything other
        // than the HTTP reader is held to the same names (versionCode 30).
        fun handle(headers: Map<String, String>): EsploraResponse = runBlocking {
            router.handle(
                EsploraRequest(
                    "GET",
                    "/blocks/tip/height",
                    emptyMap(),
                    headers,
                    ByteArray(0)
                )
            )
        }
        assertEquals(403, handle(emptyMap()).status)
        assertEquals(403, handle(mapOf("host" to "evil.example")).status)
        assertEquals(403, handle(mapOf("host" to "localhost", "origin" to "https://evil.example")).status)
        assertEquals(200, handle(mapOf("host" to "localhost:3000")).status)
    }
}
