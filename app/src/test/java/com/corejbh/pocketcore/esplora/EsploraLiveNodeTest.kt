package com.corejbh.pocketcore.esplora

import com.corejbh.pocketcore.core.BitcoinNetwork
import com.corejbh.pocketcore.core.RpcClient
import com.corejbh.pocketcore.electrum.ElectrumIndex
import com.corejbh.pocketcore.electrum.ElectrumMerkle
import com.corejbh.pocketcore.electrum.ElectrumRuntime
import com.corejbh.pocketcore.electrum.ElectrumScripts
import com.corejbh.pocketcore.electrum.ElectrumWallet
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.File
import java.net.HttpURLConnection
import java.net.ServerSocket
import java.net.URL
import java.nio.file.Files
import java.util.Base64

/**
 * The whole Esplora server against a real Bitcoin Core, on a regtest chain.
 *
 * A fake backend cannot catch what actually breaks this feature: a `getblock`
 * verbosity in the wrong shape, a `bits` field left as hex, a satoshi figure
 * divided by 100, an address whose scripthash the index never matches, a
 * transaction a node without `txindex` cannot find without the block hint. This
 * test starts a node, mines, funds a descriptor, serves the result over a real
 * loopback HTTP socket, and asks the questions a wallet asks.
 *
 * It runs only where a Bitcoin Core binary is available:
 *
 *     POCKETCORE_LIVE_BITCOIND=/path/to/bitcoind ./gradlew :app:testDebugUnitTest
 *
 * Without that variable the class is skipped, so a normal build and a CI run
 * never depend on a node being installed.
 */
class EsploraLiveNodeTest {

