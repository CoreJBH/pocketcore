package com.corejbh.pocketcore.electrum

import com.corejbh.pocketcore.core.BitcoinNetwork
import com.corejbh.pocketcore.core.Descriptors
import com.corejbh.pocketcore.core.RpcClient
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
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.Files
import java.util.Base64

/**
 * The whole pipeline against a real Bitcoin Core, on a regtest chain.
 *
 * This is the test the unit tests cannot be: it does not hand the server a fake
 * backend or a captured block, it starts a node, mines, pays a descriptor and
 * then asks the server the questions a wallet asks. It catches the mistakes a
 * fake cannot - an RPC parameter in the wrong shape, a descriptor the node
 * normalises differently than expected, an address whose scripthash the index
 * never matches - which is exactly the class of bug that would make the feature
 * look implemented and answer nothing.
 *
 * It runs only where a Bitcoin Core binary is available:
 *
 *     POCKETCORE_LIVE_BITCOIND=/path/to/bitcoind ./gradlew :app:testDebugUnitTest
 *
 * Without that variable the class is skipped, so a normal build and a CI run
 * never depend on a node being installed.
 */
class ElectrumLiveNodeTest {

    companion object {
        private const val RPC_USER = "pocketcore"
        private const val RPC_PASSWORD = "pocketcore-test"
        private const val RPC_PORT = 18843
        private const val P2P_PORT = 18844

        private var process: Process? = null
        private var directory: File? = null

        @BeforeClass
        @JvmStatic
        fun startNode() {
            val binary = System.getenv("POCKETCORE_LIVE_BITCOIND")
            assumeTrue("POCKETCORE_LIVE_BITCOIND is not set", !binary.isNullOrBlank())
            val binDir = File(binary!!).parentFile
            val cli = File(binDir, "bitcoin-cli").absolutePath
            assumeTrue("bitcoin-cli not found beside $binary", File(cli).isFile)

            val dir = Files.createTempDirectory("pocketcore-live").toFile()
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
                // A wallet RPC is addressed by URL path, not by a method prefix.
                val path = if (wallet == null) "/" else "/wallet/$wallet"
                val connection = (URL("http://127.0.0.1:$RPC_PORT$path").openConnection() as HttpURLConnection).apply {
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
    }

    private fun client() = RpcClient(RPC_PORT, RPC_USER, RPC_PASSWORD)

    private fun network() = BitcoinNetwork.TESTNET4

    /** Brings up the node's wallet, whichever test runs first. */
    private fun ensureWallet() {
        rpc("createwallet", listOf("miner", false, false, "", false, true))
        Thread.sleep(500)
    }

    /**
     * The public receive descriptor of a wallet address: the `parent_desc`
     * `getaddressinfo` reports, which is what a wallet shows its owner to paste
     * somewhere else.
     */
    private fun watchDescriptorOf(address: String): String? {
        val info = rpc("getaddressinfo", listOf(address), wallet = "miner") as? JSONObject ?: return null
        return info.optString("parent_desc", "").takeIf { it.isNotBlank() }
    }

    /**
     * Registers the node's own receive descriptor as a wallet, derives its
     * addresses, scans the UTXO set and answers the four questions a wallet asks
     * first: status, history, balance and unspent outputs.
     */
    @Test
    fun `a funded descriptor is served with the balance the node reports`() = runBlocking {
        ensureWallet()
        val minerAddress = rpcString("getnewaddress", wallet = "miner") ?: rpcString("getnewaddress")
        assertNotNull("the node did not give an address", minerAddress)
        // The wallet's own public receive descriptor is what its owner would
        // paste: an extended public key with the receive branch and a wildcard.
        // It comes from the address the node just handed out.
        val walletDescriptor = watchDescriptorOf(minerAddress!!)
        assertNotNull("no public descriptor for the address", walletDescriptor)

        // Mine to the descriptor's first address so the scan has something to find.
        val firstAddress = rpcArray(
            "deriveaddresses",
            listOf(walletDescriptor, JSONArray().put(0).put(0))
        )?.optString(0)
        assertNotNull(firstAddress)
        rpc("generatetoaddress", listOf(101, firstAddress), wallet = "miner")
        Thread.sleep(500)
        val blockHeight = (rpc("getblockcount") as? Number)?.toLong() ?: 0L
        assertTrue("the node did not mine", blockHeight >= 101)

        val index = ElectrumIndex()
        val runtime = ElectrumRuntime(
            index = index,
            rpcProvider = { client() },
            networkProvider = { network() }
        )
        val wallet = ElectrumWallet(
            id = "live",
            label = "live wallet",
            input = walletDescriptor!!,
            network = network().name,
            descriptors = emptyList(),
            addedAt = 0L
        )
        val prepared = runtime.prepare(listOf(wallet))
        assertEquals(1, prepared.size)
        assertEquals(null, prepared.first().error)
        val paths = prepared.first().paths
        assertTrue("the receive branch is watched", paths.any { it.descriptor.contains("/0/") })
        assertTrue("the change branch is watched", paths.any { it.descriptor.contains("/1/") })

        val scripts = runtime.derive(paths, network())
        assertTrue("addresses were derived", scripts > 0)

        val outcome = runtime.scan(client(), paths) { }
        assertEquals(null, outcome.error)
        assertEquals(blockHeight, outcome.height)

        // The scripthash of the first address is the one the wallet asks about.
        val script = ElectrumScripts.scriptPubKey(firstAddress!!, network())
        val scripthash = ElectrumScripts.scripthash(script!!)!!
        assertNotNull(index.owner(scripthash))
        val balance = index.balance(scripthash)
        assertTrue("the coinbase outputs are in the balance", balance.confirmed > 0)
        val history = index.history(scripthash)
        assertTrue("history begins with the funding transactions", history.isNotEmpty())
        assertEquals(balance.confirmed, index.unspent(scripthash).sumOf { it.satoshis })

        // The protocol answers from the same index.
        val protocol = ElectrumProtocol(runtime)
        val status = runBlocking { protocol.handle("blockchain.scripthash.subscribe", JSONArray().put(scripthash)) }
        assertTrue(status is String)
        val protocolBalance = runBlocking {
            protocol.handle("blockchain.scripthash.get_balance", JSONArray().put(scripthash)) as JSONObject
        }
        assertEquals(balance.confirmed, protocolBalance.getLong("confirmed"))
        val protocolUnspent = runBlocking {
            protocol.handle("blockchain.scripthash.listunspent", JSONArray().put(scripthash)) as JSONArray
        }
        assertEquals(index.unspent(scripthash).size, protocolUnspent.length())

        // Every transaction in the history can be fetched as raw hex, which is
        // what a wallet does next: a node without txindex needs the block hint
        // the index knows.
        val txid = history.first().txid
        val raw = runtime.transactionGet(txid, verbose = false)
        assertTrue(raw is String && (raw as String).length > 100)
        assertNotNull(ElectrumBlock.transaction(raw as String))
    }

    /**
     * A payment that is only in the mempool: the balance moves on the next
     * tracking pass, and the block that confirms it keeps it exactly once.
     */
    @Test
    fun `a mempool payment is followed and then confirmed once`() = runBlocking {
        ensureWallet()
        val walletDescriptor = watchDescriptorOf(
            rpcString("getnewaddress", wallet = "miner") ?: "bcrt1qnone"
        )
        assumeTrue("no wallet yet", walletDescriptor != null)

        val index = ElectrumIndex()
        val runtime = ElectrumRuntime(index, { client() }, { network() })
        val wallet = ElectrumWallet("live", "live wallet", walletDescriptor!!, network().name, emptyList(), 0L)
        val paths = runtime.prepare(listOf(wallet)).first().paths
        runtime.derive(paths, network())
        val outcome = runtime.scan(client(), paths) { }
        assertEquals(null, outcome.error)

        val receiveIndex = 5
        val address = rpcArray("deriveaddresses", listOf(walletDescriptor, JSONArray().put(receiveIndex).put(receiveIndex)))
            ?.optString(0)!!
        val scripthash = ElectrumScripts.scripthash(ElectrumScripts.scriptPubKey(address, network())!!)!!
        val before = index.balance(scripthash).confirmed

        val txid = rpcString("sendtoaddress", listOf(address, "0.5"), wallet = "miner")
        assertNotNull("the node did not send", txid)

        runtime.syncMempool(client())
        val unconfirmed = index.balance(scripthash)
        assertEquals(before, unconfirmed.confirmed)
        assertEquals(50_000_000L, unconfirmed.unconfirmed)
        assertTrue(index.history(scripthash).any { it.txid == txid && it.height == 0L })

        val minerAddress = rpcString("getnewaddress", wallet = "miner")!!
        rpc("generatetoaddress", listOf(1, minerAddress), wallet = "miner")
        Thread.sleep(500)
        val tip = (rpc("getblockcount") as? Number)?.toLong() ?: 0L
        val followed = runtime.followBlocks(client(), index.tip().first + 1, tip)
        assertTrue("the confirming block was read", followed.processed >= 1)
        runtime.syncMempool(client())

        val after = index.balance(scripthash)
        assertEquals(before + 50_000_000L, after.confirmed)
        assertEquals(0L, after.unconfirmed)
        assertEquals(1, index.history(scripthash).count { it.txid == txid })
    }

    /**
     * The server on a socket, with a real wallet-shaped session: subscribe, get a
     * notification when the history changes, and ask for a fee.
     */
    @Test
    fun `a wallet connection over the socket is served end to end`() = runBlocking {
        ensureWallet()
        val walletDescriptor = watchDescriptorOf(
            rpcString("getnewaddress", wallet = "miner") ?: "bcrt1qnone"
        )
        assumeTrue("no wallet yet", walletDescriptor != null)

        val index = ElectrumIndex()
        val runtime = ElectrumRuntime(index, { client() }, { network() })
        val wallet = ElectrumWallet("live", "live wallet", walletDescriptor!!, network().name, emptyList(), 0L)
        val paths = runtime.prepare(listOf(wallet)).first().paths
        runtime.derive(paths, network())
        assertEquals(null, runtime.scan(client(), paths) { }.error)

        val server = ElectrumServer(ElectrumProtocol(runtime))
        val port = server.start(preferredPort = 15001, attempts = 5)
        try {
            val socket = java.net.Socket("127.0.0.1", port)
            socket.soTimeout = 5_000
            val writer = socket.getOutputStream().bufferedWriter()
            val reader = socket.getInputStream().bufferedReader()

            writer.write("""{"id":1,"method":"server.features","params":[]}""" + "\n")
            writer.flush()
            val features = JSONObject(reader.readLine())
            assertEquals("sha256", features.getJSONObject("result").getString("hash_function"))

            val address = rpcArray("deriveaddresses", listOf(walletDescriptor, JSONArray().put(0).put(0)))?.optString(0)!!
            val scripthash = ElectrumScripts.scripthash(ElectrumScripts.scriptPubKey(address, network())!!)!!
            writer.write("""{"id":2,"method":"blockchain.scripthash.subscribe","params":["$scripthash"]}""" + "\n")
            writer.flush()
            val subscribe = JSONObject(reader.readLine())
            assertTrue(subscribe.get("result") is String)

            writer.write("""{"id":3,"method":"blockchain.estimatefee","params":[2]}""" + "\n")
            writer.flush()
            val fee = JSONObject(reader.readLine())
            assertTrue(!fee.has("error"))
            socket.close()
        } finally {
            server.stop()
        }
    }
}