    companion object {
        private const val RPC_USER = "pocketcore"
        private const val RPC_PASSWORD = "pocketcore-test"
        private const val RPC_PORT = 18853
        private const val P2P_PORT = 18854

        private var process: Process? = null
        private var directory: File? = null

        /** The wallet session the server answers from, built once for both tests. */
        private var index: ElectrumIndex? = null
        private var walletSession: ElectrumRuntime? = null
        private var runtime: EsploraRuntime? = null
        private var server: EsploraServer? = null
        private var port: Int = 0
        private var walletDescriptor: String? = null
        private var fundedAddress: String? = null
        private var fundedTxid: String? = null
        private var fundedHeight: Long = 0L

        @BeforeClass
        @JvmStatic
        fun startNode() {
            val binary = System.getenv("POCKETCORE_LIVE_BITCOIND")
            assumeTrue("POCKETCORE_LIVE_BITCOIND is not set", !binary.isNullOrBlank())
            val binDir = File(binary!!).parentFile
            val cli = File(binDir, "bitcoin-cli").absolutePath
            assumeTrue("bitcoin-cli not found beside $binary", File(cli).isFile)

            val dir = Files.createTempDirectory("pocketcore-esplora-live").toFile()
            directory = dir
            File(dir, "bitcoin.conf").writeText(
                """
                regtest=1
                server=1
                rpcuser=$RPC_USER
                rpcpassword=$RPC_PASSWORD
                fallbackfee=0.0002
                [regtest]
                rpcbind=127.0.0.1
                rpcport=$RPC_PORT
                port=$P2P_PORT
                """.trimIndent()
            )
            process = ProcessBuilder(binary, "-datadir=${dir.absolutePath}", "-debug=0")
                .redirectErrorStream(true)
                .redirectOutput(File(dir, "node.log"))
                .start()

            var ready = false
            for (attempt in 0 until 120) {
                if (rpc("getblockcount") != null) {
                    ready = true
                    break
                }
                Thread.sleep(500)
            }
            assumeTrue("the regtest node did not start", ready)
        }

        @AfterClass
        @JvmStatic
        fun stopNode() {
            server?.stop()
            runCatching { rpc("stop") }
            Thread.sleep(1_000)
            process?.destroy()
            directory?.deleteRecursively()
        }

        /** One JSON-RPC call made with a plain HTTP connection, no app code involved. */
        private fun rpc(method: String, params: List<Any?> = emptyList(), wallet: String? = null): Any? {
            return runCatching {
                val body = JSONObject()
                    .put("jsonrpc", "1.0")
                    .put("id", "live")
                    .put("method", method)
                    .put("params", JSONArray(params))
                    .toString()
                val path = if (wallet == null) "/" else "/wallet/$wallet"
                val connection = (URL("http://127.0.0.1:$RPC_PORT$path").openConnection() as HttpURLConnection)
                    .apply {
                        requestMethod = "POST"
                        connectTimeout = 2_000
                        readTimeout = 120_000
                        doOutput = true
                        setRequestProperty("Content-Type", "application/json")
                        val auth = Base64.getEncoder().encodeToString("$RPC_USER:$RPC_PASSWORD".toByteArray())
                        setRequestProperty("Authorization", "Basic $auth")
                    }
                connection.outputStream.use { it.write(body.toByteArray()) }
                val code = connection.responseCode
                val stream = if (code in 200..299) connection.inputStream else connection.errorStream
                val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
                connection.disconnect()
                if (text.isBlank()) return null
                val envelope = JSONObject(text)
                if (envelope.has("error") && !envelope.isNull("error")) return null
                envelope.opt("result")
            }.getOrNull()
        }

        private fun rpcString(method: String, params: List<Any?> = emptyList(), wallet: String? = null): String? =
            rpc(method, params, wallet) as? String

        private fun rpcArray(method: String, params: List<Any?> = emptyList(), wallet: String? = null): JSONArray? =
            rpc(method, params, wallet) as? JSONArray

        private fun client() = RpcClient(RPC_PORT, RPC_USER, RPC_PASSWORD)

        private fun network() = BitcoinNetwork.TESTNET4

        /**
         * Brings the node, the wallet index and the Esplora listener up, once.
         *
         * The index is built the way the app builds it - the node derives the
         * descriptor's addresses, one `scantxoutset` walks the UTXO set - so what
         * the HTTP server answers is the same view the Electrum server would give.
         */
        private fun ensureServing() = runBlocking {
            if (server != null) return@runBlocking
            rpc("createwallet", listOf("miner", false, false, "", false, true))
            Thread.sleep(500)
            val minerAddress = rpcString("getnewaddress", wallet = "miner")
                ?: rpcString("getnewaddress")
            assertNotNull("the node did not give an address", minerAddress)
            val info = rpc("getaddressinfo", listOf(minerAddress!!), wallet = "miner") as? JSONObject
            val descriptor = info?.optString("parent_desc", "")?.takeIf { it.isNotBlank() }
            assertNotNull("no public descriptor for the address", descriptor)
            walletDescriptor = descriptor

            val address = rpcArray("deriveaddresses", listOf(descriptor, JSONArray().put(0).put(0)))
                ?.optString(0)
            assertNotNull(address)
            fundedAddress = address
            rpc("generatetoaddress", listOf(101, address), wallet = "miner")
            Thread.sleep(500)

            val newIndex = ElectrumIndex()
            val electrumRuntime = ElectrumRuntime(
                index = newIndex,
                rpcProvider = { client() },
                networkProvider = { network() }
            )
            val wallet = ElectrumWallet(
                id = "live",
                label = "live wallet",
                input = descriptor!!,
                network = network().name,
                descriptors = emptyList(),
                addedAt = 0L
            )
            val prepared = electrumRuntime.prepare(listOf(wallet))
            assertEquals(null, prepared.first().error)
            electrumRuntime.derive(prepared.first().paths, network())
            val outcome = electrumRuntime.scan(client(), prepared.first().paths) { }
            assertEquals(null, outcome.error)
            fundedTxid = newIndex.history(ElectrumScripts.scripthashOf(address!!, network())!!)
                .firstOrNull { it.height > 0L }?.txid
            fundedHeight = newIndex.history(ElectrumScripts.scripthashOf(address, network())!!)
                .firstOrNull { it.height > 0L }?.height ?: 0L
            assertNotNull("the funding transaction is in the index", fundedTxid)

            val esploraRuntime = EsploraRuntime(newIndex, { client() }, { network() })
            val listener = EsploraServer(EsploraRouter(esploraRuntime))
            port = listener.start(preferredPort = freePort())
            index = newIndex
            walletSession = electrumRuntime
            runtime = esploraRuntime
            server = listener
        }

        /**
         * Reads every block the node has mined since the index last followed,
         * the way the server's own session does - the index is the only place a
         * spend of the wallet's coin is recorded.
         */
        private fun followToTip() = runBlocking {
            val tip = (rpc("getblockcount") as? Number)?.toLong() ?: return@runBlocking
            val following = walletSession ?: return@runBlocking
            var from = (index?.tip()?.first ?: 0L) + 1
            while (from <= tip) {
                val result = following.followBlocks(client(), from, tip)
                if (result.processed == 0) break
                from = result.nextHeight
            }
        }

        private fun freePort(): Int =
            ServerSocket(0, 1).use { it.localPort }
    }

    private class Answer(val status: Int, val contentType: String?, val body: ByteArray) {
        fun text(): String = String(body, Charsets.UTF_8)
        fun json(): JSONObject = JSONObject(text())
        fun array(): JSONArray = JSONArray(text())
    }

    private fun get(path: String): Answer {
        val connection = (URL("http://127.0.0.1:$port$path").openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 2_000
            readTimeout = 60_000
        }
        val status = connection.responseCode
        val stream = if (status in 200..299) connection.inputStream else connection.errorStream
        val body = stream?.use { it.readBytes() } ?: ByteArray(0)
        val contentType = connection.contentType
        connection.disconnect()
        return Answer(status, contentType, body)
    }

    private fun post(path: String, body: String): Answer {
        val connection = (URL("http://127.0.0.1:$port$path").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 2_000
            readTimeout = 60_000
            doOutput = true
            setRequestProperty("Content-Type", "text/plain")
        }
        connection.outputStream.use { it.write(body.toByteArray()) }
        val status = connection.responseCode
        val stream = if (status in 200..299) connection.inputStream else connection.errorStream
        val answer = stream?.use { it.readBytes() } ?: ByteArray(0)
        connection.disconnect()
        return Answer(status, connection.contentType, answer)
    }

    @Test
    fun `the chain and a transaction are served from a real node`() {
        ensureServing()
        val height = rpc("getblockcount") as? Number ?: error("no block count")
        val tipHash = rpcString("getblockhash", listOf(height.toLong()))!!

        assertEquals(200, get("/").status)
        assertEquals(height.toString(), get("/blocks/tip/height").text())
        assertEquals(tipHash, get("/blocks/tip/hash").text())
        assertEquals(tipHash, get("/block-height/$height").text())

        val block = get("/block/$tipHash")
        assertEquals(200, block.status)
        assertEquals("application/json", block.contentType)
        val blockJson = block.json()
        assertEquals(tipHash, blockJson.getString("id"))
        assertEquals(height.toLong(), blockJson.getLong("height"))
        val reference = rpc("getblock", listOf(tipHash, 1)) as? JSONObject ?: error("no block")
        assertEquals(reference.getLong("nTx"), blockJson.getLong("tx_count"))
        assertEquals(reference.getLong("size"), blockJson.getLong("size"))
        assertEquals(reference.getLong("weight"), blockJson.getLong("weight"))
        assertEquals(reference.getString("merkleroot"), blockJson.getString("merkle_root"))
        // Core prints bits as hex; Esplora prints the same value as a number.
        assertEquals(reference.getString("bits").toLong(16), blockJson.getLong("bits"))

        val header = get("/block/$tipHash/header")
        assertEquals(200, header.status)
        assertEquals(rpcString("getblockheader", listOf(tipHash, false)), header.text())
        assertEquals(160, header.text().length)

        // The status a wallet following the tip asks for on every block, right
        // after the header: in the best chain, at this height, with no child.
        val tipStatus = get("/block/$tipHash/status").json()
        assertTrue(tipStatus.getBoolean("in_best_chain"))
        assertEquals(height.toLong(), tipStatus.getLong("height"))
        assertTrue(tipStatus.isNull("next_best"))
        // A block with one on top of it names the child, which is how a client
        // walks forward from a block it already knows.
        val olderHash = rpcString("getblockhash", listOf(height.toLong() - 1))!!
        val olderStatus = get("/block/$olderHash/status").json()
        assertTrue(olderStatus.getBoolean("in_best_chain"))
        assertEquals(height.toLong() - 1, olderStatus.getLong("height"))
        assertEquals(tipHash, olderStatus.getString("next_best"))
        assertEquals(404, get("/block/${"33".repeat(32)}/status").status)

        val txids = get("/block/$tipHash/txids").array()
        assertEquals(reference.getJSONArray("tx").length(), txids.length())

        val raw = get("/block/$tipHash/raw")
        assertEquals(200, raw.status)
        assertEquals(reference.getLong("size"), raw.body.size.toLong())

        // A transaction the index found by scanning, fetched from a node without
        // txindex: the block hint the index knows is what makes this work.
        val txid = fundedTxid!!
        val fundingBlock = rpcString("getblockhash", listOf(fundedHeight))!!
        val tx = get("/tx/$txid")
        assertEquals(200, tx.status)
        val txJson = tx.json()
        assertEquals(txid, txJson.getString("txid"))
        assertTrue("the funding transaction is confirmed", txJson.getJSONObject("status").getBoolean("confirmed"))
        assertEquals(fundedHeight, txJson.getJSONObject("status").getLong("block_height"))
        // The coinbase of block 1 pays 50 BTC, in satoshis on this API.
        assertEquals(5_000_000_000L, txJson.getJSONArray("vout").getJSONObject(0).getLong("value"))
        // A coinbase has no fee to report, and the field Esplora defines as a
        // plain integer carries 0 rather than a null a client cannot read.
        assertEquals(0L, txJson.getLong("fee"))
        assertTrue(!txJson.isNull("fee"))

        assertEquals(
            rpcString("getrawtransaction", listOf(txid, 0, fundingBlock)),
            get("/tx/$txid/hex").text()
        )
        assertEquals(200, get("/tx/$txid/raw").status)

        val proof = get("/tx/$txid/merkle-proof").json()
        val branch = proof.getJSONArray("merkle")
        val hashes = ArrayList<String>()
        for (position in 0 until branch.length()) hashes.add(branch.getString(position))
        val fundingHeader = rpc("getblockheader", listOf(fundingBlock, true)) as? JSONObject ?: error("no header")
        assertEquals(
            fundingHeader.getString("merkleroot"),
            ElectrumMerkle.root(txid, proof.getInt("pos"), hashes)
        )

        // The address's scripthash is the one the index was built from.
        val address = fundedAddress!!
        val scripthash = ElectrumScripts.scripthashOf(address, network())!!
        val utxos = get("/scripthash/$scripthash/utxo").array()
        assertTrue("the scan found the coinbase output", utxos.length() > 0)
        val first = utxos.getJSONObject(0)
        assertTrue(first.getLong("value") > 0)
        assertTrue(first.getJSONObject("status").getBoolean("confirmed"))
        assertEquals(
            utxos.length(),
            get("/address/$address/utxo").array().length()
        )

        val history = get("/scripthash/$scripthash/txs").array()
        assertTrue(history.length() > 0)
        assertEquals(txid, history.getJSONObject(0).getString("txid"))

        // Paging the way `bdk_esplora` does: the cursor is a path segment of the
        // request, and the page after it holds the transactions that follow it.
        val firstPage = get("/scripthash/$scripthash/txs/chain").array()
        assertEquals(25, firstPage.length())
        val cursor = firstPage.getJSONObject(firstPage.length() - 1).getString("txid")
        val secondPage = get("/scripthash/$scripthash/txs/chain/$cursor").array()
        assertEquals(25, secondPage.length())
        assertTrue(
            "the page after the cursor starts after it",
            secondPage.getJSONObject(0).getString("txid") != firstPage.getJSONObject(0).getString("txid")
        )
        assertEquals(
            "the address form pages the same history",
            firstPage.getJSONObject(0).getString("txid"),
            get("/address/$address/txs/chain").array().getJSONObject(0).getString("txid")
        )

        val fees = get("/fee-estimates").json()
        assertTrue("a rate is named even when the node cannot estimate", fees.length() > 0)
    }

    @Test
    fun `an output's spend is answered from the node's utxo set and the wallet index`() {
        ensureServing()
        val miner = "miner"
        // A coin of this test's own on the watched script, so the answer does
        // not depend on what another test has already spent.
        val fundingTxid = rpcString("sendtoaddress", listOf(fundedAddress!!, 0.5), wallet = miner)!!
        rpc("generatetoaddress", listOf(1, rpcString("getnewaddress", wallet = miner)!!), wallet = miner)
        followToTip()
        val fundingTip = (rpc("getblockcount") as? Number)?.toLong() ?: error("no block count")

        val unspent = get("/tx/$fundingTxid/outspend/0")
        assertEquals(200, unspent.status)
        assertEquals("application/json", unspent.contentType)
        val unspentJson = unspent.json()
        assertTrue("the coin the node just confirmed is unspent", !unspentJson.getBoolean("spent"))
        assertEquals("an unspent output is one key", 1, unspentJson.length())

        // An index the transaction does not have, and a transaction this node
        // does not have, are answered differently and neither is a spent flag.
        assertEquals(400, get("/tx/$fundingTxid/outspend/9").status)
        assertEquals(404, get("/tx/${"44".repeat(32)}/outspend/0").status)

        // Spend it, and ask again while it is only in the mempool: the node's
        // own spend answer names the transaction before its block exists.
        val destination = rpcString("getnewaddress", wallet = miner)!!
        val inputs = JSONArray().put(JSONObject().put("txid", fundingTxid).put("vout", 0))
        val raw = rpcString(
            "createrawtransaction",
            listOf(inputs, JSONObject().put(destination, 0.49)),
            miner
        )!!
        val funded = rpc("fundrawtransaction", listOf(raw), wallet = miner) as? JSONObject
        assertNotNull("fundrawtransaction failed", funded)
        val signed = rpc(
            "signrawtransactionwithwallet",
            listOf(funded!!.getString("hex")),
            wallet = miner
        ) as? JSONObject
        assertNotNull("the wallet did not sign its own spend", signed)
        assertTrue(signed!!.optBoolean("complete"))
        val spendTxid = rpcString("sendrawtransaction", listOf(signed.getString("hex")))!!

        val inMempool = get("/tx/$fundingTxid/outspend/0").json()
        assertTrue(inMempool.getBoolean("spent"))
        assertEquals(spendTxid, inMempool.getString("txid"))
        assertEquals(0L, inMempool.getLong("vin"))
        assertTrue(!inMempool.getJSONObject("status").getBoolean("confirmed"))

        // Mine it: the spend is no longer in the mempool, so the transaction
        // named now comes from the wallet index, with the block it landed in.
        rpc("generatetoaddress", listOf(1, rpcString("getnewaddress", wallet = miner)!!), wallet = miner)
        followToTip()
        val spendTip = (rpc("getblockcount") as? Number)?.toLong() ?: error("no block count")
        assertTrue(spendTip > fundingTip)

        val confirmed = get("/tx/$fundingTxid/outspend/0").json()
        assertTrue(confirmed.getBoolean("spent"))
        assertEquals(spendTxid, confirmed.getString("txid"))
        assertEquals(0L, confirmed.getLong("vin"))
        val status = confirmed.getJSONObject("status")
        assertTrue(status.getBoolean("confirmed"))
        assertEquals(spendTip, status.getLong("block_height"))
        assertEquals(rpcString("getblockhash", listOf(spendTip))!!, status.getString("block_hash"))
    }

    @Test
    fun `a merkle block proof is the bytes the node prints for every transaction of its block`() {
        ensureServing()
        val miner = "miner"
        val watched = fundedAddress!!
        // A block with a handful of payments to the watched script, so the tree
        // has an odd width at one level and maybe two: the last hash is repeated
        // where a hand-built tree most easily disagrees with Core's. Six payments
        // and the coinbase make seven transactions, which repeats a hash twice.
        repeat(6) { rpcString("sendtoaddress", listOf(watched, 0.01), wallet = miner) }
        val mined = rpc(
            "generatetoaddress",
            listOf(1, rpcString("getnewaddress", wallet = miner)!!),
            wallet = miner
        ) as? JSONArray
        assertNotNull("no block was mined", mined)
        val blockHash = mined!!.optString(0)
        followToTip()

        val block = rpc("getblock", listOf(blockHash, 1)) as? JSONObject ?: error("no block")
        val txids = block.getJSONArray("tx")
        assertTrue("the block holds the payments", txids.length() >= 7)
        val headerHex = rpcString("getblockheader", listOf(blockHash, false))!!

        var checked = 0
        for (position in 0 until txids.length()) {
            val txid = txids.optString(position)
            // A node without txindex finds a confirmed transaction only through
            // the block the wallet index knows it in, so every transaction this
            // server can answer for is one of the block's - and the proof has to
            // be Core's own bytes for that transaction.
            if (index!!.heightOf(txid) == null) continue
            val answer = get("/tx/$txid/merkleblock-proof")
            assertEquals(200, answer.status)
            assertTrue(answer.contentType!!.startsWith("text/plain"))
            // The header comes first and unchanged: a client checks the proof
            // against the block header it already has.
            assertTrue(answer.text().startsWith(headerHex))
            val expected = rpcString("gettxoutproof", listOf(JSONArray().put(txid), blockHash))
            assertNotNull("the node would not print a proof for $txid", expected)
            assertEquals("proof for $txid at position $position", expected, answer.text())
            checked++
        }
        assertTrue("no transaction of the block was proved", checked >= 6)

        // The JSON branch beside it is untouched and still a branch, not a block.
        val jsonProof = get("/tx/${txids.optString(1)}/merkle-proof").json()
        assertTrue(jsonProof.getJSONArray("merkle").length() > 0)
        assertEquals(
            blockHash,
            rpcString("getblockhash", listOf(jsonProof.getLong("block_height")))
        )

        // A transaction still in the mempool has no block to prove against. The
        // client reads the 404 as "not confirmed yet" and keeps waiting, which is
        // the right thing for a channel that has not been mined into a block.
        val pending = rpcString("sendtoaddress", listOf(watched, 0.01), wallet = miner)!!
        val unconfirmed = get("/tx/$pending/merkleblock-proof")
        assertEquals(404, unconfirmed.status)
        assertTrue(unconfirmed.text().contains("not confirmed"))
    }

    @Test
    fun `a transaction posted over http reaches the mempool and the wallet's utxos`() {
        ensureServing()
        val minerAddress = rpcString("getnewaddress", wallet = "miner")!!

        // A transaction the wallet signs but does not broadcast: the HTTP server
        // is the only thing that can put it on the wire.
        val unsigned = rpcString("createrawtransaction", listOf(JSONArray(), JSONObject().put(minerAddress, 0.1)), "miner")
        assertNotNull("no unsigned transaction", unsigned)
        val funded = rpc("fundrawtransaction", listOf(unsigned!!), wallet = "miner") as? JSONObject
        assertNotNull("fundrawtransaction failed", funded)
        val signed = rpc(
            "signrawtransactionwithwallet",
            listOf(funded!!.getString("hex")),
            wallet = "miner"
        ) as? JSONObject
        assertNotNull("signrawtransactionwithwallet failed", signed)
        assertTrue(signed!!.optBoolean("complete"))
        val hex = signed.getString("hex")

        val answer = post("/tx", hex)
        assertEquals(200, answer.status)
        val txid = answer.text()
        assertEquals(64, txid.length)
        // The node agrees this transaction is in its mempool.
        assertTrue(rpcArray("getrawmempool")!!.toList().contains(txid))

        val status = get("/tx/$txid/status").json()
        assertTrue(!status.getBoolean("confirmed"))

        // A refused transaction carries the node's own reason with a 400.
        val refused = post("/tx", "0200000001deadbeef")
        assertEquals(400, refused.status)
        assertTrue(refused.text().isNotEmpty())
    }
}
